package com.example.videotowavconverter.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.videotowavconverter.MainActivity
import com.example.videotowavconverter.R
import com.example.videotowavconverter.model.AudioConfig
import com.example.videotowavconverter.model.ExtractionMode
import com.example.videotowavconverter.VideoItem
import com.example.videotowavconverter.FFmpegKitExtractor
import kotlinx.coroutines.*

class AudioExtractionService : Service() {

    companion object {
        private const val TAG = "AudioExtractionService"
        private const val CHANNEL_ID = "audio_extraction_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START_EXTRACTION = "com.example.videotowavconverter.START_EXTRACTION"
        const val EXTRA_VIDEO_LIST = "video_list"
        const val EXTRA_AUDIO_CONFIG = "audio_config"
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var extractionJob: Job? = null

    private lateinit var ffmpegExtractor: FFmpegKitExtractor
    private var vibrator: Vibrator? = null

    // 回调接口
    interface ExtractionCallback {
        fun onProgressUpdate(current: Int, total: Int, fileName: String, progress: Float)
        fun onVideoCompleted(fileName: String, outputPath: String)
        fun onExtractionCompleted(successCount: Int, failCount: Int)
        fun onError(error: String)
    }

    private var callback: ExtractionCallback? = null

    inner class LocalBinder : Binder() {
        fun getService(): AudioExtractionService = this@AudioExtractionService
    }

    override fun onCreate() {
        super.onCreate()
        ffmpegExtractor = FFmpegKitExtractor(this)
        vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_EXTRACTION -> {
                val videoList = intent.getParcelableArrayListExtra<VideoItem>(EXTRA_VIDEO_LIST)
                val audioConfig = intent.getParcelableExtra<AudioConfig>(EXTRA_AUDIO_CONFIG)

                if (videoList != null && audioConfig != null) {
                    startExtraction(videoList, audioConfig)
                }
            }
        }
        return START_STICKY
    }

    fun setCallback(callback: ExtractionCallback?) {
        this.callback = callback
    }

    fun startExtraction(videoList: List<VideoItem>, audioConfig: AudioConfig) {
        extractionJob?.cancel()
        extractionJob = serviceScope.launch {
            val totalVideos = videoList.size
            var successCount = 0
            var failCount = 0

            for ((index, video) in videoList.withIndex()) {
                try {
                    updateNotification(index + 1, totalVideos, video.name)

                    withContext(Dispatchers.Main) {
                        callback?.onProgressUpdate(index + 1, totalVideos, video.name, 0f)
                    }

                    val outputFile = ffmpegExtractor.extractAudio(
                        videoUri = video.uri,
                        config = audioConfig,
                        progressCallback = object : FFmpegKitExtractor.ProgressCallback {
                            override fun onProgress(progress: Float) {
                                serviceScope.launch(Dispatchers.Main) {
                                    callback?.onProgressUpdate(index + 1, totalVideos, video.name, progress)
                                }
                            }
                        }
                    )

                    successCount++
                    withContext(Dispatchers.Main) {
                        callback?.onVideoCompleted(video.name, outputFile.absolutePath)
                    }

                } catch (e: Exception) {
                    Log.e(TAG, "提取失败: ${video.name}", e)
                    failCount++
                    withContext(Dispatchers.Main) {
                        callback?.onError("提取失败 ${video.name}: ${e.message}")
                    }
                }
            }

            withContext(Dispatchers.Main) {
                callback?.onExtractionCompleted(successCount, failCount)
            }

            // 震动反馈
            vibrateOnComplete()

            // 停止前台服务
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun updateNotification(current: Int, total: Int, fileName: String) {
        val notification = createNotification("正在处理 $current/$total", fileName, (current * 100) / total)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, 0x00000020)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            startForeground(NOTIFICATION_ID, notification)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "音频提取",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "显示音频提取进度"
            }
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(title: String, content: String, progress: Int): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setProgress(100, progress, false)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun vibrateOnComplete() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator?.vibrate(VibrationEffect.createOneShot(200, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    fun cancelExtraction() {
        extractionJob?.cancel()
        ffmpegExtractor.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}