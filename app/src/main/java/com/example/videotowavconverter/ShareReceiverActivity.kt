package com.example.videotowavconverter

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.videotowavconverter.model.AudioConfig
import com.example.videotowavconverter.service.AudioExtractionService

/**
 * 分享接收 Activity
 * 用于处理从相册或其他应用分享过来的视频
 */
class ShareReceiverActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        when (intent?.action) {
            Intent.ACTION_SEND -> {
                handleSendIntent(intent)
            }
            else -> {
                finish()
            }
        }
    }

    private fun handleSendIntent(intent: Intent) {
        val videoUri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)

        if (videoUri != null) {
            // 直接使用默认配置提取音频
            val videoItem = VideoItem(
                name = getFileName(videoUri),
                uri = videoUri
            )

            val config = AudioConfig()
            startExtraction(videoItem, config)
        } else {
            Toast.makeText(this, "未找到视频文件", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun getFileName(uri: Uri): String {
        var fileName = "video.mp4"
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && nameIndex >= 0) {
                fileName = cursor.getString(nameIndex) ?: fileName
            }
        }
        return fileName
    }

    private fun startExtraction(videoItem: VideoItem, config: AudioConfig) {
        val serviceIntent = Intent(this, AudioExtractionService::class.java).apply {
            action = AudioExtractionService.ACTION_START_EXTRACTION
            putParcelableArrayListExtra(
                AudioExtractionService.EXTRA_VIDEO_LIST,
                arrayListOf(videoItem)
            )
            putExtra(AudioExtractionService.EXTRA_AUDIO_CONFIG, config)
        }
        startForegroundService(serviceIntent)

        Toast.makeText(this, "已开始提取音频", Toast.LENGTH_SHORT).show()

        // 跳转到主界面
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(mainIntent)
        finish()
    }
}