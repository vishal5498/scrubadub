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
 * Read-only grid of favorites, opened from the Favorites box on home (R6.6). Favorites are
 * queued on swipe up and marked in Android (MediaStore IS_FAVORITE) when Done is tapped (R3.2);
 * queued ones are captioned until then.
 */
@Composable
fun FavoritesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReviewViewModel = viewModel(),
) {
    val favorites by viewModel.favorites.collectAsState()
    val queued = favorites.count { !it.flaggedInAndroid }
    val queuedIds = favorites.filterNot { it.flaggedInAndroid }.mapTo(HashSet()) { it.mediaItem.id }

    RetroScreen(modifier = modifier) {
        RetroHeader(title = "FAVORITES", onBack = onBack)

        if (favorites.isEmpty()) {
            RetroEmptyMessage(
                text = "No favorites yet.\nSwipe up on a photo to add it here.",
                modifier = Modifier.weight(1f),
            )
            return@RetroScreen
        }

        MutedText(
            buildString {
                append(if (favorites.size == 1) "1 favorite." else "${formatCount(favorites.size)} favorites.")
                if (queued > 0) append(" ${formatCount(queued)} queued: they're marked in your gallery at your next Done.")
            },
        )

        RetroPhotoGrid(
            items = favorites.map { it.mediaItem },
            caption = { item -> if (item.id in queuedIds) "Queued" else null },
            onOpen = viewModel::inspect,
            modifier = Modifier.weight(1f),
        )
    }
}
