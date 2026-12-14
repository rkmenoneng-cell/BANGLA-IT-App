package com.example.ui.webview

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FetchConfigResult
import com.example.data.RemoteConfigRepository
import com.example.model.AdminPanelProfile
import com.example.model.CapturedLocationData
import com.example.model.EmergencyAlertConfig
import com.example.model.NativeToolAction
import com.example.model.RemoteAppConfig
import com.example.model.TabViewStyle
import com.example.security.UrlValidator
import com.example.services.EmergencyAlertManager
import com.example.services.LocationCaptureResult
import com.example.services.LocationCollector
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

sealed class SyncBannerState {
    data object Idle : SyncBannerState()
    data object Syncing : SyncBannerState()
    data class Success(val message: String) : SyncBannerState()
    data class Error(val message: String) : SyncBannerState()
}

data class EndpointTestResult(
    val isTesting: Boolean = false,
    val success: Boolean? = null,
    val summary: String = "",
    val previewConfig: RemoteAppConfig? = null,
    val rawJson: String = "",
    val latencyMs: Long = 0L
)

data class WebPulseUiState(
    val isBooting: Boolean = true,
    val isRebootingOverlay: Boolean = false,
    val showStudio: Boolean = false,
    val activeToolAction: String? = null,
    val rebootNonce: Int = 1,
    val activePanelId: String = "",
    val remoteEndpointUrl: String = "",
    val apiKey: String = "",
    val tenantId: String = "",
    val autoSyncOnLaunch: Boolean = true,
    val lastSyncEpochMillis: Long = 0L,
    val activeConfig: RemoteAppConfig = RemoteAppConfig.defaultConfig(),
    val adminPanels: List<AdminPanelProfile> = emptyList(),
    val currentUrl: String = RemoteAppConfig.defaultConfig().baseUrl,
    val currentPageTitle: String = "",
    val selectedTabIndex: Int = 0,
    val gridOpenedTabIndex: Int? = null,
    val syncBanner: SyncBannerState = SyncBannerState.Idle,
    val snackbarMessage: String? = null,
    val endpointTest: EndpointTestResult = EndpointTestResult(),
    val activeEmergencyPopup: EmergencyAlertConfig? = null,
    val unreadNotificationCount: Int = 0,
    val locationSharingEnabled: Boolean = false,
    val isCapturingLocation: Boolean = false,
    val lastCapturedLocation: CapturedLocationData? = null
)

class WebPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = RemoteConfigRepository(application.applicationContext)
    private val alertManager = EmergencyAlertManager(application.applicationContext)
    private val locationCollector = LocationCollector(application.applicationContext)

    private val _uiState = MutableStateFlow(WebPulseUiState())
    val uiState: StateFlow<WebPulseUiState> = _uiState.asStateFlow()

    private var pollingJob: Job? = null
    private var lastSpokenEmergencyId: String = ""
    private var dismissedEmergencyId: String = ""
    private var readNotificationIds: Set<String> = emptySet()

    init {
        bootstrapApp()
    }

    override fun onCleared() {
        super.onCleared()
        pollingJob?.cancel()
        alertManager.shutdown()
    }

    private fun bootstrapApp() {
        viewModelScope.launch {
            val stored = repository.getCurrentSettings()
            val initialConfig = stored.activeConfig
            lastSpokenEmergencyId = stored.lastSpokenEmergencyId
            dismissedEmergencyId = stored.dismissedEmergencyId
            readNotificationIds = stored.readNotificationIds

            val initialUrl = initialConfig.navigation.bottomTabs.firstOrNull()?.url
                ?: initialConfig.baseUrl

            _uiState.update {
                it.copy(
                    isBooting = initialConfig.splash.enabled,
                    activePanelId = stored.activePanelId,
                    remoteEndpointUrl = stored.remoteEndpointUrl,
                    apiKey = stored.apiKey,
                    tenantId = stored.tenantId,
                    autoSyncOnLaunch = stored.autoSyncOnLaunch,
                    lastSyncEpochMillis = stored.lastSyncEpochMillis,
                    activeConfig = initialConfig,
                    adminPanels = stored.adminPanels,
                    currentUrl = initialUrl,
                    selectedTabIndex = 0,
                    gridOpenedTabIndex = null,
                    locationSharingEnabled = stored.locationSharingEnabled,
                    lastCapturedLocation = stored.lastCapturedLocation
                )
            }

            evaluateRemoteAlerts(initialConfig, isInitialBoot = true)

            val bootStartMs = System.currentTimeMillis()
            if (stored.remoteEndpointUrl.isNotBlank() && stored.autoSyncOnLaunch) {
                val bootFetch = withTimeoutOrNull(2500L) {
                    repository.fetchRemoteConfig(
                        endpointUrl = stored.remoteEndpointUrl,
                        apiKey = stored.apiKey,
                        tenantId = stored.tenantId
                    )
                }
                if (bootFetch is FetchConfigResult.Success) {
                    val now = System.currentTimeMillis()
                    val updatedPanels = updatePanelMetadataInList(
                        panels = stored.adminPanels,
                        panelId = stored.activePanelId,
                        config = bootFetch.config,
                        syncedMillis = now
                    )
                    repository.saveActiveConfigAndPanels(bootFetch.config, updatedPanels, now)
                    val syncedUrl = bootFetch.config.navigation.bottomTabs.firstOrNull()?.url
                        ?: bootFetch.config.baseUrl
                    _uiState.update {
                        it.copy(
                            activeConfig = bootFetch.config,
                            adminPanels = updatedPanels,
                            lastSyncEpochMillis = now,
                            currentUrl = syncedUrl,
                            currentPageTitle = bootFetch.config.appName,
                            syncBanner = SyncBannerState.Success("Synced v${bootFetch.config.configVersion}")
                        )
                    }
                    evaluateRemoteAlerts(bootFetch.config, isInitialBoot = false)
                }
            }

            if (initialConfig.splash.enabled) {
                val elapsed = System.currentTimeMillis() - bootStartMs
                val remaining = (initialConfig.splash.durationMs.coerceIn(350L, 1200L) - elapsed).coerceAtLeast(0L)
                if (remaining > 0L) delay(remaining)
            }
            _uiState.update { it.copy(isBooting = false) }
            restartAutoSyncPolling()
        }
    }

    private fun restartAutoSyncPolling() {
        pollingJob?.cancel()
        val state = _uiState.value
        val intervalSec = state.activeConfig.autoSyncSeconds
        if (state.remoteEndpointUrl.isBlank() || intervalSec < 15) return

        pollingJob = viewModelScope.launch {
            while (isActive) {
                delay(intervalSec * 1000L)
                val latestState = _uiState.value
                if (latestState.remoteEndpointUrl.isNotBlank()) {
                    val result = repository.fetchRemoteConfig(
                        endpointUrl = latestState.remoteEndpointUrl,
                        apiKey = latestState.apiKey,
                        tenantId = latestState.tenantId
                    )
                    if (result is FetchConfigResult.Success) {
                        val now = System.currentTimeMillis()
                        if (result.config != latestState.activeConfig) {
                            val updatedPanels = updatePanelMetadataInList(
                                panels = latestState.adminPanels,
                                panelId = latestState.activePanelId,
                                config = result.config,
                                syncedMillis = now
                            )
                            repository.saveActiveConfigAndPanels(result.config, updatedPanels, now)
                            applyConfigAndRebootInternal(
                                config = result.config,
                                adminPanels = updatedPanels,
                                lastSyncMillis = now,
                                notice = "Auto-updated from Admin Panel (v${result.config.configVersion})",
                                showSplash = false
                            )
                        } else {
                            evaluateRemoteAlerts(result.config, isInitialBoot = false)
                        }
                    }
                }
            }
        }
    }

    private suspend fun evaluateRemoteAlerts(config: RemoteAppConfig, isInitialBoot: Boolean) {
        // 1. Evaluate unread notifications count & post urgent OS notices
        val unreadItems = config.notifications.filter { it.id.isNotBlank() && it.id !in readNotificationIds }
        _uiState.update { it.copy(unreadNotificationCount = unreadItems.size) }

        if (!isInitialBoot) {
            unreadItems.filter { it.isUrgent }.take(2).forEach { urgentItem ->
                alertManager.postUrgentNoticeNotification(urgentItem)
            }
        }

        // 2. Evaluate Emergency Alert: Voice speaks strictly ONCE per unique alert ID, Popup + Notification stay persistent!
        val emergency = config.emergencyAlert
        if (emergency.enabled && emergency.id.isNotBlank() && emergency.id != dismissedEmergencyId) {
            _uiState.update { it.copy(activeEmergencyPopup = emergency) }
            alertManager.postPersistentEmergencyNotification(emergency)

            if (emergency.id != lastSpokenEmergencyId) {
                lastSpokenEmergencyId = emergency.id
                repository.markEmergencySpoken(emergency.id)
                val speech = emergency.voiceText.ifBlank { "${emergency.title}. ${emergency.message}" }
                alertManager.speakAnnouncement(speech, emergency.voiceLanguage)
            }
        } else if (!emergency.enabled) {
            alertManager.cancelEmergencyNotification()
            _uiState.update { it.copy(activeEmergencyPopup = null) }
        }
    }

    fun replayEmergencyVoice() {
        val alert = _uiState.value.activeEmergencyPopup ?: return
        val speech = alert.voiceText.ifBlank { "${alert.title}. ${alert.message}" }
        alertManager.speakAnnouncement(speech, alert.voiceLanguage)
    }

    fun acknowledgeEmergencyAlert() {
        val alert = _uiState.value.activeEmergencyPopup ?: return
        alertManager.stopVoice()
        alertManager.cancelEmergencyNotification()
        viewModelScope.launch {
            if (alert.id.isNotBlank()) {
                dismissedEmergencyId = alert.id
                repository.markEmergencyDismissed(alert.id)
            }
            _uiState.update { it.copy(activeEmergencyPopup = null) }
        }
    }

    fun triggerDemoEmergencyAlert() {
        val timestamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val demoAlert = EmergencyAlertConfig(
            id = "demo_emg_${System.currentTimeMillis()}",
            enabled = true,
            title = "Bangla IT Emergency Notice",
            message = "Upstream fiber maintenance alert test. The voice alert speaks once while this popup and the background notification stay pinned until you acknowledge.",
            voiceText = "Emergency alert from Bangla IT. Upstream fiber maintenance notice. Please check the alert popup on your screen.",
            voiceLanguage = "en-US",
            actionUrl = "https://banglait.net/#contact",
            actionLabel = "Contact Support",
            updatedAt = timestamp
        )
        viewModelScope.launch {
            lastSpokenEmergencyId = demoAlert.id
            _uiState.update { it.copy(activeEmergencyPopup = demoAlert) }
            alertManager.postPersistentEmergencyNotification(demoAlert)
            alertManager.speakAnnouncement(demoAlert.voiceText, demoAlert.voiceLanguage)
        }
    }

    fun openTool(toolAction: String) {
        _uiState.update { it.copy(activeToolAction = toolAction, showStudio = false) }
        if (toolAction == NativeToolAction.NOTIFICATIONS) {
            markAllNotificationsRead()
        }
    }

    fun closeTool() {
        _uiState.update { it.copy(activeToolAction = null) }
    }

    private fun markAllNotificationsRead() {
        val ids = _uiState.value.activeConfig.notifications.mapNotNull { it.id.ifBlank { null } }.toSet()
        if (ids.isEmpty()) return
        readNotificationIds = readNotificationIds + ids
        _uiState.update { it.copy(unreadNotificationCount = 0) }
        viewModelScope.launch {
            repository.markNotificationsRead(ids)
        }
    }

    fun toggleLocationSharing(enabled: Boolean) {
        viewModelScope.launch {
            repository.saveLocationSharingEnabled(enabled)
            _uiState.update { it.copy(locationSharingEnabled = enabled) }
        }
    }

    fun captureCurrentLocationNow() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCapturingLocation = true) }
            when (val result = locationCollector.captureCurrentLocation()) {
                is LocationCaptureResult.Success -> {
                    var savedData = result.data
                    val reportUrl = _uiState.value.activeConfig.locationConfig.reportUrl
                    var statusMsg = "Location captured (${String.format(Locale.US, "%.4f", savedData.latitude)}, ${String.format(Locale.US, "%.4f", savedData.longitude)})"

                    if (_uiState.value.locationSharingEnabled && reportUrl.isNotBlank()) {
                        val uploadRes = locationCollector.uploadLocationToPanel(
                            reportUrl = reportUrl,
                            apiKey = _uiState.value.apiKey,
                            panelId = _uiState.value.activeConfig.panelId,
                            location = savedData
                        )
                        if (uploadRes.isSuccess) {
                            savedData = savedData.copy(lastUploadedAtMillis = System.currentTimeMillis())
                            statusMsg = uploadRes.getOrNull() ?: statusMsg
                        }
                    }

                    repository.saveCapturedLocation(savedData)
                    _uiState.update {
                        it.copy(
                            isCapturingLocation = false,
                            lastCapturedLocation = savedData,
                            snackbarMessage = statusMsg
                        )
                    }
                }
                is LocationCaptureResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isCapturingLocation = false,
                            snackbarMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun uploadLastLocationToPanel() {
        val loc = _uiState.value.lastCapturedLocation ?: return
        val reportUrl = _uiState.value.activeConfig.locationConfig.reportUrl
        viewModelScope.launch {
            _uiState.update { it.copy(isCapturingLocation = true) }
            val result = locationCollector.uploadLocationToPanel(
                reportUrl = reportUrl,
                apiKey = _uiState.value.apiKey,
                panelId = _uiState.value.activeConfig.panelId,
                location = loc
            )
            result.fold(
                onSuccess = { msg ->
                    val updated = loc.copy(lastUploadedAtMillis = System.currentTimeMillis())
                    repository.saveCapturedLocation(updated)
                    _uiState.update {
                        it.copy(
                            isCapturingLocation = false,
                            lastCapturedLocation = updated,
                            snackbarMessage = msg
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isCapturingLocation = false,
                            snackbarMessage = err.localizedMessage ?: "Location upload failed"
                        )
                    }
                }
            )
        }
    }

    fun syncFromRemoteServer(
        showRebootSplash: Boolean = true,
        silentOnNoChange: Boolean = false
    ) {
        val current = _uiState.value
        if (current.remoteEndpointUrl.isBlank()) {
            if (!silentOnNoChange) {
                _uiState.update {
                    it.copy(
                        snackbarMessage = "No Admin Panel connected yet. Open Admin Panel Hub to connect your PHP hosting URL."
                    )
                }
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(syncBanner = SyncBannerState.Syncing) }
            val result = repository.fetchRemoteConfig(
                endpointUrl = current.remoteEndpointUrl,
                apiKey = current.apiKey,
                tenantId = current.tenantId
            )
            when (result) {
                is FetchConfigResult.Success -> {
                    val now = System.currentTimeMillis()
                    val changed = result.config != current.activeConfig
                    val updatedPanels = updatePanelMetadataInList(
                        panels = current.adminPanels,
                        panelId = current.activePanelId,
                        config = result.config,
                        syncedMillis = now
                    )
                    repository.saveActiveConfigAndPanels(result.config, updatedPanels, now)
                    if (changed || showRebootSplash) {
                        applyConfigAndRebootInternal(
                            config = result.config,
                            adminPanels = updatedPanels,
                            lastSyncMillis = now,
                            notice = "Synced ${result.config.appName} v${result.config.configVersion} (${result.latencyMs}ms)",
                            showSplash = showRebootSplash
                        )
                    } else {
                        evaluateRemoteAlerts(result.config, isInitialBoot = false)
                        _uiState.update {
                            it.copy(
                                adminPanels = updatedPanels,
                                lastSyncEpochMillis = now,
                                syncBanner = SyncBannerState.Success("Up to date (v${result.config.configVersion})")
                            )
                        }
                    }
                    restartAutoSyncPolling()
                }
                is FetchConfigResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            syncBanner = SyncBannerState.Error(result.message),
                            snackbarMessage = if (silentOnNoChange) null else result.message
                        )
                    }
                }
            }
        }
    }

    fun testRemoteEndpoint(endpointUrl: String, apiKey: String, tenantId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(endpointTest = EndpointTestResult(isTesting = true)) }
            when (val result = repository.fetchRemoteConfig(endpointUrl, apiKey, tenantId)) {
                is FetchConfigResult.Success -> {
                    val cfg = result.config
                    val viewLabel = TabViewStyle.displayLabel(cfg.navigation.resolvedTabViewStyle())
                    _uiState.update {
                        it.copy(
                            endpointTest = EndpointTestResult(
                                isTesting = false,
                                success = true,
                                summary = "HTTP ${result.httpCode} • ${result.latencyMs}ms • ${cfg.appName} v${cfg.configVersion} • ${cfg.navigation.bottomTabs.size} tabs ($viewLabel)",
                                previewConfig = cfg,
                                rawJson = result.rawJson,
                                latencyMs = result.latencyMs
                            )
                        )
                    }
                }
                is FetchConfigResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            endpointTest = EndpointTestResult(
                                isTesting = false,
                                success = false,
                                summary = result.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun addAndActivateAdminPanel(
        panelName: String,
        endpointUrl: String,
        apiKey: String,
        tenantId: String
    ) {
        val trimmedEndpoint = endpointUrl.trim()
        if (trimmedEndpoint.isBlank()) {
            _uiState.update { it.copy(snackbarMessage = "Please enter your PHP Admin Panel config URL") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(endpointTest = EndpointTestResult(isTesting = true)) }
            when (val result = repository.fetchRemoteConfig(trimmedEndpoint, apiKey, tenantId)) {
                is FetchConfigResult.Success -> {
                    val now = System.currentTimeMillis()
                    val cfg = result.config
                    val existingMatch = _uiState.value.adminPanels.find {
                        it.endpointUrl.equals(trimmedEndpoint, ignoreCase = true) &&
                            it.tenantId.equals(tenantId.trim(), ignoreCase = true)
                    }
                    val profileId = existingMatch?.id ?: UUID.randomUUID().toString()
                    val newProfile = AdminPanelProfile(
                        id = profileId,
                        panelName = panelName.trim().ifBlank { cfg.appName },
                        endpointUrl = trimmedEndpoint,
                        apiKey = apiKey.trim(),
                        tenantId = tenantId.trim(),
                        cachedAppName = cfg.appName,
                        cachedLogoUrl = cfg.logoUrl,
                        cachedVersion = cfg.configVersion,
                        cachedTabViewStyle = cfg.navigation.resolvedTabViewStyle(),
                        cachedTabCount = cfg.navigation.bottomTabs.size,
                        lastSyncedMillis = now
                    )
                    val updatedPanels = listOf(newProfile) + _uiState.value.adminPanels.filterNot { it.id == profileId }

                    repository.saveActivePanelState(
                        panelId = profileId,
                        endpointUrl = newProfile.endpointUrl,
                        apiKey = newProfile.apiKey,
                        tenantId = newProfile.tenantId,
                        autoSyncOnLaunch = _uiState.value.autoSyncOnLaunch,
                        config = cfg,
                        adminPanels = updatedPanels,
                        syncTimestamp = now
                    )
                    _uiState.update {
                        it.copy(
                            activePanelId = profileId,
                            remoteEndpointUrl = newProfile.endpointUrl,
                            apiKey = newProfile.apiKey,
                            tenantId = newProfile.tenantId,
                            adminPanels = updatedPanels,
                            showStudio = false,
                            activeToolAction = null,
                            endpointTest = EndpointTestResult()
                        )
                    }
                    applyConfigAndRebootInternal(
                        config = cfg,
                        adminPanels = updatedPanels,
                        lastSyncMillis = now,
                        notice = "Switched to ${newProfile.panelName} (v${cfg.configVersion})",
                        showSplash = true
                    )
                    restartAutoSyncPolling()
                }
                is FetchConfigResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            endpointTest = EndpointTestResult(
                                isTesting = false,
                                success = false,
                                summary = result.message
                            ),
                            snackbarMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun switchAdminPanel(profile: AdminPanelProfile) {
        addAndActivateAdminPanel(
            panelName = profile.panelName,
            endpointUrl = profile.endpointUrl,
            apiKey = profile.apiKey,
            tenantId = profile.tenantId
        )
    }

    fun deleteAdminPanel(profileId: String) {
        viewModelScope.launch {
            val current = _uiState.value
            val remaining = current.adminPanels.filterNot { it.id == profileId }
            if (current.activePanelId == profileId) {
                val fallback = RemoteAppConfig.defaultConfig()
                repository.saveActivePanelState(
                    panelId = "",
                    endpointUrl = "",
                    apiKey = "",
                    tenantId = "",
                    autoSyncOnLaunch = current.autoSyncOnLaunch,
                    config = fallback,
                    adminPanels = remaining,
                    syncTimestamp = 0L
                )
                _uiState.update {
                    it.copy(
                        activePanelId = "",
                        remoteEndpointUrl = "",
                        apiKey = "",
                        tenantId = "",
                        adminPanels = remaining,
                        activeConfig = fallback,
                        currentUrl = fallback.baseUrl,
                        selectedTabIndex = 0,
                        gridOpenedTabIndex = null,
                        snackbarMessage = "Removed panel and restored Bangla IT starter profile"
                    )
                }
                restartAutoSyncPolling()
            } else {
                repository.saveAdminPanelsOnly(remaining)
                _uiState.update { it.copy(adminPanels = remaining) }
            }
        }
    }

    fun setAutoSyncOnLaunch(enabled: Boolean) {
        viewModelScope.launch {
            repository.saveAutoSyncOnLaunch(enabled)
            _uiState.update { it.copy(autoSyncOnLaunch = enabled) }
        }
    }

    fun openStudio() {
        _uiState.update { it.copy(showStudio = true, activeToolAction = null, endpointTest = EndpointTestResult()) }
    }

    fun closeStudio() {
        _uiState.update { it.copy(showStudio = false) }
    }

    fun selectTab(index: Int, url: String) {
        val safeUrl = UrlValidator.sanitizeWebUrl(url)
            ?: UrlValidator.sanitizeExternalIntentUri(url)?.toString()
            ?: return
        _uiState.update {
            it.copy(
                selectedTabIndex = index,
                gridOpenedTabIndex = if (it.activeConfig.navigation.resolvedTabViewStyle() == TabViewStyle.GRID) index else null,
                currentUrl = safeUrl
            )
        }
    }

    fun closeGridDetail() {
        _uiState.update { it.copy(gridOpenedTabIndex = null) }
    }

    fun navigateToUrl(url: String) {
        val safeUrl = UrlValidator.sanitizeWebUrl(url) ?: return
        _uiState.update { it.copy(currentUrl = safeUrl, activeToolAction = null, showStudio = false) }
    }

    fun updatePageMetadata(url: String, title: String) {
        _uiState.update {
            it.copy(
                currentPageTitle = title.ifBlank { it.activeConfig.appName }
            )
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun showMessage(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun triggerManualReboot() {
        val current = _uiState.value
        if (current.remoteEndpointUrl.isNotBlank()) {
            syncFromRemoteServer(showRebootSplash = true, silentOnNoChange = false)
        } else {
            viewModelScope.launch {
                applyConfigAndRebootInternal(
                    config = current.activeConfig,
                    adminPanels = current.adminPanels,
                    lastSyncMillis = current.lastSyncEpochMillis,
                    notice = "App shell rebuilt cleanly",
                    showSplash = true
                )
            }
        }
    }

    private fun updatePanelMetadataInList(
        panels: List<AdminPanelProfile>,
        panelId: String,
        config: RemoteAppConfig,
        syncedMillis: Long
    ): List<AdminPanelProfile> {
        if (panelId.isBlank()) return panels
        return panels.map { p ->
            if (p.id == panelId) {
                p.copy(
                    cachedAppName = config.appName,
                    cachedLogoUrl = config.logoUrl,
                    cachedVersion = config.configVersion,
                    cachedTabViewStyle = config.navigation.resolvedTabViewStyle(),
                    cachedTabCount = config.navigation.bottomTabs.size,
                    lastSyncedMillis = syncedMillis
                )
            } else {
                p
            }
        }
    }

    private suspend fun applyConfigAndRebootInternal(
        config: RemoteAppConfig,
        adminPanels: List<AdminPanelProfile>,
        lastSyncMillis: Long,
        notice: String,
        showSplash: Boolean
    ) {
        val startUrl = config.navigation.bottomTabs.firstOrNull()?.url ?: config.baseUrl
        if (showSplash) {
            _uiState.update { it.copy(isRebootingOverlay = true) }
            delay(450L)
        }
        _uiState.update {
            it.copy(
                activeConfig = config,
                adminPanels = adminPanels,
                lastSyncEpochMillis = lastSyncMillis,
                currentUrl = startUrl,
                currentPageTitle = config.appName,
                selectedTabIndex = 0,
                gridOpenedTabIndex = null,
                rebootNonce = it.rebootNonce + 1,
                syncBanner = SyncBannerState.Success(notice),
                snackbarMessage = notice,
                isRebootingOverlay = false
            )
        }
        evaluateRemoteAlerts(config, isInitialBoot = false)
    }
}
