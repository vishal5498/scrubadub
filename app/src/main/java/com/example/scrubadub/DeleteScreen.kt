package com.example.scrubadub

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import kotlin.math.ceil

private const val GRID_COLUMNS = 3
private const val DAY_MILLIS = 24L * 60 * 60 * 1000

/**
 * The Delete pile. Pending: swiped left, still on the phone. Trash: moved to Android's trash by
 * Scrubadub, restorable until Android deletes it for good (about 30 days).
 */
@Composable
fun DeleteScreen(
    modifier: Modifier = Modifier,
    viewModel: ReviewViewModel = viewModel(),
) {
    val pendingDeletes by viewModel.pendingDeletes.collectAsState()
    val trashedItems by viewModel.trashedItems.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    // Every system confirmation ends in reconcile(), which reads MediaStore back into Room.
    val mediaStoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { _ -> viewModel.reconcile() }

    Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Pending (${pendingDeletes.size})") },
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Trash (${trashedItems.size})") },
            )
        }

        when (selectedTab) {
            0 -> if (pendingDeletes.isEmpty()) {
                EmptyMessage("Nothing waiting to be deleted.\nSwipe left on a photo to add it here.")
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "These photos are still on your phone. Moving them to trash keeps them " +
                            "restorable for about 30 days.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    val batch = minOf(pendingDeletes.size, ReviewViewModel.MAX_BATCH)
                    Button(
                        onClick = {
                            viewModel.trashRequest()?.let {
                                mediaStoreLauncher.launch(IntentSenderRequest.Builder(it).build())
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (batch == 1) "Move 1 photo to trash" else "Move $batch photos to trash")
                    }
                }
                PhotoGrid(
                    cells = pendingDeletes.map { item ->
                        PhotoGridCellData(item, caption = null, actionLabel = "Keep") {
                            viewModel.keepInstead(item.id)
                        }
                    },
                )
            }

            else -> if (trashedItems.isEmpty()) {
                EmptyMessage("Trash is empty.\nPhotos you move to trash from Scrubadub show up here.")
            } else {
                Text(
                    text = "Android deletes these for good when the time runs out. Restore puts a photo " +
                        "back and marks it as kept.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
                val now = System.currentTimeMillis()
                PhotoGrid(
                    cells = trashedItems.map { trashed ->
                        PhotoGridCellData(
                            mediaItem = trashed.mediaItem,
                            caption = trashed.expiresAtMillis?.let { daysLeftLabel(it - now) },
                            actionLabel = "Restore",
                        ) {
                            viewModel.restoreRequest(listOf(trashed.mediaItem.id))?.let {
                                mediaStoreLauncher.launch(IntentSenderRequest.Builder(it).build())
                            }
                        }
                    },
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

// ---- Shared with FavoritesScreen ----

internal class PhotoGridCellData(
    val mediaItem: MediaItem,
    val caption: String?,
    val actionLabel: String,
    val onAction: () -> Unit,
)

@Composable
internal fun PhotoGrid(cells: List<PhotoGridCellData>, modifier: Modifier = Modifier) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(GRID_COLUMNS),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        items(cells, key = { it.mediaItem.id }) { cell -> PhotoGridCell(cell) }
    }
}

@Composable
private fun PhotoGridCell(cell: PhotoGridCellData) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AsyncImage(
            model = cell.mediaItem.contentUri,
            contentDescription = cell.mediaItem.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        cell.caption?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        TextButton(onClick = cell.onAction) {
            Text(cell.actionLabel)
        }
    }
}

@Composable
internal fun EmptyMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text = text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
    }
}
