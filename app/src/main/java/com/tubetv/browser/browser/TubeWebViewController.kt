package com.tubetv.browser.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.tubetv.browser.adblock.AdBlockEngine
import com.tubetv.browser.player.PageScripts
import com.tubetv.browser.player.StreamCollection
import com.tubetv.browser.player.VideoQualityParser
import com.tubetv.browser.player.VideoStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayInputStream

data class WebViewUiState(
    val url: String = "",
    val title: String = "",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val customFullscreenView: View? = null
)

/**
 * Manages the Android WebView instance, fast AdBlock request interception,
 * popup/popunder blocking, stream sniffing, and automatic fullscreen handoff to ExoPlayer.
 */
class TubeWebViewController(
    private val context: Context,
    private val adBlockEngine: AdBlockEngine,
    private val onAutoPlayStream: (List<VideoStream>, String) -> Boolean
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val streamCollection = StreamCollection()

    private val _uiState = MutableStateFlow(WebViewUiState())
    val uiState: StateFlow<WebViewUiState> = _uiState.asStateFlow()

    private val _detectedStreams = MutableStateFlow<List<VideoStream>>(emptyList())
    val detectedStreams: StateFlow<List<VideoStream>> = _detectedStreams.asStateFlow()

    @Volatile
    var currentPageUrl: String = ""
        private set

    @Volatile
    var effectiveAdBlockEnabled: Boolean = true

    @Volatile
    var effectiveAutoNativePlayer: Boolean = true

    @Volatile
    private var currentUserAgent: String = DESKTOP_UA

    private var webView: WebView? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var lastAutoLaunchedUrl: String? = null
    private var lastAutoLaunchAtMs: Long = 0L
    private var lastPageKey: String = ""
    private var autoLaunchedForCurrentPage: Boolean = false
    private var pendingPlayTitle: String = ""
    private var autoLaunchRunnable: Runnable? = null
    private var trustedTapCountForPage: Int = 0
    private var lastTrustedTapAtMs: Long = 0L

    @SuppressLint("SetJavaScriptEnabled")
    fun getOrCreateWebView(): WebView {
        webView?.let { return it }

        val created = WebView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(0xFF0A0D12.toInt())
            isFocusable = true
            isFocusableInTouchMode = true

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(true)
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = false
                displayZoomControls = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = currentUserAgent
            }

            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            addJavascriptInterface(TubeBridge(), PageScripts.JS_BRIDGE_NAME)
            webViewClient = createWebViewClient()
            webChromeClient = createWebChromeClient()
        }
        webView = created
        return created
    }

    fun applyChannelOptions(
        desktopMode: Boolean,
        adBlockEnabled: Boolean,
        autoNativePlayer: Boolean
    ) {
        effectiveAdBlockEnabled = adBlockEnabled
        effectiveAutoNativePlayer = autoNativePlayer
        val targetUa = if (desktopMode) DESKTOP_UA else MOBILE_UA
        if (currentUserAgent != targetUa) {
            currentUserAgent = targetUa
            webView?.settings?.userAgentString = targetUa
        }
    }

    fun loadUrl(rawUrl: String) {
        val url = rawUrl.trim()
        if (url.isEmpty()) return
        currentPageUrl = url
        lastPageKey = normalizePageKey(url)
        autoLaunchedForCurrentPage = false
        trustedTapCountForPage = 0
        cancelAutoLaunch()
        streamCollection.clear()
        _detectedStreams.value = emptyList()
        adBlockEngine.resetPageBlockedCount()
        lastAutoLaunchedUrl = null
        getOrCreateWebView().loadUrl(url)
    }

    fun suppressAutoLaunchForCurrentPage() {
        autoLaunchedForCurrentPage = true
        cancelAutoLaunch()
        mainHandler.post {
            webView?.evaluateJavascript(
                "window.__tubeTvSuppressAuto && window.__tubeTvSuppressAuto();",
                null
            )
        }
    }

    private fun cancelAutoLaunch() {
        autoLaunchRunnable?.let { mainHandler.removeCallbacks(it) }
        autoLaunchRunnable = null
    }

    fun setActive(active: Boolean) {
        mainHandler.post {
            val wv = webView ?: return@post
            if (active) {
                wv.onResume()
            } else {
                pauseMediaInPage()
                wv.onPause()
            }
        }
    }

    fun reload() {
        autoLaunchedForCurrentPage = false
        cancelAutoLaunch()
        webView?.reload()
    }

    fun goBack(): Boolean {
        val wv = webView ?: return false
        return if (wv.canGoBack()) {
            wv.goBack()
            true
        } else {
            false
        }
    }

    fun goForward(): Boolean {
        val wv = webView ?: return false
        return if (wv.canGoForward()) {
            wv.goForward()
            true
        } else {
            false
        }
    }

    fun exitCustomFullscreen() {
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        _uiState.value = _uiState.value.copy(customFullscreenView = null)
    }

    fun pauseMediaInPage() {
        webView?.evaluateJavascript(
            "document.querySelectorAll('video,audio').forEach(function(m){try{m.classList.remove('__tubetv_auto_fs');m.muted=true;m.pause();}catch(e){}});",
            null
        )
    }

    fun clearPrivateData() {
        mainHandler.post {
            webView?.apply {
                clearHistory()
                clearCache(true)
                clearFormData()
            }
            WebStorage.getInstance().deleteAllData()
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
    }

    fun destroy() {
        cancelAutoLaunch()
        webView?.apply {
            stopLoading()
            removeJavascriptInterface(PageScripts.JS_BRIDGE_NAME)
            destroy()
        }
        webView = null
    }

    private fun scheduleAutoNativeLaunch(title: String) {
        if (!effectiveAutoNativePlayer || autoLaunchedForCurrentPage) return
        if (title.isNotBlank()) pendingPlayTitle = title
        if (autoLaunchRunnable != null) return

        val task = Runnable {
            autoLaunchRunnable = null
            val sorted = streamCollection.getSorted()
            if (sorted.isNotEmpty() && effectiveAutoNativePlayer && !autoLaunchedForCurrentPage) {
                if (launchBestNativePlayer(sorted, pendingPlayTitle)) {
                    autoLaunchedForCurrentPage = true
                }
            }
        }
        autoLaunchRunnable = task
        mainHandler.postDelayed(task, 300L)
    }

    private fun launchBestNativePlayer(sorted: List<VideoStream>, title: String): Boolean {
        val best = sorted.firstOrNull() ?: return false
        val now = System.currentTimeMillis()
        if (best.url != lastAutoLaunchedUrl || (now - lastAutoLaunchAtMs) > 2500L) {
            val launched = onAutoPlayStream(sorted, title.ifBlank { _uiState.value.title })
            if (launched) {
                lastAutoLaunchedUrl = best.url
                lastAutoLaunchAtMs = now
                pauseMediaInPage()
            }
            return launched
        }
        return false
    }

    private fun normalizePageKey(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val noFragment = url.substringBefore('#')
        val queryIndex = noFragment.indexOf('?')
        val basePart = if (queryIndex >= 0) noFragment.substring(0, queryIndex) else noFragment
        val rawQuery = if (queryIndex >= 0) noFragment.substring(queryIndex + 1) else ""
        val normalizedBase = basePart
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .trimEnd('/')
            .lowercase()
        if (rawQuery.isBlank()) return normalizedBase
        val keptParams = rawQuery.split('&')
            .filter { param ->
                val key = param.substringBefore('=').lowercase()
                key.isNotEmpty() && !key.startsWith("utm_") && key !in IGNORED_QUERY_PARAMS
            }
            .sorted()
        return if (keptParams.isEmpty()) normalizedBase else "$normalizedBase?${keptParams.joinToString("&")}"
    }

    private fun createWebViewClient(): WebViewClient = object : WebViewClient() {

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            currentPageUrl = url
            lastPageKey = normalizePageKey(url)
            autoLaunchedForCurrentPage = false
            trustedTapCountForPage = 0
            cancelAutoLaunch()
            streamCollection.clear()
            _detectedStreams.value = emptyList()
            adBlockEngine.resetPageBlockedCount()
            lastAutoLaunchedUrl = null

            _uiState.value = _uiState.value.copy(
                url = url,
                isLoading = true,
                progress = 10,
                canGoBack = view.canGoBack(),
                canGoForward = view.canGoForward()
            )
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            currentPageUrl = url
            val newKey = normalizePageKey(url)
            if (newKey.isNotEmpty() && newKey != lastPageKey) {
                lastPageKey = newKey
                autoLaunchedForCurrentPage = false
                trustedTapCountForPage = 0
                cancelAutoLaunch()
                streamCollection.clear()
                _detectedStreams.value = emptyList()
                lastAutoLaunchedUrl = null
                view.evaluateJavascript("window.__tubeTvRescan && window.__tubeTvRescan();", null)
            }
            _uiState.value = _uiState.value.copy(
                url = url,
                canGoBack = view.canGoBack(),
                canGoForward = view.canGoForward()
            )
        }

        override fun onPageFinished(view: WebView, url: String) {
            currentPageUrl = url
            _uiState.value = _uiState.value.copy(
                url = url,
                title = view.title ?: _uiState.value.title,
                isLoading = false,
                progress = 100,
                canGoBack = view.canGoBack(),
                canGoForward = view.canGoForward()
            )

            view.evaluateJavascript(PageScripts.TUBE_HELPER_JS, null)
            view.evaluateJavascript(
                "window.__tubeTvOnPageFinished && window.__tubeTvOnPageFinished();",
                null
            )
            if (effectiveAdBlockEnabled) {
                val css = adBlockEngine.buildCosmeticCss(url)
                if (css.isNotEmpty()) {
                    view.evaluateJavascript(PageScripts.buildCosmeticCssInjectionJs(css), null)
                }
            }
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val targetUrl = request.url?.toString() ?: return false
            if (!targetUrl.startsWith("http://", ignoreCase = true) &&
                !targetUrl.startsWith("https://", ignoreCase = true)
            ) {
                adBlockEngine.recordManualBlock()
                return true
            }
            if (effectiveAdBlockEnabled && adBlockEngine.isPopupOrRedirectBlocked(targetUrl, currentPageUrl)) {
                adBlockEngine.recordManualBlock()
                return true
            }
            return false
        }

        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest
        ): WebResourceResponse? {
            val reqUrl = request.url?.toString() ?: return null
            if (!reqUrl.startsWith("http://", ignoreCase = true) &&
                !reqUrl.startsWith("https://", ignoreCase = true)
            ) {
                return null
            }

            if (effectiveAdBlockEnabled) {
                val decision = adBlockEngine.evaluateAndRecord(reqUrl, currentPageUrl)
                if (decision.blocked) {
                    return if (decision.isVideoAd) {
                        emptyVastResponse()
                    } else {
                        emptyBlockedResponse()
                    }
                }
            }

            // Sniff video streams directly from network traffic with live headers & cookies
            val headers = buildHeaders(request.requestHeaders, reqUrl, currentPageUrl)
            val stream = VideoQualityParser.inspectNetworkUrl(reqUrl, headers)
            if (stream != null) {
                val updated = streamCollection.add(stream)
                mainHandler.post {
                    _detectedStreams.value = updated
                    if (effectiveAutoNativePlayer && !autoLaunchedForCurrentPage) {
                        scheduleAutoNativeLaunch(_uiState.value.title)
                    }
                }
            }
            return null
        }
    }

    private fun createWebChromeClient(): WebChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            _uiState.value = _uiState.value.copy(
                progress = newProgress,
                isLoading = newProgress in 1..99,
                canGoBack = view.canGoBack(),
                canGoForward = view.canGoForward()
            )
            if (newProgress >= 40) {
                view.evaluateJavascript(PageScripts.TUBE_HELPER_JS, null)
            view.evaluateJavascript(
                "window.__tubeTvOnPageFinished && window.__tubeTvOnPageFinished();",
                null
            )
            }
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (!title.isNullOrBlank()) {
                _uiState.value = _uiState.value.copy(title = title)
            }
        }

        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?
        ): Boolean {
            if (effectiveAdBlockEnabled) {
                adBlockEngine.recordManualBlock()
                return false
            }
            val hitTest = view.hitTestResult
            val targetUrl = hitTest.extra
            if (!targetUrl.isNullOrBlank() && targetUrl.startsWith("http")) {
                view.loadUrl(targetUrl)
            }
            return false
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            if (view == null) return
            customViewCallback = callback
            _uiState.value = _uiState.value.copy(customFullscreenView = view)
        }

        override fun onHideCustomView() {
            customViewCallback = null
            _uiState.value = _uiState.value.copy(customFullscreenView = null)
        }
    }

    private inner class TubeBridge {
        @JavascriptInterface
        fun onStreamFound(url: String, label: String, title: String, isPlay: Boolean) {
            handleDomStream(url = url, label = label, title = title, mimeType = "", isPlay = isPlay)
        }

        @JavascriptInterface
        fun onStreamFoundWithMime(
            url: String,
            label: String,
            title: String,
            mimeType: String,
            isPlay: Boolean
        ) {
            handleDomStream(url = url, label = label, title = title, mimeType = mimeType, isPlay = isPlay)
        }

        private fun handleDomStream(
            url: String,
            label: String,
            title: String,
            mimeType: String,
            isPlay: Boolean
        ) {
            val page = currentPageUrl
            val headers = buildHeaders(emptyMap(), url, page)
            val stream = VideoQualityParser.inspectDomStream(
                url = url,
                rawLabel = label,
                title = title,
                headers = headers,
                mimeType = mimeType.ifBlank { null },
                fromNetwork = false
            ) ?: return

            val sorted = streamCollection.add(stream)
            mainHandler.post {
                _detectedStreams.value = sorted
                if (effectiveAutoNativePlayer && !autoLaunchedForCurrentPage) {
                    scheduleAutoNativeLaunch(title.ifBlank { _uiState.value.title })
                }
            }
        }

        @JavascriptInterface
        fun requestTrustedTap(normX: Float, normY: Float) {
            mainHandler.post {
                if (!effectiveAutoNativePlayer || autoLaunchedForCurrentPage) return@post
                if (normX !in 0.05f..0.95f || normY !in 0.05f..0.95f) return@post
                if (trustedTapCountForPage >= 3) return@post
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastTrustedTapAtMs < 1200L) return@post
                val wv = webView ?: return@post
                if (wv.visibility != View.VISIBLE || wv.width <= 0 || wv.height <= 0) return@post

                trustedTapCountForPage++
                lastTrustedTapAtMs = nowMs

                val tapX = (normX * wv.width).coerceIn(1f, (wv.width - 1).toFloat())
                val tapY = (normY * wv.height).coerceIn(1f, (wv.height - 1).toFloat())
                dispatchTrustedWebTap(wv, tapX, tapY)
            }
        }

        @JavascriptInterface
        fun onPopupBlocked() {
            adBlockEngine.recordManualBlock()
        }
    }

    private fun dispatchTrustedWebTap(wv: WebView, x: Float, y: Float) {
        val downTime = SystemClock.uptimeMillis()
        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                this.pressure = 1f
                this.size = 1f
            }
        )
        val down = MotionEvent.obtain(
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
        wv.dispatchTouchEvent(down)
        down.recycle()

        mainHandler.postDelayed({
            val upTime = SystemClock.uptimeMillis()
            val up = MotionEvent.obtain(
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
            wv.dispatchTouchEvent(up)
            up.recycle()
        }, 45L)
    }

    private fun buildHeaders(
        requestHeaders: Map<String, String>?,
        reqUrl: String,
        pageUrl: String
    ): Map<String, String> {
        val base = LinkedHashMap<String, String>()
        base["User-Agent"] = currentUserAgent
        if (pageUrl.startsWith("http")) {
            base["Referer"] = pageUrl
        }
        val cookie = runCatching {
            val cm = CookieManager.getInstance()
            cm.getCookie(reqUrl)?.takeIf { it.isNotBlank() } ?: cm.getCookie(pageUrl)
        }.getOrNull()
        if (!cookie.isNullOrBlank()) {
            base["Cookie"] = cookie
        }
        val extra = LinkedHashMap<String, String>()
        requestHeaders?.forEach { (k, v) ->
            if (k.equals("User-Agent", true) ||
                k.equals("Referer", true) ||
                k.equals("Origin", true) ||
                k.equals("Authorization", true) ||
                k.equals("Cookie", true)
            ) {
                extra[k] = v
            }
        }
        return VideoQualityParser.mergeHeadersCaseInsensitive(base, extra)
    }

    private fun emptyBlockedResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "utf-8",
        200,
        "OK",
        CORS_HEADERS,
        ByteArrayInputStream(ByteArray(0))
    )

    private fun emptyVastResponse(): WebResourceResponse = WebResourceResponse(
        "application/xml",
        "utf-8",
        200,
        "OK",
        CORS_HEADERS,
        ByteArrayInputStream(EMPTY_VAST_XML)
    )

    companion object {
        const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        private val IGNORED_QUERY_PARAMS = setOf(
            "ref", "from", "source", "t", "time", "autoplay", "fbclid", "gclid"
        )

        private val EMPTY_VAST_XML = """<?xml version="1.0" encoding="UTF-8"?><VAST version="3.0"></VAST>"""
            .toByteArray(Charsets.UTF_8)

        private val CORS_HEADERS = mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Access-Control-Allow-Methods" to "GET, POST, OPTIONS",
            "Cache-Control" to "no-store"
        )
    }
}
