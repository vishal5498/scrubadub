package com.example.scrubadub

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.scrubadub.ui.MutedText
import com.example.scrubadub.ui.RetroButton
import com.example.scrubadub.ui.RetroButtonStyle
import com.example.scrubadub.ui.RetroEmptyMessage
import com.example.scrubadub.ui.RetroHeader
import com.example.scrubadub.ui.RetroPhotoGrid
import com.example.scrubadub.ui.RetroScreen
import com.example.scrubadub.ui.RetroTextButton
import com.example.scrubadub.ui.SelectionState
import com.example.scrubadub.ui.formatBytes
import com.example.scrubadub.ui.formatCount
import com.example.scrubadub.ui.rememberSelectionState
import com.example.scrubadub.ui.theme.RetroType

/**
 * The waiting room (PRD 5.4): photos held to compare or decide on later. Grid with multi-select
 * and Delete (n); tapping a photo opens swipe mode over waiting-room photos only.
 */
@Composable
fun WaitingRoomScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReviewViewModel = viewModel(),
) {
    // Swipe mode order, fixed when it opens: the tapped photo, the ones after it, then the ones
    // before it. Null in grid mode.
    var swipeOrder by rememberSaveable { mutableStateOf<LongArray?>(null) }

    val order = swipeOrder
    if (order != null) {
        WaitingRoomSwipeMode(
            order = order,
            onExit = { swipeOrder = null },
            modifier = modifier,
            viewModel = viewModel,
        )
    } else {
        WaitingRoomGrid(
            onBack = onBack,
            onOpen = { ids, startIndex ->
                swipeOrder = (ids.drop(startIndex) + ids.take(startIndex)).toLongArray()
            },
            modifier = modifier,
            viewModel = viewModel,
        )
    }
}

@Composable
private fun WaitingRoomGrid(
    onBack: () -> Unit,
    onOpen: (ids: List<Long>, startIndex: Int) -> Unit,
    modifier: Modifier,
    viewModel: ReviewViewModel,
) {
    val waitingRoom by viewModel.waitingRoom.collectAsState()
    val selection: SelectionState = rememberSelectionState()
    val selected = selection.selectedIn(waitingRoom)

    // Ids in the trash confirmation that is showing, so they can be recorded once confirmed.
    var trashingIds by rememberSaveable { mutableStateOf<LongArray?>(null) }
    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val ids = trashingIds?.toList().orEmpty()
        trashingIds = null
        // Cancelled: nothing changes, the photos stay in the waiting room (R3.12).
        if (result.resultCode == Activity.RESULT_OK && ids.isNotEmpty()) {
            viewModel.onWaitingRoomTrashed(ids)
            selection.clear()
        }
    }

    // Back leaves selection mode first.
    BackHandler(enabled = selection.active) { selection.clear() }

    RetroScreen(modifier = modifier) {
        if (selection.active) {
            RetroHeader(
                title = "${selected.size} SELECTED",
                onBack = { selection.clear() },
                trailing = {
                    RetroTextButton(
                        text = "All",
                        onClick = { selection.selectAll(waitingRoom.map { it.id }) },
                        enabled = waitingRoom.isNotEmpty(),
                    )
                },
            )
            MutedText(
                if (selected.isEmpty()) "Tap photos to select them."
                else "${formatBytes(selected.sumOf { it.size })} will move to the bin.",
            )
        } else {
            RetroHeader(
                title = "WAITING ROOM",
                onBack = onBack,
                trailing = {
                    if (waitingRoom.isNotEmpty()) RetroTextButton(text = "Select", onClick = { selection.start() })
                },
            )
            if (waitingRoom.isNotEmpty()) {
                val count = waitingRoom.size
                MutedText(
                    "${formatCount(count)} ${if (count == 1) "photo" else "photos"}. " +
                        "Tap one to start swiping, or long-press to select several.",
                )
            }
        }

        if (waitingRoom.isEmpty()) {
            RetroEmptyMessage(
                text = "The waiting room is empty.\nSwipe down on a photo to hold it here for later.",
                modifier = Modifier.weight(1f),
            )
            return@RetroScreen
        }

        RetroPhotoGrid(
            items = waitingRoom,
            selection = selection,
            onOpen = { item -> onOpen(waitingRoom.map { it.id }, waitingRoom.indexOf(item).coerceAtLeast(0)) },
            modifier = Modifier.weight(1f),
        )

        if (selection.active) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RetroButton(
                    text = "Cancel",
                    onClick = { selection.clear() },
                    style = RetroButtonStyle.Secondary,
                    modifier = Modifier.weight(1f),
                )
                RetroButton(
                    text = "Delete (${selected.size})",
                    onClick = {
                        viewModel.waitingRoomTrashRequest(selected)?.let {
                            trashingIds = selected.take(ReviewViewModel.MAX_BATCH).map { item -> item.id }.toLongArray()
                            trashLauncher.launch(IntentSenderRequest.Builder(it).build())
                        }
                    },
                    enabled = selected.isNotEmpty(),
                    style = RetroButtonStyle.Danger,
                    modifier = Modifier.weight(2f),
                )
            }
        }
    }
}

/**
 * Swipe mode (R4.6 to R4.8): right keeps, left queues for delete, up queues as favorite; down is
 * off. A photo leaves the room as soon as it is decided. Done marks queued favorites in Android
 * (same as the review screen's Done) and returns to the grid.
 */
@Composable
private fun WaitingRoomSwipeMode(
    order: LongArray,
    onExit: () -> Unit,
    modifier: Modifier,
    viewModel: ReviewViewModel,
) {
    val waitingRoom by viewModel.waitingRoom.collectAsState()
    val byId = waitingRoom.associateBy { it.id }
    val current: MediaItem? = order.firstOrNull { it in byId }?.let { byId[it] }
    val left = order.count { it in byId }

    // Undo for this visit only: ids decided here, newest last.
    var undoIds by rememberSaveable { mutableStateOf(longArrayOf()) }

    val favoriteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { _ ->
        viewModel.reconcile()
        onExit()
    }
    val done: () -> Unit = {
        val request = viewModel.favoriteFlagRequest()
        if (request != null) favoriteLauncher.launch(IntentSenderRequest.Builder(request).build()) else onExit()
    }

    BackHandler(onBack = onExit)

    RetroScreen(modifier = modifier, verticalSpacing = 10.dp) {
        RetroHeader(
            title = "WAITING ROOM",
            onBack = onExit,
            trailing = { MutedText("${formatCount(left)} left") },
        )

        SwipeStage(
            mediaItem = current,
            allowWaitingRoom = false,
            onInspect = viewModel::inspect,
            onCommit = { decision, item ->
                viewModel.decideInWaitingRoom(item.id, decision)
                undoIds = undoIds + item.id
            },
            modifier = Modifier.weight(1f).padding(top = 4.dp),
        ) {
            Text(text = "ALL\nDECIDED", style = RetroType.Heading, textAlign = TextAlign.Center)
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RetroButton(
                text = "Undo",
                onClick = {
                    undoIds.lastOrNull()?.let { id ->
                        viewModel.returnToWaitingRoom(id)
                        undoIds = undoIds.copyOf(undoIds.size - 1)
                    }
                },
                enabled = undoIds.isNotEmpty(),
                style = RetroButtonStyle.Secondary,
                modifier = Modifier.weight(1f),
            )
            RetroButton(text = "Done", onClick = done, modifier = Modifier.weight(2f))
        }
    }
}
