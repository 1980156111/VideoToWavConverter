package com.example.videotowavconverter

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer

class VideoExtractor(private val context: Context) {

    companion object {
        private const val TARGET_SAMPLE_RATE = 16000
        private const val TARGET_CHANNELS = 1
        private const val BITS_PER_SAMPLE = 16
        private const val BUFFER_SIZE = 64 * 1024 // 64KB processing buffer
    }

    fun extractAudioToWav(videoUri: Uri): File {
        val videoFileName = getVideoFileName(videoUri)
        val pcmFile = File(context.cacheDir, "temp_audio.pcm")
        extractAudioToPcm(videoUri, pcmFile)
        return convertPcmToWav(pcmFile, videoFileName)
    }

    private fun extractAudioToPcm(videoUri: Uri, outputFile: File) {
        val mediaExtractor = MediaExtractor()
        val parcelFileDescriptor = context.contentResolver.openFileDescriptor(videoUri, "r")
            ?: throw IllegalArgumentException("无法打开视频文件")

        try {
            mediaExtractor.setDataSource(parcelFileDescriptor.fileDescriptor)

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null

            for (i in 0 until mediaExtractor.trackCount) {
                val format = mediaExtractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }

            if (audioTrackIndex == -1 || audioFormat == null) {
                throw IllegalStateException("视频文件中未找到音频轨道")
            }

            val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
            val srcSampleRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val srcChannels = audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            // 预计算重采样参数
            val needsResample = srcSampleRate != TARGET_SAMPLE_RATE
            val resampleRatio = if (needsResample) TARGET_SAMPLE_RATE.toDouble() / srcSampleRate else 1.0

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(audioFormat, null, null, 0)
            codec.start()

            mediaExtractor.selectTrack(audioTrackIndex)

            val info = MediaCodec.BufferInfo()
            FileOutputStream(outputFile).use { output ->
                // 使用 ByteBuffer 池减少内存分配
                val inputBuffer = ByteBuffer.allocate(BUFFER_SIZE)
                var isEOS = false
                val timeoutUs = 100000L

                while (true) {
                    if (!isEOS) {
                        val inputBufferIndex = codec.dequeueInputBuffer(timeoutUs)
                        if (inputBufferIndex >= 0) {
                            val codecInputBuffer = codec.getInputBuffer(inputBufferIndex)!!
                            val sampleSize = mediaExtractor.readSampleData(codecInputBuffer, 0)

                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inputBufferIndex, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                isEOS = true
                            } else {
                                codec.queueInputBuffer(
                                    inputBufferIndex, 0, sampleSize,
                                    mediaExtractor.sampleTime, 0
                                )
                                mediaExtractor.advance()
                            }
                        }
                    }

                    val outputBufferIndex = codec.dequeueOutputBuffer(info, timeoutUs)
                    if (outputBufferIndex >= 0) {
                        val outputBuffer = codec.getOutputBuffer(outputBufferIndex)!!

                        if (info.size > 0) {
                            // 批量处理：直接使用 ByteBuffer 视图，避免拷贝
                            outputBuffer.position(info.offset)
                            outputBuffer.limit(info.offset + info.size)

                            val processed = resampleAndMixToMono(
                                outputBuffer, srcSampleRate, srcChannels, resampleRatio, needsResample
                            )
                            if (processed.isNotEmpty()) {
                                output.write(processed)
                            }
                        }

                        codec.releaseOutputBuffer(outputBufferIndex, false)

                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            break
                        }
                    }

                    if (isEOS && outputBufferIndex < 0) {
                        break
                    }
                }
            }

