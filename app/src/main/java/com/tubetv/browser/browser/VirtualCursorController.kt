package com.tubetv.browser.browser

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.webkit.WebView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class VirtualCursorState(
    val x: Float = 640f,
    val y: Float = 360f,
    val viewportWidth: Float = 1280f,
    val viewportHeight: Float = 720f,
    val isPressed: Boolean = false,
    val lastActiveMs: Long = System.currentTimeMillis()
)

/**
 * Smooth 60fps virtual pointer driven by TV remote D-pad keys over a WebView.
 * Supports acceleration on held D-pad keys, edge auto-scrolling, top-edge focus handoff
 * to the Top Bar, and synthetic click dispatch on DPAD_CENTER / ENTER.
 */
class VirtualCursorController(
    private val scope: CoroutineScope,
    private val onExitToTopBar: () -> Unit
) {
    private val _state = MutableStateFlow(VirtualCursorState())
    val state: StateFlow<VirtualCursorState> = _state.asStateFlow()

    private val heldDirections = HashSet<Int>()
    private var tickerJob: Job? = null
    private var holdStartMs: Long = 0L

    fun updateViewport(widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        val cur = _state.value
        val initialized = cur.viewportWidth != 1280f || cur.viewportHeight != 720f
        val newX = if (!initialized) widthPx / 2f else cur.x.coerceIn(8f, widthPx - 8f)
        val newY = if (!initialized) heightPx / 2f else cur.y.coerceIn(8f, heightPx - 8f)
        _state.value = cur.copy(
            x = newX,
            y = newY,
            viewportWidth = widthPx.toFloat(),
            viewportHeight = heightPx.toFloat()
        )
    }

    fun clearHeldKeys() {
        heldDirections.clear()
        tickerJob?.cancel()
        tickerJob = null
    }

    /**
     * Handles a KeyEvent while the WebView is active in Cursor Mode.
     * Returns true if consumed.
     */
    fun handleKeyEvent(event: KeyEvent, webView: WebView?): Boolean {
        val code = event.keyCode
        val isDirection = code == KeyEvent.KEYCODE_DPAD_UP ||
            code == KeyEvent.KEYCODE_DPAD_DOWN ||
            code == KeyEvent.KEYCODE_DPAD_LEFT ||
            code == KeyEvent.KEYCODE_DPAD_RIGHT

        if (isDirection) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                // Top-edge handoff to Top Bar if cursor is already at the top and page is at top
                if (code == KeyEvent.KEYCODE_DPAD_UP &&
                    _state.value.y <= TOP_EDGE_HANDOFF_PX &&
                    (webView == null || !webView.canScrollVertically(-1))
                ) {
                    clearHeldKeys()
                    onExitToTopBar()
                    return true
                }

                if (heldDirections.add(code)) {
                    if (heldDirections.size == 1) {
                        holdStartMs = SystemClock.uptimeMillis()
                    }
                    stepMovement(webView, singleStepBoost = true)
                    ensureTickerRunning(webView)
                }
                return true
            } else if (event.action == KeyEvent.ACTION_UP) {
                heldDirections.remove(code)
                if (heldDirections.isEmpty()) {
                    tickerJob?.cancel()
                    tickerJob = null
                }
                return true
            }
        }

        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                _state.value = _state.value.copy(isPressed = true, lastActiveMs = System.currentTimeMillis())
                return true
            } else if (event.action == KeyEvent.ACTION_UP) {
                _state.value = _state.value.copy(isPressed = false, lastActiveMs = System.currentTimeMillis())
                if (webView != null) {
                    dispatchClick(webView, _state.value.x, _state.value.y)
                }
                return true
            }
        }

        return false
    }

    private fun ensureTickerRunning(webView: WebView?) {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            delay(140L) // brief delay after initial tap before smooth repeat glides
            while (isActive && heldDirections.isNotEmpty()) {
                stepMovement(webView, singleStepBoost = false)
                delay(16L)
            }
        }
    }

    private fun stepMovement(webView: WebView?, singleStepBoost: Boolean) {
        val cur = _state.value
        val heldMs = (SystemClock.uptimeMillis() - holdStartMs).coerceAtLeast(0L)
        val speed = when {
            singleStepBoost -> 14f
            heldMs < 250L -> 10f
            heldMs < 650L -> 19f
            else -> 30f
        }

        var dx = 0f
        var dy = 0f
        if (KeyEvent.KEYCODE_DPAD_LEFT in heldDirections) dx -= speed
        if (KeyEvent.KEYCODE_DPAD_RIGHT in heldDirections) dx += speed
        if (KeyEvent.KEYCODE_DPAD_UP in heldDirections) dy -= speed
        if (KeyEvent.KEYCODE_DPAD_DOWN in heldDirections) dy += speed

        var nextX = cur.x + dx
        var nextY = cur.y + dy

        // Auto-scroll WebView when cursor pushes into edges
        if (webView != null) {
            var scrollX = 0
            var scrollY = 0
            val edgeMargin = 48f
            val scrollStep = (speed * 1.45f).toInt().coerceAtLeast(16)

            if (dy < 0 && nextY < edgeMargin && webView.canScrollVertically(-1)) {
                scrollY = -scrollStep
            } else if (dy > 0 && nextY > cur.viewportHeight - edgeMargin && webView.canScrollVertically(1)) {
                scrollY = scrollStep
            }
            if (dx < 0 && nextX < edgeMargin && webView.canScrollHorizontally(-1)) {
                scrollX = -scrollStep
            } else if (dx > 0 && nextX > cur.viewportWidth - edgeMargin && webView.canScrollHorizontally(1)) {
                scrollX = scrollStep
            }
            if (scrollX != 0 || scrollY != 0) {
                webView.scrollBy(scrollX, scrollY)
            }
        }

        nextX = nextX.coerceIn(6f, (cur.viewportWidth - 6f).coerceAtLeast(6f))
        nextY = nextY.coerceIn(6f, (cur.viewportHeight - 6f).coerceAtLeast(6f))

        _state.value = cur.copy(
            x = nextX,
            y = nextY,
            lastActiveMs = System.currentTimeMillis()
        )
    }

    private fun dispatchClick(webView: WebView, x: Float, y: Float) {
        val downTime = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(downTime, downTime + 45L, MotionEvent.ACTION_UP, x, y, 0)
        webView.dispatchTouchEvent(down)
        webView.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    companion object {
        private const val TOP_EDGE_HANDOFF_PX = 20f
    }
}
