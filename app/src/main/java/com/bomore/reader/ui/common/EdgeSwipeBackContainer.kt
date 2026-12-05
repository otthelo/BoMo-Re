package com.bomore.reader.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Wraps content with an edge-swipe detector (left or right edge -> inward to center).
 * Triggers [onEdgeSwipeBack] when dragged past the threshold without interfering with
 * normal center-screen scrolling or horizontal paging.
 */
@Composable
fun EdgeSwipeBackContainer(
    onEdgeSwipeBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    val edgeZonePx = with(density) { 28.dp.toPx() }
    val triggerThresholdPx = with(density) { 56.dp.toPx() }

    var widthPx by remember { mutableFloatStateOf(0f) }
    var activeEdge by remember { mutableStateOf<Boolean?>(null) } // true = left edge, false = right edge
    var swipeProgress by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { widthPx = it.width.toFloat() }
            .pointerInput(widthPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val startX = down.position.x
                    val startY = down.position.y
                    val isLeftEdge = startX <= edgeZonePx
                    val isRightEdge = widthPx > 0f && startX >= (widthPx - edgeZonePx)

                    if (!isLeftEdge && !isRightEdge) {
                        return@awaitEachGesture
                    }

                    activeEdge = isLeftEdge
                    var triggered = false

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break

                        val dx = change.position.x - startX
                        val dy = change.position.y - startY

                        // Cancel if user is scrolling vertically more than horizontally
                        if (abs(dy) > abs(dx) * 1.3f && abs(dy) > 20f) {
                            break
                        }

                        val inwardDelta = if (isLeftEdge) dx else -dx
                        if (inwardDelta > 0f) {
                            swipeProgress = (inwardDelta / triggerThresholdPx).coerceIn(0f, 1f)
                            change.consume()
                            if (inwardDelta >= triggerThresholdPx && !triggered) {
                                triggered = true
                                onEdgeSwipeBack()
                                break
                            }
                        }
                    }

                    activeEdge = null
                    swipeProgress = 0f
                }
            }
    ) {
        content()

        // Visual edge feedback pill
        val isLeft = activeEdge
        AnimatedVisibility(
            visible = isLeft != null && swipeProgress > 0.15f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(if (isLeft == true) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                shadowElevation = 4.dp,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isLeft == true) Icons.Default.ArrowForward else Icons.Default.ArrowBack,
                        contentDescription = "Kembali",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}
