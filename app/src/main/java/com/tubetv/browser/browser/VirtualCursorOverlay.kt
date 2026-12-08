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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import com.tubetv.browser.ui.theme.TvColors
import kotlinx.coroutines.delay

/**
 * Crisp classic TV mouse arrow pointer rendered smoothly in Compose Canvas.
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
        delay(6000L)
        nowMs = System.currentTimeMillis()
    }

    val isIdle = (nowMs - cursorState.lastActiveMs) > 5800L
    val alpha by animateFloatAsState(
        targetValue = if (isIdle) 0.45f else 1f,
        label = "cursorAlpha"
    )
    val scale by animateFloatAsState(
        targetValue = if (cursorState.isPressed) 0.88f else 1f,
        label = "cursorScale"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val x = cursorState.x
        val y = cursorState.y
        val s = 1.25f * scale

        // Brief click ripple when pressing OK
        if (cursorState.isPressed) {
            drawCircle(
                color = TvColors.AccentCyan.copy(alpha = 0.55f),
                radius = 24f,
                center = Offset(x, y),
                style = Stroke(width = 3f)
            )
        }

        // Classic mouse arrow path with tip right at (x, y)
        val arrowPath = Path().apply {
            moveTo(x, y)
            lineTo(x, y + 23f * s)
            lineTo(x + 6.5f * s, y + 17.5f * s)
            lineTo(x + 11.5f * s, y + 26.5f * s)
            lineTo(x + 15f * s, y + 24.8f * s)
            lineTo(x + 10f * s, y + 16f * s)
            lineTo(x + 17.5f * s, y + 16f * s)
            close()
        }

        // Subtle cyan glow halo when active
        drawPath(
            path = arrowPath,
            color = TvColors.AccentCyan.copy(alpha = 0.32f * alpha),
            style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // High-contrast dark outline
        drawPath(
            path = arrowPath,
            color = Color.Black.copy(alpha = 0.92f * alpha),
            style = Stroke(width = 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Crisp white arrow fill
        drawPath(
            path = arrowPath,
            color = Color.White.copy(alpha = alpha),
            style = Fill
        )
    }
}
