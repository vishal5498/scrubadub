package com.example.scrubadub

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey

private const val PHOTO_GRID_COLUMNS = 3

@OptIn(ExperimentalPagingApi::class)
@Composable
fun PhotoGridScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val pager = remember(context) {
        Pager(
            config = PagingConfig(pageSize = MediaPagingSource.PAGE_SIZE),
            pagingSourceFactory = { MediaPagingSource(contentResolver = context.contentResolver) },
        )
    }

    val lazyPagingItems: LazyPagingItems<MediaItem> = pager.flow.collectAsLazyPagingItems()

    LazyVerticalGrid(
        columns = GridCells.Fixed(PHOTO_GRID_COLUMNS),
        modifier = modifier.fillMaxSize(),
    ) {
        items(
            count = lazyPagingItems.itemCount,
            key = lazyPagingItems.itemKey { it.id },
            contentType = lazyPagingItems.itemContentType { "MediaItem" },
        ) { index ->
            val mediaItem = lazyPagingItems[index]
            if (mediaItem != null) {
                PhotoGridItem(mediaItem = mediaItem)
            }
        }
    }
}

@Composable
private fun PhotoGridItem(mediaItem: MediaItem, modifier: Modifier = Modifier) {
    AsyncImage(
        model = mediaItem.contentUri,
        contentDescription = mediaItem.displayName,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f),
    )
}
