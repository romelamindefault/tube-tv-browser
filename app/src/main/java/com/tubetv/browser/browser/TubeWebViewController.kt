package com.tubetv.browser.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.os.Build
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
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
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
 * Pure Kotlin helper for inspecting WebView back/forward history and computing
 * safe back navigation steps while skipping blank entries and redirect duplicates.
 */
object WebHistoryHelper {

    private val IGNORED_QUERY_PARAMS = setOf(
        "ref", "from", "source", "t", "time", "autoplay", "fbclid", "gclid"
    )

    fun normalizePageKey(url: String?): String {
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

    fun isNavigableHttpUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        if (trimmed.equals("about:blank", ignoreCase = true)) return false
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
    }

    fun findBackSteps(urls: List<String?>, currentIndex: Int): Int {
        if (urls.isEmpty() || currentIndex <= 0 || currentIndex >= urls.size) return 0
        val currentKey = normalizePageKey(urls[currentIndex])
        for (idx in currentIndex - 1 downTo 0) {
            val candidate = urls[idx]
            if (!isNavigableHttpUrl(candidate)) continue
            val candidateKey = normalizePageKey(candidate)
            if (candidateKey.isNotEmpty() && candidateKey == currentKey) continue
            return currentIndex - idx
        }
        return 0
    }
}

/**
 * Manages the Android WebView instance, fast AdBlock request interception,
 * popup/popunder blocking, stream sniffing, and automatic fullscreen handoff to ExoPlayer.
 */
