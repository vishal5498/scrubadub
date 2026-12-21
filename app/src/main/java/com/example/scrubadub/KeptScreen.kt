package com.example.scrubadub

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.scrubadub.ui.MutedText
import com.example.scrubadub.ui.RetroEmptyMessage
import com.example.scrubadub.ui.RetroHeader
import com.example.scrubadub.ui.RetroPhotoGrid
import com.example.scrubadub.ui.RetroScreen
import com.example.scrubadub.ui.formatCount

/**
 * Read-only grid of everything kept, opened from the Kept box on home (R6.6). Newest decision
 * first; tapping a photo or video opens inspect mode.
 */
@Composable
fun KeptScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReviewViewModel = viewModel(),
) {
    val kept by viewModel.kept.collectAsState()

    RetroScreen(modifier = modifier) {
        RetroHeader(title = "KEPT", onBack = onBack)

        if (kept.isEmpty()) {
            RetroEmptyMessage(
                text = "Nothing kept yet.\nSwipe right on a photo to keep it.",
                modifier = Modifier.weight(1f),
            )
            return@RetroScreen
        }

        MutedText(if (kept.size == 1) "1 kept." else "${formatCount(kept.size)} kept.")

        RetroPhotoGrid(
            items = kept,
            onOpen = viewModel::inspect,
            modifier = Modifier.weight(1f),
        )
    }
}
