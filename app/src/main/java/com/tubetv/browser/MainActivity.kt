package com.tubetv.browser

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tubetv.browser.data.CrashReporter
import com.tubetv.browser.ui.ActiveModal
import com.tubetv.browser.ui.BrowserViewModel
import com.tubetv.browser.ui.MainScreen
import com.tubetv.browser.ui.theme.TubeTvTheme

class MainActivity : ComponentActivity() {

    private val viewModel: BrowserViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        CrashReporter.install(applicationContext)
        viewModel.webController.attachActivityContext(this)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveTvMode()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBackPress()
                }
            }
        )

        setContent {
            TubeTvTheme {
                MainScreen(
                    viewModel = viewModel,
                    onExitApp = { finish() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.webController.onActivityResume()
    }

    override fun onPause() {
        viewModel.webController.onActivityPause()
        super.onPause()
    }

    override fun onDestroy() {
        viewModel.webController.detachActivityContext()
        super.onDestroy()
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

        // 0. Always own BOTH ACTION_DOWN and ACTION_UP for BACK so ComponentActivity never leaks an exit
        if (code == KeyEvent.KEYCODE_BACK) {
            if (isDown && event.repeatCount == 0) {
                handleBackPress()
            }
            return true
        }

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

        // 2. When Native ExoPlayer is active, let NativeVideoPlayer handle all other keys
        if (viewModel.playerSession.value != null) {
            return super.dispatchKeyEvent(event)
        }

        // 3. When a modal dialog is open, pass other keys to Compose + EditText
        if (viewModel.activeModal.value != ActiveModal.None) {
            return super.dispatchKeyEvent(event)
        }

        // 4. When Channel Homepage is active, let Compose handle D-pad navigation
        if (viewModel.isHomeScreen.value) {
            return super.dispatchKeyEvent(event)
        }

        // 5. When Channel Drawer is open, let Compose handle it
        if (viewModel.channelDrawerOpen.value) {
            return super.dispatchKeyEvent(event)
        }

        // 6. HTML5 fullscreen video fallback
        if (viewModel.webController.uiState.value.customFullscreenView != null) {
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

        // 8. When TopBar is visible, D-pad moves between rows
        if (viewModel.topBarVisible.value) {
            viewModel.touchTopBar()
            return super.dispatchKeyEvent(event)
        }

        // 9. Hardware Play button on video page re-launches fullscreen ExoPlayer immediately
        if (isDown &&
            (code == KeyEvent.KEYCODE_MEDIA_PLAY || code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) &&
            viewModel.detectedStreams.value.isNotEmpty()
        ) {
            viewModel.openStreamInNativePlayer()
            return true
        }

        // 10. Mouse Cursor Mode (default) intercepts D-pad/Center for smooth WebView pointer
        if (viewModel.cursorModeEnabled.value) {
            val wv = viewModel.getOrCreateWebView()
            val hasPlayHotspot = viewModel.detectedStreams.value.isNotEmpty()
            if (viewModel.cursorController.handleKeyEvent(event, wv, hasPlayHotspot = hasPlayHotspot)) {
                return true
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun handleBackPress() {
        try {
            when {
                viewModel.activeModal.value != ActiveModal.None -> {
                    viewModel.closeModal()
                }
                viewModel.playerSession.value != null -> {
                    if (viewModel.playerQualityMenuOpen.value) {
                        viewModel.setPlayerQualityMenuOpen(false)
                    } else {
                        viewModel.closeNativePlayerStayOnPage()
                    }
                }
                viewModel.isHomeScreen.value -> {
                    viewModel.openModal(ActiveModal.ExitConfirm)
                }
                viewModel.channelDrawerOpen.value -> {
                    viewModel.toggleChannelDrawer(false)
                }
                viewModel.webController.uiState.value.customFullscreenView != null -> {
                    viewModel.webController.exitCustomFullscreen()
                }
                viewModel.topBarVisible.value -> {
                    viewModel.hideTopBar()
                }
                else -> {
                    viewModel.navigateBackFromWeb()
                }
            }
        } catch (t: Throwable) {
            viewModel.showToast("Back error: ${t.javaClass.simpleName}")
            viewModel.openHomeScreen()
        }
    }

    private fun enableImmersiveTvMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
