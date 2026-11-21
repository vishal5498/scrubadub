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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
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

@Composable
fun SwipeCard(
    mediaItem: MediaItem,
    onCommit: (Decision, MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()

    val xOffset = remember { Animatable(0f, 0f) }
    val yOffset = remember { Animatable(0f, 0f) }

    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var isDragging by remember { mutableStateOf(false) }

    val view = LocalView.current
    val screenWidthPx = view.width.toFloat()
    val screenHeightPx = view.height.toFloat()
    val horizontalThresholdPx = screenWidthPx * THRESHOLD_FRACTION
    val verticalThresholdPx = screenHeightPx * THRESHOLD_FRACTION

    val overlayDecision: Decision? = if (isDragging) {
        val horizontalDominant = abs(dragOffset.x) >= abs(dragOffset.y)
        val distance = if (horizontalDominant) abs(dragOffset.x) else abs(dragOffset.y)
        if (distance > 0f) {
            if (horizontalDominant) {
                if (dragOffset.x > 0f) Decision.KEEP else Decision.DELETE
            } else {
                if (dragOffset.y < 0f) Decision.FAVORITE else Decision.WAITING_ROOM
            }
        } else {
            null
        }
    } else {
        null
    }

    val overlayProgress: Float = if (isDragging) {
        val horizontalDominant = abs(dragOffset.x) >= abs(dragOffset.y)
        val distance = if (horizontalDominant) abs(dragOffset.x) else abs(dragOffset.y)
        if (distance > 0f) {
            val threshold = if (horizontalDominant) horizontalThresholdPx else verticalThresholdPx
            (distance / threshold).coerceIn(0f, 1f)
        } else {
            0f
        }
    } else {
        0f
    }

    val cardRotation: Float = if (isDragging) -dragOffset.x * (TILT_MAX_DEGREES / screenWidthPx) else 0f

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                rotationZ = cardRotation
                translationX = xOffset.value
                translationY = yOffset.value
            }
            .pointerInput(mediaItem.id) {
                detectDragGestures(
                    onDragStart = { _ ->
                        dragOffset = Offset.Zero
                        isDragging = true
                    },
                    onDrag = { change, dragAmount ->
                        dragOffset = dragOffset + dragAmount
                        scope.launch {
                            xOffset.snapTo(xOffset.value + dragAmount.x)
                            yOffset.snapTo(yOffset.value + dragAmount.y)
                        }
                    },
                    onDragEnd = {
                        isDragging = false
                        val horizontalDominant = abs(dragOffset.x) >= abs(dragOffset.y)
                        val decision: Decision? = when {
                            abs(dragOffset.x) > abs(dragOffset.y) -> if (dragOffset.x > 0f) Decision.KEEP else Decision.DELETE
                            abs(dragOffset.y) > abs(dragOffset.x) -> if (dragOffset.y < 0f) Decision.FAVORITE else Decision.WAITING_ROOM
                            else -> null
                        }
                        val distance = if (horizontalDominant) abs(dragOffset.x) else abs(dragOffset.y)
                        val threshold = if (horizontalDominant) horizontalThresholdPx else verticalThresholdPx
                        val committed = decision != null && distance >= threshold
                        Log.d(
                            "Swipe",
                            "onDragEnd dominantAxis=${if (horizontalDominant) "HORIZONTAL" else "VERTICAL"} dx=${dragOffset.x} dy=${dragOffset.y} threshold=$threshold decision=$decision committed=$committed",
                        )
                        if (committed) {
                            val targetX: Float = when (decision) {
                                Decision.KEEP -> screenWidthPx
                                Decision.DELETE -> -screenWidthPx
                                else -> 0f
                            }
                            val targetY: Float = when (decision) {
                                Decision.FAVORITE -> -screenHeightPx
                                Decision.WAITING_ROOM -> screenHeightPx
                                else -> 0f
                            }
                            scope.launch {
                                xOffset.animateTo(targetX, animationSpec = tween(FLING_DURATION_MILLIS))
                                yOffset.animateTo(targetY, animationSpec = tween(FLING_DURATION_MILLIS))
                                onCommit(decision, mediaItem)
                                xOffset.snapTo(0f)
                                yOffset.snapTo(0f)
                            }
                        } else {
                            scope.launch {
                                xOffset.animateTo(0f, animationSpec = tween(FLING_DURATION_MILLIS))
                                yOffset.animateTo(0f, animationSpec = tween(FLING_DURATION_MILLIS))
                            }
                        }
                    },
                    onDragCancel = { isDragging = false },
                )
            },
    ) {
        AsyncImage(
            model = mediaItem.contentUri,
            contentDescription = mediaItem.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = cardRotation },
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
