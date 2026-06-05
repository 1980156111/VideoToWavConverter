package com.example.videotowavconverter.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.videotowavconverter.databinding.ActivityLogViewerBinding
import java.io.BufferedReader
import java.io.InputStreamReader

class LogViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLogViewerBinding

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, LogViewerActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLogViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnRefresh.setOnClickListener { loadLogs() }
        binding.btnCopy.setOnClickListener { copyLogs() }
        binding.btnClear.setOnClickListener { clearLogs() }

        loadLogs()
    }

    private fun loadLogs() {
        val logs = StringBuilder()
        try {
            val process = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time"))
            val reader = BufferedReader(InputStreamReader(process.inputStream))
            val filters = listOf(
                "FFmpegKitExtractor",
                "AudioExtractionService",
                "VideoExtractor",
                "App",
                "MainActivity",
                "System.err",
                "AndroidRuntime"
            )

            reader.forEachLine { line ->
                if (filters.any { line.contains(it) }) {
                    logs.appendLine(line)
                }
            }
            process.waitFor()
            reader.close()
        } catch (e: Exception) {
            logs.appendLine("读取日志失败: ${e.message}")
        }

        val logText = logs.toString().trim()
        binding.logTextView.text = if (logText.isEmpty()) "暂无日志" else logText

        binding.logScrollView.post {
            binding.logScrollView.fullScroll(android.view.View.FOCUS_DOWN)
        }
    }

    private fun copyLogs() {
        val text = binding.logTextView.text.toString()
        if (text.isEmpty() || text == "暂无日志" || text == "加载中...") {
            Toast.makeText(this, "没有可复制的日志", Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("app_logs", text))
        Toast.makeText(this, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
    }

    private fun clearLogs() {
        try {
            Runtime.getRuntime().exec(arrayOf("logcat", "-c"))
            binding.logTextView.text = "日志已清除"
            Toast.makeText(this, "日志已清除", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "清除失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}