package com.turboplayer

import android.net.Uri

data class VideoItem(
    val uri: Uri,
    val title: String,
    val durationMs: Long,
    val sizeBytes: Long,
)
