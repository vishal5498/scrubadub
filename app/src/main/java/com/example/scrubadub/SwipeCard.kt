package com.example.scrubadub

import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.scrubadub.ui.DecisionChip
import com.example.scrubadub.ui.MediaThumbnail
import com.example.scrubadub.ui.MutedText
import com.example.scrubadub.ui.color
import com.example.scrubadub.ui.label
import com.example.scrubadub.ui.metadataLine
import com.example.scrubadub.ui.retroFrame
import com.example.scrubadub.ui.VideoBadge
import com.example.scrubadub.ui.vertical
import com.example.scrubadub.ui.theme.DecisionColors
import com.example.scrubadub.ui.theme.RetroTheme
import com.example.scrubadub.ui.theme.RetroType
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val THRESHOLD_FRACTION = 0.30f
private const val FLING_DURATION_MILLIS = 200
private const val TILT_MAX_DEGREES = 15f

/**
 * Decision implied by a drag offset, or null when there is no dominant direction.
 * With [allowWaitingRoom] false (waiting-room swipe mode, R4.7) a downward drag means nothing.
 */
private fun decisionFor(offset: Offset, allowWaitingRoom: Boolean): Decision? = when {
    abs(offset.x) > abs(offset.y) -> if (offset.x > 0f) Decision.KEEP else Decision.DELETE
    abs(offset.y) > abs(offset.x) -> when {
        offset.y < 0f -> Decision.FAVORITE
        allowWaitingRoom -> Decision.WAITING_ROOM
        else -> null
    }
    else -> null
}

/**
 * The review layout from the design: direction chips around the photo card (↑ FAVORITE,
 * DELETE on the left, KEEP on the right, ↓ WAITING ROOM) and the metadata line below.
 * Shared by the review screen and the waiting room's swipe mode. When [mediaItem] is null,
 * [placeholder] fills the card area (loading, all done, errors).
 */
