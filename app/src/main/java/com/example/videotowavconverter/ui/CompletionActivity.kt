package com.example.videotowavconverter.ui

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.example.videotowavconverter.databinding.ActivityCompletionBinding
import java.io.File

class CompletionActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_OUTPUT_PATH = "output_path"
        const val EXTRA_FILE_NAME = "file_name"
        const val EXTRA_DURATION = "duration"

        fun newIntent(
            context: Context,
            outputPath: String,
            fileName: String,
            duration: Long
        ): Intent {
            return Intent(context, CompletionActivity::class.java).apply {
                putExtra(EXTRA_OUTPUT_PATH, outputPath)
                putExtra(EXTRA_FILE_NAME, fileName)
                putExtra(EXTRA_DURATION, duration)
            }
        }
    }

    private lateinit var binding: ActivityCompletionBinding
    private var mediaPlayer: MediaPlayer? = null
    private var outputPath: String? = null
    private var isPlaying = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCompletionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        outputPath = intent.getStringExtra(EXTRA_OUTPUT_PATH)
        val fileName = intent.getStringExtra(EXTRA_FILE_NAME) ?: ""
        val duration = intent.getLongExtra(EXTRA_DURATION, 0)

        setupUI(fileName, duration)
    }

    private fun setupUI(fileName: String, duration: Long) {
        // 文件信息
        binding.textFileName.text = fileName
        binding.textDuration.text = formatDuration(duration)
        binding.textLocation.text = "保存位置: 内部存储/Music/"

        // 试听按钮
        binding.buttonPreview.setOnClickListener {
            togglePlayback()
        }

        // 设为铃声按钮
        binding.buttonSetRingtone.setOnClickListener {
            setAsRingtone()
        }

        // 分享按钮
        binding.buttonShare.setOnClickListener {
            shareAudio()
        }

        // 裁剪按钮
        binding.buttonTrim.setOnClickListener {
            openTrimmer()
        }

        // 完成按钮
        binding.buttonDone.setOnClickListener {
            finish()
        }
    }

    private fun togglePlayback() {
        if (isPlaying) {
            stopPlayback()
        } else {
            startPlayback()
        }
    }

    private fun startPlayback() {
        try {
            val file = File(outputPath ?: return)
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)

            mediaPlayer = MediaPlayer().apply {
                setDataSource(this@CompletionActivity, uri)
                prepare()
                start()
                setOnCompletionListener {
                    stopPlayback()
                }
            }

            isPlaying = true
            binding.buttonPreview.text = "停止"
        } catch (e: Exception) {
            Toast.makeText(this, "播放失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopPlayback() {
        mediaPlayer?.apply {
            if (isPlaying) {
                stop()
                release()
            }
        }
        mediaPlayer = null
        isPlaying = false
        binding.buttonPreview.text = "试听"
    }

    private fun setAsRingtone() {
        try {
            val file = File(outputPath ?: return)
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)

            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "选择铃声")
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, uri)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            }
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "设置铃声失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareAudio() {
        try {
            val file = File(outputPath ?: return)
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "audio/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "分享音频"))
        } catch (e: Exception) {
            Toast.makeText(this, "分享失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openTrimmer() {
        val file = File(outputPath ?: return)
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)

        val intent = WaveformEditorActivity.newIntent(this, uri, com.example.videotowavconverter.model.AudioConfig())
        startActivity(intent)
    }

    private fun formatDuration(ms: Long): String {
        val seconds = ms / 1000
        val minutes = seconds / 60
        val secs = seconds % 60
        return String.format("%02d:%02d", minutes, secs)
    }

    override fun onDestroy() {
        super.onDestroy()
        stopPlayback()
    }
}