package com.example.videotowavconverter

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.videotowavconverter.databinding.ActivityMainBinding
import com.example.videotowavconverter.model.AudioConfig
import com.example.videotowavconverter.ui.AudioSettingsBottomSheet
import com.example.videotowavconverter.ui.CompletionActivity
import com.example.videotowavconverter.ui.LogViewerActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val videoAdapter = VideoAdapter()
    private var audioConfig = AudioConfig()
    private lateinit var ffmpegExtractor: FFmpegKitExtractor

    private val videoPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            loadAllVideos()
        } else {
            showToast("需要视频读取权限才能加载视频文件")
        }
    }

    private fun getRequiredVideoPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    private fun hasVideoPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this, getRequiredVideoPermission()
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ffmpegExtractor = FFmpegKitExtractor(this)
        setupRecyclerView()
        setupClickListeners()
    }

    private fun setupRecyclerView() {
        binding.videoRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.videoRecyclerView.adapter = videoAdapter
        videoAdapter.onSelectionChanged = { count ->
            binding.convertButton.isEnabled = count > 0
            if (count > 0) {
                binding.selectedCountText.visibility = View.VISIBLE
                binding.selectedCountText.text = "已选 $count"
            } else {
                binding.selectedCountText.visibility = View.GONE
            }
        }
    }

    private fun setupClickListeners() {
        binding.folderSelectArea.setOnClickListener {
            if (hasVideoPermission()) {
                loadAllVideos()
            } else {
                videoPermissionLauncher.launch(getRequiredVideoPermission())
            }
        }

        binding.convertButton.setOnClickListener {
            val selectedVideos = videoAdapter.getSelectedVideos()
            if (selectedVideos.isNotEmpty()) {
                showAudioSettings(selectedVideos)
            }
        }

        binding.viewFileButton.setOnClickListener {
            openMusicFolder()
        }

        binding.logButton.setOnClickListener {
            LogViewerActivity.start(this)
        }
    }

    private fun loadAllVideos() {
        val videoFiles = mutableListOf<VideoItem>()

        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION
        )
        val sortOrder = "${MediaStore.Video.Media.DATE_MODIFIED} DESC"

        val cursor = contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            sortOrder
        )

        cursor?.use {
            val idColumn = it.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameColumn = it.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)

            while (it.moveToNext()) {
                val id = it.getLong(idColumn)
                val name = it.getString(nameColumn)
                val uri = ContentUris.withAppendedId(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id
                )
                videoFiles.add(VideoItem(name ?: "未知", uri))
            }
        }

        if (videoFiles.isEmpty()) {
            showToast("手机中没有找到视频文件")
            return
        }

        videoAdapter.setVideos(videoFiles)

        binding.videoListHeader.visibility = View.VISIBLE
        binding.videoRecyclerView.visibility = View.VISIBLE
        binding.bottomBar.visibility = View.VISIBLE
        binding.folderIcon.visibility = View.GONE
        binding.folderHintText.visibility = View.GONE
        binding.folderNameText.visibility = View.VISIBLE
        binding.folderNameText.text = "手机中的视频，共 ${videoFiles.size} 个，勾选即可转换"
        binding.videoCountText.text = "共 ${videoFiles.size} 个视频"
    }

    private fun showAudioSettings(selectedVideos: List<VideoItem>) {
        val bottomSheet = AudioSettingsBottomSheet.newInstance(audioConfig)
        bottomSheet.listener = object : AudioSettingsBottomSheet.OnSettingsConfirmed {
            override fun onSettingsConfirmed(config: AudioConfig) {
                audioConfig = config
                startExtraction(selectedVideos)
            }
        }
        bottomSheet.show(supportFragmentManager, "AudioSettings")
    }

    private fun startExtraction(videoList: List<VideoItem>) {
        showConvertingState(true)

        lifecycleScope.launch {
            try {
                val totalVideos = videoList.size
                var successCount = 0
                var failCount = 0
                var lastOutputPath = ""

                for ((index, video) in videoList.withIndex()) {
                    try {
                        withContext(Dispatchers.Main) {
                            binding.statusText.text = "正在转换 ${index + 1}/$totalVideos: ${video.name} (0%)"
                            binding.progressBar.progress = 0
                        }

                        val currentVideo = video
                        val currentIndex = index
                        val outputFile = withContext(Dispatchers.IO) {
                            ffmpegExtractor.extractAudio(
                                videoUri = currentVideo.uri,
                                config = audioConfig,
                                progressCallback = object : FFmpegKitExtractor.ProgressCallback {
                                    override fun onProgress(progress: Float) {
                                        lifecycleScope.launch(Dispatchers.Main) {
                                            val percent = (progress * 100).toInt()
                                            binding.statusText.text = "正在转换 ${currentIndex + 1}/$totalVideos: ${currentVideo.name} ($percent%)"
                                            binding.progressBar.progress = percent
                                        }
                                    }
                                }
                            )
                        }

                        successCount++
                        lastOutputPath = outputFile.absolutePath
                        Log.d("MainActivity", "提取成功: ${video.name} -> $lastOutputPath")

                    } catch (e: Exception) {
                        Log.e("MainActivity", "提取失败: ${video.name}", e)
                        failCount++
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "提取失败 ${video.name}: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                withContext(Dispatchers.Main) {
                    showConvertingState(false)
                    showSuccessState(successCount, failCount)

                    if (successCount > 0 && lastOutputPath.isNotEmpty()) {
                        val intent = CompletionActivity.newIntent(
                            this@MainActivity,
                            outputPath = lastOutputPath,
                            fileName = "提取完成",
                            duration = 0
                        )
                        startActivity(intent)
                    }
                }
            } catch (e: Exception) {
                Log.e("MainActivity", "提取流程异常", e)
                withContext(Dispatchers.Main) {
                    showConvertingState(false)
                    Toast.makeText(this@MainActivity, "提取异常: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showConvertingState(isConverting: Boolean) {
        binding.progressContainer.visibility = if (isConverting) View.VISIBLE else View.GONE
        binding.successContainer.visibility = View.GONE
        binding.convertButton.isEnabled = false
        binding.folderSelectArea.isEnabled = !isConverting
    }

    private fun showSuccessState(successCount: Int, failCount: Int) {
        binding.successContainer.visibility = View.VISIBLE
        binding.progressContainer.visibility = View.GONE
        binding.successText.text = if (failCount == 0) "全部转换成功" else "部分转换完成"
        binding.successDetailText.text = "成功 $successCount 个${if (failCount > 0) "，失败 $failCount 个" else ""}\n保存位置: 内部存储/Music/"
        binding.viewFileButton.visibility = View.VISIBLE
        binding.convertButton.isEnabled = false
    }

    private fun openMusicFolder() {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
        val musicDir = android.os.Environment.getExternalStoragePublicDirectory(
            android.os.Environment.DIRECTORY_MUSIC
        )
        val uri = androidx.core.content.FileProvider.getUriForFile(
            this,
            "${packageName}.fileprovider",
            musicDir
        )
        intent.setDataAndType(uri, "resource/folder")
        intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(android.content.Intent.createChooser(intent, "打开文件夹"))
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