            codec.stop()
            codec.release()
        } finally {
            mediaExtractor.release()
            parcelFileDescriptor.close()
        }
    }

    /**
     * 优化的重采样和混音方法
     * 使用 ByteBuffer 批量操作，减少内存分配
     */
    private fun resampleAndMixToMono(
        rawBuffer: ByteBuffer,
        srcSampleRate: Int,
        srcChannels: Int,
        resampleRatio: Double,
        needsResample: Boolean
    ): ByteArray {
        val rawSize = rawBuffer.remaining()
        if (rawSize == 0) return ByteArray(0)

        // 设置为小端字节序（PCM 标准）
        rawBuffer.order(ByteOrder.LITTLE_ENDIAN)

        // 计算样本数
        val bytesPerSample = 2 * srcChannels // 16-bit * channels
        val totalSamples = rawSize / bytesPerSample

        // 目标大小（单声道）
        val monoSamples = totalSamples
        val monoBytes = monoSamples * 2

        // 如果需要重采样，计算目标大小
        val targetSamples = if (needsResample) (monoSamples * resampleRatio).toInt() else monoSamples
        val targetBytes = targetSamples * 2

        // 分配输出缓冲区
        val output = ByteArray(targetBytes)
        val outputBuffer = ByteBuffer.wrap(output).order(ByteOrder.LITTLE_ENDIAN)
        val outputShortBuffer = outputBuffer.asShortBuffer()

        if (srcChannels == 2) {
            // 立体声转单声道 + 重采样（合并处理）
            val rawShortBuffer = rawBuffer.asShortBuffer()

            if (needsResample) {
                // 合并处理：立体声混音 + 重采样
                resampleStereoToMono(rawShortBuffer, outputShortBuffer, monoSamples, targetSamples, resampleRatio)
            } else {
                // 仅立体声混音
                mixStereoToMono(rawShortBuffer, outputShortBuffer, totalSamples)
            }
        } else {
            // 单声道
            val rawShortBuffer = rawBuffer.asShortBuffer()

            if (needsResample) {
                // 仅重采样
                resampleMono(rawShortBuffer, outputShortBuffer, monoSamples, targetSamples, resampleRatio)
            } else {
                // 直接拷贝
                rawShortBuffer.get(outputShortBuffer.array(), 0, minOf(monoSamples, rawShortBuffer.remaining()))
            }
        }

        return output
    }

    /**
     * 立体声混音（使用 ShortBuffer 批量操作）
     */
    private fun mixStereoToMono(input: ShortBuffer, output: ShortBuffer, samples: Int) {
        for (i in 0 until samples) {
            val left = input.get(i * 2).toInt()
            val right = input.get(i * 2 + 1).toInt()
            output.put(((left + right) / 2).toShort())
        }
    }

    /**
     * 立体声混音 + 重采样（合并处理，减少遍历次数）
     */
    private fun resampleStereoToMono(
        input: ShortBuffer,
        output: ShortBuffer,
        srcSamples: Int,
        targetSamples: Int,
        ratio: Double
    ) {
        for (i in 0 until targetSamples) {
            val srcIndex = i / ratio
            val srcIndexInt = srcIndex.toInt()
            val fraction = srcIndex - srcIndexInt

            if (srcIndexInt + 1 < srcSamples) {
                // 线性插值（立体声混音）
                val left0 = input.get(srcIndexInt * 2).toInt()
                val right0 = input.get(srcIndexInt * 2 + 1).toInt()
                val mono0 = (left0 + right0) / 2

                val left1 = input.get((srcIndexInt + 1) * 2).toInt()
                val right1 = input.get((srcIndexInt + 1) * 2 + 1).toInt()
                val mono1 = (left1 + right1) / 2

                val sample = (mono0 + fraction * (mono1 - mono0)).toInt()
                output.put(sample.coerceIn(-32768, 32767).toShort())
            } else {
                val idx = srcIndexInt.coerceAtMost(srcSamples - 1)
                val left = input.get(idx * 2).toInt()
                val right = input.get(idx * 2 + 1).toInt()
                output.put(((left + right) / 2).toShort())
            }
        }
    }

    /**
     * 单声道重采样
     */
    private fun resampleMono(
        input: ShortBuffer,
        output: ShortBuffer,
        srcSamples: Int,
        targetSamples: Int,
        ratio: Double
    ) {
        for (i in 0 until targetSamples) {
            val srcIndex = i / ratio
            val srcIndexInt = srcIndex.toInt()
            val fraction = srcIndex - srcIndexInt

            if (srcIndexInt + 1 < srcSamples) {
                val s0 = input.get(srcIndexInt).toInt()
                val s1 = input.get(srcIndexInt + 1).toInt()
                val sample = (s0 + fraction * (s1 - s0)).toInt()
                output.put(sample.coerceIn(-32768, 32767).toShort())
            } else {
                output.put(input.get(srcIndexInt.coerceAtMost(srcSamples - 1)))
            }
        }
    }

    private fun convertPcmToWav(pcmFile: File, videoFileName: String): File {
        val wavFile = createWavOutputFile(videoFileName)
        val audioLength = pcmFile.length()
        val totalDataLen = audioLength + 36
        val byteRate = TARGET_SAMPLE_RATE * TARGET_CHANNELS * BITS_PER_SAMPLE / 8

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put('R'.code.toByte())
        header.put('I'.code.toByte())
        header.put('F'.code.toByte())
        header.put('F'.code.toByte())
        header.putInt(totalDataLen.toInt())
        header.put('W'.code.toByte())
        header.put('A'.code.toByte())
        header.put('V'.code.toByte())
        header.put('E'.code.toByte())
        header.put('f'.code.toByte())
        header.put('m'.code.toByte())
        header.put('t'.code.toByte())
        header.put(' '.code.toByte())
        header.putInt(16) // subchunk size
        header.putShort(1) // PCM format
        header.putShort(TARGET_CHANNELS.toShort())
        header.putInt(TARGET_SAMPLE_RATE)
        header.putInt(byteRate)
        header.putShort((TARGET_CHANNELS * BITS_PER_SAMPLE / 8).toShort())
        header.putShort(BITS_PER_SAMPLE.toShort())
        header.put('d'.code.toByte())
        header.put('a'.code.toByte())
        header.put('t'.code.toByte())
        header.put('a'.code.toByte())
        header.putInt(audioLength.toInt())

        val bufferSize = 256 * 1024 // 256KB buffer
        wavFile.outputStream().use { wavOutput ->
            header.flip()
            wavOutput.write(header.array())
            pcmFile.inputStream().use { pcmInput ->
                val buffer = ByteArray(bufferSize)
                var bytesRead: Int
                while (pcmInput.read(buffer).also { bytesRead = it } != -1) {
                    wavOutput.write(buffer, 0, bytesRead)
                }
            }
        }

        pcmFile.delete()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            copyToMusicDir(wavFile)
        }

        return wavFile
    }

    private fun createWavOutputFile(videoFileName: String): File {
        val fileName = "${videoFileName}.wav"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return File(context.cacheDir, fileName)
        } else {
            val outputDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            if (!outputDir.exists()) {
                outputDir.mkdirs()
            }
            var outputFileName = fileName
            var outputFile = File(outputDir, outputFileName)
            var counter = 1
            while (outputFile.exists()) {
                outputFileName = "${videoFileName}_$counter.wav"
                outputFile = File(outputDir, outputFileName)
                counter++
            }
            return outputFile
        }
    }

    private fun getVideoFileName(uri: Uri): String {
        return try {
            val cursor = context.contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) {
                        val fullName = it.getString(nameIndex)
                        val dotIndex = fullName.lastIndexOf('.')
                        if (dotIndex > 0) fullName.substring(0, dotIndex) else fullName
                    } else null
                } else null
            } ?: "VideoToWav_${System.currentTimeMillis()}"
        } catch (e: Exception) {
            "VideoToWav_${System.currentTimeMillis()}"
        }
    }

    private fun copyToMusicDir(cacheFile: File): File? {
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, cacheFile.name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
            put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC)
        }
        val uri = context.contentResolver.insert(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values
        ) ?: return null

        context.contentResolver.openOutputStream(uri)?.use { output ->
            cacheFile.inputStream().use { input ->
                input.copyTo(output)
            }
        }
        return cacheFile
    }
}