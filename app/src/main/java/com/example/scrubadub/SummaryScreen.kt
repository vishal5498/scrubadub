package com.example.scrubadub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.scrubadub.ui.DecisionIcon
import com.example.scrubadub.ui.MutedText
import com.example.scrubadub.ui.RetroButton
import com.example.scrubadub.ui.RetroButtonStyle
import com.example.scrubadub.ui.RetroScreen
import com.example.scrubadub.ui.formatBytes
import com.example.scrubadub.ui.formatCount
import com.example.scrubadub.ui.retroFrame
import com.example.scrubadub.ui.theme.RetroTheme
import com.example.scrubadub.ui.theme.RetroType

/**
 * Session summary after Done (R3.3 to R3.5): where this session's photos went and how much
 * space each group takes, a reminder that deletes are not applied yet, and three exits.
 */
@Composable
fun SummaryScreen(
    onGoToWaitingRoom: () -> Unit,
    onGoToDelete: () -> Unit,
    onGoToHome: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReviewViewModel = viewModel(),
) {
    val summary by viewModel.sessionSummary.collectAsState()
    val waitingRoom by viewModel.waitingRoom.collectAsState()
    val pendingDeletes by viewModel.pendingDeletes.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val unflaggedFavorites = favorites.count { !it.flaggedInAndroid }

    RetroScreen(modifier = modifier) {
        Column {
            Text(text = "SESSION SUMMARY", style = RetroType.Heading)
            val reviewed = summary?.reviewed ?: 0
            MutedText(
                text = if (reviewed == 1) "You reviewed 1 item" else "You reviewed ${formatCount(reviewed)} items",
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        summary?.let { SummaryTable(it) }

        MutedText("Queued deletes are not in the bin yet. Apply them from the Delete screen.")
        if (unflaggedFavorites > 0) {
            // The favorites confirmation was cancelled (or failed): they stay queued (R3.12).
            MutedText("$unflaggedFavorites favorites are still queued. They'll be marked at your next Done.")
        }

        Spacer(Modifier.weight(1f))

        // Disabled when the room is empty; shows the room's total, not just this session (R3.5).
        RetroButton(
            text = "Go to waiting room (${formatCount(waitingRoom.size)})",
            onClick = onGoToWaitingRoom,
            enabled = waitingRoom.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        )
        RetroButton(
            text = "Go to delete (${formatCount(pendingDeletes.size)} pending)",
            onClick = onGoToDelete,
            style = RetroButtonStyle.Secondary,
            modifier = Modifier.fillMaxWidth(),
        )
        RetroButton(
            text = "Go to home",
            onClick = onGoToHome,
            style = RetroButtonStyle.Ghost,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SummaryTable(summary: SessionSummary) {
    val outline = RetroTheme.colors.outline
    Column(modifier = Modifier.fillMaxWidth().retroFrame().padding(horizontal = 14.dp)) {
        summary.groups.forEachIndexed { index, group ->
            val last = index == summary.groups.lastIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (last) Modifier else Modifier.drawBehind {
                            val y = size.height - 1.dp.toPx()
                            drawLine(outline, Offset(0f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx())
                        },
                    )
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DecisionIcon(group.decision)
                Text(text = group.decision.summaryLabel, style = RetroType.Label, modifier = Modifier.weight(1f))
                MutedText(formatCount(group.count), textAlign = TextAlign.End, modifier = Modifier.width(36.dp))
                MutedText(formatBytes(group.bytes), textAlign = TextAlign.End, modifier = Modifier.width(72.dp))
            }
        }
    }
}

private val Decision.summaryLabel: String
    get() = when (this) {
        Decision.KEEP -> "Kept"
        Decision.DELETE -> "Queued for delete"
        Decision.FAVORITE -> "Favorited"
        Decision.WAITING_ROOM -> "Sent to waiting room"
    }
