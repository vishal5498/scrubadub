package com.example.scrubadub

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import com.example.scrubadub.ui.MutedText
import com.example.scrubadub.ui.PreloadMedia
import com.example.scrubadub.ui.RetroBorder
import com.example.scrubadub.ui.RetroButton
import com.example.scrubadub.ui.RetroButtonStyle
import com.example.scrubadub.ui.RetroProgressBar
import com.example.scrubadub.ui.RetroScreen
import com.example.scrubadub.ui.formatCount
import com.example.scrubadub.ui.shareMedia
import com.example.scrubadub.ui.theme.RetroTheme
import com.example.scrubadub.ui.theme.RetroType

/** How many upcoming cards to load ahead (R2.8). */
private const val PRELOAD_COUNT = 3

/** The video frame size SwipeCard asks for. */
private const val CARD_VIDEO_FRAME_PX = 1080

/**
 * The swipe review (PRD 5.2). Done applies queued favorites with one system confirmation and
 * then opens the session summary (R3.2); it never applies deletes.
 */
@Composable
fun ReviewScreen(
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReviewViewModel = viewModel(),
) {
    val decidedIds by viewModel.decidedIds.collectAsState()
    val undoStack by viewModel.undoStack.collectAsState()
    val progress by viewModel.selectionProgress.collectAsState()
    val selection by viewModel.reviewSelection.collectAsState()
    val sortOrder by viewModel.sortOrder.collectAsState()

    val lazyPagingItems: LazyPagingItems<MediaItem> = viewModel.pagingFlow.collectAsLazyPagingItems()

    LaunchedEffect(Unit) { viewModel.ensureSessionStarted() }

    // Reload the photo list whenever we come back to the app: picks up a wider permission grant
    // ("Allow more"), photos taken meanwhile, and photos removed in another app. Progress is kept
    // because it is tracked by media id, not by position.
    LifecycleResumeEffect(lazyPagingItems) {
        lazyPagingItems.refresh()
        viewModel.refreshLibraryCount()
        onPauseOrDispose { }
    }

    // Done: favorites first (one confirmation), then the summary. If the user cancels the
    // system dialog the favorites simply stay queued for the next Done (R3.12).
    val favoriteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { _ ->
        viewModel.reconcile()
        viewModel.finishSession()
        onDone()
    }
    val done: () -> Unit = {
        val request = viewModel.favoriteFlagRequest()
        if (request != null) {
            favoriteLauncher.launch(IntentSenderRequest.Builder(request).build())
        } else {
            viewModel.finishSession()
            onDone()
        }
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

    // The next cards in line, loaded into memory ahead of time.
    val context = LocalContext.current
    var stageSize by remember { mutableStateOf(IntSize.Zero) }
    if (currentIndex != null) {
        (currentIndex + 1 until itemCount).asSequence()
            .mapNotNull { lazyPagingItems.peek(it) }
            .filter { it.id !in decidedIds }
            .take(PRELOAD_COUNT)
            .toList()
            .forEach { upcoming ->
                key(upcoming.id) { PreloadMedia(upcoming, stageSize, CARD_VIDEO_FRAME_PX) }
            }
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

    RetroScreen(modifier = modifier, verticalSpacing = 10.dp) {
        // Header: the selected album or month, and its sort menu (R6.13).
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = (selection?.label ?: "All photos").uppercase(),
                style = RetroType.Heading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            SortMenu(current = sortOrder, onSelect = viewModel::setSortOrder)
        }
        // Progress for this selection (R2.14).
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RetroProgressBar(fraction = progress.fraction, modifier = Modifier.weight(1f))
            progress.total?.let { total ->
                MutedText("${formatCount(progress.reviewed)} / ${formatCount(total)} · ${progress.percent}%")
            }
        }

        SwipeStage(
            mediaItem = mediaItem,
            onCommit = { decision, item -> viewModel.onCommit(decision, item) },
            onInspect = viewModel::inspect,
            modifier = Modifier.weight(1f).padding(top = 4.dp).onSizeChanged { stageSize = it },
        ) {
            when {
                loadError != null -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    MutedText(
                        text = "Couldn't load photos: ${loadError.message ?: "unknown error"}",
                        textAlign = TextAlign.Center,
                    )
                    RetroButton(text = "Retry", onClick = { lazyPagingItems.retry() }, compact = true)
                }
                allReviewed -> Text(
                    text = if (itemCount == 0) "NO PHOTOS\nFOUND" else "ALL\nREVIEWED",
                    style = RetroType.Heading,
                    textAlign = TextAlign.Center,
                )
                else -> CircularProgressIndicator()
            }
        }

        // Done is primary and always enabled; Undo is secondary (R2.15).
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RetroButton(
                text = "Undo",
                onClick = { viewModel.undo() },
                enabled = undoStack.isNotEmpty(),
                style = RetroButtonStyle.Secondary,
                smallText = true,
                modifier = Modifier.weight(1f),
            )
            RetroButton(
                text = "Share",
                onClick = { mediaItem?.let { shareMedia(context, it) } },
                enabled = mediaItem != null,
                style = RetroButtonStyle.Secondary,
                smallText = true,
                modifier = Modifier.weight(1f),
            )
            RetroButton(text = "Done", onClick = done, modifier = Modifier.weight(2f))
        }
    }
}

/** "Sort" button that opens a menu of the available orders, with the current one ticked. */
@Composable
private fun SortMenu(current: SortOrder, onSelect: (SortOrder) -> Unit) {
    val colors = RetroTheme.colors
    var open by remember { mutableStateOf(false) }
    Box {
        RetroButton(
            text = "Sort",
            onClick = { open = true },
            style = RetroButtonStyle.Secondary,
            compact = true,
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(0.dp),
            containerColor = colors.surface,
            border = BorderStroke(RetroBorder, colors.outline),
        ) {
            SortOrder.entries.forEach { order ->
                DropdownMenuItem(
                    text = { Text(text = order.label.uppercase(), style = RetroType.Small, color = colors.ink) },
                    trailingIcon = { if (order == current) Text(text = "✓", color = colors.ink) },
                    onClick = {
                        open = false
                        onSelect(order)
                    },
                )
            }
        }
    }
}
