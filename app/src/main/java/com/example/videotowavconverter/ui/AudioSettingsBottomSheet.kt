package com.example.videotowavconverter.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.SeekBar
import com.example.videotowavconverter.R
import com.example.videotowavconverter.databinding.BottomSheetAudioSettingsBinding
import com.example.videotowavconverter.model.*
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class AudioSettingsBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetAudioSettingsBinding? = null
    private val binding get() = _binding!!

    private var audioConfig = AudioConfig()

    interface OnSettingsConfirmed {
        fun onSettingsConfirmed(config: AudioConfig)
    }

    var listener: OnSettingsConfirmed? = null

    companion object {
        fun newInstance(config: AudioConfig? = null): AudioSettingsBottomSheet {
            return AudioSettingsBottomSheet().apply {
                this.audioConfig = config ?: AudioConfig()
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetAudioSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupUI()
        setupListeners()
    }

    private fun setupUI() {
        // 提取模式
        binding.radioGroupMode.check(
            when (audioConfig.extractionMode) {
                ExtractionMode.COPY -> R.id.radioCopy
                ExtractionMode.ENCODE -> R.id.radioEncode
            }
        )

        // 音频格式 Spinner
        val formatAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_item,
            AudioFormat.values().map { it.displayName }
        )
        formatAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerFormat.adapter = formatAdapter
        binding.spinnerFormat.setSelection(AudioFormat.values().indexOf(audioConfig.outputFormat))

        // 采样率 Spinner
        val sampleRateAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_item,
            SampleRate.values().map { it.displayName }
        )
        sampleRateAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerSampleRate.adapter = sampleRateAdapter
        binding.spinnerSampleRate.setSelection(SampleRate.values().indexOf(audioConfig.sampleRate))

        // 比特率 Spinner
        val bitRateAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_item,
            BitRate.values().map { it.displayName }
        )
        bitRateAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerBitRate.adapter = bitRateAdapter
        binding.spinnerBitRate.setSelection(BitRate.values().indexOf(audioConfig.bitRate))

        // 淡入淡出
        binding.switchFadeIn.isChecked = audioConfig.enableFadeIn
        binding.switchFadeOut.isChecked = audioConfig.enableFadeOut

        // 音量增益
        binding.seekBarVolume.progress = audioConfig.volumeGain
        binding.textVolumeValue.text = "${audioConfig.volumeGain}%"

        // 更新 UI 状态
        updateModeUI(audioConfig.extractionMode)
    }

    private fun setupListeners() {
        // 提取模式切换
        binding.radioGroupMode.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.radioCopy -> ExtractionMode.COPY
                R.id.radioEncode -> ExtractionMode.ENCODE
                else -> ExtractionMode.COPY
            }
            audioConfig = audioConfig.copy(extractionMode = mode)
            updateModeUI(mode)
        }

        // 音量增益
        binding.seekBarVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val volume = (progress / 10) * 10 // 取整到 10
                binding.textVolumeValue.text = "$volume%"
                audioConfig = audioConfig.copy(volumeGain = volume)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 淡入淡出
        binding.switchFadeIn.setOnCheckedChangeListener { _, isChecked ->
            audioConfig = audioConfig.copy(enableFadeIn = isChecked)
        }

        binding.switchFadeOut.setOnCheckedChangeListener { _, isChecked ->
            audioConfig = audioConfig.copy(enableFadeOut = isChecked)
        }

        // 确认按钮
        binding.buttonConfirm.setOnClickListener {
            val formatPosition = binding.spinnerFormat.selectedItemPosition
            val sampleRatePosition = binding.spinnerSampleRate.selectedItemPosition
            val bitRatePosition = binding.spinnerBitRate.selectedItemPosition

            val finalConfig = audioConfig.copy(
                outputFormat = AudioFormat.values().getOrElse(formatPosition) { AudioFormat.MP3 },
                sampleRate = SampleRate.values().getOrElse(sampleRatePosition) { SampleRate.RATE_44100 },
                bitRate = BitRate.values().getOrElse(bitRatePosition) { BitRate.RATE_128K }
            )
            listener?.onSettingsConfirmed(finalConfig)
            dismiss()
        }

        // 取消按钮
        binding.buttonCancel.setOnClickListener {
            dismiss()
        }
    }

    private fun updateModeUI(mode: ExtractionMode) {
        when (mode) {
            ExtractionMode.COPY -> {
                binding.layoutEncodeSettings.visibility = View.GONE
                binding.textModeHint.text = "极速抽取：直接复制原始音频流，秒级完成，完全无损\n（格式由源视频自动决定，不支持滤镜和音量调整）"
                // COPY 模式不支持滤镜和音量
                binding.switchFadeIn.isEnabled = false
                binding.switchFadeOut.isEnabled = false
                binding.seekBarVolume.isEnabled = false
            }
            ExtractionMode.ENCODE -> {
                binding.layoutEncodeSettings.visibility = View.VISIBLE
                binding.textModeHint.text = "格式转码：重新编码为目标格式，支持自定义参数"
                binding.switchFadeIn.isEnabled = true
                binding.switchFadeOut.isEnabled = true
                binding.seekBarVolume.isEnabled = true
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}