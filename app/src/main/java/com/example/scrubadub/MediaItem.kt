package com.example.scrubadub

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore

/**
 * A photo or video in the library. [contentUri] points into the Images or Video collection,
 * which is what MediaStore's trash and favorite requests expect.
 */
data class MediaItem(
    val id: Long,
    val contentUri: Uri,
    val dateTaken: Long,
    val size: Long,
    val displayName: String,
    val isVideo: Boolean = false,
    /** Video length in ms; 0 for photos or when unknown. */
    val durationMs: Long = 0,
    /** Pixel size from MediaStore; 0 when unknown. */
    val width: Int = 0,
    val height: Int = 0,
) {
    companion object {
        fun uriFor(id: Long, isVideo: Boolean): Uri = ContentUris.withAppendedId(
            if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            id,
        )
    }
}
