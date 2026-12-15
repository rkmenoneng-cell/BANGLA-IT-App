package com.example.ui.webview

import android.app.Application
import android.webkit.CookieManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DefaultControlServer
import com.example.data.FetchConfigResult
import com.example.data.RemoteConfigRepository
import com.example.model.AdminPanelProfile
import com.example.model.CapturedLocationData
import com.example.model.EmergencyAlertConfig
import com.example.model.NativeToolAction
import com.example.model.RemoteAppConfig
import com.example.model.TabViewStyle
import com.example.security.RoleCredentialStore
import com.example.security.SavedRoleCredentials
import com.example.security.UrlValidator
import com.example.services.ApkDownloadProgress
import com.example.services.AppUpdateInfo
import com.example.services.AppUpdaterService
import com.example.services.EmergencyAlertManager
import com.example.services.LocationCaptureResult
import com.example.services.LocationCollector
import com.example.services.UpdateCheckResult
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

data class AppUpdaterUiState(
    val installedVersionName: String = "1.0",
    val installedVersionCode: Long = 1L,
    val isChecking: Boolean = false,
    val showDialog: Boolean = false,
    val updateInfo: AppUpdateInfo? = null,
    val checkError: String? = null,
    val downloadProgress: ApkDownloadProgress = ApkDownloadProgress.Idle,
    val needsInstallPermissionPrompt: Boolean = false,
    val dismissedBannerVersion: String = "",
    val dismissedBannerVersionCode: Long = 0L,
    val dismissedPushId: String = "",
    val isManualDialogOpen: Boolean = false
)

data class WebPulseUiState(
    val isBooting: Boolean = true,
    val isRebootingOverlay: Boolean = false,
    val showStudio: Boolean = false,
    val showRoleOnboarding: Boolean = false,
    val isRoleOnboardingDismissible: Boolean = false,
    val isSwitchingRole: Boolean = false,
    val activeToolAction: String? = null,
    val rebootNonce: Int = 1,
    val activePanelId: String = "",
    val remoteEndpointUrl: String = "",
    val apiKey: String = "",
    val tenantId: String = "",
    val selectedRole: String = "",
    val activeTenantId: String = DefaultControlServer.DEFAULT_TENANT_ID,
    val agentCredentials: SavedRoleCredentials = SavedRoleCredentials(RoleCredentialStore.ROLE_AGENT),
    val customerCredentials: SavedRoleCredentials = SavedRoleCredentials(RoleCredentialStore.ROLE_CUSTOMER),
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
    val lastCapturedLocation: CapturedLocationData? = null,
    val updater: AppUpdaterUiState = AppUpdaterUiState()
) {
    val activeRoleCredentials: SavedRoleCredentials
        get() = if (selectedRole == RoleCredentialStore.ROLE_CUSTOMER) customerCredentials else agentCredentials
}

class WebPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = RemoteConfigRepository(application.applicationContext)
    private val credentialStore = RoleCredentialStore(application.applicationContext)
    private val alertManager = EmergencyAlertManager(application.applicationContext)
    private val locationCollector = LocationCollector(application.applicationContext)
    private val appUpdaterService = AppUpdaterService(application.applicationContext)

    private val _uiState = MutableStateFlow(WebPulseUiState())
    val uiState: StateFlow<WebPulseUiState> = _uiState.asStateFlow()

    private var pollingJob: Job? = null
    private var updateCheckJob: Job? = null
    private var downloadApkJob: Job? = null
    private var spokenEmergencyIds: Set<String> = emptySet()
    private var dismissedEmergencyIds: Set<String> = emptySet()
    private var readNotificationIds: Set<String> = emptySet()
    private var lastAutoLocationReportMillis: Long = 0L
    private var lastBackgroundUpdateCheckMillis: Long = 0L
    private var hasPromptedVersionKey: String = ""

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

            val agentCreds = credentialStore.getCredentials(RoleCredentialStore.ROLE_AGENT)
            val customerCreds = credentialStore.getCredentials(RoleCredentialStore.ROLE_CUSTOMER)
            val effectiveTenant = stored.activeTenantId.ifBlank { DefaultControlServer.DEFAULT_TENANT_ID }
            val installedVer = appUpdaterService.syncInstalledVersionAndCleanupIfUpgraded()
            val dismissedBannerCode = appUpdaterService.getDismissedBannerVersionCode()
            val dismissedPushId = appUpdaterService.getDismissedPushId()

            val initialUrl = initialConfig.navigation.bottomTabs.firstOrNull()?.url
                ?: initialConfig.baseUrl

            _uiState.update {
                it.copy(
                    isBooting = initialConfig.splash.enabled,
                    activePanelId = stored.activePanelId,
                    remoteEndpointUrl = stored.remoteEndpointUrl,
                    apiKey = stored.apiKey,
                    tenantId = effectiveTenant,
                    selectedRole = stored.selectedRole,
                    activeTenantId = effectiveTenant,
                    agentCredentials = agentCreds,
                    customerCredentials = customerCreds,
                    autoSyncOnLaunch = stored.autoSyncOnLaunch,
                    lastSyncEpochMillis = stored.lastSyncEpochMillis,
                    activeConfig = initialConfig,
                    adminPanels = stored.adminPanels,
                    currentUrl = initialUrl,
                    selectedTabIndex = 0,
                    gridOpenedTabIndex = null,
                    locationSharingEnabled = stored.locationSharingEnabled,
                    lastCapturedLocation = stored.lastCapturedLocation,
                    updater = it.updater.copy(
                        installedVersionName = installedVer.versionName,
                        installedVersionCode = installedVer.versionCode,
                        dismissedBannerVersionCode = dismissedBannerCode,
                        dismissedPushId = dismissedPushId
                    )
                )
            }

            evaluateRemoteAlerts(initialConfig, isInitialBoot = true)

            val bootStartMs = System.currentTimeMillis()
            var finalConfig = initialConfig
            var bootFetchCompleted = false
            if (stored.remoteEndpointUrl.isNotBlank() && stored.autoSyncOnLaunch) {
                val bootFetch = withTimeoutOrNull(3000L) {
                    repository.fetchRemoteConfig(
                        endpointUrl = stored.remoteEndpointUrl,
                        apiKey = stored.apiKey,
                        tenantId = effectiveTenant
                    )
                }
                if (bootFetch != null) {
                    bootFetchCompleted = true
                }
                if (bootFetch is FetchConfigResult.Success) {
                    finalConfig = bootFetch.config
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
            val needsFirstLaunchRoleChoice = stored.selectedRole.isBlank() && finalConfig.roleOnboarding.enabled
            _uiState.update {
                it.copy(
                    isBooting = false,
                    showRoleOnboarding = needsFirstLaunchRoleChoice,
                    isRoleOnboardingDismissible = false
                )
            }
            restartAutoSyncPolling()
            // Do NOT show automatic update popups just by comparing version numbers on launch;
            // update popups are controlled exclusively by admin `githubUpdatePush` in app-config.php.
            evaluateGithubUpdatePush(finalConfig)

            // If the initial 3s splash fetch timed out on a slow network, finish syncing live config in background.
            if (stored.remoteEndpointUrl.isNotBlank() && stored.autoSyncOnLaunch && !bootFetchCompleted) {
                syncFromRemoteServer(showRebootSplash = false, silentOnNoChange = true)
            }
        }
    }

    fun openAppUpdater(triggerCheck: Boolean = true) {
        val state = _uiState.value
        val installedVer = appUpdaterService.syncInstalledVersionAndCleanupIfUpgraded()

        // If the admin currently has an active githubUpdatePush (even if user previously tapped Update Later),
        // allow the user to open and install it manually right away.
        val activePushInfo = appUpdaterService.evaluateAdminPushUpdate(
            config = state.activeConfig,
            panelEndpointUrl = state.remoteEndpointUrl,
            ignoreDismissed = true
        )
        if (activePushInfo != null) {
            _uiState.update {
                it.copy(
                    updater = it.updater.copy(
                        installedVersionName = installedVer.versionName,
                        installedVersionCode = installedVer.versionCode,
                        updateInfo = activePushInfo,
                        showDialog = true,
                        isManualDialogOpen = true,
                        checkError = null
                    )
                )
            }
            return
        }

        val existingInfo = state.updater.updateInfo
        val hasConfirmedUpdate = AppUpdaterService.shouldDisplayUpdateInfo(
            info = existingInfo,
            installedVersionName = installedVer.versionName,
            installedVersionCode = installedVer.versionCode,
            dismissedPushId = state.updater.dismissedPushId,
            ignoreDismissedPush = true
        )

        _uiState.update {
            it.copy(
                updater = it.updater.copy(
                    installedVersionName = installedVer.versionName,
                    installedVersionCode = installedVer.versionCode,
                    showDialog = hasConfirmedUpdate,
                    isManualDialogOpen = hasConfirmedUpdate,
                    checkError = null
                )
            )
        }
        if (triggerCheck || !hasConfirmedUpdate) {
            checkForAppUpdates(openDialogIfUpdateFound = true, userInitiated = true)
        }
    }

    fun dismissAppUpdaterDialog() {
        val currentUpdater = _uiState.value.updater
        val info = currentUpdater.updateInfo
        val isForced = info?.forceUpdate == true && info.isUpdateAvailable
        val isDownloading = currentUpdater.downloadProgress is ApkDownloadProgress.Downloading
        if (isForced || isDownloading) return

        // "Update Later": persist dismissed_push_id in SharedPreferences so this push stays suppressed
        // until the admin pushes a new update message with a new pushId.
        val pushIdToDismiss = info?.pushId?.trim().orEmpty()
            .ifBlank { _uiState.value.activeConfig.githubUpdatePush.pushId.trim() }
        if (pushIdToDismiss.isNotBlank() && (info?.isPushDriven == true || _uiState.value.activeConfig.githubUpdatePush.active)) {
            appUpdaterService.saveDismissedPushId(pushIdToDismiss)
            alertManager.cancelAppUpdateNotification()
        }

        _uiState.update {
            it.copy(
                updater = it.updater.copy(
                    showDialog = false,
                    isManualDialogOpen = false,
                    needsInstallPermissionPrompt = false,
                    dismissedPushId = if (pushIdToDismiss.isNotBlank()) pushIdToDismiss else it.updater.dismissedPushId
                )
            )
        }
    }

    fun dismissUpdateBanner() {
        val info = _uiState.value.updater.updateInfo ?: return
        if (info.forceUpdate) return
        if (info.isPushDriven && info.pushId.isNotBlank()) {
            appUpdaterService.saveDismissedPushId(info.pushId)
            alertManager.cancelAppUpdateNotification()
        } else if (info.hasRemoteVersionCode && info.remoteVersionCode > 0L) {
            appUpdaterService.saveDismissedBannerVersionCode(info.remoteVersionCode)
        }
        _uiState.update {
            it.copy(
                updater = it.updater.copy(
                    dismissedBannerVersion = "${info.remoteVersionName}_${info.remoteVersionCode}",
                    dismissedBannerVersionCode = if (info.hasRemoteVersionCode) info.remoteVersionCode else it.updater.dismissedBannerVersionCode,
                    dismissedPushId = if (info.isPushDriven && info.pushId.isNotBlank()) info.pushId else it.updater.dismissedPushId
                )
            )
        }
    }

    private fun evaluateGithubUpdatePush(config: RemoteAppConfig) {
        val state = _uiState.value
        val installedVer = appUpdaterService.syncInstalledVersionAndCleanupIfUpgraded()
        val dismissedPushId = appUpdaterService.getDismissedPushId()

        val pushInfo = appUpdaterService.evaluateAdminPushUpdate(
            config = config,
            panelEndpointUrl = state.remoteEndpointUrl,
            ignoreDismissed = false
        )

        if (pushInfo == null) {
            // Either push is inactive, pushId is empty, already dismissed via "Update Later", or already installed.
            val currentInfo = state.updater.updateInfo
            if (currentInfo == null || currentInfo.isPushDriven) {
                alertManager.cancelAppUpdateNotification()
                _uiState.update {
                    it.copy(
                        updater = it.updater.copy(
                            installedVersionName = installedVer.versionName,
                            installedVersionCode = installedVer.versionCode,
                            dismissedPushId = dismissedPushId,
                            updateInfo = if (currentInfo?.isPushDriven == true) null else currentInfo,
                            showDialog = if (currentInfo?.isPushDriven == true) false else it.updater.showDialog,
                            isManualDialogOpen = if (currentInfo?.isPushDriven == true) false else it.updater.isManualDialogOpen,
                            downloadProgress = if (currentInfo?.isPushDriven == true) ApkDownloadProgress.Idle else it.updater.downloadProgress,
                            needsInstallPermissionPrompt = if (currentInfo?.isPushDriven == true) false else it.updater.needsInstallPermissionPrompt
                        )
                    )
                }
            }
            return
        }

        // Admin pushed an active update with a fresh pushId that is not dismissed and not installed yet
        val lastNotifiedPushId = appUpdaterService.getLastNotifiedPushId()
        if (pushInfo.pushId != lastNotifiedPushId) {
            alertManager.postAppUpdateNotification(pushInfo)
            appUpdaterService.saveLastNotifiedPushId(pushInfo.pushId)
        }

        _uiState.update {
            it.copy(
                updater = it.updater.copy(
                    installedVersionName = installedVer.versionName,
                    installedVersionCode = installedVer.versionCode,
                    dismissedPushId = dismissedPushId,
                    updateInfo = pushInfo,
                    showDialog = true,
                    isManualDialogOpen = false,
                    checkError = null
                )
            )
        }
    }

    fun checkForAppUpdates(
        openDialogIfUpdateFound: Boolean = false,
        userInitiated: Boolean = false
    ) {
        updateCheckJob?.cancel()
        updateCheckJob = viewModelScope.launch {
            val state = _uiState.value
            val installedVer = appUpdaterService.syncInstalledVersionAndCleanupIfUpgraded()
            _uiState.update {
                it.copy(
                    updater = it.updater.copy(
                        installedVersionName = installedVer.versionName,
                        installedVersionCode = installedVer.versionCode,
                        isChecking = true,
                        checkError = null
                    )
                )
            }

            val result = appUpdaterService.checkForUpdates(
                config = state.activeConfig,
                panelEndpointUrl = state.remoteEndpointUrl,
                activeTenantId = state.activeTenantId.ifBlank { state.tenantId },
                apiKey = state.apiKey,
                hasLiveSyncedPanel = state.lastSyncEpochMillis > 0L
            )

            when (result) {
                is UpdateCheckResult.Success -> {
                    val info = result.info
                    val isStrictlyNewer = info.isUpdateAvailable &&
                        AppUpdaterService.isStrictUpdateAvailable(
                            currentVersionName = installedVer.versionName,
                            currentVersionCode = installedVer.versionCode,
                            remoteVersionName = info.remoteVersionName,
                            remoteVersionCode = info.remoteVersionCode,
                            hasExplicitRemoteVersionCode = info.hasRemoteVersionCode
                        )

                    lastBackgroundUpdateCheckMillis = System.currentTimeMillis()

                    if (!isStrictlyNewer) {
                        // Already on latest version (or newer): strictly hide all update dialogs, banners & notifications
                        alertManager.cancelAppUpdateNotification()
                        val upToDateInfo = info.copy(
                            isUpdateAvailable = false,
                            forceUpdate = false
                        )
                        _uiState.update {
                            it.copy(
                                updater = it.updater.copy(
                                    installedVersionName = installedVer.versionName,
                                    installedVersionCode = installedVer.versionCode,
                                    isChecking = false,
                                    updateInfo = upToDateInfo,
                                    checkError = null,
                                    downloadProgress = ApkDownloadProgress.Idle,
                                    needsInstallPermissionPrompt = false,
                                    showDialog = false,
                                    isManualDialogOpen = false
                                ),
                                snackbarMessage = if (userInitiated) {
                                    "You are already on the latest version (${installedVer.versionName})"
                                } else {
                                    it.snackbarMessage
                                }
                            )
                        }
                        return@launch
                    }

                    // Brand-new strictly newer release detected:
                    // Post high-priority OS update notification once per new release versionCode
                    val notifyKeyCode = if (info.remoteVersionCode > 0L) {
                        info.remoteVersionCode
                    } else {
                        info.remoteVersionName.hashCode().toLong().and(0x7FFFFFFFL)
                    }
                    val lastNotifiedCode = appUpdaterService.getLastNotifiedVersionCode()
                    if (notifyKeyCode > lastNotifiedCode) {
                        alertManager.postAppUpdateNotification(info)
                        appUpdaterService.saveLastNotifiedVersionCode(notifyKeyCode)
                    }

                    val versionKey = "${info.remoteVersionName}_${info.remoteVersionCode}"
                    val alreadyPromptedThisSession = hasPromptedVersionKey == versionKey
                    val shouldShowDialog = openDialogIfUpdateFound &&
                        (userInitiated || info.forceUpdate || !alreadyPromptedThisSession)

                    if (shouldShowDialog) {
                        hasPromptedVersionKey = versionKey
                        if (info.hasRemoteVersionCode && info.remoteVersionCode > 0L) {
                            appUpdaterService.saveLastPromptedVersionCode(info.remoteVersionCode)
                        }
                    }

                    _uiState.update {
                        it.copy(
                            updater = it.updater.copy(
                                installedVersionName = installedVer.versionName,
                                installedVersionCode = installedVer.versionCode,
                                isChecking = false,
                                updateInfo = info,
                                checkError = null,
                                showDialog = if (shouldShowDialog) true else it.updater.showDialog,
                                isManualDialogOpen = if (shouldShowDialog && userInitiated) true else it.updater.isManualDialogOpen
                            )
                        )
                    }
                }

                is UpdateCheckResult.Error -> {
                    _uiState.update {
                        it.copy(
                            updater = it.updater.copy(
                                isChecking = false,
                                checkError = if (userInitiated) result.message else null,
                                showDialog = false,
                                isManualDialogOpen = false
                            ),
                            snackbarMessage = if (userInitiated) {
                                "Update check failed: ${result.message}"
                            } else {
                                it.snackbarMessage
                            }
                        )
                    }
                }
            }
        }
    }

    fun startUpdateDownloadAndInstall() {
        val state = _uiState.value
        val info = state.updater.updateInfo ?: return
        val apkUrl = info.apkDownloadUrl.trim()

        if (apkUrl.isBlank()) {
            openUpdateFallbackPage(info.fallbackPageUrl)
            return
        }

        // If already downloaded cleanly, launch installer right away
        val existingReady = state.updater.downloadProgress as? ApkDownloadProgress.ReadyToInstall
        if (existingReady != null && existingReady.apkFile.exists()) {
            attemptApkInstall(existingReady.apkFile)
            return
        }

        downloadApkJob?.cancel()
        downloadApkJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    updater = it.updater.copy(
                        downloadProgress = ApkDownloadProgress.Downloading(0, 0L, info.apkSizeBytes),
                        needsInstallPermissionPrompt = false
                    )
                )
            }

            val downloadResult = appUpdaterService.downloadApk(
                apkUrl = apkUrl,
                panelEndpointUrl = state.remoteEndpointUrl
            ) { percent, downloadedBytes, totalBytes ->
                _uiState.update {
                    it.copy(
                        updater = it.updater.copy(
                            downloadProgress = ApkDownloadProgress.Downloading(
                                percent = percent,
                                downloadedBytes = downloadedBytes,
                                totalBytes = totalBytes
                            )
                        )
                    )
                }
            }

            downloadResult.fold(
                onSuccess = { apkFile ->
                    _uiState.update {
                        it.copy(
                            updater = it.updater.copy(
                                downloadProgress = ApkDownloadProgress.ReadyToInstall(apkFile)
                            )
                        )
                    }
                    attemptApkInstall(apkFile)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            updater = it.updater.copy(
                                downloadProgress = ApkDownloadProgress.Error(
                                    err.localizedMessage ?: "APK download failed. Try opening the GitHub download page."
                                )
                            ),
                            snackbarMessage = "APK download failed. You can open the GitHub Release page instead."
                        )
                    }
                }
            )
        }
    }

    private fun attemptApkInstall(apkFile: java.io.File) {
        if (!appUpdaterService.canRequestPackageInstalls()) {
            _uiState.update {
                it.copy(
                    updater = it.updater.copy(
                        needsInstallPermissionPrompt = true
                    ),
                    snackbarMessage = "Enable \"Allow from this source\" to install the update directly."
                )
            }
            openInstallUnknownAppsSettings()
            return
        }
        val launchRes = appUpdaterService.launchApkInstaller(apkFile)
        launchRes.fold(
            onSuccess = {
                _uiState.update {
                    it.copy(
                        updater = it.updater.copy(needsInstallPermissionPrompt = false)
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        updater = it.updater.copy(
                            downloadProgress = ApkDownloadProgress.Error(
                                err.localizedMessage ?: "Could not launch Android package installer."
                            )
                        )
                    )
                }
            }
        )
    }

    fun openInstallUnknownAppsSettings() {
        runCatching {
            val intent = appUpdaterService.buildUnknownSourcesSettingsIntent()
            getApplication<Application>().startActivity(intent)
        }.onFailure {
            _uiState.update { it.copy(snackbarMessage = "Unable to open Install Unknown Apps settings.") }
        }
    }

    fun retryPendingInstallIfAllowed() {
        val updater = _uiState.value.updater
        val ready = updater.downloadProgress as? ApkDownloadProgress.ReadyToInstall ?: return
        if (updater.needsInstallPermissionPrompt && appUpdaterService.canRequestPackageInstalls()) {
            attemptApkInstall(ready.apkFile)
        }
    }

    fun openUpdateFallbackPage(rawUrl: String) {
        val safeUrl = UrlValidator.sanitizeHttpsUrl(rawUrl)
            ?: _uiState.value.activeConfig.hybridAppUpdater.fallbackDownloadPageUrl.ifBlank {
                AppUpdaterService.DEFAULT_FALLBACK_PAGE_URL
            }
        openSafeExternalUri(getApplication<Application>(), safeUrl)
    }

    fun openRoleSwitcher() {
        _uiState.update {
            it.copy(
                showRoleOnboarding = true,
                isRoleOnboardingDismissible = it.selectedRole.isNotBlank(),
                showStudio = false,
                activeToolAction = null
            )
        }
    }

    fun dismissRoleSwitcher() {
        val current = _uiState.value
        if (current.isRoleOnboardingDismissible && !current.isSwitchingRole) {
            _uiState.update { it.copy(showRoleOnboarding = false) }
        }
    }

    fun selectUserRole(role: String) {
        val current = _uiState.value
        if (current.isSwitchingRole) return
        val normalizedRole = RoleCredentialStore.normalizeRole(role)
        val onboarding = current.activeConfig.roleOnboarding
        val targetTenant = if (normalizedRole == RoleCredentialStore.ROLE_CUSTOMER) {
            onboarding.customerTenantId.ifBlank { DefaultControlServer.CUSTOMER_TENANT_ID }
        } else {
            onboarding.agentTenantId.ifBlank { DefaultControlServer.DEFAULT_TENANT_ID }
        }
        val baseEndpoint = current.remoteEndpointUrl.ifBlank { DefaultControlServer.CONFIG_BASE_URL }
        val targetEndpoint = DefaultControlServer.buildTenantEndpointUrl(baseEndpoint, targetTenant)
        val isSwitchingBetweenRoles = current.selectedRole.isNotBlank() && current.selectedRole != normalizedRole

        val updatedPanels = current.adminPanels.map { panel ->
            if (panel.id == current.activePanelId) {
                panel.copy(endpointUrl = targetEndpoint, tenantId = targetTenant)
            } else {
                panel
            }
        }

        viewModelScope.launch {
            if (isSwitchingBetweenRoles) {
                // Clear portal session cookies when switching roles so the selected role's encrypted credentials auto-login cleanly
                runCatching {
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                }
            }

            repository.saveSelectedRoleAndTenant(
                role = normalizedRole,
                tenantId = targetTenant,
                endpointUrl = targetEndpoint,
                adminPanels = updatedPanels
            )

            // First-launch Agent selection: keep default agent config intact without altering tabs/settings
            val alreadyOnDefaultAgent = normalizedRole == RoleCredentialStore.ROLE_AGENT &&
                current.selectedRole.isBlank() &&
                current.activeTenantId.equals(targetTenant, ignoreCase = true)

            if (alreadyOnDefaultAgent) {
                _uiState.update {
                    it.copy(
                        selectedRole = normalizedRole,
                        activeTenantId = targetTenant,
                        tenantId = targetTenant,
                        remoteEndpointUrl = targetEndpoint,
                        adminPanels = updatedPanels,
                        showRoleOnboarding = false,
                        isRoleOnboardingDismissible = false,
                        snackbarMessage = "এজেন্ট প্রোফাইল চালু হয়েছে"
                    )
                }
                maybeReportForegroundLocationSilently(_uiState.value.activeConfig)
                restartAutoSyncPolling()
                return@launch
            }

            // Customer selection OR switching between Agent <-> Customer: fetch live tenant config (no-cache) and re-render UI
            _uiState.update {
                it.copy(
                    isSwitchingRole = true,
                    selectedRole = normalizedRole,
                    activeTenantId = targetTenant,
                    tenantId = targetTenant,
                    remoteEndpointUrl = targetEndpoint,
                    adminPanels = updatedPanels,
                    syncBanner = SyncBannerState.Syncing
                )
            }

            repository.clearCachedConfig()
            val result = repository.fetchRemoteConfig(
                endpointUrl = targetEndpoint,
                apiKey = current.apiKey,
                tenantId = targetTenant
            )
            val now = System.currentTimeMillis()
            val roleLabelBn = if (normalizedRole == RoleCredentialStore.ROLE_CUSTOMER) "গ্রাহক" else "এজেন্ট"

            when (result) {
                is FetchConfigResult.Success -> {
                    val syncedPanels = updatePanelMetadataInList(
                        panels = updatedPanels,
                        panelId = current.activePanelId,
                        config = result.config,
                        syncedMillis = now
                    )
                    repository.saveActiveConfigAndPanels(
                        config = result.config,
                        adminPanels = syncedPanels,
                        syncTimestamp = now,
                        rawJson = result.rawJson
                    )
                    _uiState.update {
                        it.copy(
                            isSwitchingRole = false,
                            showRoleOnboarding = false,
                            isRoleOnboardingDismissible = false
                        )
                    }
                    applyConfigAndRebootInternal(
                        config = result.config,
                        adminPanels = syncedPanels,
                        lastSyncMillis = now,
                        notice = "$roleLabelBn প্রোফাইল লোড হয়েছে (v${result.config.configVersion})",
                        showSplash = false
                    )
                    maybeReportForegroundLocationSilently(result.config)
                }

                is FetchConfigResult.Failure -> {
                    val fallbackConfig = if (normalizedRole == RoleCredentialStore.ROLE_CUSTOMER) {
                        RemoteAppConfig.defaultCustomerConfig()
                    } else {
                        RemoteAppConfig.defaultConfig()
                    }
                    repository.saveActiveConfigAndPanels(
                        config = fallbackConfig,
                        adminPanels = updatedPanels,
                        syncTimestamp = 0L
                    )
                    _uiState.update {
                        it.copy(
                            isSwitchingRole = false,
                            showRoleOnboarding = false,
                            isRoleOnboardingDismissible = false
                        )
                    }
                    applyConfigAndRebootInternal(
                        config = fallbackConfig,
                        adminPanels = updatedPanels,
                        lastSyncMillis = 0L,
                        notice = "$roleLabelBn প্রোফাইল চালু (অফলাইন ফলব্যাক): ${result.message}",
                        showSplash = false
                    )
                }
            }
            restartAutoSyncPolling()
        }
    }

    fun saveRoleCredentials(
        role: String,
        username: String,
        password: String,
        showToast: Boolean = true
    ) {
        val normalized = RoleCredentialStore.normalizeRole(role)
        val cleanUser = username.trim()
        if (cleanUser.isBlank() || password.isBlank()) return

        val existing = if (normalized == RoleCredentialStore.ROLE_CUSTOMER) {
            _uiState.value.customerCredentials
        } else {
            _uiState.value.agentCredentials
        }
        val unchanged = existing.username == cleanUser && existing.password == password
        if (unchanged && !showToast) return

        val saved = credentialStore.saveCredentials(normalized, cleanUser, password)
        if (!saved) return

        val updatedCreds = SavedRoleCredentials(
            role = normalized,
            username = cleanUser,
            password = password
        )
        val roleTitle = if (normalized == RoleCredentialStore.ROLE_CUSTOMER) "Customer" else "Agent"
        _uiState.update {
            it.copy(
                agentCredentials = if (normalized == RoleCredentialStore.ROLE_AGENT) updatedCreds else it.agentCredentials,
                customerCredentials = if (normalized == RoleCredentialStore.ROLE_CUSTOMER) updatedCreds else it.customerCredentials,
                snackbarMessage = if (showToast || !unchanged) "Saved $roleTitle login credentials securely" else it.snackbarMessage
            )
        }
    }

    fun clearRoleCredentials(role: String) {
        val normalized = RoleCredentialStore.normalizeRole(role)
        credentialStore.clearCredentials(normalized)
        val cleared = SavedRoleCredentials(role = normalized)
        val roleTitle = if (normalized == RoleCredentialStore.ROLE_CUSTOMER) "Customer" else "Agent"
        _uiState.update {
            it.copy(
                agentCredentials = if (normalized == RoleCredentialStore.ROLE_AGENT) cleared else it.agentCredentials,
                customerCredentials = if (normalized == RoleCredentialStore.ROLE_CUSTOMER) cleared else it.customerCredentials,
                snackbarMessage = "Cleared saved $roleTitle credentials"
            )
        }
    }

    fun clearAllCredentials() {
        credentialStore.clearAllCredentials()
        _uiState.update {
            it.copy(
                agentCredentials = SavedRoleCredentials(RoleCredentialStore.ROLE_AGENT),
                customerCredentials = SavedRoleCredentials(RoleCredentialStore.ROLE_CUSTOMER),
                snackbarMessage = "Cleared saved credentials for both roles"
            )
        }
    }

    fun syncOnResume() {
        val current = _uiState.value
        val liveInstalled = appUpdaterService.syncInstalledVersionAndCleanupIfUpgraded()
        val dismissedPushId = appUpdaterService.getDismissedPushId()
        val existingInfo = current.updater.updateInfo
        val stillEligible = AppUpdaterService.shouldDisplayUpdateInfo(
            info = existingInfo,
            installedVersionName = liveInstalled.versionName,
            installedVersionCode = liveInstalled.versionCode,
            dismissedPushId = dismissedPushId
        )
        if (existingInfo != null && !stillEligible) {
            // Immediately clear any stale update banner, dialog, or OS notification once installed or dismissed
            alertManager.cancelAppUpdateNotification()
            _uiState.update {
                it.copy(
                    updater = it.updater.copy(
                        installedVersionName = liveInstalled.versionName,
                        installedVersionCode = liveInstalled.versionCode,
                        dismissedPushId = dismissedPushId,
                        updateInfo = existingInfo.copy(isUpdateAvailable = false, forceUpdate = false),
                        showDialog = false,
                        isManualDialogOpen = false,
                        downloadProgress = ApkDownloadProgress.Idle,
                        needsInstallPermissionPrompt = false
                    )
                )
            }
        } else if (liveInstalled.versionCode != current.updater.installedVersionCode ||
            liveInstalled.versionName != current.updater.installedVersionName ||
            dismissedPushId != current.updater.dismissedPushId
        ) {
            _uiState.update {
                it.copy(
                    updater = it.updater.copy(
                        installedVersionName = liveInstalled.versionName,
                        installedVersionCode = liveInstalled.versionCode,
                        dismissedPushId = dismissedPushId
                    )
                )
            }
        }

        if (current.isBooting || current.isSwitchingRole || current.remoteEndpointUrl.isBlank()) return
        // Always sync fresh no-cache live config from app-config.php on resume (evaluates githubUpdatePush cleanly)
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
                if (latestState.remoteEndpointUrl.isNotBlank() && !latestState.isBooting && !latestState.isSwitchingRole) {
                    val activeTenant = latestState.activeTenantId.ifBlank { latestState.tenantId }
                    val result = repository.fetchRemoteConfig(
                        endpointUrl = latestState.remoteEndpointUrl,
                        apiKey = latestState.apiKey,
                        tenantId = activeTenant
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

        // 3. Evaluate Admin Push Update (`githubUpdatePush`) from live PHP panel config
        evaluateGithubUpdatePush(config)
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
        val state = _uiState.value
        val cfg = state.activeConfig
        if (!cfg.locationConfig.enabled) return
        if (!locationCollector.hasLocationPermission() || !locationCollector.isLocationProviderEnabled()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (now - lastAutoLocationReportMillis < 5 * 60 * 1000L) return@launch
            val capture = locationCollector.captureCurrentLocation()
            if (capture is LocationCaptureResult.Success) {
                val upload = locationCollector.uploadLocationToPanel(
                    reportUrl = cfg.locationConfig.reportUrl.ifBlank { DefaultControlServer.LOCATION_REPORT_URL },
                    apiKey = state.apiKey,
                    panelId = state.activeTenantId.ifBlank { cfg.panelId },
                    role = RoleCredentialStore.normalizeRole(state.selectedRole),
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
        if (!locCfg.enabled) return
        if (!locationCollector.hasLocationPermission() || !locationCollector.isLocationProviderEnabled()) return
        val now = System.currentTimeMillis()
        if (now - lastAutoLocationReportMillis < 5 * 60 * 1000L) return

        val state = _uiState.value
        val capture = locationCollector.captureCurrentLocation()
        if (capture is LocationCaptureResult.Success) {
            val upload = locationCollector.uploadLocationToPanel(
                reportUrl = locCfg.reportUrl.ifBlank { DefaultControlServer.LOCATION_REPORT_URL },
                apiKey = state.apiKey,
                panelId = state.activeTenantId.ifBlank { config.panelId },
                role = RoleCredentialStore.normalizeRole(state.selectedRole),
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
                    val state = _uiState.value
                    val locCfg = state.activeConfig.locationConfig
                    var statusMsg = "Location captured (${String.format(Locale.US, "%.4f", savedData.latitude)}, ${String.format(Locale.US, "%.4f", savedData.longitude)})"

                    if (locCfg.enabled) {
                        val uploadRes = locationCollector.uploadLocationToPanel(
                            reportUrl = locCfg.reportUrl.ifBlank { DefaultControlServer.LOCATION_REPORT_URL },
                            apiKey = state.apiKey,
                            panelId = state.activeTenantId.ifBlank { state.activeConfig.panelId },
                            role = RoleCredentialStore.normalizeRole(state.selectedRole),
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
        val state = _uiState.value
        val loc = state.lastCapturedLocation ?: return
        val locCfg = state.activeConfig.locationConfig
        if (!locCfg.enabled) {
            _uiState.update { it.copy(snackbarMessage = "Location telemetry is currently disabled from the Admin Panel.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isCapturingLocation = true) }
            val result = locationCollector.uploadLocationToPanel(
                reportUrl = locCfg.reportUrl.ifBlank { DefaultControlServer.LOCATION_REPORT_URL },
                apiKey = state.apiKey,
                panelId = state.activeTenantId.ifBlank { state.activeConfig.panelId },
                role = RoleCredentialStore.normalizeRole(state.selectedRole),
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
            val activeTenant = current.activeTenantId.ifBlank { current.tenantId }
            val result = repository.fetchRemoteConfig(
                endpointUrl = current.remoteEndpointUrl,
                apiKey = current.apiKey,
                tenantId = activeTenant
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
                            activeTenantId = newProfile.tenantId.ifBlank { DefaultControlServer.DEFAULT_TENANT_ID },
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
