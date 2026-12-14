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
    val emergencyArrivalNonce: Int = 0,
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
    private var spokenEmergencyIds: Set<String> = emptySet()
    private var dismissedEmergencyIds: Set<String> = emptySet()
    private var readNotificationIds: Set<String> = emptySet()
    private var lastAutoLocationReportMillis: Long = 0L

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
            spokenEmergencyIds = stored.spokenEmergencyIds
            dismissedEmergencyIds = stored.dismissedEmergencyIds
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
                val bootFetch = withTimeoutOrNull(3000L) {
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
                    repository.saveActiveConfigAndPanels(
                        config = bootFetch.config,
                        adminPanels = updatedPanels,
                        syncTimestamp = now,
                        rawJson = bootFetch.rawJson
                    )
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
                    maybeReportForegroundLocationSilently(bootFetch.config)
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

    fun syncOnResume() {
        val current = _uiState.value
        if (current.isBooting || current.remoteEndpointUrl.isBlank()) return
        syncFromRemoteServer(showRebootSplash = false, silentOnNoChange = true)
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
                if (latestState.remoteEndpointUrl.isNotBlank() && !latestState.isBooting) {
                    val result = repository.fetchRemoteConfig(
                        endpointUrl = latestState.remoteEndpointUrl,
                        apiKey = latestState.apiKey,
                        tenantId = latestState.tenantId
                    )
                    if (result is FetchConfigResult.Success) {
                        val now = System.currentTimeMillis()
                        val previousConfig = latestState.activeConfig
                        val hasChanged = result.config != previousConfig ||
                            result.config.updatedAt != previousConfig.updatedAt
                        val updatedPanels = updatePanelMetadataInList(
                            panels = latestState.adminPanels,
                            panelId = latestState.activePanelId,
                            config = result.config,
                            syncedMillis = now
                        )
                        repository.saveActiveConfigAndPanels(
                            config = result.config,
                            adminPanels = updatedPanels,
                            syncTimestamp = now,
                            rawJson = result.rawJson
                        )
                        if (hasChanged) {
                            applyLiveRemoteUpdate(
                                previousConfig = previousConfig,
                                newConfig = result.config,
                                adminPanels = updatedPanels,
                                lastSyncMillis = now,
                                notice = "Live update applied (v${result.config.configVersion})"
                            )
                            if (result.config.autoSyncSeconds != previousConfig.autoSyncSeconds) {
                                restartAutoSyncPolling()
                                return@launch
                            }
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

        // 2. Evaluate Emergency Alert: Voice speaks strictly ONCE per unique alert ID (tracked in SharedPreferences)
        val emergency = config.emergencyAlert
        if (emergency.enabled && emergency.id.isNotBlank() && emergency.id !in dismissedEmergencyIds) {
            val isNewArrival = _uiState.value.activeEmergencyPopup?.id != emergency.id
            _uiState.update {
                it.copy(
                    activeEmergencyPopup = emergency,
                    emergencyArrivalNonce = if (isNewArrival) it.emergencyArrivalNonce + 1 else it.emergencyArrivalNonce
                )
            }
            alertManager.postPersistentEmergencyNotification(emergency)

            if (emergency.id !in spokenEmergencyIds) {
                spokenEmergencyIds = spokenEmergencyIds + emergency.id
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
                dismissedEmergencyIds = dismissedEmergencyIds + alert.id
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
            spokenEmergencyIds = spokenEmergencyIds + demoAlert.id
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

    fun onLocationAndGpsReady() {
        val cfg = _uiState.value.activeConfig
        if (!cfg.locationConfig.enabled || cfg.locationConfig.reportUrl.isBlank()) return
        if (!locationCollector.hasLocationPermission() || !locationCollector.isLocationProviderEnabled()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (now - lastAutoLocationReportMillis < 5 * 60 * 1000L) return@launch
            val capture = locationCollector.captureCurrentLocation()
            if (capture is LocationCaptureResult.Success) {
                val upload = locationCollector.uploadLocationToPanel(
                    reportUrl = cfg.locationConfig.reportUrl,
                    apiKey = _uiState.value.apiKey,
                    panelId = cfg.panelId,
                    location = capture.data
                )
                if (upload.isSuccess) {
                    lastAutoLocationReportMillis = now
                    val saved = capture.data.copy(lastUploadedAtMillis = now)
                    repository.saveCapturedLocation(saved)
                    _uiState.update { it.copy(lastCapturedLocation = saved) }
                }
            }
        }
    }

    private suspend fun maybeReportForegroundLocationSilently(config: RemoteAppConfig) {
        val locCfg = config.locationConfig
        if (!locCfg.enabled || locCfg.reportUrl.isBlank()) return
        if (!locationCollector.hasLocationPermission() || !locationCollector.isLocationProviderEnabled()) return
        val now = System.currentTimeMillis()
        if (now - lastAutoLocationReportMillis < 5 * 60 * 1000L) return

        val capture = locationCollector.captureCurrentLocation()
        if (capture is LocationCaptureResult.Success) {
            val upload = locationCollector.uploadLocationToPanel(
                reportUrl = locCfg.reportUrl,
                apiKey = _uiState.value.apiKey,
                panelId = config.panelId,
                location = capture.data
            )
            if (upload.isSuccess) {
                lastAutoLocationReportMillis = now
                val saved = capture.data.copy(lastUploadedAtMillis = now)
                repository.saveCapturedLocation(saved)
                _uiState.update { it.copy(lastCapturedLocation = saved) }
            }
        }
    }

    fun captureCurrentLocationNow() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCapturingLocation = true) }
            when (val result = locationCollector.captureCurrentLocation()) {
                is LocationCaptureResult.Success -> {
                    var savedData = result.data
                    val locCfg = _uiState.value.activeConfig.locationConfig
                    var statusMsg = "Location captured (${String.format(Locale.US, "%.4f", savedData.latitude)}, ${String.format(Locale.US, "%.4f", savedData.longitude)})"

                    if (locCfg.enabled && _uiState.value.locationSharingEnabled && locCfg.reportUrl.isNotBlank()) {
                        val uploadRes = locationCollector.uploadLocationToPanel(
                            reportUrl = locCfg.reportUrl,
                            apiKey = _uiState.value.apiKey,
                            panelId = _uiState.value.activeConfig.panelId,
                            location = savedData
                        )
                        if (uploadRes.isSuccess) {
                            savedData = savedData.copy(lastUploadedAtMillis = System.currentTimeMillis())
                            lastAutoLocationReportMillis = System.currentTimeMillis()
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
        val locCfg = _uiState.value.activeConfig.locationConfig
        if (!locCfg.enabled) {
            _uiState.update { it.copy(snackbarMessage = "Location telemetry is currently disabled from the Admin Panel.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isCapturingLocation = true) }
            val result = locationCollector.uploadLocationToPanel(
                reportUrl = locCfg.reportUrl,
                apiKey = _uiState.value.apiKey,
                panelId = _uiState.value.activeConfig.panelId,
                location = loc
            )
            result.fold(
                onSuccess = { msg ->
                    val now = System.currentTimeMillis()
                    lastAutoLocationReportMillis = now
                    val updated = loc.copy(lastUploadedAtMillis = now)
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
        silentOnNoChange: Boolean = false,
        clearCacheBeforeFetch: Boolean = false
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
            if (clearCacheBeforeFetch) {
                repository.clearCachedConfig()
            }
            val result = repository.fetchRemoteConfig(
                endpointUrl = current.remoteEndpointUrl,
                apiKey = current.apiKey,
                tenantId = current.tenantId
            )
            when (result) {
                is FetchConfigResult.Success -> {
                    val now = System.currentTimeMillis()
                    val previousConfig = _uiState.value.activeConfig
                    val changed = result.config != previousConfig ||
                        result.config.updatedAt != previousConfig.updatedAt
                    val updatedPanels = updatePanelMetadataInList(
                        panels = _uiState.value.adminPanels,
                        panelId = _uiState.value.activePanelId,
                        config = result.config,
                        syncedMillis = now
                    )
                    repository.saveActiveConfigAndPanels(
                        config = result.config,
                        adminPanels = updatedPanels,
                        syncTimestamp = now,
                        rawJson = result.rawJson
                    )
                    if (showRebootSplash || clearCacheBeforeFetch) {
                        applyConfigAndRebootInternal(
                            config = result.config,
                            adminPanels = updatedPanels,
                            lastSyncMillis = now,
                            notice = "Synced ${result.config.appName} v${result.config.configVersion} (${result.latencyMs}ms)",
                            showSplash = showRebootSplash
                        )
                    } else if (changed) {
                        applyLiveRemoteUpdate(
                            previousConfig = previousConfig,
                            newConfig = result.config,
                            adminPanels = updatedPanels,
                            lastSyncMillis = now,
                            notice = "Updated ${result.config.appName} v${result.config.configVersion}"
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
                    maybeReportForegroundLocationSilently(result.config)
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
            syncFromRemoteServer(
                showRebootSplash = true,
                silentOnNoChange = false,
                clearCacheBeforeFetch = true
            )
        } else {
            viewModelScope.launch {
                repository.clearCachedConfig()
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

    private suspend fun applyLiveRemoteUpdate(
        previousConfig: RemoteAppConfig,
        newConfig: RemoteAppConfig,
        adminPanels: List<AdminPanelProfile>,
        lastSyncMillis: Long,
        notice: String
    ) {
        val currentState = _uiState.value
        val newTabs = newConfig.navigation.bottomTabs
        val safeTabIndex = if (newTabs.isEmpty()) {
            0
        } else {
            currentState.selectedTabIndex.coerceIn(0, newTabs.lastIndex)
        }
        val oldActiveTabUrl = previousConfig.navigation.bottomTabs.getOrNull(currentState.selectedTabIndex)?.url
        val newActiveTabUrl = newTabs.getOrNull(safeTabIndex)?.url ?: newConfig.baseUrl
        val urlChanged = oldActiveTabUrl != newActiveTabUrl || previousConfig.baseUrl != newConfig.baseUrl
        val nextUrl = if (urlChanged) newActiveTabUrl else currentState.currentUrl
        val nextGridIdx = currentState.gridOpenedTabIndex?.takeIf { it in newTabs.indices }

        _uiState.update {
            it.copy(
                activeConfig = newConfig,
                adminPanels = adminPanels,
                lastSyncEpochMillis = lastSyncMillis,
                selectedTabIndex = safeTabIndex,
                gridOpenedTabIndex = nextGridIdx,
                currentUrl = nextUrl,
                currentPageTitle = newConfig.appName,
                syncBanner = SyncBannerState.Success(notice),
                snackbarMessage = notice
            )
        }
        evaluateRemoteAlerts(newConfig, isInitialBoot = false)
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
