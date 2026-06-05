package com.example.videotowavconverter.model

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * 音频配置
 */
@Parcelize
data class AudioConfig(
    val outputFormat: AudioFormat = AudioFormat.MP3,
    val extractionMode: ExtractionMode = ExtractionMode.ENCODE,
    val sampleRate: SampleRate = SampleRate.RATE_44100,
    val bitRate: BitRate = BitRate.RATE_128K,
    val enableFadeIn: Boolean = false,
    val enableFadeOut: Boolean = false,
    val volumeGain: Int = 100, // 100 表示原始音量，200 表示放大 200%
    val startTimeMs: Long? = null, // 裁剪开始时间
    val endTimeMs: Long? = null    // 裁剪结束时间
) : Parcelable {

    fun buildFFmpegArgs(): String {
        val args = mutableListOf<String>()

        // 编码器设置
        when (extractionMode) {
            ExtractionMode.COPY -> {
                args.add("-c:a copy")
            }
            ExtractionMode.ENCODE -> {
                when (outputFormat) {
                    AudioFormat.MP3 -> {
                        args.add("-acodec libmp3lame")
                        args.add("-b:a ${bitRate.value}k")
                    }
                    AudioFormat.WAV -> {
                        args.add("-acodec pcm_s16le")
                    }
                    AudioFormat.AAC -> {
                        args.add("-acodec aac")
                        args.add("-b:a ${bitRate.value}k")
                    }
                    AudioFormat.FLAC -> {
                        args.add("-acodec flac")
                    }
                }
                args.add("-ar ${sampleRate.value}")
            }
        }

        // 淡入淡出
        val filters = mutableListOf<String>()
        if (enableFadeIn) {
            filters.add("afade=t=in:st=0:d=2")
        }
        if (enableFadeOut) {
            filters.add("afade=t=out:st=-2:d=2")
        }

        // 音量增益
        if (volumeGain != 100) {
            val volume = volumeGain / 100.0
            filters.add("volume=$volume")
        }

        if (filters.isNotEmpty()) {
            args.add("-af \"${filters.joinToString(",")}\"")
        }

        // 裁剪
        if (startTimeMs != null) {
            args.add("-ss ${startTimeMs / 1000.0}")
        }
        if (endTimeMs != null) {
            args.add("-to ${endTimeMs / 1000.0}")
        }

        return args.joinToString(" ")
    }

    fun getFileExtension(): String {
        return when (outputFormat) {
            AudioFormat.MP3 -> "mp3"
            AudioFormat.WAV -> "wav"
            AudioFormat.AAC -> "aac"
            AudioFormat.FLAC -> "flac"
        }
    }
}

/**
 * 提取模式
 */
@Parcelize
enum class ExtractionMode : Parcelable {
    COPY,    // 极速抽取：直接剥离视频轨，无损
    ENCODE   // 格式转码：重新编码为目标格式
}

/**
 * 音频格式
 */
@Parcelize
enum class AudioFormat(val displayName: String) : Parcelable {
    MP3("MP3"),
    WAV("WAV"),
    AAC("AAC"),
    FLAC("FLAC")
}

/**
 * 采样率
 */
@Parcelize
enum class SampleRate(val value: Int, val displayName: String) : Parcelable {
    RATE_44100(44100, "44.1kHz"),
    RATE_48000(48000, "48kHz"),
    RATE_16000(16000, "16kHz")
}

/**
 * 比特率
 */
@Parcelize
enum class BitRate(val value: Int, val displayName: String) : Parcelable {
    RATE_128K(128, "128kbps"),
    RATE_192K(192, "192kbps"),
    RATE_256K(256, "256kbps"),
    RATE_320K(320, "320kbps")
}