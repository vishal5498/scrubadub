package com.example.scrubadub.ui

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Scale
import com.example.scrubadub.Decision
import com.example.scrubadub.MediaItem
import com.example.scrubadub.ui.theme.DecisionColors
import com.example.scrubadub.ui.theme.RetroTheme
import com.example.scrubadub.ui.theme.RetroType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Retro (8-bit, pixel-art style) building blocks shared by every screen. Sizes and borders follow
 * the "Scrubadub: app screens" design CSS: 3dp outlines, 4dp hard shadows, 52dp buttons,
 * 44dp touch targets. Colors always come from RetroTheme.colors, so both themes work everywhere.
 */

val RetroBorder: Dp = 3.dp
val RetroShadow: Dp = 4.dp
private val ScreenPadding = 20.dp

// ---------------------------------------------------------------------------------------------
// Decision visuals (same in both themes)
// ---------------------------------------------------------------------------------------------

val Decision.color: Color
    get() = when (this) {
        Decision.KEEP -> DecisionColors.Keep
        Decision.DELETE -> DecisionColors.Delete
        Decision.FAVORITE -> DecisionColors.Favorite
        Decision.WAITING_ROOM -> DecisionColors.WaitingRoom
    }

val Decision.symbol: String
    get() = when (this) {
        Decision.KEEP -> "✓"
        Decision.DELETE -> "✕"
        Decision.FAVORITE -> "★"
        Decision.WAITING_ROOM -> "…"
    }

val Decision.label: String
    get() = when (this) {
        Decision.KEEP -> "KEEP"
        Decision.DELETE -> "DELETE"
        Decision.FAVORITE -> "FAVORITE"
        Decision.WAITING_ROOM -> "WAITING ROOM"
    }

// ---------------------------------------------------------------------------------------------
// Modifiers
// ---------------------------------------------------------------------------------------------

/** A hard, unblurred drop shadow offset by [offset] down and right (CSS `box-shadow: 4px 4px 0`). */
fun Modifier.hardShadow(color: Color, offsetX: Dp = RetroShadow, offsetY: Dp = RetroShadow): Modifier =
    drawBehind {
        drawRect(color = color, topLeft = Offset(offsetX.toPx(), offsetY.toPx()), size = size)
    }

/** Card look: hard shadow, fill, outline. */
@Composable
fun Modifier.retroFrame(
    fill: Color = RetroTheme.colors.surface,
    shadow: Color? = RetroTheme.colors.cardShadow,
    borderWidth: Dp = RetroBorder,
): Modifier {
    val outline = RetroTheme.colors.outline
    return this
        .then(if (shadow != null) Modifier.hardShadow(shadow) else Modifier)
        .background(fill)
        .border(borderWidth, outline)
}

/** Lays text out sideways (the design's vertical DELETE and KEEP labels). */
fun Modifier.vertical(clockwise: Boolean): Modifier = this
    .layout { measurable, constraints ->
        val placeable = measurable.measure(
            Constraints(maxWidth = constraints.maxHeight, maxHeight = constraints.maxWidth),
        )
        layout(placeable.height, placeable.width) {
            placeable.place(
                x = -(placeable.width - placeable.height) / 2,
                y = (placeable.width - placeable.height) / 2,
            )
        }
    }
    .rotate(if (clockwise) 90f else -90f)

// ---------------------------------------------------------------------------------------------
// Screen scaffolding
// ---------------------------------------------------------------------------------------------

/** Full-screen themed column with the design's padding and 16dp gaps. */
@Composable
fun RetroScreen(
    modifier: Modifier = Modifier,
    verticalSpacing: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(RetroTheme.colors.background)
            .padding(horizontal = ScreenPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        content = content,
    )
}

/** Title row: optional back button, pixel title, optional trailing actions. */
@Composable
fun RetroHeader(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onBack != null) RetroBackButton(onClick = onBack)
        Text(
            text = title,
            style = RetroType.Heading,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

@Composable
fun RetroBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(44.dp)
            .retroFrame(shadow = null)
            .clickable(role = Role.Button, onClickLabel = "Back", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = "←", fontSize = 18.sp)
    }
}

@Composable
fun MutedText(
    text: String,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
    color: Color = Color.Unspecified,
) {
    Text(text = text, style = RetroType.Muted, textAlign = textAlign, color = color, modifier = modifier)
}

