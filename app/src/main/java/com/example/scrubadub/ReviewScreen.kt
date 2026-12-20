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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems

@Composable
fun ReviewScreen(
    modifier: Modifier = Modifier,
    viewModel: ReviewViewModel = viewModel(),
) {
    val decidedIds by viewModel.decidedIds.collectAsState()
    val undoStack by viewModel.undoStack.collectAsState()
    val keptCount by viewModel.keptCount.collectAsState()
    val pendingDeletes by viewModel.pendingDeletes.collectAsState()
    val pendingFavorites by viewModel.pendingFavorites.collectAsState()
    val waitingRoom by viewModel.waitingRoom.collectAsState()

    val lazyPagingItems: LazyPagingItems<MediaItem> = viewModel.pagingFlow.collectAsLazyPagingItems()

    // Reload the photo list whenever we come back to the app: picks up a wider permission grant
    // ("Allow more"), photos taken meanwhile, and photos removed in another app. Progress is kept
    // because it is tracked by media id, not by position.
    LifecycleResumeEffect(lazyPagingItems) {
        lazyPagingItems.refresh()
        onPauseOrDispose { }
    }

    val itemCount: Int = lazyPagingItems.itemCount
    // First loaded photo not yet decided. peek() reads without triggering page loads.
    val currentIndex: Int? = (0 until itemCount).firstOrNull { index ->
        val item = lazyPagingItems.peek(index)
        item == null || item.id !in decidedIds
    }
    // get() (unlike peek) tells Paging where we are, so it prefetches pages around the current card.
    val mediaItem: MediaItem? = currentIndex?.let { lazyPagingItems[it] }
    if (currentIndex == null && itemCount > 0) {
        // Every loaded photo is decided (e.g. after a refresh): touch the last one to load the next page.
        lazyPagingItems[itemCount - 1]
    }

    val loadState = lazyPagingItems.loadState
    val loadError: Throwable? = (loadState.refresh as? LoadState.Error)?.error
        ?: (loadState.prepend as? LoadState.Error)?.error
        ?: (loadState.append as? LoadState.Error)?.error
    // Only "done" once the load finished and there is nothing more to load in either direction.
    val allReviewed = currentIndex == null &&
        loadState.refresh is LoadState.NotLoading &&
        loadState.prepend.endOfPaginationReached &&
        loadState.append.endOfPaginationReached

    Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            when {
                mediaItem != null -> key(mediaItem.id) {
                    SwipeCard(
                        mediaItem = mediaItem,
                        onCommit = { decision, item -> viewModel.onCommit(decision, item) },
                    )
                }
                loadError != null -> Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(text = "Couldn't load photos: ${loadError.message ?: "unknown error"}")
                    Button(onClick = { lazyPagingItems.retry() }) {
                        Text(text = "Retry")
                    }
                }
                allReviewed -> Text(
                    text = if (itemCount == 0) "No photos found" else "All reviewed",
                    modifier = Modifier.align(Alignment.Center),
                )
                else -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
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
