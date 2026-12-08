package com.tubetv.browser.browser

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.webkit.WebView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    val isHoveringMenuHotspot: Boolean = false,
    val lastActiveMs: Long = System.currentTimeMillis()
)

/**
 * Smooth 60fps mouse cursor driven by TV remote D-pad keys over a WebView.
 * Supports acceleration on held D-pad keys, edge auto-scrolling, top-edge focus handoff
 * and top-left Menu hotspot click to open the Top Bar, hover events, and reliable
 * asynchronous touchscreen-sourced MotionEvent click dispatch.
 */
class VirtualCursorController(
    private val scope: CoroutineScope,
    private val onTopBarTrigger: () -> Unit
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
            viewportHeight = heightPx.toFloat(),
            isHoveringMenuHotspot = isInsideMenuHotspot(newX, newY)
        )
    }

    fun clearHeldKeys() {
        heldDirections.clear()
        tickerJob?.cancel()
        tickerJob = null
        if (_state.value.isPressed) {
            _state.value = _state.value.copy(isPressed = false)
        }
    }

    /**
     * Handles a KeyEvent while the WebView is active in Mouse Cursor Mode.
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
                    onTopBarTrigger()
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
                _state.value = _state.value.copy(
                    isPressed = true,
                    lastActiveMs = System.currentTimeMillis()
                )
                return true
            } else if (event.action == KeyEvent.ACTION_UP) {
                val cur = _state.value
                _state.value = cur.copy(
                    isPressed = false,
                    lastActiveMs = System.currentTimeMillis()
                )
                if (cur.isHoveringMenuHotspot) {
                    clearHeldKeys()
                    onTopBarTrigger()
                    return true
                }
                if (webView != null) {
                    dispatchClick(webView, cur.x, cur.y)
                }
                return true
            }
        }

        return false
    }

    private fun ensureTickerRunning(webView: WebView?) {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            delay(130L) // brief delay after initial tap before smooth repeat glides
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
            singleStepBoost -> 15f
            heldMs < 240L -> 11f
            heldMs < 620L -> 20f
            else -> 32f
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

        nextX = nextX.coerceIn(4f, (cur.viewportWidth - 4f).coerceAtLeast(4f))
        nextY = nextY.coerceIn(4f, (cur.viewportHeight - 4f).coerceAtLeast(4f))

        _state.value = cur.copy(
            x = nextX,
            y = nextY,
            isHoveringMenuHotspot = isInsideMenuHotspot(nextX, nextY),
            lastActiveMs = System.currentTimeMillis()
        )

        if (webView != null) {
            dispatchHoverMove(webView, nextX, nextY)
        }
    }

    private fun dispatchHoverMove(webView: WebView, screenX: Float, screenY: Float) {
        val (localX, localY) = toWebViewCoords(webView, screenX, screenY)
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_MOUSE
            }
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                x = localX
                y = localY
                pressure = 0f
                size = 1f
            }
        )
        val hover = MotionEvent.obtain(
            now,
            now,
            MotionEvent.ACTION_HOVER_MOVE,
            1,
            props,
            coords,
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_MOUSE,
            0
        )
        webView.dispatchGenericMotionEvent(hover)
        hover.recycle()
    }

    private fun dispatchClick(webView: WebView, screenX: Float, screenY: Float) {
        val (localX, localY) = toWebViewCoords(webView, screenX, screenY)
        val downTime = SystemClock.uptimeMillis()

        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                x = localX
                y = localY
                pressure = 1f
                size = 1f
            }
        )

        val downEvent = MotionEvent.obtain(
            downTime,
            downTime,
            MotionEvent.ACTION_DOWN,
            1,
            props,
            coords,
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0
        )
        webView.requestFocus()
        webView.dispatchTouchEvent(downEvent)
        downEvent.recycle()

        scope.launch(Dispatchers.Main) {
            delay(45L)
            val upTime = SystemClock.uptimeMillis()
            val upEvent = MotionEvent.obtain(
                downTime,
                upTime,
                MotionEvent.ACTION_UP,
                1,
                props,
                coords,
                0,
                0,
                1f,
                1f,
                0,
                0,
                InputDevice.SOURCE_TOUCHSCREEN,
                0
            )
            webView.dispatchTouchEvent(upEvent)
            upEvent.recycle()
        }
    }

    private fun toWebViewCoords(webView: WebView, screenX: Float, screenY: Float): Pair<Float, Float> {
        val loc = IntArray(2)
        webView.getLocationInWindow(loc)
        val localX = (screenX - loc[0]).coerceIn(0f, (webView.width - 1).coerceAtLeast(1).toFloat())
        val localY = (screenY - loc[1]).coerceIn(0f, (webView.height - 1).coerceAtLeast(1).toFloat())
        return localX to localY
    }

    private fun isInsideMenuHotspot(x: Float, y: Float): Boolean =
        x <= MENU_HOTSPOT_WIDTH_PX && y <= MENU_HOTSPOT_HEIGHT_PX

    companion object {
        private const val TOP_EDGE_HANDOFF_PX = 18f
        private const val MENU_HOTSPOT_WIDTH_PX = 180f
        private const val MENU_HOTSPOT_HEIGHT_PX = 68f
    }
}
