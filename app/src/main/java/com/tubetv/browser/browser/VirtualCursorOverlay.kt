package com.tubetv.browser.browser

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import com.tubetv.browser.ui.theme.TvColors
import kotlinx.coroutines.delay

/**
 * Crisp TV virtual cursor overlay rendered smoothly in Compose Canvas.
 */
@Composable
fun VirtualCursorOverlay(
    cursorState: VirtualCursorState,
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    if (!visible) return

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(cursorState.lastActiveMs) {
        nowMs = System.currentTimeMillis()
        delay(5000L)
        nowMs = System.currentTimeMillis()
    }

    val isIdle = (nowMs - cursorState.lastActiveMs) > 4800L
    val alpha by animateFloatAsState(
        targetValue = if (isIdle) 0.35f else 0.96f,
        label = "cursorAlpha"
    )
    val radius by animateFloatAsState(
        targetValue = if (cursorState.isPressed) 11f else 15f,
        label = "cursorRadius"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val pos = Offset(cursorState.x, cursorState.y)
        // Outer soft glow
        drawCircle(
            color = TvColors.AccentCyan.copy(alpha = 0.25f * alpha),
            radius = radius + 8f,
            center = pos
        )
        // Crisp dark contrast ring
        drawCircle(
            color = Color.Black.copy(alpha = 0.75f * alpha),
            radius = radius + 1.5f,
            center = pos,
            style = Stroke(width = 4f)
        )
        // Bright cyan pointer ring
        drawCircle(
            color = TvColors.AccentCyan.copy(alpha = alpha),
            radius = radius,
            center = pos,
            style = Stroke(width = 3f)
        )
        // Center dot
        drawCircle(
            color = Color.White.copy(alpha = alpha),
            radius = if (cursorState.isPressed) 5f else 3.5f,
            center = pos
        )
    }
}
