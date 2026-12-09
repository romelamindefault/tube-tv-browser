package com.tubetv.browser

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tubetv.browser.ui.ActiveModal
import com.tubetv.browser.ui.BrowserViewModel
import com.tubetv.browser.ui.MainScreen
import com.tubetv.browser.ui.theme.TubeTvTheme

class MainActivity : ComponentActivity() {

    private val viewModel: BrowserViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveTvMode()

        setContent {
            TubeTvTheme {
                MainScreen(viewModel = viewModel)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveTvMode()
        }
    }

    @Suppress("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val isDown = event.action == KeyEvent.ACTION_DOWN

        // 1. Hardware Channel Up/Down zaps channels when no modal text dialog is open
        if (isDown && (code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_CHANNEL_DOWN)) {
            if (viewModel.activeModal.value == ActiveModal.None && currentFocus !is EditText) {
                if (code == KeyEvent.KEYCODE_CHANNEL_UP) {
                    viewModel.zapNextChannel()
                } else {
                    viewModel.zapPrevChannel()
                }
                return true
            }
        }

        // 2. When Native ExoPlayer is active, let NativeVideoPlayer handle all keys
        if (viewModel.playerSession.value != null) {
            return super.dispatchKeyEvent(event)
        }

        // 3. When a modal dialog is open, BACK closes it cleanly; other keys go to Compose + EditText
        if (viewModel.activeModal.value != ActiveModal.None) {
            if (isDown && code == KeyEvent.KEYCODE_BACK) {
                viewModel.closeModal()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        // 4. When Channel Homepage is active, let Compose handle all D-pad navigation & BACK
        if (viewModel.isHomeScreen.value) {
            return super.dispatchKeyEvent(event)
        }

        // 5. When Channel Drawer is open, BACK closes it
        if (viewModel.channelDrawerOpen.value) {
            if (isDown && code == KeyEvent.KEYCODE_BACK) {
                viewModel.toggleChannelDrawer(false)
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        // 6. GeckoView HTML5 fullscreen video fallback
        if (viewModel.geckoController.uiState.value.isFullscreen) {
            if (isDown && code == KeyEvent.KEYCODE_BACK) {
                viewModel.geckoController.exitFullScreen()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        // 7. Menu key toggles TopBar
        if (isDown && code == KeyEvent.KEYCODE_MENU) {
            if (viewModel.topBarVisible.value) {
                viewModel.hideTopBar()
            } else {
                viewModel.showTopBar()
            }
            return true
        }

        // 8. When TopBar is visible, BACK returns immediately to GeckoView; D-pad moves between rows
        if (viewModel.topBarVisible.value) {
            if (isDown && code == KeyEvent.KEYCODE_BACK) {
                viewModel.hideTopBar()
                return true
            }
            viewModel.touchTopBar()
            return super.dispatchKeyEvent(event)
        }

        // 9. GeckoView is active: BACK navigates history or returns to Channel Homepage
        if (isDown && code == KeyEvent.KEYCODE_BACK) {
            if (!viewModel.geckoController.goBack()) {
                viewModel.openHomeScreen()
            }
            return true
        }

        // 10. Mouse Cursor Mode (default) intercepts D-pad/Center for smooth GeckoView pointer
        if (viewModel.cursorModeEnabled.value) {
            val gv = viewModel.getOrCreateGeckoView()
            val session = viewModel.geckoController.getOrCreateSession()
            val scrollY = viewModel.geckoController.uiState.value.scrollY
            val hasPlayHotspot = viewModel.detectedStreams.value.isNotEmpty()
            if (viewModel.cursorController.handleKeyEvent(event, gv, session, scrollY, hasPlayHotspot = hasPlayHotspot)) {
                return true
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun enableImmersiveTvMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
