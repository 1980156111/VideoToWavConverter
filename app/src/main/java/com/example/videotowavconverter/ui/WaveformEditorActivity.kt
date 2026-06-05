package com.example.videotowavconverter.ui

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.videotowavconverter.databinding.ActivityWaveformEditorBinding
import com.example.videotowavconverter.model.AudioConfig
import com.google.android.material.slider.RangeSlider
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class WaveformEditorActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_AUDIO_URI = "audio_uri"
        const val EXTRA_AUDIO_CONFIG = "audio_config"
        const val RESULT_START_MS = "start_ms"
        const val RESULT_END_MS = "end_ms"

        fun newIntent(context: Context, audioUri: Uri, config: AudioConfig): Intent {
            return Intent(context, WaveformEditorActivity::class.java).apply {
                putExtra(EXTRA_AUDIO_URI, audioUri)
                putExtra(EXTRA_AUDIO_CONFIG, config)
            }
        }
    }

    private lateinit var binding: ActivityWaveformEditorBinding
    private var audioUri: Uri? = null
    private var audioConfig: AudioConfig? = null

    // 波形数据
    private var waveformData: FloatArray = floatArrayOf()
    private var durationMs: Long = 0

    // 裁剪范围
    private var startMs: Long = 0
    private var endMs: Long = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWaveformEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        audioUri = intent.getParcelableExtra(EXTRA_AUDIO_URI)
        audioConfig = intent.getParcelableExtra(EXTRA_AUDIO_CONFIG)

        setupUI()
        loadWaveform()
    }

    private fun setupUI() {
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "裁剪音频"

        binding.toolbar.setNavigationOnClickListener { finish() }

        // 范围滑块
        binding.rangeSlider.addOnChangeListener(RangeSlider.OnChangeListener { slider, _, _ ->
            val values = slider.values
            startMs = (values[0] * durationMs / 100).toLong()
            endMs = (values[1] * durationMs / 100).toLong()
            updateTimeLabels()
        })

        // 确认按钮
        binding.buttonConfirm.setOnClickListener {
            val resultIntent = Intent().apply {
                putExtra(RESULT_START_MS, startMs)
                putExtra(RESULT_END_MS, endMs)
            }
            setResult(RESULT_OK, resultIntent)
            finish()
        }

        // 取消按钮
        binding.buttonCancel.setOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }
    }

    private fun loadWaveform() {
        // 这里应该使用 FFmpeg 或其他库提取音频波形数据
        // 简化示例：生成模拟波形数据
        durationMs = 60000 // 假设 60 秒
        endMs = durationMs

        waveformData = generateMockWaveform(durationMs)
        binding.waveformView.setWaveformData(waveformData)

        updateTimeLabels()
    }

    private fun generateMockWaveform(durationMs: Long): FloatArray {
        val samples = (durationMs / 10).toInt() // 每 10ms 一个样本
        val data = FloatArray(samples)
        for (i in 0 until samples) {
            data[i] = (Math.random() * 0.8 + 0.1).toFloat()
        }
        return data
    }

    private fun updateTimeLabels() {
        binding.textStartTime.text = formatTime(startMs)
        binding.textEndTime.text = formatTime(endMs)
        binding.textDuration.text = "选中 ${formatTime(endMs - startMs)}"
    }

    private fun formatTime(ms: Long): String {
        val seconds = ms / 1000
        val minutes = seconds / 60
        val secs = seconds % 60
        val millis = (ms % 1000) / 10
        return String.format("%02d:%02d.%02d", minutes, secs, millis)
    }
}

/**
 * 波形视图
 */
class WaveformView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : androidx.appcompat.widget.AppCompatImageView(context, attrs, defStyleAttr) {

    private var waveformData: FloatArray = floatArrayOf()

    private val wavePaint = Paint().apply {
        color = Color.parseColor("#4CAF50")
        strokeWidth = 2f
        isAntiAlias = true
    }

    private val backgroundPaint = Paint().apply {
        color = Color.parseColor("#1A1A1A")
    }

    private val selectionPaint = Paint().apply {
        color = Color.parseColor("#33FFFFFF")
        style = Paint.Style.FILL
    }

    private var startFraction = 0f
    private var endFraction = 1f

    fun setWaveformData(data: FloatArray) {
        waveformData = data
        invalidate()
    }

    fun setSelection(start: Float, end: Float) {
        startFraction = start
        endFraction = end
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (waveformData.isEmpty()) return

        val width = width.toFloat()
        val height = height.toFloat()

        // 绘制背景
        canvas.drawRect(0f, 0f, width, height, backgroundPaint)

        // 绘制选区
        val startX = width * startFraction
        val endX = width * endFraction
        canvas.drawRect(0f, 0f, startX, height, selectionPaint)
        canvas.drawRect(endX, 0f, width, height, selectionPaint)

        // 绘制波形
        val centerY = height / 2
        val sampleWidth = width / waveformData.size

        for (i in waveformData.indices) {
            val x = i * sampleWidth
            val amplitude = waveformData[i] * centerY * 0.8f

            canvas.drawLine(x, centerY - amplitude, x, centerY + amplitude, wavePaint)
        }

        // 绘制中心线
        val linePaint = Paint().apply {
            color = Color.parseColor("#33FFFFFF")
            strokeWidth = 1f
        }
        canvas.drawLine(0f, centerY, width, centerY, linePaint)
    }
}