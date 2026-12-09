package com.tubetv.browser.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.widget.FrameLayout
import com.tubetv.browser.BuildConfig
import com.tubetv.browser.adblock.AdBlockEngine
import com.tubetv.browser.player.StreamCollection
import com.tubetv.browser.player.VideoQualityParser
import com.tubetv.browser.player.VideoStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.NavigationDelegate.LoadRequest
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import org.mozilla.geckoview.WebRequestError

data class GeckoUiState(
    val url: String = "",
    val title: String = "",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isFullscreen: Boolean = false,
    val scrollY: Int = 0,
    val uBlockReady: Boolean = false
)

private data class PendingUBlockSync(
    val enabled: Boolean,
    val stockKeys: List<String>,
    val externalUrls: List<String>,
    val customRules: String
)

/**
 * Manages the Mozilla GeckoView runtime, GeckoSession, bundled uBlock Origin extension
 * (native messaging bridge), and the TubeTV stream-detector helper extension.
 */
class TubeGeckoController(
    private val context: Context,
    private val adBlockEngine: AdBlockEngine,
    private val onAutoPlayStream: (List<VideoStream>, String) -> Boolean
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val streamCollection = StreamCollection()

    private val _uiState = MutableStateFlow(GeckoUiState())
    val uiState: StateFlow<GeckoUiState> = _uiState.asStateFlow()

    private val _detectedStreams = MutableStateFlow<List<VideoStream>>(emptyList())
    val detectedStreams: StateFlow<List<VideoStream>> = _detectedStreams.asStateFlow()

    private val _uBlockBlockedStats = MutableStateFlow(0 to 0) // (sessionTotal, pageBlocked)
    val uBlockBlockedStats: StateFlow<Pair<Int, Int>> = _uBlockBlockedStats.asStateFlow()

    private var geckoView: GeckoView? = null
    private var geckoSession: GeckoSession? = null
    private var activeMediaSession: MediaSession? = null

    private var uBlockExt: WebExtension? = null
    private var uBlockPort: WebExtension.Port? = null
    private var helperPort: WebExtension.Port? = null

    private var desiredDesktopMode: Boolean = true
    private var desiredAdBlockEnabled: Boolean = true
    private var desiredAutoNativePlayer: Boolean = true
    private var uBlockCurrentlyEnabled: Boolean = true
    private var uBlockSessionBlocked: Int = 0
    private var uBlockPageBlocked: Int = 0
    private var helperBlockedCount: Int = 0
    private var pendingHelperDomains: List<String> = emptyList()
    private var pendingHelperThirdPartyDomains: List<String> = emptyList()
    private var pendingSync: PendingUBlockSync? = null
    private var nextCmdId = 1
    private var lastAutoLaunchedUrl: String? = null
    private var lastAutoLaunchAtMs: Long = 0L
    private var lastLocationUrl: String? = null
    private var autoLaunchedForCurrentPage: Boolean = false
    private var pendingPlayTitle: String = ""
    private var pendingPlayRequestedAtMs: Long = 0L
    private var autoLaunchRunnable: Runnable? = null

    private val runtime: GeckoRuntime by lazy {
        getOrCreateRuntime(context)
    }

    private val uBlockMessageDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            uBlockPort = port
            port.postMessage(JSONObject().put("cmd", "ack"))
            port.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, p: WebExtension.Port) {
                    val obj = message as? JSONObject ?: return
                    val event = obj.optString("event")
                    if (event == "ready") {
                        _uiState.value = _uiState.value.copy(uBlockReady = true)
                        pendingSync?.let { sync ->
                            sendSyncToPort(port, sync)
                        }
                    } else if (event == "stats") {
                        uBlockSessionBlocked = obj.optInt("blockedTotal", uBlockSessionBlocked)
                        uBlockPageBlocked = obj.optInt("pageBlocked", uBlockPageBlocked)
                        publishBlockStats()
                    } else if (obj.optBoolean("ok", false)) {
                        val res = obj.optJSONObject("result")
                        if (res != null && res.has("blockedTotal")) {
                            uBlockSessionBlocked = res.optInt("blockedTotal", uBlockSessionBlocked)
                            uBlockPageBlocked = res.optInt("pageBlocked", uBlockPageBlocked)
                            publishBlockStats()
                        }
                    }
                }

                override fun onDisconnect(p: WebExtension.Port) {
                    if (uBlockPort === p) {
                        uBlockPort = null
                        _uiState.value = _uiState.value.copy(uBlockReady = false)
                    }
                }
            })
        }
    }

    private val helperMessageDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            helperPort = port
            port.postMessage(JSONObject().put("cmd", "ack"))
            sendHelperAdBlockToPort(port)
            port.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, p: WebExtension.Port) {
                    val obj = message as? JSONObject ?: return
                    when (obj.optString("type")) {
                        "helperReady" -> {
                            p.postMessage(JSONObject().put("cmd", "ack"))
                            sendHelperAdBlockToPort(p)
                        }
                        "helperAdBlocked" -> {
                            helperBlockedCount = obj.optInt("total", helperBlockedCount)
                            publishBlockStats()
                        }
                        "streamFound" -> {
                            val headerMap = HashMap<String, String>()
                            obj.optJSONObject("headers")?.let { hObj ->
                                val keys = hObj.keys()
                                while (keys.hasNext()) {
                                    val k = keys.next()
                                    val v = hObj.optString(k)
                                    if (v.isNotBlank()) headerMap[k] = v
                                }
                            }
                            handleStreamFound(
                                url = obj.optString("url"),
                                label = obj.optString("label"),
                                title = obj.optString("title"),
                                mimeType = obj.optString("mimeType"),
                                contentLength = obj.optLong("contentLength", 0L),
                                isPlay = obj.optBoolean("isPlay", false),
                                fromNetwork = obj.optBoolean("fromNetwork", false),
                                userAgent = obj.optString("userAgent", ""),
                                extraHeaders = headerMap
                            )
                        }
                        "videoPlayStarted" -> {
                            handleVideoPlayStarted(
                                url = obj.optString("url"),
                                title = obj.optString("title")
                            )
                        }
                    }
                }

                override fun onDisconnect(p: WebExtension.Port) {
                    if (helperPort === p) helperPort = null
                }
            })
        }
    }

    private fun publishBlockStats() {
        _uBlockBlockedStats.value = (uBlockSessionBlocked + helperBlockedCount) to uBlockPageBlocked
    }

    init {
        ensureExtensionsInstalled()
    }

    fun getOrCreateGeckoView(): GeckoView {
        geckoView?.let { return it }

        val view = GeckoView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            coverUntilFirstPaint(0xFF0A0D12.toInt())
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val session = getOrCreateSession()
        view.setSession(session)
        geckoView = view
        return view
    }

    fun getOrCreateSession(): GeckoSession {
        geckoSession?.let { return it }
        val session = createSession()
        geckoSession = session
        return session
    }

    private fun createSession(): GeckoSession {
        val settings = GeckoSessionSettings.Builder()
            .userAgentMode(
                if (desiredDesktopMode) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            )
            .viewportMode(
                if (desiredDesktopMode) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            )
            .useTrackingProtection(true)
            .suspendMediaWhenInactive(true)
            .build()

        return GeckoSession(settings).apply {
            setNavigationDelegate(navigationDelegate)
            setProgressDelegate(progressDelegate)
            setContentDelegate(contentDelegate)
            setPermissionDelegate(permissionDelegate)
            setMediaSessionDelegate(mediaSessionDelegate)
            setScrollDelegate(scrollDelegate)
            open(runtime)
            runtime.webExtensionController.setTabActive(this, true)
        }
    }

    private fun ensureExtensionsInstalled() {
        val controller = runtime.webExtensionController
        controller.ensureBuiltIn("resource://android/assets/extensions/ublock/", UBLOCK_EXT_ID)
            .accept({ ext ->
                if (ext == null) return@accept
                uBlockExt = ext
                uBlockCurrentlyEnabled = true
                ext.setMessageDelegate(uBlockMessageDelegate, UBLOCK_NATIVE_APP)
                if (!desiredAdBlockEnabled) {
                    setUBlockExtensionEnabled(false)
                }
            }, { err ->
                Log.e(TAG, "Failed to load uBlock Origin extension", err)
            })

        controller.ensureBuiltIn("resource://android/assets/extensions/tubetv-helper/", HELPER_EXT_ID)
            .accept({ ext ->
                ext?.setMessageDelegate(helperMessageDelegate, HELPER_NATIVE_APP)
            }, { err ->
                Log.e(TAG, "Failed to load TubeTV helper extension", err)
            })
    }

    fun applyChannelOptions(
        desktopMode: Boolean,
        adBlockEnabled: Boolean,
        autoNativePlayer: Boolean
    ) {
        desiredDesktopMode = desktopMode
        desiredAdBlockEnabled = adBlockEnabled
        desiredAutoNativePlayer = autoNativePlayer

        geckoSession?.settings?.let { st ->
            val ua = if (desktopMode) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            val vp = if (desktopMode) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
            else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            if (st.userAgentMode != ua) st.setUserAgentMode(ua)
            if (st.viewportMode != vp) st.setViewportMode(vp)
        }
        setUBlockExtensionEnabled(adBlockEnabled)
    }

    fun syncUBlockConfig(
        enabled: Boolean,
        stockKeys: List<String>,
        externalUrls: List<String>,
        customRules: String
    ) {
        desiredAdBlockEnabled = enabled
        val sync = PendingUBlockSync(enabled, stockKeys, externalUrls, customRules)
        pendingSync = sync
        setUBlockExtensionEnabled(enabled)
        uBlockPort?.let { port ->
            if (_uiState.value.uBlockReady) {
                sendSyncToPort(port, sync)
            }
        }
    }

    fun triggerUBlockUpdate() {
        uBlockPort?.postMessage(
            JSONObject()
                .put("id", nextCmdId++)
                .put("cmd", "updateLists")
        )
    }

    fun syncHelperAdBlock(
        enabled: Boolean,
        domains: List<String>,
        thirdPartyDomains: List<String>
    ) {
        desiredAdBlockEnabled = enabled
        pendingHelperDomains = domains
        pendingHelperThirdPartyDomains = thirdPartyDomains
        helperPort?.let { sendHelperAdBlockToPort(it) }
    }

    private fun sendHelperAdBlockToPort(port: WebExtension.Port) {
        val msg = JSONObject().apply {
            put("cmd", "setAdBlock")
            put("enabled", desiredAdBlockEnabled)
            put("domains", JSONArray(pendingHelperDomains))
            put("thirdPartyDomains", JSONArray(pendingHelperThirdPartyDomains))
        }
        port.postMessage(msg)
    }

    private fun setUBlockExtensionEnabled(enabled: Boolean) {
        val ext = uBlockExt ?: return
        if (uBlockCurrentlyEnabled == enabled) return
        uBlockCurrentlyEnabled = enabled
        val controller = runtime.webExtensionController
        val res = if (enabled) {
            controller.enable(ext, WebExtensionController.EnableSource.USER)
        } else {
            controller.disable(ext, WebExtensionController.EnableSource.USER)
        }
        res.accept({ updated ->
            if (updated != null) {
                uBlockExt = updated
                updated.setMessageDelegate(uBlockMessageDelegate, UBLOCK_NATIVE_APP)
            }
        }, { err ->
            Log.e(TAG, "Failed toggling uBlock Origin", err)
        })
    }

    private fun sendSyncToPort(port: WebExtension.Port, sync: PendingUBlockSync) {
        val msg = JSONObject().apply {
            put("id", nextCmdId++)
            put("cmd", "syncConfig")
            put("enabled", sync.enabled)
            put("stockKeys", JSONArray(sync.stockKeys))
            put("externalUrls", JSONArray(sync.externalUrls))
            put("customRules", sync.customRules)
        }
        port.postMessage(msg)
    }

    fun loadUrl(rawUrl: String) {
        val url = rawUrl.trim()
        if (url.isEmpty()) return
        streamCollection.clear()
        _detectedStreams.value = emptyList()
        lastAutoLaunchedUrl = null
        lastLocationUrl = url
        autoLaunchedForCurrentPage = false
        cancelAutoLaunch()
        getOrCreateSession().loadUri(url)
    }

    fun suppressAutoLaunchForCurrentPage() {
        autoLaunchedForCurrentPage = true
        pendingPlayRequestedAtMs = 0L
        cancelAutoLaunch()
    }

    private fun cancelAutoLaunch() {
        autoLaunchRunnable?.let { mainHandler.removeCallbacks(it) }
        autoLaunchRunnable = null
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
                key.isNotEmpty() &&
                    !key.startsWith("utm_") &&
                    key !in IGNORED_QUERY_PARAMS
            }
            .sorted()
        return if (keptParams.isEmpty()) normalizedBase else "$normalizedBase?${keptParams.joinToString("&")}"
    }

    private fun requestRescanInPage() {
        mainHandler.post {
            helperPort?.postMessage(JSONObject().put("cmd", "rescan"))
        }
    }

    fun setSessionActive(active: Boolean) {
        mainHandler.post {
            geckoSession?.setActive(active)
        }
    }

    fun reload() {
        geckoSession?.reload()
    }

    fun goBack(): Boolean {
        return if (_uiState.value.canGoBack) {
            geckoSession?.goBack()
            true
        } else {
            false
        }
    }

    fun goForward(): Boolean {
        return if (_uiState.value.canGoForward) {
            geckoSession?.goForward()
            true
        } else {
            false
        }
    }

    fun exitFullScreen() {
        geckoSession?.exitFullScreen()
    }

    fun pauseMediaInPage() {
        mainHandler.post {
            activeMediaSession?.pause()
            helperPort?.postMessage(JSONObject().put("cmd", "pauseMedia"))
        }
    }

    fun clearPrivateData() {
        mainHandler.post {
            runtime.storageController.clearData(StorageController.ClearFlags.ALL)
        }
    }

    fun destroy() {
        mainHandler.post {
            geckoView?.releaseSession()
            geckoSession?.close()
            geckoSession = null
            geckoView = null
        }
    }

    private fun handleStreamFound(
        url: String,
        label: String,
        title: String,
        mimeType: String = "",
        contentLength: Long = 0L,
        isPlay: Boolean = false,
        fromNetwork: Boolean = false,
        userAgent: String = "",
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val pageUrl = _uiState.value.url
        val baseHeaders = LinkedHashMap<String, String>().apply {
            put("User-Agent", userAgent.ifBlank { DESKTOP_UA })
            if (pageUrl.startsWith("http")) put("Referer", pageUrl)
        }
        val headers = VideoQualityParser.mergeHeadersCaseInsensitive(baseHeaders, extraHeaders)
        val stream = VideoQualityParser.inspectDomStream(
            url = url,
            rawLabel = label,
            title = title,
            headers = headers,
            mimeType = mimeType,
            fromNetwork = fromNetwork
        ) ?: return

        val sorted = streamCollection.add(stream)

        mainHandler.post {
            _detectedStreams.value = sorted
            if (desiredAutoNativePlayer && !autoLaunchedForCurrentPage) {
                scheduleAutoNativeLaunch(title.ifBlank { pendingPlayTitle })
            }
        }
    }

    private fun handleVideoPlayStarted(url: String, title: String) {
        mainHandler.post {
            if (url.startsWith("http", ignoreCase = true)) {
                handleStreamFound(url, "", title, isPlay = true)
            }
            if (desiredAutoNativePlayer && !autoLaunchedForCurrentPage) {
                scheduleAutoNativeLaunch(title)
            }
        }
    }

    private fun scheduleAutoNativeLaunch(title: String) {
        if (!desiredAutoNativePlayer || autoLaunchedForCurrentPage) return
        if (title.isNotBlank()) pendingPlayTitle = title
        pendingPlayRequestedAtMs = System.currentTimeMillis()

        // Do not reset the timer as additional stream candidates arrive; launch promptly
        // once the short batching window completes.
        if (autoLaunchRunnable != null) return

        val task = Runnable {
            autoLaunchRunnable = null
            val sorted = streamCollection.getSorted()
            if (sorted.isNotEmpty() && desiredAutoNativePlayer && !autoLaunchedForCurrentPage) {
                if (launchBestNativePlayer(sorted, pendingPlayTitle)) {
                    autoLaunchedForCurrentPage = true
                    pendingPlayRequestedAtMs = 0L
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

    private val navigationDelegate = object : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: MutableList<ContentPermission>,
            hasUserGesture: Boolean
        ) {
            val prevKey = normalizePageKey(lastLocationUrl)
            val newKey = normalizePageKey(url)
            if (newKey.isNotEmpty() && newKey != prevKey) {
                lastLocationUrl = url
                autoLaunchedForCurrentPage = false
                streamCollection.clear()
                _detectedStreams.value = emptyList()
                lastAutoLaunchedUrl = null
                cancelAutoLaunch()
                requestRescanInPage()
            } else if (!url.isNullOrBlank()) {
                lastLocationUrl = url
            }
            _uiState.value = _uiState.value.copy(url = url ?: _uiState.value.url)
        }

        override fun onCanGoBack(session: GeckoSession, value: Boolean) {
            _uiState.value = _uiState.value.copy(canGoBack = value)
        }

        override fun onCanGoForward(session: GeckoSession, value: Boolean) {
            _uiState.value = _uiState.value.copy(canGoForward = value)
        }

        override fun onLoadRequest(session: GeckoSession, request: LoadRequest): GeckoResult<AllowOrDeny>? {
            val uri = request.uri
            val lower = uri.lowercase()
            val allowedScheme = lower.startsWith("http://") ||
                lower.startsWith("https://") ||
                lower.startsWith("about:") ||
                lower.startsWith("blob:") ||
                lower.startsWith("data:") ||
                lower.startsWith("moz-extension:")

            if (!allowedScheme) {
                adBlockEngine.recordManualBlock()
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }

            if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                if (request.hasUserGesture && !adBlockEngine.isPopupOrRedirectBlocked(uri, _uiState.value.url)) {
                    mainHandler.post { session.loadUri(uri) }
                } else {
                    adBlockEngine.recordManualBlock()
                }
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }

            return GeckoResult.fromValue(AllowOrDeny.ALLOW)
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            adBlockEngine.recordManualBlock()
            return null
        }

        override fun onLoadError(
            session: GeckoSession,
            uri: String?,
            error: WebRequestError
        ): GeckoResult<String>? {
            return null
        }
    }

    private val progressDelegate = object : GeckoSession.ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            streamCollection.clear()
            _detectedStreams.value = emptyList()
            lastAutoLaunchedUrl = null
            lastLocationUrl = url
            autoLaunchedForCurrentPage = false
            cancelAutoLaunch()
            _uiState.value = _uiState.value.copy(
                url = url,
                isLoading = true,
                progress = 10
            )
        }

        override fun onProgressChange(session: GeckoSession, progress: Int) {
            _uiState.value = _uiState.value.copy(
                progress = progress,
                isLoading = progress in 1..99
            )
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                progress = 100
            )
        }
    }

    private val contentDelegate = object : GeckoSession.ContentDelegate {
        override fun onTitleChange(session: GeckoSession, title: String?) {
            if (!title.isNullOrBlank()) {
                _uiState.value = _uiState.value.copy(title = title)
            }
        }

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            _uiState.value = _uiState.value.copy(isFullscreen = fullScreen)
        }

        override fun onCrash(session: GeckoSession) {
            recreateSession()
        }

        override fun onKill(session: GeckoSession) {
            recreateSession()
        }

        override fun onCloseRequest(session: GeckoSession) {
            if (_uiState.value.canGoBack) session.goBack()
        }
    }

    private val permissionDelegate = object : PermissionDelegate {
        override fun onContentPermissionRequest(
            session: GeckoSession,
            perm: ContentPermission
        ): GeckoResult<Int>? {
            val allow = when (perm.permission) {
                PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS,
                PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
                PermissionDelegate.PERMISSION_STORAGE_ACCESS -> true
                else -> false
            }
            return GeckoResult.fromValue(
                if (allow) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY
            )
        }
    }

    private val mediaSessionDelegate = object : MediaSession.Delegate {
        override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
            activeMediaSession = mediaSession
        }

        override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
            if (activeMediaSession === mediaSession) {
                activeMediaSession = null
            }
        }

        override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
            activeMediaSession = mediaSession
            if (desiredAutoNativePlayer) {
                scheduleAutoNativeLaunch(_uiState.value.title)
            }
        }
    }

    private val scrollDelegate = object : GeckoSession.ScrollDelegate {
        override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
            _uiState.value = _uiState.value.copy(scrollY = scrollY)
        }
    }

    private fun recreateSession() {
        val lastUrl = _uiState.value.url
        geckoView?.releaseSession()
        geckoSession?.close()
        val fresh = createSession()
        geckoSession = fresh
        geckoView?.setSession(fresh)
        if (lastUrl.startsWith("http")) {
            fresh.loadUri(lastUrl)
        }
    }

    companion object {
        private const val TAG = "TubeGecko"
        private const val UBLOCK_EXT_ID = "uBlock0@raymondhill.net"
        private const val HELPER_EXT_ID = "tubetv-helper@tubetv.browser"
        private const val UBLOCK_NATIVE_APP = "tubetv_ublock"
        private const val HELPER_NATIVE_APP = "tubetv_helper"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64; rv:143.0) Gecko/20100101 Firefox/143.0"
        private val IGNORED_QUERY_PARAMS = setOf(
            "ref", "from", "source", "t", "time", "autoplay", "fbclid", "gclid"
        )

        @Volatile
        private var sharedRuntime: GeckoRuntime? = null

        private fun getOrCreateRuntime(context: Context): GeckoRuntime {
            sharedRuntime?.let { return it }
            return synchronized(this) {
                sharedRuntime ?: GeckoRuntime.create(
                    context.applicationContext,
                    GeckoRuntimeSettings.Builder()
                        .doubleTapZoomingEnabled(false)
                        .inputAutoZoomEnabled(false)
                        .loginAutofillEnabled(false)
                        .automaticFontSizeAdjustment(false)
                        .webManifest(false)
                        .consoleOutput(BuildConfig.DEBUG)
                        .build()
                ).also { sharedRuntime = it }
            }
        }
    }
}
