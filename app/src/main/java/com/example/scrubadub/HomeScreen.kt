package com.example.scrubadub

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.scrubadub.ui.DecisionIcon
import com.example.scrubadub.ui.MutedText
import com.example.scrubadub.ui.RetroButton
import com.example.scrubadub.ui.RetroButtonStyle
import com.example.scrubadub.ui.RetroHeader
import com.example.scrubadub.ui.RetroScreen
import com.example.scrubadub.ui.RetroTextButton
import com.example.scrubadub.ui.formatBytes
import com.example.scrubadub.ui.formatCount
import com.example.scrubadub.ui.retroFrame
import com.example.scrubadub.ui.theme.ThemeChoice
import com.example.scrubadub.ui.theme.RetroType

/**
 * Home (PRD 5.6): Space cleared headline, four boxes, Start cleaning, and the remaining-work line.
 * The theme switch sits in the header.
 */
@Composable
fun HomeScreen(
    themeChoice: ThemeChoice,
    onStartCleaning: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenKept: () -> Unit,
    onOpenDelete: () -> Unit,
    onOpenWaitingRoom: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReviewViewModel = viewModel(),
) {
    val stats by viewModel.homeStats.collectAsState()

    LifecycleResumeEffect(viewModel) {
        viewModel.refreshLibraryCount()
        onPauseOrDispose { }
    }

    // Apply in the Delete box: all pending deletes to trash, one confirmation (R6.5).
    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { _ ->
        viewModel.reconcile()
        viewModel.refreshLibraryCount()
    }

    RetroScreen(modifier = modifier) {
        RetroHeader(
            title = "SCRUBADUB",
            trailing = {
                RetroTextButton(
                    text = if (themeChoice == ThemeChoice.GAME_BOY_COLOR) "Theme: GBC" else "Theme: Arcade",
                    onClick = { viewModel.setThemeChoice(themeChoice.next()) },
                )
            },
        )

        Column {
            MutedText("Space cleared")
            Spacer(Modifier.height(6.dp))
            Text(text = formatBytes(stats.spaceClearedBytes), style = RetroType.Big)
        }

        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            HomeBox(Decision.FAVORITE, "Favorites", onClick = onOpenFavorites, modifier = Modifier.weight(1f)) {
                BoxCount(stats.favorites, stats.favoritesBytes)
            }
            HomeBox(Decision.KEEP, "Kept", onClick = onOpenKept, modifier = Modifier.weight(1f)) {
                BoxCount(stats.kept, stats.keptBytes)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            HomeBox(Decision.DELETE, "Delete", onClick = onOpenDelete, modifier = Modifier.weight(1f)) {
                BoxCount(stats.deleted, stats.spaceClearedBytes)
                MutedText("deleted · ${formatCount(stats.pendingDeletes)} pending")
                if (stats.pendingDeletes > 0) {
                    RetroButton(
                        text = "Apply",
                        onClick = {
                            viewModel.trashRequest()?.let {
                                trashLauncher.launch(IntentSenderRequest.Builder(it).build())
                            }
                        },
                        style = RetroButtonStyle.Danger,
                        compact = true,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
            HomeBox(Decision.WAITING_ROOM, "Waiting room", onClick = onOpenWaitingRoom, modifier = Modifier.weight(1f)) {
                BoxCount(stats.waitingRoom, stats.waitingRoomBytes)
                MutedText("to review")
            }
        }

        Spacer(Modifier.weight(1f))

        RetroButton(text = "Start cleaning", onClick = onStartCleaning, modifier = Modifier.fillMaxWidth())
        val progress = stats.progress
        val left = progress.left
        MutedText(
            text = if (left == null) " " else "${formatCount(left)} left to review · ${progress.percent}% done",
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun HomeBox(
    decision: Decision,
    title: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .retroFrame()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DecisionIcon(decision)
            MutedText(title)
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

/**
 * A box's count with its total size beside it in the small pixel font, sharing a baseline.
 * If both don't fit on one line (a long count), the size wraps underneath.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoxCount(value: Int, bytes: Long) {
    FlowRow(
        modifier = Modifier.padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = formatCount(value),
            style = RetroType.Number,
            maxLines = 1,
            modifier = Modifier.alignByBaseline(),
        )
        Text(
            text = formatBytes(bytes),
            style = RetroType.Small,
            maxLines = 1,
            modifier = Modifier.alignByBaseline(),
        )
    }
}