@Composable
fun RetroEmptyMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text = text, style = RetroType.Muted, textAlign = TextAlign.Center)
    }
}

// ---------------------------------------------------------------------------------------------
// Buttons
// ---------------------------------------------------------------------------------------------

enum class RetroButtonStyle { Primary, Secondary, Danger, Ghost }

/**
 * The design's 52dp button: 3dp outline, pixel label, 4dp hard shadow underneath that the button
 * "presses into" when tapped.
 */
@Composable
fun RetroButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: RetroButtonStyle = RetroButtonStyle.Primary,
    enabled: Boolean = true,
    compact: Boolean = false,
    smallText: Boolean = compact,
) {
    val colors = RetroTheme.colors
    val (fill, content) = when (style) {
        RetroButtonStyle.Primary -> colors.primary to colors.onPrimary
        RetroButtonStyle.Secondary -> colors.secondary to colors.onSecondary
        RetroButtonStyle.Danger -> DecisionColors.Delete to DecisionColors.OnDecision
        RetroButtonStyle.Ghost -> Color.Transparent to colors.ink
    }
    val ghost = style == RetroButtonStyle.Ghost
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressOffset = if (pressed && enabled && !ghost) RetroShadow else 0.dp

    Box(
        modifier = modifier
            .height(if (compact) 44.dp else 52.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .then(
                if (ghost || pressOffset > 0.dp) Modifier
                else Modifier.hardShadow(colors.buttonShadow, offsetX = 0.dp, offsetY = RetroShadow),
            )
            .offset(y = pressOffset)
            .background(fill)
            .then(if (ghost) Modifier else Modifier.border(RetroBorder, colors.outline))
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = if (compact) 16.dp else if (smallText) 6.dp else 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text.uppercase(),
            style = if (smallText) RetroType.Small else RetroType.Button,
            color = content,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

/** Small text-only pixel button for header actions (SELECT, CANCEL, THEME). */
@Composable
fun RetroTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier = modifier
            .height(44.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text.uppercase(), style = RetroType.Small)
    }
}

// ---------------------------------------------------------------------------------------------
// Small pieces
// ---------------------------------------------------------------------------------------------

/** 22dp square with a decision symbol (the design's `.ic`). */
@Composable
fun DecisionIcon(decision: Decision, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(22.dp)
            .background(decision.color)
            .border(2.dp, RetroTheme.colors.outline),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = decision.symbol, color = DecisionColors.OnDecision, fontSize = 12.sp, style = RetroType.Muted)
    }
}

/** Colored pixel label (the design's `.chip`), e.g. "↑ FAVORITE". */
@Composable
fun DecisionChip(text: String, decision: Decision, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = RetroType.Small,
        color = DecisionColors.OnDecision,
        modifier = modifier
            .background(decision.color)
            .border(2.dp, RetroTheme.colors.outline)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    )
}

@Composable
fun RetroProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    val colors = RetroTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(14.dp)
            .background(colors.surface)
            .border(RetroBorder, colors.outline)
            .padding(RetroBorder),
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(colors.progress),
        )
    }
}