class TubeWebViewController(
    context: Context,
    private val adBlockEngine: AdBlockEngine,
    private val onUserPlayClicked: (String, String) -> Unit = { _, _ -> }
) {
    private val appContext = context.applicationContext
    private val webContext = MutableContextWrapper(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val streamCollection = StreamCollection()

    private val _uiState = MutableStateFlow(WebViewUiState())
    val uiState: StateFlow<WebViewUiState> = _uiState.asStateFlow()

    private val _detectedStreams = MutableStateFlow<List<VideoStream>>(emptyList())
    val detectedStreams: StateFlow<List<VideoStream>> = _detectedStreams.asStateFlow()

    private val _pageGeneration = MutableStateFlow(0)
    val pageGeneration: StateFlow<Int> = _pageGeneration.asStateFlow()

    private val _webViewGeneration = MutableStateFlow(0)
    val webViewGeneration: StateFlow<Int> = _webViewGeneration.asStateFlow()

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
    private var lastPageKey: String = ""
    private var trustedTapCountForPage: Int = 0
    private var lastTrustedTapAtMs: Long = 0L

    @Volatile
    private var pendingClearHistory: Boolean = false

    @Volatile
    private var pendingBackRecoveryUrl: String? = null

    fun attachActivityContext(activityContext: Context) {
        webContext.baseContext = activityContext
    }

    fun detachActivityContext() {
        webContext.baseContext = appContext
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun getOrCreateWebView(): WebView {
        webView?.let { return it }

        val created = WebView(webContext).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(0xFF0A0D12.toInt())
            isFocusable = true
            isFocusableInTouchMode = true

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            }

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

    fun markClearHistoryOnNextLoad() {
        pendingClearHistory = true
    }

    fun loadUrl(rawUrl: String) {
        val url = rawUrl.trim()
        if (url.isEmpty()) return
        currentPageUrl = url
        pendingBackRecoveryUrl = null
        val wv = getOrCreateWebView()
        if (Looper.myLooper() == Looper.getMainLooper()) {
            beginNewPage(url)
            wv.loadUrl(url)
        } else {
            mainHandler.post {
                beginNewPage(url)
                wv.loadUrl(url)
            }
        }
    }

    fun suppressAutoNudgeForCurrentPage() {
        mainHandler.post {
            runCatching {
                webView?.evaluateJavascript(
                    "window.__tubeTvSuppressAuto && window.__tubeTvSuppressAuto();",
                    null
                )
            }
        }
    }

    private fun beginNewPage(url: String, clearWebRescan: Boolean = false) {
        currentPageUrl = url
        lastPageKey = WebHistoryHelper.normalizePageKey(url)
        trustedTapCountForPage = 0
        _pageGeneration.value = _pageGeneration.value + 1
        streamCollection.clear()
        _detectedStreams.value = emptyList()
        adBlockEngine.resetPageBlockedCount()
        if (clearWebRescan) {
            runCatching {
                webView?.evaluateJavascript("window.__tubeTvRescan && window.__tubeTvRescan();", null)
            }
        }
    }

    private fun publishDetectedStream(stream: VideoStream) {
        mainHandler.post {
            val updated = streamCollection.add(stream)
            _detectedStreams.value = updated
        }
    }

    fun setActive(active: Boolean) {
        if (!active) {
            mainHandler.post {
                pauseMediaInPage()
            }
        }
    }

    fun onActivityResume() {
        mainHandler.post {
            runCatching { webView?.onResume() }
        }
    }

    fun onActivityPause() {
        mainHandler.post {
            pauseMediaInPage()
            runCatching { webView?.onPause() }
        }
    }

    fun reload() {
        val url = currentPageUrl.ifBlank { webView?.url.orEmpty() }
        if (url.isNotBlank()) {
            beginNewPage(url)
        } else {
            _pageGeneration.value = _pageGeneration.value + 1
            streamCollection.clear()
            _detectedStreams.value = emptyList()
        }
        runCatching { webView?.reload() }
    }

    fun goBack(): Boolean {
        return runCatching {
            val wv = webView ?: return false
            pauseMediaInPage()
            runCatching { wv.stopLoading() }

            val historyList = runCatching { wv.copyBackForwardList() }.getOrNull()
            val (steps, targetUrl) = if (historyList != null && historyList.size > 0) {
                val urls = (0 until historyList.size).map { idx ->
                    runCatching { historyList.getItemAtIndex(idx)?.url }.getOrNull()
                }
                val computedSteps = WebHistoryHelper.findBackSteps(urls, historyList.currentIndex)
                val destUrl = if (computedSteps > 0) {
                    urls.getOrNull(historyList.currentIndex - computedSteps)
                } else null
                computedSteps to destUrl
            } else {
                val fallbackSteps = if (wv.canGoBack()) 1 else 0
                fallbackSteps to null
            }

            if (steps <= 0) {
                return false
            }

            pendingBackRecoveryUrl = targetUrl
            _pageGeneration.value = _pageGeneration.value + 1
            streamCollection.clear()
            _detectedStreams.value = emptyList()

            if (steps == 1) {
                wv.goBack()
            } else {
                wv.goBackOrForward(-steps)
            }
            true
        }.getOrDefault(false)
    }

    fun goForward(): Boolean {
        return runCatching {
            val wv = webView ?: return false
            if (wv.canGoForward()) {
                wv.goForward()
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    fun exitCustomFullscreen() {
        runCatching { customViewCallback?.onCustomViewHidden() }
        customViewCallback = null
        _uiState.value = _uiState.value.copy(customFullscreenView = null)
    }

    fun pauseMediaInPage() {
        runCatching {
            webView?.evaluateJavascript(
                "document.querySelectorAll('video,audio').forEach(function(m){try{m.classList.remove('__tubetv_auto_fs');m.muted=true;m.pause();}catch(e){}});",
                null
            )
        }
    }

    fun clearPrivateData() {
        mainHandler.post {
            runCatching {
                webView?.apply {
                    clearHistory()
                    clearCache(true)
                    clearFormData()
                }
            }
            runCatching { WebStorage.getInstance().deleteAllData() }
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            }
        }
    }

    fun destroy() {
        runCatching {
            webView?.apply {
                stopLoading()
                removeJavascriptInterface(PageScripts.JS_BRIDGE_NAME)
                (parent as? ViewGroup)?.removeView(this)
                destroy()
            }
        }
        webView = null
        detachActivityContext()
    }

    private fun createWebViewClient(): WebViewClient = object : WebViewClient() {

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            val safeUrl = url ?: return
            beginNewPage(safeUrl)

            _uiState.value = _uiState.value.copy(
                url = safeUrl,
                isLoading = true,
                progress = 10,
                canGoBack = view?.canGoBack() ?: false,
                canGoForward = view?.canGoForward() ?: false
            )
        }

        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            val safeUrl = url ?: return
            currentPageUrl = safeUrl
            val newKey = WebHistoryHelper.normalizePageKey(safeUrl)
            if (newKey.isNotEmpty() && newKey != lastPageKey) {
                beginNewPage(safeUrl, clearWebRescan = true)
            }
            _uiState.value = _uiState.value.copy(
                url = safeUrl,
                canGoBack = view?.canGoBack() ?: false,
                canGoForward = view?.canGoForward() ?: false
            )
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            val safeUrl = url ?: currentPageUrl
            pendingBackRecoveryUrl = null
            if (pendingClearHistory && view != null) {
                pendingClearHistory = false
                runCatching { view.clearHistory() }
            }
            currentPageUrl = safeUrl
            _uiState.value = _uiState.value.copy(
                url = safeUrl,
                title = view?.title ?: _uiState.value.title,
                isLoading = false,
                progress = 100,
                canGoBack = view?.canGoBack() ?: false,
                canGoForward = view?.canGoForward() ?: false
            )

            if (view != null) {
                runCatching { view.evaluateJavascript(PageScripts.TUBE_HELPER_JS, null) }
                runCatching {
                    view.evaluateJavascript(
                        "window.__tubeTvOnPageFinished && window.__tubeTvOnPageFinished();",
                        null
                    )
                }
                if (effectiveAdBlockEnabled) {
                    val css = adBlockEngine.buildCosmeticCss(safeUrl)
                    if (css.isNotEmpty()) {
                        runCatching {
                            view.evaluateJavascript(PageScripts.buildCosmeticCssInjectionJs(css), null)
                        }
                    }
                }
            }
        }

        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val targetUrl = request?.url?.toString() ?: return false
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
            view: WebView?,
            request: WebResourceRequest?
        ): WebResourceResponse? {
            return runCatching {
                val reqUrl = request?.url?.toString() ?: return null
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
                    publishDetectedStream(stream)
                }
                null
            }.getOrNull()
        }

        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            val recoveryUrl = pendingBackRecoveryUrl ?: currentPageUrl
            pendingBackRecoveryUrl = null
            mainHandler.post {
                val deadView = view ?: webView
                if (deadView != null) {
                    runCatching { (deadView.parent as? ViewGroup)?.removeView(deadView) }
                    runCatching { deadView.destroy() }
                }
                if (webView === deadView || deadView == null) {
                    webView = null
                }
                _webViewGeneration.value = _webViewGeneration.value + 1
                if (recoveryUrl.startsWith("http", ignoreCase = true)) {
                    loadUrl(recoveryUrl)
                }
            }
            return true
        }
    }

    private fun createWebChromeClient(): WebChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            _uiState.value = _uiState.value.copy(
                progress = newProgress,
                isLoading = newProgress in 1..99,
                canGoBack = view?.canGoBack() ?: false,
                canGoForward = view?.canGoForward() ?: false
            )
            if (newProgress >= 40 && view != null) {
                runCatching { view.evaluateJavascript(PageScripts.TUBE_HELPER_JS, null) }
            }
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            if (!title.isNullOrBlank()) {
                _uiState.value = _uiState.value.copy(title = title)
            }
        }

        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?
        ): Boolean {
            if (effectiveAdBlockEnabled) {
                adBlockEngine.recordManualBlock()
                return false
            }
            val hitTest = view?.hitTestResult
            val targetUrl = hitTest?.extra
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

        override fun onJsBeforeUnload(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?
        ): Boolean {
            result?.confirm()
            return true
        }

        override fun onJsAlert(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?
        ): Boolean {
            result?.confirm()
            return true
        }

        override fun onJsConfirm(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?
        ): Boolean {
            result?.cancel()
            return true
        }

        override fun onJsPrompt(
            view: WebView?,
            url: String?,
            message: String?,
            defaultValue: String?,
            result: JsPromptResult?
        ): Boolean {
            result?.cancel()
            return true
        }
    }

    private inner class TubeBridge {
        @JavascriptInterface
        fun onStreamFound(url: String?, label: String?, title: String?, isPlay: Boolean) {
            runCatching {
                handleDomStream(
                    url = url ?: return@runCatching,
                    label = label.orEmpty(),
                    title = title.orEmpty(),
                    mimeType = "",
                    isPlay = isPlay
                )
            }
        }

        @JavascriptInterface
        fun onStreamFoundWithMime(
            url: String?,
            label: String?,
            title: String?,
            mimeType: String?,
            isPlay: Boolean
        ) {
            runCatching {
                handleDomStream(
                    url = url ?: return@runCatching,
                    label = label.orEmpty(),
                    title = title.orEmpty(),
                    mimeType = mimeType.orEmpty(),
                    isPlay = isPlay
                )
            }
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

            publishDetectedStream(stream)
        }

        @JavascriptInterface
        fun requestTrustedTap(normX: Float, normY: Float) {
            mainHandler.post {
                runCatching {
                    if (!effectiveAutoNativePlayer) return@post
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
        }

        @JavascriptInterface
        fun onUserPlayClicked(url: String?, title: String?) {
            runCatching {
                val safeUrl = url.orEmpty()
                val safeTitle = title.orEmpty()
                if (safeUrl.startsWith("http", ignoreCase = true)) {
                    handleDomStream(url = safeUrl, label = "", title = safeTitle, mimeType = "", isPlay = true)
                }
                mainHandler.post {
                    onUserPlayClicked.invoke(safeUrl, safeTitle.ifBlank { _uiState.value.title })
                }
            }
        }

        @JavascriptInterface
        fun onPopupBlocked() {
            runCatching { adBlockEngine.recordManualBlock() }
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
            runCatching {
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
            }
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

        private val EMPTY_VAST_XML = """<?xml version="1.0" encoding="UTF-8"?><VAST version="3.0"></VAST>"""
            .toByteArray(Charsets.UTF_8)

        private val CORS_HEADERS = mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Access-Control-Allow-Methods" to "GET, POST, OPTIONS",
            "Cache-Control" to "no-store"
        )
    }
}
