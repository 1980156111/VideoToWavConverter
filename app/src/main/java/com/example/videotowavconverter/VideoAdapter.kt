package com.example.videotowavconverter

import android.net.Uri
import android.os.Parcelable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.videotowavconverter.databinding.ItemVideoBinding
import kotlinx.parcelize.Parcelize

@Parcelize
data class VideoItem(
    val name: String,
    val uri: Uri,
    var isSelected: Boolean = false,
    var duration: Long = 0, // 视频时长（毫秒）
    var fileSize: Long = 0  // 文件大小（字节）
) : Parcelable

class VideoAdapter : RecyclerView.Adapter<VideoAdapter.VideoViewHolder>() {

    private val videos = mutableListOf<VideoItem>()
    var onSelectionChanged: ((Int) -> Unit)? = null

    class VideoViewHolder(private val binding: ItemVideoBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: VideoItem, onCheckedChange: (Boolean) -> Unit) {
            binding.videoNameText.text = item.name
            binding.videoCheckBox.isChecked = item.isSelected
            binding.videoCheckBox.setOnCheckedChangeListener { _, isChecked ->
                onCheckedChange(isChecked)
            }
        }
    }

    fun setVideos(newVideos: List<VideoItem>) {
        videos.clear()
        videos.addAll(newVideos)
        notifyDataSetChanged()
    }

    fun getSelectedVideos(): List<VideoItem> = videos.filter { it.isSelected }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VideoViewHolder {
        val binding = ItemVideoBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return VideoViewHolder(binding)
    }

    override fun onBindViewHolder(holder: VideoViewHolder, position: Int) {
        val item = videos[position]
        holder.bind(item) { isChecked ->
            item.isSelected = isChecked
            onSelectionChanged?.invoke(getSelectedVideos().size)
        }
    }

    override fun getItemCount() = videos.size
}
