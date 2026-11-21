package com.example.scrubadub

import android.net.Uri

data class MediaItem(
    val id: Long,
    val contentUri: Uri,
    val dateTaken: Long,
    val size: Long,
    val displayName: String,
)
