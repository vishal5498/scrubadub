package com.example.scrubadub

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.scrubadub.ui.MediaThumbnail
import com.example.scrubadub.ui.MutedText
import com.example.scrubadub.ui.RetroBorder
import com.example.scrubadub.ui.RetroEmptyMessage
import com.example.scrubadub.ui.RetroHeader
import com.example.scrubadub.ui.RetroScreen
import com.example.scrubadub.ui.RetroSegmented
import com.example.scrubadub.ui.formatCount
import com.example.scrubadub.ui.retroFrame
import com.example.scrubadub.ui.theme.RetroTheme
import com.example.scrubadub.ui.theme.RetroType

/**
 * Start cleaning (R6.9 to R6.12): choose an album (default) or a month to review. Each row shows
 * how many photos are left; fully reviewed rows are dimmed at the bottom.
 */
@Composable
fun StartCleaningScreen(
    onBack: () -> Unit,
    onPick: (ReviewSelection) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReviewViewModel = viewModel(),
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val albums by viewModel.albumGroups.collectAsState()
    val months by viewModel.monthGroups.collectAsState()

    LifecycleResumeEffect(viewModel) {
        viewModel.refreshLibraryCount()
        onPauseOrDispose { }
    }

    RetroScreen(modifier = modifier) {
        RetroHeader(title = "START CLEANING", onBack = onBack)
        RetroSegmented(options = listOf("Album", "Month"), selectedIndex = tab, onSelect = { tab = it })

        val groups = if (tab == 0) albums else months
        when {
            groups == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            groups.isEmpty() -> RetroEmptyMessage(text = "No photos found.", modifier = Modifier.weight(1f))
            else -> {
                SelectionList(groups = groups, onPick = onPick, modifier = Modifier.weight(1f, fill = false))
                MutedText("Numbers show items left to review.")
            }
        }
    }
}

@Composable
private fun SelectionList(
    groups: List<SelectionGroup>,
    onPick: (ReviewSelection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val outline = RetroTheme.colors.outline
    LazyColumn(modifier = modifier.fillMaxWidth().retroFrame().padding(horizontal = 14.dp)) {
        itemsIndexed(groups, key = { _, group -> group.selection.encode().joinToString("|") }) { index, group ->
            val last = index == groups.lastIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (last) Modifier else Modifier.drawBehind {
                            val y = size.height - 1.dp.toPx()
                            drawLine(outline, Offset(0f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx())
                        },
                    )
                    .clickable(role = Role.Button, onClick = { onPick(group.selection) })
                    .padding(vertical = 10.dp)
                    .alpha(if (group.done) 0.7f else 1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val thumbnail = group.thumbnail
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(RetroTheme.colors.photoBackdrop)
                        .border(RetroBorder, outline),
                ) {
                    if (thumbnail != null) {
                        MediaThumbnail(mediaItem = thumbnail, videoFrameSizePx = 192, modifier = Modifier.matchParentSize())
                    }
                }
                Text(
                    text = group.selection.label,
                    style = RetroType.Small,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                MutedText(if (group.done) "Done" else formatCount(group.left))
            }
        }
    }
}