@Composable
fun SwipeStage(
    mediaItem: MediaItem?,
    onCommit: (Decision, MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    allowWaitingRoom: Boolean = true,
    onInspect: ((MediaItem) -> Unit)? = null,
    placeholder: @Composable BoxScope.() -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DecisionChip("↑ ${Decision.FAVORITE.label}", Decision.FAVORITE)
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DecisionChip(Decision.DELETE.label, Decision.DELETE, Modifier.vertical(clockwise = false))
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                if (mediaItem != null) {
                    key(mediaItem.id) {
                        SwipeCard(
                            mediaItem = mediaItem,
                            onCommit = onCommit,
                            allowWaitingRoom = allowWaitingRoom,
                            onInspect = onInspect?.let { { it(mediaItem) } },
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize().retroFrame(shadow = RetroTheme.colors.photoShadow),
                        contentAlignment = Alignment.Center,
                        content = placeholder,
                    )
                }
            }
            DecisionChip(Decision.KEEP.label, Decision.KEEP, Modifier.vertical(clockwise = true))
        }
        if (allowWaitingRoom) DecisionChip("↓ ${Decision.WAITING_ROOM.label}", Decision.WAITING_ROOM)
        MutedText(
            text = mediaItem?.let { metadataLine(it) } ?: " ",
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun SwipeCard(
    mediaItem: MediaItem,
    onCommit: (Decision, MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    allowWaitingRoom: Boolean = true,
    /** Tap on the card or its ⤢ button opens inspect mode (R2.17). */
    onInspect: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()

    val xOffset = remember { Animatable(0f) }
    val yOffset = remember { Animatable(0f) }

    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var isDragging by remember { mutableStateOf(false) }

    // Set once a swipe passes the threshold. While non-null the card is flying off screen:
    // new drags are ignored (no double commit) and the overlay stays fully visible.
    var committedDecision by remember { mutableStateOf<Decision?>(null) }

    val view = LocalView.current
    val screenWidthPx = view.width.toFloat().coerceAtLeast(1f)
    val screenHeightPx = view.height.toFloat().coerceAtLeast(1f)
    val horizontalThresholdPx = screenWidthPx * THRESHOLD_FRACTION
    val verticalThresholdPx = screenHeightPx * THRESHOLD_FRACTION

    val overlayDecision: Decision? = committedDecision ?: if (isDragging) decisionFor(dragOffset, allowWaitingRoom) else null

    val overlayProgress: Float = when {
        committedDecision != null -> 1f
        overlayDecision == null -> 0f
        else -> {
            val horizontalDominant = abs(dragOffset.x) >= abs(dragOffset.y)
            val distance = if (horizontalDominant) abs(dragOffset.x) else abs(dragOffset.y)
            val threshold = if (horizontalDominant) horizontalThresholdPx else verticalThresholdPx
            (distance / threshold).coerceIn(0f, 1f)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                // Tilt follows the card's actual position, so it eases out with the
                // fling / snap-back animation instead of jumping to 0 on release.
                rotationZ = -xOffset.value * (TILT_MAX_DEGREES / screenWidthPx)
                translationX = xOffset.value
                translationY = yOffset.value
            }
            .retroFrame(fill = RetroTheme.colors.photoBackdrop, shadow = RetroTheme.colors.photoShadow)
            .pointerInput(mediaItem.id, onInspect) {
                // A drag consumes the pointer, so it never also counts as a tap.
                detectTapGestures(onTap = { if (committedDecision == null) onInspect?.invoke() })
            }
            .pointerInput(mediaItem.id) {
                detectDragGestures(
                    onDragStart = { _ ->
                        if (committedDecision != null) return@detectDragGestures
                        dragOffset = Offset.Zero
                        isDragging = true
                    },
                    onDrag = { change, dragAmount ->
                        if (committedDecision != null || !isDragging) return@detectDragGestures
                        change.consume()
                        dragOffset += dragAmount
                        scope.launch {
                            xOffset.snapTo(xOffset.value + dragAmount.x)
                            yOffset.snapTo(yOffset.value + dragAmount.y)
                        }
                    },
                    onDragEnd = {
                        if (committedDecision != null || !isDragging) return@detectDragGestures
                        isDragging = false
                        val horizontalDominant = abs(dragOffset.x) >= abs(dragOffset.y)
                        val decision = decisionFor(dragOffset, allowWaitingRoom)
                        val distance = if (horizontalDominant) abs(dragOffset.x) else abs(dragOffset.y)
                        val threshold = if (horizontalDominant) horizontalThresholdPx else verticalThresholdPx
                        val committed = decision != null && distance >= threshold
                        Log.d(
                            "Swipe",
                            "onDragEnd dominantAxis=${if (horizontalDominant) "HORIZONTAL" else "VERTICAL"} dx=${dragOffset.x} dy=${dragOffset.y} threshold=$threshold decision=$decision committed=$committed",
                        )
                        if (committed && decision != null) {
                            committedDecision = decision
                            val targetX: Float = when (decision) {
                                Decision.KEEP -> screenWidthPx
                                Decision.DELETE -> -screenWidthPx
                                else -> xOffset.value
                            }
                            val targetY: Float = when (decision) {
                                Decision.FAVORITE -> -screenHeightPx
                                Decision.WAITING_ROOM -> screenHeightPx
                                else -> yOffset.value
                            }
                            scope.launch {
                                coroutineScope {
                                    launch { xOffset.animateTo(targetX, tween(FLING_DURATION_MILLIS)) }
                                    launch { yOffset.animateTo(targetY, tween(FLING_DURATION_MILLIS)) }
                                }
                                // ReviewScreen keys this card by media id, so committing swaps in a
                                // fresh SwipeCard for the next item; this instance is discarded.
                                onCommit(decision, mediaItem)
                            }
                        } else {
                            scope.launch {
                                coroutineScope {
                                    launch { xOffset.animateTo(0f, tween(FLING_DURATION_MILLIS)) }
                                    launch { yOffset.animateTo(0f, tween(FLING_DURATION_MILLIS)) }
                                }
                            }
                        }
                    },
                    onDragCancel = {
                        if (committedDecision != null) return@detectDragGestures
                        isDragging = false
                        scope.launch {
                            coroutineScope {
                                launch { xOffset.animateTo(0f, tween(FLING_DURATION_MILLIS)) }
                                launch { yOffset.animateTo(0f, tween(FLING_DURATION_MILLIS)) }
                            }
                        }
                    },
                )
            },
    ) {
        MediaThumbnail(
            mediaItem = mediaItem,
            contentScale = ContentScale.Fit,
            videoFrameSizePx = 1080,
            // Inset by the frame's 3dp outline so the photo sits inside it.
            modifier = Modifier.fillMaxSize().padding(3.dp),
        )
        if (mediaItem.isVideo) {
            VideoBadge(mediaItem.durationMs, Modifier.align(Alignment.BottomStart).padding(13.dp))
        }
        if (onInspect != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(13.dp)
                    .size(44.dp)
                    .retroFrame(fill = RetroTheme.colors.background, shadow = null)
                    .clickable(role = Role.Button, onClickLabel = "Inspect", onClick = onInspect),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "⤢", fontSize = 18.sp)
            }
        }
        overlayDecision?.let { decision ->
            val progress = overlayProgress
            if (progress > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(3.dp)
                        .background(SolidColor(decision.color), alpha = progress * 0.35f),
                )
                // Same pixel chip style as the direction labels, scaled up.
                Text(
                    text = decision.label,
                    style = RetroType.Heading,
                    color = DecisionColors.OnDecision,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .graphicsLayer { alpha = progress }
                        .retroFrame(fill = decision.color, shadow = null)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                )
            }
        }
    }
}
