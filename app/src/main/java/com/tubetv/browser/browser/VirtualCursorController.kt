package com.tubetv.browser.browser

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.ScreenLength

data class VirtualCursorState(
    val x: Float = 640f,
    val y: Float = 360f,
    val viewportWidth: Float = 1280f,
    val viewportHeight: Float = 720f,
    val isPressed: Boolean = false,
    val isHoveringMenuHotspot: Boolean = false,
    val isHoveringPlayHotspot: Boolean = false,
    val lastActiveMs: Long = System.currentTimeMillis()
)

/**
 * Smooth 60fps mouse cursor driven by TV remote D-pad keys over GeckoView.
 * Dispatches touch taps, mouse hovers, and smooth PanZoomController edge scrolling
 * directly to GeckoView's GeckoSession, plus top-left Menu and bottom-right Play hotspot triggers.
 */
class VirtualCursorController(
    private val scope: CoroutineScope,
    private val onTopBarTrigger: () -> Unit,
    private val onPlayHotspotTrigger: () -> Unit = {}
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
        val widthF = widthPx.toFloat()
        val heightF = heightPx.toFloat()
        _state.value = cur.copy(
            x = newX,
            y = newY,
            viewportWidth = widthF,
            viewportHeight = heightF,
            isHoveringMenuHotspot = isInsideMenuHotspot(newX, newY),
            isHoveringPlayHotspot = isInsidePlayHotspot(newX, newY, widthF, heightF)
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

    fun handleKeyEvent(
        event: KeyEvent,
        geckoView: GeckoView?,
        session: GeckoSession?,
        scrollY: Int,
        hasPlayHotspot: Boolean = false
    ): Boolean {
        val code = event.keyCode
        val isDirection = code == KeyEvent.KEYCODE_DPAD_UP ||
            code == KeyEvent.KEYCODE_DPAD_DOWN ||
            code == KeyEvent.KEYCODE_DPAD_LEFT ||
            code == KeyEvent.KEYCODE_DPAD_RIGHT

        if (isDirection) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (code == KeyEvent.KEYCODE_DPAD_UP &&
                    _state.value.y <= TOP_EDGE_HANDOFF_PX &&
                    scrollY <= 4
                ) {
                    clearHeldKeys()
                    onTopBarTrigger()
                    return true
                }

                if (heldDirections.add(code)) {
                    if (heldDirections.size == 1) {
                        holdStartMs = SystemClock.uptimeMillis()
                    }
                    stepMovement(geckoView, session, singleStepBoost = true)
                    ensureTickerRunning(geckoView, session)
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
                if (hasPlayHotspot && cur.isHoveringPlayHotspot) {
                    clearHeldKeys()
                    onPlayHotspotTrigger()
                    return true
                }
                if (geckoView != null && session != null) {
                    dispatchClick(geckoView, session, cur.x, cur.y)
                }
                return true
            }
        }

        return false
    }

    private fun ensureTickerRunning(geckoView: GeckoView?, session: GeckoSession?) {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            delay(130L)
            while (isActive && heldDirections.isNotEmpty()) {
                stepMovement(geckoView, session, singleStepBoost = false)
                delay(16L)
            }
        }
    }

    private fun stepMovement(
        geckoView: GeckoView?,
        session: GeckoSession?,
        singleStepBoost: Boolean
    ) {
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

        // Edge scrolling via GeckoView PanZoomController
        if (session != null) {
            var scrollX = 0f
            var scrollY = 0f
            val edgeMargin = 48f
            val scrollStep = speed * 1.65f

            if (dy < 0 && nextY < edgeMargin) {
                scrollY = -scrollStep
            } else if (dy > 0 && nextY > cur.viewportHeight - edgeMargin) {
                scrollY = scrollStep
            }
            if (dx < 0 && nextX < edgeMargin) {
                scrollX = -scrollStep
            } else if (dx > 0 && nextX > cur.viewportWidth - edgeMargin) {
                scrollX = scrollStep
            }
            if (scrollX != 0f || scrollY != 0f) {
                session.panZoomController.scrollBy(
                    ScreenLength.fromPixels(scrollX.toDouble()),
                    ScreenLength.fromPixels(scrollY.toDouble())
                )
            }
        }

        nextX = nextX.coerceIn(4f, (cur.viewportWidth - 4f).coerceAtLeast(4f))
        nextY = nextY.coerceIn(4f, (cur.viewportHeight - 4f).coerceAtLeast(4f))

        _state.value = cur.copy(
            x = nextX,
            y = nextY,
            isHoveringMenuHotspot = isInsideMenuHotspot(nextX, nextY),
            isHoveringPlayHotspot = isInsidePlayHotspot(nextX, nextY, cur.viewportWidth, cur.viewportHeight),
            lastActiveMs = System.currentTimeMillis()
        )

        if (geckoView != null && session != null) {
            dispatchHoverMove(geckoView, session, nextX, nextY)
        }
    }

    private fun dispatchHoverMove(
        geckoView: GeckoView,
        session: GeckoSession,
        screenX: Float,
        screenY: Float
    ) {
        val (localX, localY) = toLocalCoords(geckoView, screenX, screenY)
        val now = SystemClock.uptimeMillis()
        val ev = buildPointerEvent(
            downTime = now,
            eventTime = now,
            action = MotionEvent.ACTION_HOVER_MOVE,
            x = localX,
            y = localY,
            source = InputDevice.SOURCE_MOUSE,
            toolType = MotionEvent.TOOL_TYPE_MOUSE,
            pressure = 0f
        )
        session.panZoomController.onMouseEvent(ev)
        ev.recycle()
    }

    private fun dispatchClick(
        geckoView: GeckoView,
        session: GeckoSession,
        screenX: Float,
        screenY: Float
    ) {
        val (localX, localY) = toLocalCoords(geckoView, screenX, screenY)
        val downTime = SystemClock.uptimeMillis()

        val downEvent = buildPointerEvent(
            downTime = downTime,
            eventTime = downTime,
            action = MotionEvent.ACTION_DOWN,
            x = localX,
            y = localY,
            source = InputDevice.SOURCE_TOUCHSCREEN,
            toolType = MotionEvent.TOOL_TYPE_FINGER,
            pressure = 1f
        )
        geckoView.requestFocus()
        session.panZoomController.onTouchEvent(downEvent)
        downEvent.recycle()

        scope.launch(Dispatchers.Main) {
            delay(45L)
            val upTime = SystemClock.uptimeMillis()
            val upEvent = buildPointerEvent(
                downTime = downTime,
                eventTime = upTime,
                action = MotionEvent.ACTION_UP,
                x = localX,
                y = localY,
                source = InputDevice.SOURCE_TOUCHSCREEN,
                toolType = MotionEvent.TOOL_TYPE_FINGER,
                pressure = 1f
            )
            session.panZoomController.onTouchEvent(upEvent)
            upEvent.recycle()
        }
    }

    private fun buildPointerEvent(
        downTime: Long,
        eventTime: Long,
        action: Int,
        x: Float,
        y: Float,
        source: Int,
        toolType: Int,
        pressure: Float
    ): MotionEvent {
        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                this.toolType = toolType
            }
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                this.pressure = pressure
                this.size = 1f
            }
        )
        return MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            1,
            props,
            coords,
            0,
            0,
            1f,
            1f,
            0,
            0,
            source,
            0
        )
    }

    private fun toLocalCoords(geckoView: GeckoView, screenX: Float, screenY: Float): Pair<Float, Float> {
        val loc = IntArray(2)
        geckoView.getLocationInWindow(loc)
        val localX = (screenX - loc[0]).coerceIn(0f, (geckoView.width - 1).coerceAtLeast(1).toFloat())
        val localY = (screenY - loc[1]).coerceIn(0f, (geckoView.height - 1).coerceAtLeast(1).toFloat())
        return localX to localY
    }

    private fun isInsideMenuHotspot(x: Float, y: Float): Boolean =
        x <= MENU_HOTSPOT_WIDTH_PX && y <= MENU_HOTSPOT_HEIGHT_PX

    private fun isInsidePlayHotspot(x: Float, y: Float, width: Float, height: Float): Boolean =
        width > 0f && height > 0f &&
            x >= width - PLAY_HOTSPOT_WIDTH_PX &&
            y >= height - PLAY_HOTSPOT_HEIGHT_PX

    companion object {
        private const val TOP_EDGE_HANDOFF_PX = 18f
        private const val MENU_HOTSPOT_WIDTH_PX = 180f
        private const val MENU_HOTSPOT_HEIGHT_PX = 68f
        private const val PLAY_HOTSPOT_WIDTH_PX = 320f
        private const val PLAY_HOTSPOT_HEIGHT_PX = 100f
    }
}
