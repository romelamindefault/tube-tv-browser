package com.tubetv.browser.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tubetv.browser.adblock.AdBlockEngine
import com.tubetv.browser.adblock.AdBlockStats
import com.tubetv.browser.adblock.FilterListRepository
import com.tubetv.browser.adblock.FilterListSubscription
import com.tubetv.browser.browser.GeckoUiState
import com.tubetv.browser.browser.TubeGeckoController
import com.tubetv.browser.browser.VirtualCursorController
import com.tubetv.browser.browser.VirtualCursorState
import com.tubetv.browser.data.AppSettings
import com.tubetv.browser.data.Channel
import com.tubetv.browser.data.ChannelCatalogHelper
import com.tubetv.browser.data.ChannelRepository
import com.tubetv.browser.data.SettingsRepository
import com.tubetv.browser.player.PlayerSession
import com.tubetv.browser.player.VideoStream
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoView

sealed interface ActiveModal {
    data object None : ActiveModal
    data object AdBlock : ActiveModal
    data object UrlInput : ActiveModal
    data object Settings : ActiveModal
    data class ChannelEditor(val existing: Channel?) : ActiveModal
    data object ImportChannels : ActiveModal
}

data class ChannelBannerState(
    val channelNumber: Int,
    val channel: Channel
)

