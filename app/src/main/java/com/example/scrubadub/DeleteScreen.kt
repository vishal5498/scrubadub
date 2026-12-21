package com.example.scrubadub

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.scrubadub.ui.RetroSegmented
import com.example.scrubadub.ui.RetroTextButton
import com.example.scrubadub.ui.formatBytes
import com.example.scrubadub.ui.formatCount
import com.example.scrubadub.ui.rememberSelectionState
import kotlin.math.ceil

private const val DAY_MILLIS = 24L * 60 * 60 * 1000

/**
 * The Delete screen (PRD 5.3). Pending: swiped left, still on the phone; Apply delete moves the
 * selected photos (or all, when none are selected) to Android's trash with one confirmation.
 * Trash: moved there by Scrubadub, restorable until Android deletes it for good (about 30 days).
 */
@Composable
fun DeleteScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReviewViewModel = viewModel(),
) {
    val pendingDeletes by viewModel.pendingDeletes.collectAsState()
    val trashedItems by viewModel.trashedItems.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val pendingSelection = rememberSelectionState()
    val trashSelection = rememberSelectionState()
    val selection = if (selectedTab == 0) pendingSelection else trashSelection

    // Every system confirmation ends in reconcile(), which reads MediaStore back into Room.
    // A cancelled dialog changes nothing (R3.12).
    val mediaStoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { _ ->
        viewModel.reconcile()
        pendingSelection.clear()
        trashSelection.clear()
    }

    BackHandler(enabled = selection.active) { selection.clear() }

    RetroScreen(modifier = modifier) {
        RetroHeader(
            title = "DELETE",
            onBack = onBack,
            trailing = {
                val items = if (selectedTab == 0) pendingDeletes.map { it.id } else trashedItems.map { it.mediaItem.id }
                if (selection.active) {
                    RetroTextButton(text = "Cancel", onClick = { selection.clear() })
                } else if (items.isNotEmpty()) {
                    RetroTextButton(text = "Select", onClick = { selection.start() })
                }
            },
        )

        RetroSegmented(
            options = listOf(
                "Pending ${formatCount(pendingDeletes.size)}",
                "Bin ${formatCount(trashedItems.size)}",
            ),
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
        )

        if (selectedTab == 0) {
            if (pendingDeletes.isEmpty()) {
                RetroEmptyMessage(
                    text = "Nothing waiting to be deleted.\nSwipe left on a photo to add it here.",
                    modifier = Modifier.weight(1f),
                )
                return@RetroScreen
            }
            // Tap opens inspect mode (R3.7); long-press (or SELECT) selects.
            RetroPhotoGrid(
                items = pendingDeletes,
                selection = pendingSelection,
                onOpen = viewModel::inspect,
                modifier = Modifier.weight(1f),
            )

            val selected = pendingSelection.selectedIn(pendingDeletes)
            val target = selected.ifEmpty { pendingDeletes }.take(ReviewViewModel.MAX_BATCH)
            MutedText(
                text = if (selected.isEmpty()) {
                    "All ${formatCount(target.size)} · ${formatBytes(target.sumOf { it.size })} will move to the bin"
                } else {
                    "${formatCount(selected.size)} selected · ${formatBytes(target.sumOf { it.size })} will move to the bin"
                },
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (selected.isEmpty()) {
                    RetroButton(
                        text = "Select all",
                        onClick = { pendingSelection.selectAll(pendingDeletes.map { it.id }) },
                        style = RetroButtonStyle.Secondary,
                        smallText = true,
                        modifier = Modifier.weight(1.2f),
                    )
                } else {
                    // Back to unreviewed (R3.7).
                    RetroButton(
                        text = "Unqueue",
                        onClick = {
                            viewModel.removeFromDeleteQueue(selected.map { it.id })
                            pendingSelection.clear()
                        },
                        style = RetroButtonStyle.Secondary,
                        smallText = true,
                        modifier = Modifier.weight(1.2f),
                    )
                }
                RetroButton(
                    text = "Apply delete (${formatCount(target.size)})",
                    onClick = {
                        viewModel.trashRequest(selected.takeIf { it.isNotEmpty() }?.map { it.id })?.let {
                            mediaStoreLauncher.launch(IntentSenderRequest.Builder(it).build())
                        }
                    },
                    style = RetroButtonStyle.Danger,
                    modifier = Modifier.weight(2f),
                )
            }
        } else {
            if (trashedItems.isEmpty()) {
                RetroEmptyMessage(
                    text = "The bin is empty.\nPhotos and videos you move to the bin from Scrubadub show up here.",
                    modifier = Modifier.weight(1f),
                )
                return@RetroScreen
            }
            val now = System.currentTimeMillis()
            val expiries = trashedItems.associate { it.mediaItem.id to it.expiresAtMillis }
            MutedText("Android deletes items in the bin for good after about 30 days. Select some to restore them.")
            RetroPhotoGrid(
                items = trashedItems.map { it.mediaItem },
                selection = trashSelection,
                caption = { item -> expiries[item.id]?.let { daysLeftLabel(it - now) } },
                modifier = Modifier.weight(1f),
            )
            val selected = trashSelection.selectedIn(trashedItems.map { it.mediaItem })
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RetroButton(
                    text = "Select all",
                    onClick = { trashSelection.selectAll(trashedItems.map { it.mediaItem.id }) },
                    style = RetroButtonStyle.Secondary,
                    smallText = true,
                    modifier = Modifier.weight(1.2f),
                )
                RetroButton(
                    text = "Restore (${formatCount(selected.size)})",
                    onClick = {
                        viewModel.restoreRequest(selected)?.let {
                            mediaStoreLauncher.launch(IntentSenderRequest.Builder(it).build())
                        }
                    },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.weight(2f),
                )
            }
        }
    }
}

private fun daysLeftLabel(remainingMillis: Long): String {
    val days = ceil(remainingMillis.toDouble() / DAY_MILLIS).toInt()
    return when {
        days <= 0 -> "Deleting soon"
        days == 1 -> "1 day left"
        else -> "$days days left"
    }
}
