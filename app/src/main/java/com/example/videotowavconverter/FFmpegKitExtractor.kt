package com.example.videotowavconverter

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import com.arthenica.ffmpegkit.StatisticsCallback
import com.example.videotowavconverter.model.AudioConfig
import com.example.videotowavconverter.model.ExtractionMode
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

class FFmpegKitExtractor(private val context: Context) {

    companion object {
        private const val TAG = "FFmpegKitExtractor"
    }

    interface ProgressCallback {
        fun onProgress(progress: Float)
    }

    private val isCancelled = AtomicBoolean(false)

    fun extractAudio(
        videoUri: Uri,
        config: AudioConfig,
        progressCallback: ProgressCallback? = null
    ): File {
        isCancelled.set(false)

        Log.d(TAG, "开始提取音频，URI: $videoUri, 格式: ${config.outputFormat}, 模式: ${config.extractionMode}")

        val videoFileName = getVideoFileName(videoUri)
        val inputFile = getFileFromUri(videoUri)
        Log.d(TAG, "输入文件: ${inputFile.absolutePath}, 大小: ${inputFile.length()} bytes")

        if (inputFile.length() == 0L) {
            inputFile.delete()
            throw IllegalArgumentException("输入视频文件为空")
        }

        val duration = getVideoDuration(inputFile.absolutePath)
        Log.d(TAG, "视频时长: ${duration}ms")

        // 预检：检测音频流是否存在
        val audioInfo = getAudioInfoFromFile(inputFile)
        if (audioInfo == null) {
            inputFile.delete()
            throw IllegalArgumentException("该视频没有音频轨道，无法提取音频")
        }
        Log.d(TAG, "音频流: codec=${audioInfo.codec}, sampleRate=${audioInfo.sampleRate}, channels=${audioInfo.channels}")

        // COPY 模式：检测源音频编码，自动匹配输出扩展名
        val effectiveConfig = if (config.extractionMode == ExtractionMode.COPY) {
            val outputFormat = codecToOutputFormat(audioInfo.codec)
            Log.d(TAG, "COPY 模式: 源编码=${audioInfo.codec}, 输出格式=$outputFormat")
            config.copy(
                extractionMode = ExtractionMode.COPY,
                outputFormat = outputFormat
            )
        } else {
            config
        }

        val outputFile = createOutputFile(effectiveConfig, videoFileName)
        Log.d(TAG, "输出文件: ${outputFile.absolutePath}")

        try {
            val command = buildFFmpegCommand(
                inputPath = inputFile.absolutePath,
                outputPath = outputFile.absolutePath,
                config = effectiveConfig
            )
            Log.d(TAG, "FFmpeg 命令: $command")

            if (progressCallback != null && duration > 0) {
                // 先清除可能残留的旧回调，再设置新回调
                FFmpegKitConfig.enableStatisticsCallback(null)
                FFmpegKitConfig.enableStatisticsCallback(StatisticsCallback { statistics ->
                    if (isCancelled.get()) return@StatisticsCallback
                    try {
                        val time = statistics.time
                        val progress = (time.toFloat() / (duration * 1000)).coerceIn(0f, 1f)
                        progressCallback.onProgress(progress)
                    } catch (e: Exception) {
                        Log.e(TAG, "进度回调异常", e)
                    }
                })
            }

            val session = FFmpegKit.execute(command)
            val output = session.output
            Log.d(TAG, "FFmpeg 返回码: ${session.returnCode}")
            Log.d(TAG, "FFmpeg 输出: $output")

            if (isCancelled.get()) {
                outputFile.delete()
                throw InterruptedException("已取消")
            }

            if (!ReturnCode.isSuccess(session.returnCode)) {
                Log.e(TAG, "FFmpeg 失败: ${session.failStackTrace}")
                outputFile.delete()
                val errorLine = output?.lines()?.lastOrNull { it.isNotBlank() } ?: "未知错误"
                throw RuntimeException("音频提取失败: $errorLine")
            }

            // 验证输出文件
            if (!outputFile.exists() || outputFile.length() == 0L) {
                Log.e(TAG, "输出文件为空或不存在，大小: ${outputFile.length()}")
                outputFile.delete()
                throw RuntimeException("FFmpeg 报告成功但输出文件为空")
            }

            Log.d(TAG, "提取成功，输出文件大小: ${outputFile.length()} bytes")
            progressCallback?.onProgress(1f)

            // Android 10+ 拷贝到 Music 目录
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val musicUri = copyToMusicDir(outputFile, outputFile.name, effectiveConfig.getFileExtension())
                if (musicUri != null) {
                    Log.d(TAG, "已保存到 Music 目录: $musicUri")
                }
            }

            return outputFile

        } catch (e: Exception) {
            Log.e(TAG, "提取异常", e)
            outputFile.delete()
            throw e
        } finally {
            inputFile.delete()
            FFmpegKitConfig.enableStatisticsCallback(null)
        }
    }

    private fun buildFFmpegCommand(
        inputPath: String,
        outputPath: String,
        config: AudioConfig
    ): String {
        val cmd = StringBuilder()

        cmd.append("-i \"$inputPath\" ")
        cmd.append("-vn ")

        when (config.extractionMode) {
            ExtractionMode.COPY -> {
                cmd.append("-c:a copy ")
            }
            ExtractionMode.ENCODE -> {
                when (config.outputFormat) {
                    com.example.videotowavconverter.model.AudioFormat.MP3 -> {
                        cmd.append("-acodec libmp3lame ")
                        cmd.append("-b:a ${config.bitRate.value}k ")
                    }
                    com.example.videotowavconverter.model.AudioFormat.WAV -> {
                        cmd.append("-acodec pcm_s16le ")
                    }
                    com.example.videotowavconverter.model.AudioFormat.AAC -> {
                        cmd.append("-acodec aac ")
                        cmd.append("-b:a ${config.bitRate.value}k ")
                    }
                    com.example.videotowavconverter.model.AudioFormat.FLAC -> {
                        cmd.append("-acodec flac ")
                    }
                }
                cmd.append("-ar ${config.sampleRate.value} ")
                cmd.append("-ac 1 ")
            }
        }

        // 滤镜仅在 ENCODE 模式下生效（COPY 模式直接复制流，无法应用滤镜）
        if (config.extractionMode == ExtractionMode.ENCODE) {
            val filters = mutableListOf<String>()
            if (config.enableFadeIn) filters.add("afade=t=in:st=0:d=2")
            if (config.enableFadeOut) filters.add("afade=t=out:st=-2:d=2")
            if (config.volumeGain != 100) {
                filters.add("volume=${config.volumeGain / 100.0}")
            }
            if (filters.isNotEmpty()) {
                cmd.append("-af \"${filters.joinToString(",")}\" ")
            }
        }

        if (config.startTimeMs != null) cmd.append("-ss ${config.startTimeMs / 1000.0} ")
        if (config.endTimeMs != null) cmd.append("-to ${config.endTimeMs / 1000.0} ")

        cmd.append("-y \"$outputPath\"")

        return cmd.toString()
    }

    fun getVideoDuration(inputPath: String): Long {
        return try {
            val session = FFprobeKit.getMediaInformation(inputPath)
            val info = session.mediaInformation
            // duration 是秒的小数（如 "16.73"），需要转 Double 再乘以 1000 得到毫秒
            val durationMs = info?.duration?.toDoubleOrNull()?.times(1000)?.toLong() ?: 0L
            if (durationMs == 0L) {
                // 回退：从 FFprobe 输出文本解析 Duration 行
                val output = session.output ?: ""
                val match = Regex("Duration: (\\d+):(\\d+):(\\d+)\\.(\\d+)").find(output)
                if (match != null) {
                    val (h, m, s, ms) = match.destructured
                    h.toLong() * 3600000 + m.toLong() * 60000 + s.toLong() * 1000 + ms.toLong()
                } else 0L
            } else durationMs
        } catch (e: Exception) {
            Log.e(TAG, "获取视频时长失败", e)
            0L
        }
    }

    fun getAudioInfo(videoUri: Uri): AudioInfo? {
        return try {
            val inputFile = getFileFromUri(videoUri)
            val result = getAudioInfoFromFile(inputFile)
            inputFile.delete()
            result
        } catch (e: Exception) {
            Log.e(TAG, "获取音频信息失败", e)
            null
        }
    }

    private fun getAudioInfoFromFile(inputFile: File): AudioInfo? {
        return try {
            val mediaInformation = FFprobeKit.getMediaInformation(inputFile.absolutePath)
            val info = mediaInformation.mediaInformation
            val audioStream = info?.streams?.find { it.type == "audio" }

            if (audioStream != null) {
                AudioInfo(
                    sampleRate = audioStream.sampleRate?.toIntOrNull() ?: 0,
                    channels = audioStream.channelLayout?.toIntOrNull() ?: 0,
                    bitRate = audioStream.bitrate?.toLongOrNull() ?: 0L,
                    duration = info.duration?.toLongOrNull() ?: 0L,
                    codec = audioStream.codec ?: "unknown"
                )
            } else null
        } catch (e: Exception) {
            Log.e(TAG, "获取音频信息失败", e)
            null
        }
    }

    private fun codecToOutputFormat(codec: String?): com.example.videotowavconverter.model.AudioFormat {
        return when (codec?.lowercase()) {
            "mp3", "mp3float" -> com.example.videotowavconverter.model.AudioFormat.MP3
            "aac", "aac_latm" -> com.example.videotowavconverter.model.AudioFormat.AAC
            "flac" -> com.example.videotowavconverter.model.AudioFormat.FLAC
            "pcm_s16le", "pcm_s24le", "pcm_s32le",
            "pcm_f32le", "pcm_f64le", "pcm_u8",
            "pcm_s16be", "pcm_s24be", "pcm_mulaw", "pcm_alaw" ->
                com.example.videotowavconverter.model.AudioFormat.WAV
            else -> {
                Log.d(TAG, "未知编码 $codec，默认使用 AAC 容器")
                com.example.videotowavconverter.model.AudioFormat.AAC
            }
        }
    }

    fun cancel() {
        isCancelled.set(true)
        FFmpegKit.cancel()
    }

    private fun getFileFromUri(uri: Uri): File {
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("无法打开视频文件: $uri")

        val tempFile = File(context.cacheDir, "temp_video_${System.currentTimeMillis()}.mp4")

        // 检查可用磁盘空间（至少需要 500MB）
        val freeSpace = StatFs(context.cacheDir.absolutePath).availableBytes
        if (freeSpace < 500 * 1024 * 1024) {
            inputStream.close()
            throw RuntimeException("磁盘空间不足（可用: ${freeSpace / (1024 * 1024)}MB），请清理后重试")
        }

        FileOutputStream(tempFile).use { output ->
            inputStream.copyTo(output)
        }
        inputStream.close()

        // 检查文件大小（超过 2GB 警告）
        val fileSizeMB = tempFile.length() / (1024 * 1024)
        if (fileSizeMB > 2048) {
            Log.w(TAG, "视频文件较大 (${fileSizeMB}MB)，处理可能需要较长时间")
        }

        Log.d(TAG, "输入文件拷贝完成: ${tempFile.length()} bytes")
        return tempFile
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
            } ?: "AudioExtract_${System.currentTimeMillis()}"
        } catch (e: Exception) {
            Log.w(TAG, "无法获取视频文件名，使用默认名称", e)
            "AudioExtract_${System.currentTimeMillis()}"
        }
    }

    private fun createOutputFile(config: AudioConfig, videoFileName: String): File {
        val extension = config.getFileExtension()
        val fileName = "${videoFileName}.$extension"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return File(context.cacheDir, fileName)
        } else {
            val outputDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            if (!outputDir.exists()) outputDir.mkdirs()
            var outputFileName = fileName
            var outputFile = File(outputDir, outputFileName)
            var counter = 1
            while (outputFile.exists()) {
                outputFileName = "${videoFileName}_$counter.$extension"
                outputFile = File(outputDir, outputFileName)
                counter++
            }
            return outputFile
        }
    }

    private fun copyToMusicDir(cacheFile: File, fileName: String, extension: String): Uri? {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, getMimeType(extension))
                put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC)
                put(MediaStore.Audio.Media.SIZE, cacheFile.length())
            }
            val uri = context.contentResolver.insert(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values
            ) ?: return null

            context.contentResolver.openFileDescriptor(uri, "w")?.use { pfd ->
                FileOutputStream(pfd.fileDescriptor).use { output ->
                    cacheFile.inputStream().use { input ->
                        input.copyTo(output)
                        output.flush()
                    }
                }
            }
            Log.d(TAG, "MediaStore 写入完成: $uri, 原始大小: ${cacheFile.length()}")
            uri
        } catch (e: Exception) {
            Log.e(TAG, "拷贝到 Music 目录失败", e)
            null
        }
    }

    private fun getMimeType(extension: String): String {
        return when (extension) {
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            else -> "audio/mpeg"
        }
    }

    data class AudioInfo(
        val sampleRate: Int,
        val channels: Int,
        val bitRate: Long,
        val duration: Long,
        val codec: String
    )
}