/** Two or more options in one outlined bar (Pending | Trash, Album | Month). */
@Composable
fun RetroSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RetroTheme.colors
    Row(modifier = modifier.fillMaxWidth().border(RetroBorder, colors.outline).padding(RetroBorder)) {
        options.forEachIndexed { index, option ->
            val on = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .background(if (on) colors.segmentOn else Color.Transparent)
                    .clickable(role = Role.Tab, onClick = { onSelect(index) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option.uppercase(),
                    style = RetroType.Small,
                    color = if (on) colors.onSegmentOn else colors.ink,
                    maxLines = 1,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Photo grid with multi-select
// ---------------------------------------------------------------------------------------------

/** Selected media ids, saved across rotation and process death. */
@Stable
class SelectionState(initial: Set<Long>, initialActive: Boolean) {
    var ids: Set<Long> by mutableStateOf(initial)
        private set

    /** Selection mode is on (it can be on with nothing selected yet, via the SELECT button). */
    var active: Boolean by mutableStateOf(initialActive)
        private set

    fun start(firstId: Long? = null) {
        active = true
        if (firstId != null) ids = ids + firstId
    }

    fun toggle(id: Long) {
        ids = if (id in ids) ids - id else ids + id
    }

    fun selectAll(all: Collection<Long>) {
        active = true
        ids = all.toSet()
    }

    fun clear() {
        ids = emptySet()
        active = false
    }

    /** Selected ids that still exist in [current] (photos can leave a list while selected). */
    fun selectedIn(current: Collection<MediaItem>): List<MediaItem> = current.filter { it.id in ids }

    companion object {
        val Saver: Saver<SelectionState, LongArray> = Saver(
            save = { longArrayOf(if (it.active) 1L else 0L) + it.ids.toLongArray() },
            restore = { saved -> SelectionState(saved.drop(1).toSet(), saved.firstOrNull() == 1L) },
        )
    }
}

@Composable
fun rememberSelectionState(): SelectionState =
    rememberSaveable(saver = SelectionState.Saver) { SelectionState(emptySet(), false) }

/**
 * Three-column photo grid in the design's tile style. With a [selection], long-press starts
 * multi-select and taps toggle; otherwise taps call [onOpen].
 */
@Composable
fun RetroPhotoGrid(
    items: List<MediaItem>,
    modifier: Modifier = Modifier,
    selection: SelectionState? = null,
    onOpen: ((MediaItem) -> Unit)? = null,
    caption: ((MediaItem) -> String?)? = null,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(bottom = RetroShadow),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        items(items, key = { it.id }) { item ->
            Column {
                RetroPhotoTile(
                    mediaItem = item,
                    selected = selection != null && item.id in selection.ids,
                    onClick = {
                        when {
                            selection != null && selection.active -> selection.toggle(item.id)
                            onOpen != null -> onOpen(item)
                            selection != null -> selection.start(item.id)
                        }
                    },
                    onLongClick = selection?.let { { if (!it.active) it.start(item.id) else it.toggle(item.id) } },
                )
                caption?.invoke(item)?.let {
                    Text(
                        text = it,
                        style = RetroType.Muted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RetroPhotoTile(
    mediaItem: MediaItem,
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = RetroTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .background(colors.photoBackdrop)
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = { onClick?.invoke() },
                        onLongClick = onLongClick,
                        onLongClickLabel = "Select",
                    )
                } else {
                    Modifier
                },
            ),
    ) {
        MediaThumbnail(mediaItem = mediaItem, modifier = Modifier.fillMaxSize())
        if (mediaItem.isVideo) VideoBadge(mediaItem, Modifier.align(Alignment.BottomStart).padding(6.dp))
        Box(Modifier.matchParentSize().border(if (selected) 5.dp else RetroBorder, colors.outline))
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .size(22.dp)
                    .background(colors.selectBadge),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "✓", color = colors.onSelectBadge, style = RetroType.Muted)
            }
        }
    }
}

/**
 * Thumbnail for a photo or a video. Photos load through Coil; videos use Android's own
 * thumbnail (ContentResolver.loadThumbnail), since Coil can't decode video frames without an
 * extra library.
 */
@Composable
fun MediaThumbnail(
    mediaItem: MediaItem,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    videoFrameSizePx: Int = 512,
) {
    if (!mediaItem.isVideo) {
        AsyncImage(
            model = mediaItem.contentUri,
            contentDescription = mediaItem.displayName,
            contentScale = contentScale,
            modifier = modifier,
        )
        return
    }
    val resolver = LocalContext.current.contentResolver
    val frame by produceState<Bitmap?>(
        initialValue = videoFrames.get(videoFrameKey(mediaItem, videoFrameSizePx)),
        mediaItem.contentUri,
        videoFrameSizePx,
    ) {
        value = loadVideoFrame(resolver, mediaItem, videoFrameSizePx)
    }
    val bitmap = frame
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = mediaItem.displayName,
            contentScale = contentScale,
            modifier = modifier,
        )
    } else {
        Box(modifier)
    }
}

/** Recently loaded video thumbnails, limited to 32 MB. */
private val videoFrames = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
}

private fun videoFrameKey(mediaItem: MediaItem, sizePx: Int) = "${mediaItem.contentUri}@$sizePx"

private suspend fun loadVideoFrame(resolver: ContentResolver, mediaItem: MediaItem, sizePx: Int): Bitmap? {
    val key = videoFrameKey(mediaItem, sizePx)
    videoFrames.get(key)?.let { return it }
    return withContext(Dispatchers.IO) {
        runCatching { resolver.loadThumbnail(mediaItem.contentUri, Size(sizePx, sizePx), null) }
            .getOrNull()
            ?.also { videoFrames.put(key, it) }
    }
}

