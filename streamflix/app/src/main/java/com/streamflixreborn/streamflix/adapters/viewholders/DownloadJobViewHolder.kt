package com.streamflixreborn.streamflix.adapters.viewholders

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.streamflixreborn.streamflix.databinding.ItemDownloadJobBinding
import com.streamflixreborn.streamflix.database.entities.DownloadJob

class DownloadJobViewHolder(
    private val binding: ItemDownloadJobBinding
) : RecyclerView.ViewHolder(binding.root) {

    fun bind(
        job: DownloadJob,
        onDownloadClickListener: ((DownloadJob) -> Unit)?
    ) {
        binding.tvTitle.text = job.title
        binding.tvStatus.text = job.status
        binding.pbProgress.progress = job.progress
        binding.root.setOnClickListener { onDownloadClickListener?.invoke(job) }
    }
}
