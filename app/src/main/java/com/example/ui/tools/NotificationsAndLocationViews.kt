package com.example.ui.tools

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.services.AppUpdaterService
import com.example.services.EmergencyAlertManager
import com.example.services.LocationCollector
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.webview.WebPulseUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LocationTelemetryView(
    uiState: WebPulseUiState,
    onToggleLocationSharing: (Boolean) -> Unit,
    onCaptureLocationNow: () -> Unit,
    onUploadLocationNow: () -> Unit
) {
    val context = LocalContext.current
    val collector = remember(context) { LocationCollector(context) }
    var hasPermission by remember { mutableStateOf(collector.hasLocationPermission()) }
    var permissionDeniedNote by remember { mutableStateOf(false) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        hasPermission = granted
        permissionDeniedNote = !granted
        if (granted) {
            onCaptureLocationNow()
        }
    }

    val lastLoc = uiState.lastCapturedLocation
    val reportUrl = uiState.activeConfig.locationConfig.reportUrl
    val formatter = remember { SimpleDateFormat("MMM d, yyyy HH:mm:ss", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Filled.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text(
                            text = uiState.activeConfig.locationConfig.label.ifBlank { "Location Data Collection" },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Collect foreground GPS/network coordinates for ISP service mapping, outage diagnostics, and future hosting workflows.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Allow Location Collection", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Saves coordinates locally & enables panel check-in",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.locationSharingEnabled,
                        onCheckedChange = { enabled ->
                            onToggleLocationSharing(enabled)
                            if (enabled && !hasPermission) {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                        Manifest.permission.ACCESS_FINE_LOCATION
                                    )
                                )
                            }
                        },
                        modifier = Modifier.testTag("location_opt_in_switch")
                    )
                }

                if (permissionDeniedNote) {
                    Text(
                        text = "Location permission was denied. Enable Location access in system settings to collect coordinates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusError
                    )
                }

                Button(
                    onClick = {
                        if (hasPermission) {
                            onCaptureLocationNow()
                        } else {
                            locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                    Manifest.permission.ACCESS_FINE_LOCATION
                                )
                            )
                        }
                    },
                    enabled = !uiState.isCapturingLocation,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("capture_location_button")
                ) {
                    if (uiState.isCapturingLocation) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Icon(Icons.Filled.GpsFixed, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (uiState.isCapturingLocation) "Acquiring GPS Fix…" else "Capture Current Location")
                }
            }
        }

        if (lastLoc != null && lastLoc.capturedAtMillis > 0L) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Latest Captured Coordinates", style = MaterialTheme.typography.titleMedium)
                    LocationDataRow("Latitude", String.format(Locale.US, "%.6f", lastLoc.latitude))
                    LocationDataRow("Longitude", String.format(Locale.US, "%.6f", lastLoc.longitude))
                    LocationDataRow("Accuracy", "±${String.format(Locale.US, "%.1f", lastLoc.accuracyMeters)} m")
                    LocationDataRow("Provider", lastLoc.provider.uppercase())
                    LocationDataRow("Captured At", formatter.format(Date(lastLoc.capturedAtMillis)))
                    if (lastLoc.lastUploadedAtMillis > 0L) {
                        LocationDataRow("Uploaded to Panel", formatter.format(Date(lastLoc.lastUploadedAtMillis)))
                    }

                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = onUploadLocationNow,
                        enabled = reportUrl.isNotBlank() && !uiState.isCapturingLocation,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("upload_location_to_panel_button")
                    ) {
                        Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (reportUrl.isNotBlank()) "Send Location to PHP Panel"
                            else "Set locationConfig.reportUrl in PHP Panel to Upload"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationDataRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun NotificationsPanelView(
    uiState: WebPulseUiState,
    onOpenUrl: (String) -> Unit,
    onTriggerDemoEmergency: () -> Unit,
    onSyncNow: () -> Unit,
    onOpenAppUpdater: () -> Unit
) {
    val context = LocalContext.current
    val alertManager = remember(context) { EmergencyAlertManager(context) }
    var notifPermissionGranted by remember { mutableStateOf(alertManager.hasNotificationPermission()) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifPermissionGranted = granted
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Android 13+ Notification Permission Card for Background Heads-Up Emergency Popups
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermissionGranted) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = StatusWarning.copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Enable Background Emergency Popups",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Allow notifications so emergency alerts appear as a persistent heads-up popup even while this app is in the background.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        modifier = Modifier.testTag("request_notification_permission_button")
                    ) {
                        Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Allow Notifications")
                    }
                }
            }
        }

        // Strictly guarded App Update Card (shown ONLY when a genuinely newer version exists)
        val pendingAppUpdate = uiState.updater.updateInfo?.takeIf { info ->
            info.isUpdateAvailable && AppUpdaterService.isStrictUpdateAvailable(
                currentVersionName = uiState.updater.installedVersionName,
                currentVersionCode = uiState.updater.installedVersionCode,
                remoteVersionName = info.remoteVersionName,
                remoteVersionCode = info.remoteVersionCode,
                hasExplicitRemoteVersionCode = info.hasRemoteVersionCode
            )
        }
        if (pendingAppUpdate != null) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("notifications_app_update_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SystemUpdate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "নতুন ভার্সন এভেলেবল, ইউ ক্যান আপডেট নাউ",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Text(
                                text = pendingAppUpdate.displayTagOrVersion(),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Text(
                        text = "Current Version: ${pendingAppUpdate.formattedCurrentVersion()}\nNew Version: ${pendingAppUpdate.formattedNewVersion()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )

                    pendingAppUpdate.resolvedChangelogLines().take(4).forEach { line ->
                        Text(
                            text = "• $line",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
                        )
                    }

                    Button(
                        onClick = onOpenAppUpdater,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("notifications_update_now_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Update Now")
                    }
                }
            }
        }

        // Actions Header Card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Emergency Voice & Live Notices", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Urgent ISP messages, updates, and emergency voice announcements pushed from your PHP Hosting Panel appear here. Emergency voice alerts speak once per dispatch while keeping the popup visible until acknowledged.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onSyncNow,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Check Server")
                    }
                    Button(
                        onClick = onTriggerDemoEmergency,
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("test_emergency_voice_popup_button")
                    ) {
                        Icon(Icons.Filled.Campaign, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Test Voice Alert")
                    }
                }
            }
        }

        // Active Remote Notifications List
        val notifications = uiState.activeConfig.notifications
        if (notifications.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "No notices or urgent updates published by the Admin Panel right now.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(18.dp)
                )
            }
        } else {
            notifications.forEach { item ->
                val chipColor = when {
                    item.isUrgent || item.type == "urgent" -> StatusError
                    item.type == "update" -> MaterialTheme.colorScheme.primary
                    else -> StatusSuccess
                }
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = chipColor
                            ) {
                                Text(
                                    text = if (item.isUrgent) "URGENT" else item.type.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                            if (item.timestamp.isNotBlank()) {
                                Text(
                                    text = item.timestamp,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = item.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (item.actionUrl.isNotBlank()) {
                            OutlinedButton(onClick = { onOpenUrl(item.actionUrl) }) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open Link")
                            }
                        }
                    }
                }
            }
        }
    }
}
