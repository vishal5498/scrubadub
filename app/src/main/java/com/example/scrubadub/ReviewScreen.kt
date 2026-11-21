package com.example.scrubadub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems

@Composable
fun ReviewScreen(
    viewModel: ReviewViewModel = viewModel(),
    modifier: Modifier = Modifier,
) {
    val currentIndex by viewModel.currentIndex.collectAsState()
    val undoStack by viewModel.undoStack.collectAsState()
    val keptCount by viewModel.keptCount.collectAsState()
    val pendingDeletes by viewModel.pendingDeletes.collectAsState()
    val pendingFavorites by viewModel.pendingFavorites.collectAsState()
    val waitingRoom by viewModel.waitingRoom.collectAsState()

    val lazyPagingItems: LazyPagingItems<MediaItem> = viewModel.pagingFlow.collectAsLazyPagingItems()
    val itemCount: Int = lazyPagingItems.itemCount
    val mediaItem: MediaItem? = if (currentIndex < itemCount) lazyPagingItems[currentIndex] else null

    Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            if (mediaItem != null) {
                key(mediaItem.id) {
                    SwipeCard(
                        mediaItem = mediaItem,
                        onCommit = { decision, item -> viewModel.onCommit(decision, item) },
                    )
                }
            } else {
                Text(
                    text = "All reviewed",
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }

        Text(
            text = "Kept $keptCount | Delete ${pendingDeletes.size} | Fav ${pendingFavorites.size} | Waiting ${waitingRoom.size}",
            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            Button(onClick = { viewModel.undo() }, enabled = undoStack.isNotEmpty()) {
                Text(text = "Undo")
            }
        }
    }
}
