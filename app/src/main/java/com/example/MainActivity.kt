package com.example

import android.app.ActivityManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.NativeToolAction
import com.example.security.UrlValidator
import com.example.services.AppUpdaterService
import com.example.services.EmergencyAlertManager
import com.example.ui.studio.StudioScreen
import com.example.ui.theme.WebPulseTheme
import com.example.ui.tools.AppUpdaterDialog
import com.example.ui.tools.EmergencyAlertDialog
import com.example.ui.tools.IspToolScreen
import com.example.ui.tools.PermissionAndGpsEnforcementHost
import com.example.ui.tools.RoleOnboardingScreen
import com.example.ui.webview.DynamicAppShellScreen
import com.example.ui.webview.WebPulseViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: WebPulseViewModel by viewModels()
    private var hasSkippedInitialResume = false
    private val resumeCheckNonce = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingNotificationIntent(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(uiState.activeConfig.appName, uiState.activeConfig.theme.primaryColor) {
                applyDynamicTaskBranding(
                    appName = uiState.activeConfig.appName,
                    primaryColorHex = uiState.activeConfig.theme.primaryColor
                )
            }

            WebPulseTheme(themeConfig = uiState.activeConfig.theme) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when {
                        uiState.showStudio -> StudioScreen(
                            uiState = uiState,
                            onClose = viewModel::closeStudio,
                            onTestEndpoint = viewModel::testRemoteEndpoint,
                            onAddAndActivatePanel = viewModel::addAndActivateAdminPanel,
                            onSwitchPanel = viewModel::switchAdminPanel,
                            onDeletePanel = viewModel::deleteAdminPanel,
                            onToggleAutoSyncOnLaunch = viewModel::setAutoSyncOnLaunch,
                            onSyncAndReboot = viewModel::triggerManualReboot,
                            onShowMessage = viewModel::showMessage,
                            onClearSnackbar = viewModel::clearSnackbar
                        )

                        uiState.activeToolAction != null -> IspToolScreen(
                            activeToolAction = uiState.activeToolAction ?: NativeToolAction.SPEED_TEST,
                            uiState = uiState,
                            onClose = viewModel::closeTool,
                            onNavigateUrl = viewModel::navigateToUrl,
                            onToggleLocationSharing = viewModel::toggleLocationSharing,
                            onCaptureLocationNow = viewModel::captureCurrentLocationNow,
                            onUploadLocationNow = viewModel::uploadLastLocationToPanel,
                            onTriggerDemoEmergencyAlert = viewModel::triggerDemoEmergencyAlert,
                            onSyncNow = { viewModel.syncFromRemoteServer(showRebootSplash = false) },
                            onOpenAppUpdater = { viewModel.openAppUpdater(triggerCheck = false) },
                            onShowMessage = viewModel::showMessage
                        )

                        else -> DynamicAppShellScreen(
                            uiState = uiState,
                            onSelectTab = viewModel::selectTab,
                            onCloseGridDetail = viewModel::closeGridDetail,
                            onNavigateUrl = viewModel::navigateToUrl,
                            onPageMetadataChanged = viewModel::updatePageMetadata,
                            onOpenTool = viewModel::openTool,
                            onSyncAndReboot = viewModel::triggerManualReboot,
                            onOpenStudio = viewModel::openStudio,
                            onOpenRoleSwitcher = viewModel::openRoleSwitcher,
                            onOpenAppUpdater = { viewModel.openAppUpdater(triggerCheck = true) },
                            onDismissUpdateBanner = viewModel::dismissUpdateBanner,
                            onSaveRoleCredentials = { role, user, pass ->
                                viewModel.saveRoleCredentials(role, user, pass, showToast = true)
                            },
                            onClearRoleCredentials = viewModel::clearRoleCredentials,
                            onClearAllCredentials = viewModel::clearAllCredentials,
                            onWebViewCredentialsCaptured = { role, user, pass ->
                                viewModel.saveRoleCredentials(role, user, pass, showToast = false)
                            },
                            onClearSnackbar = viewModel::clearSnackbar,
                            onShowMessage = viewModel::showMessage
                        )
                    }

                    // First-launch & Switch Role screen ("আপনি কি একজন গ্রাহক নাকি একজন এজেন্ট?")
                    if (uiState.showRoleOnboarding && !uiState.isBooting) {
                        RoleOnboardingScreen(
                            config = uiState.activeConfig,
                            currentRole = uiState.selectedRole,
                            hasAgentSavedCreds = uiState.agentCredentials.isComplete,
                            hasCustomerSavedCreds = uiState.customerCredentials.isComplete,
                            isSwitching = uiState.isSwitchingRole,
                            canDismiss = uiState.isRoleOnboardingDismissible,
                            onSelectRole = viewModel::selectUserRole,
                            onDismiss = viewModel::dismissRoleSwitcher
                        )
                    }

                    // Push-Controlled In-App Update Popup:
                    // Appears automatically ONLY when githubUpdatePush.active == true, pushId is non-empty,
                    // pushId != dismissed_push_id, and target version is not already installed (or on manual open).
                    val pendingUpdateInfo = uiState.updater.updateInfo
                    val canShowUpdateDialog = AppUpdaterService.shouldDisplayUpdateInfo(
                        info = pendingUpdateInfo,
                        installedVersionName = uiState.updater.installedVersionName,
                        installedVersionCode = uiState.updater.installedVersionCode,
                        dismissedPushId = uiState.updater.dismissedPushId,
                        ignoreDismissedPush = uiState.updater.isManualDialogOpen
                    )
                    if (uiState.updater.showDialog && canShowUpdateDialog && !uiState.isBooting && !uiState.showRoleOnboarding) {
                        AppUpdaterDialog(
                            config = uiState.activeConfig,
                            installedVersionName = uiState.updater.installedVersionName,
                            installedVersionCode = uiState.updater.installedVersionCode,
                            updateInfo = pendingUpdateInfo,
                            downloadProgress = uiState.updater.downloadProgress,
                            needsInstallPermissionPrompt = uiState.updater.needsInstallPermissionPrompt,
                            onUpdateNow = viewModel::startUpdateDownloadAndInstall,
                            onOpenInstallPermissionSettings = viewModel::openInstallUnknownAppsSettings,
                            onOpenFallbackDownloadPage = viewModel::openUpdateFallbackPage,
                            onDismiss = viewModel::dismissAppUpdaterDialog
                        )
                    }

                    // Continuous GPS, Location Permission & Notification Compliance Enforcement
                    PermissionAndGpsEnforcementHost(
                        isBooting = uiState.isBooting || uiState.showRoleOnboarding,
                        locationConfigEnabled = uiState.activeConfig.locationConfig.enabled,
                        emergencyAlertActive = uiState.activeEmergencyPopup != null,
                        resumeCheckNonce = resumeCheckNonce.intValue,
                        emergencyArrivalNonce = uiState.emergencyArrivalNonce,
                        onLocationAndGpsReady = viewModel::onLocationAndGpsReady
                    )

                    // Persistent Emergency Alert Popup stays above every screen until explicitly acknowledged
                    uiState.activeEmergencyPopup?.let { alert ->
                        EmergencyAlertDialog(
                            alert = alert,
                            onReplayVoice = viewModel::replayEmergencyVoice,
                            onOpenActionUrl = { url ->
                                viewModel.acknowledgeEmergencyAlert()
                                viewModel.navigateToUrl(url)
                            },
                            onAcknowledgeAndDismiss = viewModel::acknowledgeEmergencyAlert
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeCheckNonce.intValue += 1
        viewModel.retryPendingInstallIfAllowed()
        if (hasSkippedInitialResume) {
            viewModel.syncOnResume()
        } else {
            hasSkippedInitialResume = true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingNotificationIntent(intent)
    }

    private fun handleIncomingNotificationIntent(intent: Intent?) {
        if (intent == null) return
        when {
            intent.getBooleanExtra(EmergencyAlertManager.EXTRA_OPEN_APP_UPDATER, false) -> {
                viewModel.openAppUpdater(triggerCheck = viewModel.uiState.value.updater.updateInfo == null)
            }
            intent.getBooleanExtra(EmergencyAlertManager.EXTRA_OPEN_NOTIFICATIONS, false) -> {
                viewModel.openTool(NativeToolAction.NOTIFICATIONS)
            }
            intent.getBooleanExtra(EmergencyAlertManager.EXTRA_OPEN_EMERGENCY, false) -> {
                viewModel.syncFromRemoteServer(showRebootSplash = false, silentOnNoChange = true)
            }
        }
    }

    private fun applyDynamicTaskBranding(appName: String, primaryColorHex: String) {
        val label = appName.trim().ifBlank { getString(R.string.app_name) }
        val primaryArgb = UrlValidator.parseHexColorOrNull(primaryColorHex)?.toArgb()
        runCatching {
            val desc = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                    val builder = ActivityManager.TaskDescription.Builder().setLabel(label)
                    if (primaryArgb != null) builder.setPrimaryColor(primaryArgb)
                    builder.build()
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    @Suppress("DEPRECATION")
                    if (primaryArgb != null) {
                        ActivityManager.TaskDescription(label, 0, primaryArgb)
                    } else {
                        ActivityManager.TaskDescription(label)
                    }
                }
                else -> {
                    @Suppress("DEPRECATION")
                    if (primaryArgb != null) {
                        ActivityManager.TaskDescription(label, null, primaryArgb)
                    } else {
                        ActivityManager.TaskDescription(label)
                    }
                }
            }
            setTaskDescription(desc)
        }
    }
}
