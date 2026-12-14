package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.NativeToolAction
import com.example.services.EmergencyAlertManager
import com.example.ui.studio.StudioScreen
import com.example.ui.theme.WebPulseTheme
import com.example.ui.tools.EmergencyAlertDialog
import com.example.ui.tools.IspToolScreen
import com.example.ui.tools.PermissionAndGpsEnforcementHost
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
                            onClearSnackbar = viewModel::clearSnackbar,
                            onShowMessage = viewModel::showMessage
                        )
                    }

                    // Continuous GPS, Location Permission & Notification Compliance Enforcement
                    PermissionAndGpsEnforcementHost(
                        isBooting = uiState.isBooting,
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
        if (intent.getBooleanExtra(EmergencyAlertManager.EXTRA_OPEN_NOTIFICATIONS, false)) {
            viewModel.openTool(NativeToolAction.NOTIFICATIONS)
        } else if (intent.getBooleanExtra(EmergencyAlertManager.EXTRA_OPEN_EMERGENCY, false)) {
            viewModel.syncFromRemoteServer(showRebootSplash = false, silentOnNoChange = true)
        }
    }
}
