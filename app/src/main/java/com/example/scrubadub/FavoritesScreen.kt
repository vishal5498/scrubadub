package com.example.scrubadub

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Favorites, kept in Room. Android's favorite flag (MediaStore IS_FAVORITE) is set as well so
 * gallery apps that read it pick them up; not every brand's gallery does, which is why Room,
 * not the flag, is the record.
 */
@Composable
fun FavoritesScreen(
    modifier: Modifier = Modifier,
    viewModel: ReviewViewModel = viewModel(),
) {
    val favorites by viewModel.favorites.collectAsState()
    val unflaggedCount = favorites.count { !it.flaggedInAndroid }

    // Set while the system "remove from favorites" confirmation for this photo is showing.
    var pendingUnfavoriteId by rememberSaveable { mutableStateOf<Long?>(null) }

    val flagLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { _ -> viewModel.reconcile() }

    val unflagLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val id = pendingUnfavoriteId
        pendingUnfavoriteId = null
        if (result.resultCode == Activity.RESULT_OK && id != null) viewModel.keepInstead(id)
        viewModel.reconcile()
    }

    Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        Text(
            text = "Favorites (${favorites.size})",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
        )

        if (favorites.isEmpty()) {
            EmptyMessage("No favorites yet.\nSwipe up on a photo to add it here.")
            return@Column
        }

        if (unflaggedCount > 0) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Also mark them as favorites in Android, so gallery apps that read " +
                        "Android's favorite flag show them too.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                val batch = minOf(unflaggedCount, ReviewViewModel.MAX_BATCH)
                Button(
                    onClick = {
                        viewModel.favoriteFlagRequest()?.let {
                            flagLauncher.launch(IntentSenderRequest.Builder(it).build())
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (batch == 1) "Mark 1 photo in Android" else "Mark $batch photos in Android")
                }
            }
        } else {
            Text(
                text = "All marked as favorites in Android too.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
        }

        PhotoGrid(
            cells = favorites.map { favorite ->
                val id = favorite.mediaItem.id
                PhotoGridCellData(
                    mediaItem = favorite.mediaItem,
                    caption = if (favorite.flaggedInAndroid) "In Android" else "Scrubadub only",
                    actionLabel = "Remove",
                ) {
                    if (favorite.flaggedInAndroid) {
                        // Clear Android's flag first; the photo becomes Kept once the user confirms.
                        viewModel.unfavoriteFlagRequest(id)?.let {
                            pendingUnfavoriteId = id
                            unflagLauncher.launch(IntentSenderRequest.Builder(it).build())
                        }
                    } else {
                        viewModel.keepInstead(id)
                    }
                }
            },
        )
    }
}
