package com.example.ui.tools

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

private enum class ComplianceIssue {
    NOTIFICATIONS_DISABLED,
    LOCATION_PERMISSION_MISSING,
    GPS_PROVIDER_DISABLED
}

@Composable
fun PermissionAndGpsEnforcementHost(
    isBooting: Boolean,
    locationConfigEnabled: Boolean,
    emergencyAlertActive: Boolean,
    resumeCheckNonce: Int,
    emergencyArrivalNonce: Int,
    onLocationAndGpsReady: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    var hasAutoRequestedNotif by remember { mutableStateOf(false) }
    var hasAutoRequestedLocation by remember { mutableStateOf(false) }
    var dismissedForNonce by remember { mutableStateOf(-1) }
    var activeIssue by remember { mutableStateOf<ComplianceIssue?>(null) }
    var locationPermanentlyDenied by remember { mutableStateOf(false) }
    var notifPermanentlyDenied by remember { mutableStateOf(false) }

    fun evaluateCompliance(): ComplianceIssue? {
        val notifPermissionGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val osNotificationsEnabled = runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(true)

        if (!notifPermissionGranted || !osNotificationsEnabled) {
            return ComplianceIssue.NOTIFICATIONS_DISABLED
        }

        if (locationConfigEnabled) {
            val fineGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val coarseGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val hasLocPerm = fineGranted || coarseGranted

            if (!hasLocPerm) {
                return ComplianceIssue.LOCATION_PERMISSION_MISSING
            }

            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val gpsOn = runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
            val netOn = runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)
            if (!gpsOn && !netOn) {
                return ComplianceIssue.GPS_PROVIDER_DISABLED
            }
        }
        return null
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (!granted && activity != null) {
            val showFineRationale = ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
            val showCoarseRationale = ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
            locationPermanentlyDenied = !showFineRationale && !showCoarseRationale
        } else if (granted) {
            locationPermanentlyDenied = false
        }
        val nextIssue = evaluateCompliance()
        activeIssue = nextIssue
        if (nextIssue == null && locationConfigEnabled) {
            onLocationAndGpsReady()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && activity != null) {
            notifPermanentlyDenied = !ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            )
        } else if (granted) {
            notifPermanentlyDenied = false
        }
        val nextIssue = evaluateCompliance()
        if (nextIssue == ComplianceIssue.LOCATION_PERMISSION_MISSING && !hasAutoRequestedLocation) {
            hasAutoRequestedLocation = true
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        } else {
            activeIssue = nextIssue
            if (nextIssue == null && locationConfigEnabled) {
                onLocationAndGpsReady()
            }
        }
    }

    // Re-evaluate on startup completion, every Activity.onResume(), remote locationConfig toggle, or incoming emergencyAlert
    val checkKey = resumeCheckNonce * 1000 + emergencyArrivalNonce
    LaunchedEffect(isBooting, locationConfigEnabled, resumeCheckNonce, emergencyArrivalNonce) {
        if (isBooting) return@LaunchedEffect
        val issue = evaluateCompliance()

        when (issue) {
            ComplianceIssue.NOTIFICATIONS_DISABLED -> {
                val canAskRuntime = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                if (canAskRuntime && !hasAutoRequestedNotif) {
                    hasAutoRequestedNotif = true
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    activeIssue = issue
                }
            }

            ComplianceIssue.LOCATION_PERMISSION_MISSING -> {
                if (!hasAutoRequestedLocation) {
                    hasAutoRequestedLocation = true
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                } else {
                    activeIssue = issue
                }
            }

            ComplianceIssue.GPS_PROVIDER_DISABLED -> {
                activeIssue = issue
            }

            null -> {
                activeIssue = null
                if (locationConfigEnabled) {
                    onLocationAndGpsReady()
                }
            }
        }
    }

    val issueToShow = activeIssue
    if (issueToShow != null && !emergencyAlertActive && dismissedForNonce != checkKey) {
        when (issueToShow) {
            ComplianceIssue.GPS_PROVIDER_DISABLED -> {
                AlertDialog(
                    onDismissRequest = { dismissedForNonce = checkKey },
                    shape = RoundedCornerShape(24.dp),
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.LocationOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(32.dp)
                        )
                    },
                    title = {
                        Text(
                            text = "Turn On GPS Location",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Text(
                            text = "Your device GPS / Location Services are currently turned OFF. Please turn Location back on in Android Settings so Bangla IT can verify your ISP service area.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                openLocationSourceSettings(context)
                            },
                            modifier = Modifier.testTag("compliance_open_gps_settings_button")
                        ) {
                            Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open GPS Settings")
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = { dismissedForNonce = checkKey },
                            modifier = Modifier.testTag("compliance_dismiss_gps_button")
                        ) {
                            Text("Not Now")
                        }
                    }
                )
            }

            ComplianceIssue.LOCATION_PERMISSION_MISSING -> {
                AlertDialog(
                    onDismissRequest = { dismissedForNonce = checkKey },
                    shape = RoundedCornerShape(24.dp),
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.LocationOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                    },
                    title = {
                        Text(
                            text = "Location Permission Required",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Text(
                            text = "Bangla IT requires Location access as configured by your ISP Control Panel. Please grant Location permission so service diagnostics and check-in work properly.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                if (locationPermanentlyDenied) {
                                    openAppDetailsSettings(context)
                                } else {
                                    locationPermissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                }
                            },
                            modifier = Modifier.testTag("compliance_allow_location_button")
                        ) {
                            Text(if (locationPermanentlyDenied) "App Settings" else "Allow Location")
                        }
                    },
                    dismissButton = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!locationPermanentlyDenied) {
                                OutlinedButton(onClick = { openAppDetailsSettings(context) }) {
                                    Text("Settings")
                                }
                            }
                            TextButton(
                                onClick = { dismissedForNonce = checkKey },
                                modifier = Modifier.testTag("compliance_dismiss_location_button")
                            ) {
                                Text("Not Now")
                            }
                        }
                    }
                )
            }

            ComplianceIssue.NOTIFICATIONS_DISABLED -> {
                val needsOsSettings = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    notifPermanentlyDenied ||
                    !runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(true)

                AlertDialog(
                    onDismissRequest = { dismissedForNonce = checkKey },
                    shape = RoundedCornerShape(24.dp),
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.NotificationsOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(32.dp)
                        )
                    },
                    title = {
                        Text(
                            text = "Enable Notifications",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Notifications are currently turned OFF for Bangla IT. Enable notifications so you immediately receive urgent ISP alerts, outage updates, and emergency voice announcements even in the background.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                if (needsOsSettings || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                    openAppNotificationSettings(context)
                                } else {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            modifier = Modifier.testTag("compliance_enable_notifications_button")
                        ) {
                            Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (needsOsSettings) "Notification Settings" else "Allow Notifications")
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = { dismissedForNonce = checkKey },
                            modifier = Modifier.testTag("compliance_dismiss_notif_button")
                        ) {
                            Text("Not Now")
                        }
                    }
                )
            }
        }
    }
}

private fun openLocationSourceSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }.onFailure {
        openAppDetailsSettings(context)
    }
}

private fun openAppNotificationSettings(context: Context) {
    runCatching {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(intent)
    }.onFailure {
        openAppDetailsSettings(context)
    }
}

private fun openAppDetailsSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
