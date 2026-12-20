package com.example.scrubadub

import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val THRESHOLD_FRACTION = 0.30f
private const val FLING_DURATION_MILLIS = 200
private const val TILT_MAX_DEGREES = 15f

private fun overlayColor(decision: Decision): Color = when (decision) {
    Decision.KEEP -> Color(0xFF2ECC71)
    Decision.DELETE -> Color(0xFFFF3B30)
    Decision.FAVORITE -> Color(0xFFFFEB3B)
    Decision.WAITING_ROOM -> Color(0xFF2196F3)
}

private fun overlayLabel(decision: Decision): String = when (decision) {
    Decision.KEEP -> "KEEP"
    Decision.DELETE -> "DELETE"
    Decision.FAVORITE -> "FAVORITE"
    Decision.WAITING_ROOM -> "WAITING ROOM"
}

/** Decision implied by a drag offset, or null when there is no dominant direction. */
private fun decisionFor(offset: Offset): Decision? = when {
    abs(offset.x) > abs(offset.y) -> if (offset.x > 0f) Decision.KEEP else Decision.DELETE
    abs(offset.y) > abs(offset.x) -> if (offset.y < 0f) Decision.FAVORITE else Decision.WAITING_ROOM
    else -> null
}

@Composable
fun SwipeCard(
    mediaItem: MediaItem,
    onCommit: (Decision, MediaItem) -> Unit,
    modifier: Modifier = Modifier,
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

    val overlayDecision: Decision? = committedDecision ?: if (isDragging) decisionFor(dragOffset) else null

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
                        val decision = decisionFor(dragOffset)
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
        AsyncImage(
            model = mediaItem.contentUri,
            contentDescription = mediaItem.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        overlayDecision?.let { decision ->
            val progress = overlayProgress
            if (progress > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SolidColor(overlayColor(decision)), RoundedCornerShape(16.dp), alpha = progress * 0.35f),
                )
                Text(
                    text = overlayLabel(decision),
                    color = overlayColor(decision),
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = progress },
                )
            }
        }
    }
}