/**
 * Loads an upcoming card's image into memory so it shows at once when its turn comes (R2.8).
 * Draws nothing. [size] is the area the card will fill, in pixels; [videoFrameSizePx] must match
 * the size the card asks [MediaThumbnail] for.
 */
@Composable
fun PreloadMedia(mediaItem: MediaItem, size: IntSize, videoFrameSizePx: Int) {
    val context = LocalContext.current
    LaunchedEffect(mediaItem.contentUri, size, videoFrameSizePx) {
        if (size.width <= 0 || size.height <= 0) return@LaunchedEffect
        if (mediaItem.isVideo) {
            loadVideoFrame(context.contentResolver, mediaItem, videoFrameSizePx)
        } else {
            context.imageLoader.enqueue(
                ImageRequest.Builder(context)
                    .data(mediaItem.contentUri)
                    .size(size.width, size.height)
                    .scale(Scale.FIT)
                    .precision(Precision.INEXACT)
                    .build(),
            )
        }
    }
}

/** Opens Android's share sheet for one photo or video. Nothing is decided by sharing. */
fun shareMedia(context: Context, item: MediaItem) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = context.contentResolver.getType(item.contentUri) ?: if (item.isVideo) "video/*" else "image/*"
        putExtra(Intent.EXTRA_STREAM, item.contentUri)
        // The clip carries the read permission to the chosen app and gives the sheet its preview.
        clipData = ClipData.newUri(context.contentResolver, item.displayName, item.contentUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(send, null))
    } catch (e: Exception) {
        Log.w("Share", "share failed mediaId=${item.id}", e)
    }
}

/** "▶ 0:42" over a video thumbnail (R2.20); just "▶" when the length isn't known. */
@Composable
fun VideoBadge(durationMs: Long, modifier: Modifier = Modifier) {
    Text(
        text = if (durationMs > 0) "▶ ${formatDuration(durationMs)}" else "▶",
        style = RetroType.Small,
        color = DecisionColors.OnDecision,
        modifier = modifier
            .background(Color(0xCC000000))
            .padding(horizontal = 6.dp, vertical = 4.dp),
    )
}

/**
 * [VideoBadge] for a video whose length may be unknown: items rebuilt from saved decisions don't
 * carry it, so it's read from MediaStore when the tile is drawn.
 */
@Composable
fun VideoBadge(mediaItem: MediaItem, modifier: Modifier = Modifier) {
    val resolver = LocalContext.current.contentResolver
    val durationMs by produceState(initialValue = mediaItem.durationMs, mediaItem.contentUri) {
        if (value > 0) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                resolver.query(mediaItem.contentUri, arrayOf(MediaStore.MediaColumns.DURATION), null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
            }.getOrNull() ?: 0L
        }
    }
    VideoBadge(durationMs = durationMs, modifier = modifier)
}

/** A themed box for content placed over a photo area (empty / loading states). */
@Composable
fun RetroPanel(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier = modifier.retroFrame(), contentAlignment = Alignment.Center, content = content)
}

// ---------------------------------------------------------------------------------------------
// Formatting
// ---------------------------------------------------------------------------------------------

/** 0:42, 12:05, 1:02:03 */
fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
    }
}

/** 1,234 */
fun formatCount(count: Int): String = NumberFormat.getIntegerInstance().format(count)

/** 3.2 MB, 2.3 GB, 640 KB. */
fun formatBytes(bytes: Long): String {
    val kb = 1024.0
    val mb = kb * 1024
    val gb = mb * 1024
    return when {
        bytes >= gb -> String.format(Locale.getDefault(), "%.1f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.getDefault(), if (bytes >= 100 * mb) "%.0f MB" else "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.getDefault(), "%.0f KB", bytes / kb)
        bytes > 0 -> "$bytes B"
        else -> "0 MB"
    }
}

/** "Jun 3, 2025 · IMG_4021.jpg · 3.2 MB" (date left out when unknown). */
fun metadataLine(item: MediaItem): String {
    val parts = buildList {
        if (item.dateTaken > 0) add(SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(item.dateTaken)))
        if (item.displayName.isNotBlank()) add(item.displayName)
        add(formatBytes(item.size))
    }
    return parts.joinToString(" · ")
}