class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    val adBlockEngine = AdBlockEngine()
    val filterListRepository = FilterListRepository(application, adBlockEngine)
    val channelRepository = ChannelRepository(application)
    val settingsRepository = SettingsRepository(application)

    val geckoController = TubeGeckoController(
        context = application,
        adBlockEngine = adBlockEngine,
        onAutoPlayStream = { streams, pageTitle ->
            if (_isHomeScreen.value) {
                false
            } else {
                launchPlayerFromStreams(streams, pageTitle)
                true
            }
        }
    )

    val cursorController = VirtualCursorController(
        scope = viewModelScope,
        onTopBarTrigger = { showTopBar() },
        onPlayHotspotTrigger = { openStreamInNativePlayer() }
    )

    val channels: StateFlow<List<Channel>> = channelRepository.channels
    val settings: StateFlow<AppSettings> = settingsRepository.settings
    val subscriptions: StateFlow<List<FilterListSubscription>> = filterListRepository.subscriptions
    val customRules: StateFlow<List<String>> = filterListRepository.customRules
    val isFilterBusy: StateFlow<Boolean> = filterListRepository.isBusy
    val webUiState: StateFlow<GeckoUiState> = geckoController.uiState
    val detectedStreams: StateFlow<List<VideoStream>> = geckoController.detectedStreams
    val cursorState: StateFlow<VirtualCursorState> = cursorController.state

    val adBlockStats: StateFlow<AdBlockStats> = combine(
        adBlockEngine.stats,
        geckoController.uBlockBlockedStats
    ) { engineStats, uboStats ->
        AdBlockStats(
            sessionBlocked = maxOf(engineStats.sessionBlocked, uboStats.first),
            pageBlocked = maxOf(engineStats.pageBlocked, uboStats.second),
            totalRules = engineStats.totalRules
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AdBlockStats())

    private val _isHomeScreen = MutableStateFlow(true)
    val isHomeScreen: StateFlow<Boolean> = _isHomeScreen.asStateFlow()

    private val _activeChannel = MutableStateFlow<Channel?>(null)
    val activeChannel: StateFlow<Channel?> = _activeChannel.asStateFlow()

    private val _channelDrawerOpen = MutableStateFlow(false)
    val channelDrawerOpen: StateFlow<Boolean> = _channelDrawerOpen.asStateFlow()

    private val _topBarVisible = MutableStateFlow(false)
    val topBarVisible: StateFlow<Boolean> = _topBarVisible.asStateFlow()

    private val _cursorModeEnabled = MutableStateFlow(settings.value.defaultCursorMode)
    val cursorModeEnabled: StateFlow<Boolean> = _cursorModeEnabled.asStateFlow()

    private val _activeModal = MutableStateFlow<ActiveModal>(ActiveModal.None)
    val activeModal: StateFlow<ActiveModal> = _activeModal.asStateFlow()

    private val _playerSession = MutableStateFlow<PlayerSession?>(null)
    val playerSession: StateFlow<PlayerSession?> = _playerSession.asStateFlow()

    private val _channelBanner = MutableStateFlow<ChannelBannerState?>(null)
    val channelBanner: StateFlow<ChannelBannerState?> = _channelBanner.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private var bannerJob: Job? = null
    private var topBarHideJob: Job? = null
    private var toastJob: Job? = null
    private var playerLaunchedAtMs: Long = 0L
    private var userManuallyPickedQuality: Boolean = false

    init {
        applyEffectiveOptions(null, settings.value)
        viewModelScope.launch {
            filterListRepository.initialize()
            channelRepository.initialize()
            syncUBlockToGecko()
        }
        viewModelScope.launch {
            detectedStreams.collect { streams ->
                val current = _playerSession.value ?: return@collect
                if (streams.isEmpty()) return@collect
                val best = streams.first()
                val withinUpgradeWindow = (System.currentTimeMillis() - playerLaunchedAtMs) <= 4000L
                val enrichedSameUrl = best.url == current.primaryStream.url &&
                    best.fromNetwork &&
                    (!current.primaryStream.fromNetwork || best.headers.size > current.primaryStream.headers.size)
                val shouldUpgradePrimary = withinUpgradeWindow &&
                    !userManuallyPickedQuality &&
                    settings.value.defaultHighestQuality &&
                    (
                        enrichedSameUrl ||
                            (
                                best.url != current.primaryStream.url && (
                                    (best.fromNetwork && !current.primaryStream.fromNetwork) ||
                                    (best.isAdaptive && !current.primaryStream.isAdaptive) ||
                                    (best.isAdaptive && best.heightPx == 0 && current.primaryStream.heightPx > 0) ||
                                    (best.heightPx > current.primaryStream.heightPx)
                                )
                            )
                    )
                _playerSession.value = current.copy(
                    primaryStream = if (shouldUpgradePrimary) best else current.primaryStream,
                    variantStreams = streams
                )
            }
        }
    }

    fun getOrCreateGeckoView(): GeckoView = geckoController.getOrCreateGeckoView()

    fun openHomeScreen() {
        cursorController.clearHeldKeys()
        _playerSession.value = null
        _channelDrawerOpen.value = false
        hideTopBar()
        geckoController.pauseMediaInPage()
        _isHomeScreen.value = true
    }

    fun selectChannel(channel: Channel) {
        _isHomeScreen.value = false
        _activeChannel.value = channel
        _channelDrawerOpen.value = false
        _playerSession.value = null
        hideTopBar()
        applyEffectiveOptions(channel, settings.value)
        geckoController.loadUrl(channel.url)
        showChannelBanner(channel)
    }

    fun zapNextChannel() {
        val next = channelRepository.nextChannel(_activeChannel.value?.id) ?: return
        selectChannel(next)
    }

    fun zapPrevChannel() {
        val prev = channelRepository.prevChannel(_activeChannel.value?.id) ?: return
        selectChannel(prev)
    }

    fun loadCustomUrl(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return
        val target = if (!trimmed.contains(' ') && (trimmed.contains('.') || trimmed.startsWith("http", true))) {
            ChannelCatalogHelper.normalizeChannelUrl(trimmed)
        } else {
            val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
            "https://duckduckgo.com/?q=$encoded"
        }
        _isHomeScreen.value = false
        _activeModal.value = ActiveModal.None
        _playerSession.value = null
        hideTopBar()
        applyEffectiveOptions(null, settings.value)
        geckoController.loadUrl(target)
    }

    fun openStreamInNativePlayer() {
        val streams = detectedStreams.value
        if (streams.isEmpty()) {
            showToast("No direct stream found; GeckoView handles MSE playback natively")
            return
        }
        geckoController.pauseMediaInPage()
        launchPlayerFromStreams(streams, webUiState.value.title)
    }

    private fun launchPlayerFromStreams(streams: List<VideoStream>, title: String) {
        val primary = streams.firstOrNull() ?: return
        hideTopBar()
        cursorController.clearHeldKeys()
        _channelDrawerOpen.value = false
        playerLaunchedAtMs = System.currentTimeMillis()
        userManuallyPickedQuality = false
        _playerSession.value = PlayerSession(
            title = primary.title ?: title.ifBlank { _activeChannel.value?.name ?: "Video" },
            primaryStream = primary,
            variantStreams = streams,
            defaultHighestQuality = settings.value.defaultHighestQuality
        )
    }

    fun markManualQualitySelected() {
        userManuallyPickedQuality = true
    }

    fun closeNativePlayerAndGoBack() {
        _playerSession.value = null
        geckoController.pauseMediaInPage()
        if (geckoController.uiState.value.canGoBack) {
            geckoController.goBack()
        } else {
            geckoController.suppressAutoLaunchForCurrentPage()
        }
    }

    fun closeNativePlayerStayOnPage() {
        geckoController.suppressAutoLaunchForCurrentPage()
        _playerSession.value = null
    }

    fun showTopBar() {
        _topBarVisible.value = true
        cursorController.clearHeldKeys()
        scheduleTopBarAutoHide()
    }

    fun hideTopBar() {
        topBarHideJob?.cancel()
        _topBarVisible.value = false
    }

    fun touchTopBar() {
        if (_topBarVisible.value) {
            scheduleTopBarAutoHide()
        }
    }

    private fun scheduleTopBarAutoHide() {
        topBarHideJob?.cancel()
        topBarHideJob = viewModelScope.launch {
            delay(8000L)
            if (_activeModal.value == ActiveModal.None && !_channelDrawerOpen.value && _playerSession.value == null) {
                _topBarVisible.value = false
            }
        }
    }

    fun toggleChannelDrawer(open: Boolean? = null) {
        val next = open ?: !_channelDrawerOpen.value
        _channelDrawerOpen.value = next
        if (next) {
            cursorController.clearHeldKeys()
            _topBarVisible.value = false
        }
    }

    fun toggleCursorMode() {
        val next = !_cursorModeEnabled.value
        _cursorModeEnabled.value = next
        cursorController.clearHeldKeys()
        showToast(if (next) "Mouse Cursor Mode: D-pad moves pointer" else "Focus Mode: D-pad jumps web links")
    }

    fun openModal(modal: ActiveModal) {
        cursorController.clearHeldKeys()
        _channelDrawerOpen.value = false
        _activeModal.value = modal
    }

    fun closeModal() {
        _activeModal.value = ActiveModal.None
    }

    fun saveChannel(channel: Channel, isNew: Boolean) {
        viewModelScope.launch {
            if (isNew) {
                channelRepository.addChannel(channel)
            } else {
                channelRepository.updateChannel(channel)
                if (_activeChannel.value?.id == channel.id) {
                    _activeChannel.value = channel
                    applyEffectiveOptions(channel, settings.value)
                }
            }
            _activeModal.value = ActiveModal.None
            showToast("Saved channel: ${channel.name}")
        }
    }

    fun deleteChannel(id: String) {
        viewModelScope.launch {
            channelRepository.deleteChannel(id)
            if (_activeChannel.value?.id == id) {
                channels.value.firstOrNull()?.let { selectChannel(it) }
            }
        }
    }

    fun moveChannel(fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            channelRepository.moveChannel(fromIndex, toIndex)
        }
    }

    fun importChannelsFromText(rawText: String, replaceExisting: Boolean) {
        val parsed = ChannelCatalogHelper.parseBulkImport(rawText, channels.value.size)
        if (parsed.isEmpty()) {
            showToast("No valid URLs found in input")
            return
        }
        viewModelScope.launch {
            channelRepository.importChannels(parsed, replaceExisting)
            _activeModal.value = ActiveModal.None
            showToast("Imported ${parsed.size} channels")
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settingsRepository.update(transform)
        applyEffectiveOptions(_activeChannel.value, settings.value)
        syncUBlockToGecko()
    }

    fun toggleFilterSubscription(id: String, enabled: Boolean) {
        viewModelScope.launch {
            filterListRepository.toggleSubscription(id, enabled)
            syncUBlockToGecko()
        }
    }

    fun addFilterSubscription(name: String, url: String) {
        viewModelScope.launch {
            val res = filterListRepository.addSubscription(name, url)
            res.onSuccess { sub ->
                syncUBlockToGecko()
                showToast("Added filter list: ${sub.name}")
            }.onFailure { err ->
                showToast("Failed: ${err.message}")
            }
        }
    }

    fun refreshFilterSubscription(id: String) {
        viewModelScope.launch {
            val res = filterListRepository.updateSubscription(id)
            res.onSuccess { count ->
                syncUBlockToGecko()
                showToast("Updated list ($count rules)")
            }.onFailure { err ->
                showToast("Update failed: ${err.message}")
            }
        }
    }

    fun refreshAllFilters() {
        viewModelScope.launch {
            filterListRepository.updateAllEnabled()
            geckoController.triggerUBlockUpdate()
            syncUBlockToGecko()
            showToast("uBlock Origin filter lists updated")
        }
    }

    fun removeFilterSubscription(id: String) {
        viewModelScope.launch {
            filterListRepository.removeSubscription(id)
            syncUBlockToGecko()
        }
    }

    fun addCustomAdRule(rule: String) {
        viewModelScope.launch {
            filterListRepository.addCustomRule(rule)
            syncUBlockToGecko()
            showToast("Added rule: ${rule.trim()}")
        }
    }

    fun removeCustomAdRule(rule: String) {
        viewModelScope.launch {
            filterListRepository.removeCustomRule(rule)
            syncUBlockToGecko()
        }
    }

    fun clearPrivateDataNow() {
        geckoController.clearPrivateData()
        showToast("Cleared cookies, cache, and history")
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(2800L)
            _toastMessage.value = null
        }
    }

    private fun syncUBlockToGecko() {
        val effectiveAdBlock = settings.value.adBlockGlobalEnabled &&
            (_activeChannel.value?.adBlockEnabled ?: true)
        val (stockKeys, externalUrls, customFilters) = filterListRepository.buildUBlockSyncPayload()
        geckoController.syncUBlockConfig(
            enabled = effectiveAdBlock,
            stockKeys = stockKeys,
            externalUrls = externalUrls,
            customRules = customFilters
        )
        val (blockedDomains, thirdPartyDomains) = filterListRepository.buildHelperBlocklists()
        geckoController.syncHelperAdBlock(
            enabled = effectiveAdBlock,
            domains = blockedDomains,
            thirdPartyDomains = thirdPartyDomains
        )
    }

    private fun showChannelBanner(channel: Channel) {
        val number = (channels.value.indexOfFirst { it.id == channel.id } + 1).coerceAtLeast(1)
        _channelBanner.value = ChannelBannerState(number, channel)
        bannerJob?.cancel()
        bannerJob = viewModelScope.launch {
            delay(2600L)
            _channelBanner.value = null
        }
    }

    private fun applyEffectiveOptions(channel: Channel?, appSettings: AppSettings) {
        val desktop = channel?.desktopMode ?: true
        val adBlock = appSettings.adBlockGlobalEnabled && (channel?.adBlockEnabled ?: true)
        val autoNative = appSettings.autoNativePlayer && (channel?.autoNativePlayer ?: true)
        geckoController.applyChannelOptions(
            desktopMode = desktop,
            adBlockEnabled = adBlock,
            autoNativePlayer = autoNative
        )
    }

    override fun onCleared() {
        if (settings.value.clearDataOnExit) {
            geckoController.clearPrivateData()
        }
        geckoController.destroy()
        super.onCleared()
    }
}
