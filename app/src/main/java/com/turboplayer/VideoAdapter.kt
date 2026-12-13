package com.turboplayer

import android.annotation.SuppressLint
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.turboplayer.databinding.ItemVideoBinding

class VideoAdapter(
    private val onClick: (VideoItem) -> Unit,
) : RecyclerView.Adapter<VideoAdapter.Holder>() {

    private var items: List<VideoItem> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<VideoItem>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemVideoBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val context = holder.itemView.context
        holder.binding.title.text = item.title
        holder.binding.meta.text = context.getString(
            R.string.video_meta,
            formatDuration(item.durationMs),
            Formatter.formatShortFileSize(context, item.sizeBytes),
        )
        Glide.with(holder.binding.thumb).load(item.uri).centerCrop().into(holder.binding.thumb)
        holder.itemView.setOnClickListener { onClick(item) }
    }

    class Holder(val binding: ItemVideoBinding) : RecyclerView.ViewHolder(binding.root)
}
