package com.example.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.model.RemoteAppConfig
import com.example.services.ApkDownloadProgress
import com.example.services.AppUpdateInfo
import com.example.services.AppUpdaterService
import com.example.ui.components.DynamicAppLogo
import java.util.Locale

@Composable
fun AppUpdateAvailableBanner(
    updateInfo: AppUpdateInfo,
    onOpenUpdater: () -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strictlyNewer = updateInfo.isUpdateAvailable && AppUpdaterService.isStrictUpdateAvailable(
        currentVersionName = updateInfo.installedVersionName,
        currentVersionCode = updateInfo.installedVersionCode,
        remoteVersionName = updateInfo.remoteVersionName,
        remoteVersionCode = updateInfo.remoteVersionCode,
        hasExplicitRemoteVersionCode = updateInfo.hasRemoteVersionCode
    )
    if (!strictlyNewer) return

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier
            .fillMaxWidth()
            .testTag("app_update_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.updater_new_version_banner_msg),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${updateInfo.formattedCurrentVersion()} → ${updateInfo.formattedNewVersion()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = onOpenUpdater,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.testTag("app_update_banner_button")
            ) {
                Text(
                    text = stringResource(R.string.updater_update_now),
                    style = MaterialTheme.typography.labelMedium
                )
            }
            if (!updateInfo.forceUpdate) {
                IconButton(
                    onClick = onDismissBanner,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("app_update_banner_dismiss")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_close),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AppUpdaterDialog(
    config: RemoteAppConfig,
    installedVersionName: String,
    installedVersionCode: Long,
    updateInfo: AppUpdateInfo?,
    downloadProgress: ApkDownloadProgress,
    needsInstallPermissionPrompt: Boolean,
    onUpdateNow: () -> Unit,
    onOpenInstallPermissionSettings: () -> Unit,
    onOpenFallbackDownloadPage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    // Strictly never render the update dialog unless a genuine newer version exists
    val info = updateInfo ?: return
    val isGenuineUpdate = info.isUpdateAvailable && AppUpdaterService.isStrictUpdateAvailable(
        currentVersionName = installedVersionName,
        currentVersionCode = installedVersionCode,
        remoteVersionName = info.remoteVersionName,
        remoteVersionCode = info.remoteVersionCode,
        hasExplicitRemoteVersionCode = info.hasRemoteVersionCode
    )
    if (!isGenuineUpdate) return

    val forceUpdate = info.forceUpdate
    val isDownloading = downloadProgress is ApkDownloadProgress.Downloading
    val canDismiss = !forceUpdate && !isDownloading
    val changelogLines = info.resolvedChangelogLines()

    Dialog(
        onDismissRequest = { if (canDismiss) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = canDismiss,
            dismissOnClickOutside = canDismiss,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            tonalElevation = 8.dp,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .testTag("app_updater_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header with app logo, title & badge
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    DynamicAppLogo(
                        logoUrl = config.logoUrl,
                        size = 54.dp,
                        cornerRadius = 16.dp,
                        cacheKeySalt = config.updatedAt
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NewReleases,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.updater_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = info.displayTagOrVersion(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (forceUpdate) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            text = if (forceUpdate) "REQUIRED" else "NEW",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                // Clear Bengali update notification message
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.updater_new_version_banner_msg),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )

                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f)
                        )

                        val cleanInstalledName = AppUpdaterService.normalizeVersionName(installedVersionName)
                            .ifBlank { installedVersionName }
                        val cleanRemoteName = AppUpdaterService.normalizeVersionName(info.remoteVersionName)
                            .ifBlank { info.remoteVersionName }

                        VersionDetailRow(
                            label = "Current Installed Version:",
                            value = cleanInstalledName,
                            valueColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                        VersionDetailRow(
                            label = "New Available Version:",
                            value = cleanRemoteName,
                            valueColor = MaterialTheme.colorScheme.primary,
                            boldValue = true
                        )

                        val metaParts = buildList {
                            if (info.apkSizeBytes > 0L) add(formatMegabytes(info.apkSizeBytes))
                            if (info.publishedAt.isNotBlank()) add(info.publishedAt)
                            if (info.sourceLabel.isNotBlank()) add(info.sourceLabel)
                        }
                        if (metaParts.isNotEmpty()) {
                            Text(
                                text = metaParts.joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                            )
                        }
                    }
                }

                // What's New / Changes section (always includes fallback text if release notes are empty)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.updater_whats_new_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    changelogLines.forEach { change ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = change,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Download progress / Error / Unknown Sources permission prompt
                when (downloadProgress) {
                    is ApkDownloadProgress.Downloading -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val pctText = if (downloadProgress.percent >= 0) {
                                "${downloadProgress.percent}%"
                            } else {
                                formatMegabytes(downloadProgress.downloadedBytes)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Downloading update APK…",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = pctText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (downloadProgress.percent >= 0) {
                                LinearProgressIndicator(
                                    progress = { downloadProgress.percent / 100f },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                )
                            }
                        }
                    }

                    is ApkDownloadProgress.Error -> {
                        Text(
                            text = downloadProgress.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    else -> Unit
                }

                if (needsInstallPermissionPrompt) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Security,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Enable \"Allow from this source\" to install the downloaded APK, then return to Bangla IT.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            OutlinedButton(
                                onClick = onOpenInstallPermissionSettings,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("updater_allow_unknown_sources_button")
                            ) {
                                Text("Open Install Permission Settings")
                            }
                        }
                    }
                }

                // Action buttons: Update Now & Later
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!forceUpdate) {
                        OutlinedButton(
                            onClick = onDismiss,
                            enabled = !isDownloading,
                            modifier = Modifier
                                .weight(0.85f)
                                .testTag("updater_later_button")
                        ) {
                            Text(stringResource(R.string.updater_later))
                        }
                    }
                    Button(
                        onClick = onUpdateNow,
                        enabled = !isDownloading,
                        modifier = Modifier
                            .weight(1.3f)
                            .testTag("updater_update_now_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.updater_update_now))
                    }
                }

                if (info.fallbackPageUrl.isNotBlank()) {
                    TextButton(
                        onClick = { onOpenFallbackDownloadPage(info.fallbackPageUrl) },
                        enabled = !isDownloading,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .testTag("updater_open_page_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("GitHub Release Page")
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionDetailRow(
    label: String,
    value: String,
    valueColor: Color,
    boldValue: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (boldValue) FontWeight.Bold else FontWeight.Medium,
            color = valueColor
        )
    }
}

private fun formatMegabytes(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
