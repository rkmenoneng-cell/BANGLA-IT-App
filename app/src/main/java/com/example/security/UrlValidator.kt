package com.example.security

import android.net.Uri
import androidx.compose.ui.graphics.Color
import com.example.model.DrawerItemConfig
import com.example.model.IspToolsConfig
import com.example.model.NativeToolAction
import com.example.model.PingTargetConfig
import com.example.model.ReleaseHistoryItem
import com.example.model.ReleaseNotesConfig
import com.example.model.RemoteAppConfig
import com.example.model.TabCategory

object UrlValidator {

    private val allowedWebSchemes = setOf("http", "https")
    private val allowedExternalIntentSchemes = setOf("http", "https", "mailto", "tel")
    private val hostRegex = Regex("^[a-zA-Z0-9.-]{1,253}$")

    fun sanitizeWebUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val withScheme = if (!trimmed.contains("://") && !trimmed.startsWith("mailto:") && !trimmed.startsWith("tel:")) {
            "https://$trimmed"
        } else {
            trimmed
        }
        return try {
            val uri = Uri.parse(withScheme)
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme !in allowedWebSchemes) return null
            val host = uri.host?.trim()
            if (host.isNullOrEmpty() || host.contains(" ")) return null
            uri.toString()
        } catch (_: Exception) {
            null
        }
    }

    fun sanitizeExternalIntentUri(raw: String?): Uri? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        return try {
            val uri = Uri.parse(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme !in allowedExternalIntentSchemes) return null
            if (scheme in allowedWebSchemes && uri.host.isNullOrBlank()) return null
            uri
        } catch (_: Exception) {
            null
        }
    }

    fun sanitizeHost(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore(":")
        return if (hostRegex.matches(trimmed)) trimmed else null
    }

    fun extractHost(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return try {
            Uri.parse(url).host?.lowercase()?.removePrefix("www.")
        } catch (_: Exception) {
            null
        }
    }

    fun isSameOrAllowedHost(
        targetUrl: String,
        baseUrl: String,
        allowedHosts: List<String>
    ): Boolean {
        val targetHost = extractHost(targetUrl) ?: return false
        val baseHost = extractHost(baseUrl)
        if (baseHost != null && (targetHost == baseHost || targetHost.endsWith(".$baseHost"))) {
            return true
        }
        return allowedHosts.any { host ->
            val normalized = host.trim().lowercase().removePrefix("www.")
            normalized.isNotEmpty() && (targetHost == normalized || targetHost.endsWith(".$normalized"))
        }
    }

    fun parseHexColorOrNull(hex: String?): Color? {
        if (hex.isNullOrBlank()) return null
        val cleaned = hex.trim().removePrefix("#")
        if (cleaned.length != 6 && cleaned.length != 8) return null
        return try {
            val parsedLong = cleaned.toLong(16)
            if (cleaned.length == 6) {
                Color(0xFF000000L or parsedLong)
            } else {
                Color(parsedLong)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun sanitizeMenuItems(items: List<DrawerItemConfig>, prefix: String): List<DrawerItemConfig> {
        return items.mapIndexed { index, item ->
            val action = item.actionType.lowercase().trim().ifBlank { "webview" }
            val safeUrl = when {
                action in NativeToolAction.all -> ""
                action in setOf("call", "email", "external") -> sanitizeExternalIntentUri(item.url)?.toString() ?: ""
                action == "webview" -> sanitizeWebUrl(item.url) ?: ""
                else -> ""
            }
            item.copy(
                id = item.id.ifBlank { "${prefix}_$index" },
                title = item.title.trim().take(36).ifBlank { "Option ${index + 1}" },
                url = safeUrl,
                actionType = action,
                section = item.section.trim().take(28)
            )
        }.take(30)
    }

    private fun sanitizePingTargets(targets: List<PingTargetConfig>, fallback: List<PingTargetConfig>): List<PingTargetConfig> {
        val cleaned = targets.mapNotNull { target ->
            val safeHost = sanitizeHost(target.host) ?: return@mapNotNull null
            target.copy(
                name = target.name.trim().take(32).ifBlank { safeHost },
                host = safeHost,
                port = target.port.coerceIn(1, 65535),
                region = target.region.trim().take(24)
            )
        }.take(16)
        return cleaned.ifEmpty { fallback }
    }

    fun sanitizeConfig(raw: RemoteAppConfig): RemoteAppConfig {
        val safeBase = sanitizeWebUrl(raw.baseUrl) ?: RemoteAppConfig.defaultConfig().baseUrl
        val safeLogo = sanitizeWebUrl(raw.logoUrl) ?: ""
        val safeTabs = raw.navigation.bottomTabs
            .mapIndexedNotNull { index, tab ->
                val resolvedCategory = tab.resolvedCategory()
                val cleanUrl = when (resolvedCategory) {
                    TabCategory.CONTACT_ACTION, TabCategory.EXTERNAL_LINK -> {
                        sanitizeExternalIntentUri(tab.url)?.toString()
                            ?: sanitizeWebUrl(tab.url)
                            ?: return@mapIndexedNotNull null
                    }
                    else -> sanitizeWebUrl(tab.url) ?: return@mapIndexedNotNull null
                }
                tab.copy(
                    id = tab.id.ifBlank { "tab_$index" },
                    title = tab.title.trim().take(28).ifBlank { "Tab ${index + 1}" },
                    subtitle = tab.subtitle.trim().take(60),
                    url = cleanUrl,
                    iconUrl = sanitizeWebUrl(tab.iconUrl) ?: "",
                    category = resolvedCategory,
                    badgeText = tab.badgeText.trim().take(10)
                )
            }
            .take(30)

        val safeDrawerItems = sanitizeMenuItems(raw.navigation.drawerItems, "drawer")
        val safeTopMenuItems = sanitizeMenuItems(raw.navigation.topMenuItems, "topmenu")

        val safeFabUrl = if (raw.navigation.fab.openExternal) {
            sanitizeExternalIntentUri(raw.navigation.fab.url)?.toString() ?: ""
        } else {
            sanitizeWebUrl(raw.navigation.fab.url) ?: ""
        }

        val clampedAutoSync = when {
            raw.autoSyncSeconds <= 0 -> 0
            raw.autoSyncSeconds < 15 -> 15
            raw.autoSyncSeconds > 3600 -> 3600
            else -> raw.autoSyncSeconds
        }

        val clampedSplashMs = raw.splash.durationMs.coerceIn(300L, 3000L)
        val normalizedViewStyle = raw.navigation.resolvedTabViewStyle()

        val safeNotifications = raw.notifications.mapIndexed { idx, item ->
            item.copy(
                id = item.id.ifBlank { "notif_$idx" },
                title = item.title.trim().take(80).ifBlank { "Update" },
                message = item.message.trim().take(500),
                type = item.type.trim().lowercase().ifBlank { "notice" },
                timestamp = item.timestamp.trim().take(40),
                actionUrl = sanitizeWebUrl(item.actionUrl) ?: ""
            )
        }.take(40)

        val safeEmergency = raw.emergencyAlert.copy(
            id = raw.emergencyAlert.id.trim().take(64),
            title = raw.emergencyAlert.title.trim().take(90).ifBlank { "Emergency Alert" },
            message = raw.emergencyAlert.message.trim().take(600),
            voiceText = raw.emergencyAlert.voiceText.trim().take(500),
            voiceLanguage = raw.emergencyAlert.voiceLanguage.trim().take(16).ifBlank { "bn-BD" },
            actionUrl = sanitizeWebUrl(raw.emergencyAlert.actionUrl) ?: "",
            actionLabel = raw.emergencyAlert.actionLabel.trim().take(28).ifBlank { "View Details" }
        )

        val safeLocation = raw.locationConfig.copy(
            reportUrl = sanitizeWebUrl(raw.locationConfig.reportUrl) ?: "",
            label = raw.locationConfig.label.trim().take(60).ifBlank { "Location Telemetry" }
        )

        val safeTools = IspToolsConfig(
            speedTestUrl = sanitizeWebUrl(raw.ispTools.speedTestUrl)
                ?: IspToolsConfig.defaultTools().speedTestUrl,
            ispPingTargets = sanitizePingTargets(
                raw.ispTools.ispPingTargets,
                IspToolsConfig.defaultIspTargets()
            ),
            gamePingTargets = sanitizePingTargets(
                raw.ispTools.gamePingTargets,
                IspToolsConfig.defaultGameTargets()
            )
        )

        val safeReleaseInfo = ReleaseNotesConfig(
            versionName = raw.releaseInfo.versionName.trim().take(24)
                .ifBlank { raw.configVersion.trim().take(24).ifBlank { "3.0.1" } },
            versionCode = raw.releaseInfo.versionCode.coerceIn(1, 999999),
            buildNumber = raw.releaseInfo.buildNumber.trim().take(32),
            releasedAt = raw.releaseInfo.releasedAt.trim().take(48),
            summary = raw.releaseInfo.summary.trim().take(320),
            highlights = raw.releaseInfo.highlights
                .map { it.trim().take(180) }
                .filter { it.isNotBlank() }
                .take(20),
            history = raw.releaseInfo.history.map { entry ->
                ReleaseHistoryItem(
                    versionName = entry.versionName.trim().take(24),
                    buildNumber = entry.buildNumber.trim().take(32),
                    releasedAt = entry.releasedAt.trim().take(48),
                    highlights = entry.highlights
                        .map { it.trim().take(180) }
                        .filter { it.isNotBlank() }
                        .take(12)
                )
            }.filter { it.versionName.isNotBlank() || it.highlights.isNotEmpty() }.take(25)
        )

        return raw.copy(
            configVersion = raw.configVersion.trim().take(24).ifBlank { "3.0.0" },
            panelId = raw.panelId.trim().take(48).ifBlank { "default" },
            appName = raw.appName.trim().take(30).ifBlank { "Bangla IT" },
            tagline = raw.tagline.trim().take(60),
            logoUrl = safeLogo,
            baseUrl = safeBase,
            navigation = raw.navigation.copy(
                tabViewStyle = normalizedViewStyle,
                layoutMode = normalizedViewStyle,
                gridColumns = raw.navigation.gridColumns.coerceIn(2, 4),
                bottomTabs = safeTabs,
                topMenuItems = safeTopMenuItems,
                drawerItems = safeDrawerItems,
                fab = raw.navigation.fab.copy(
                    label = raw.navigation.fab.label.trim().take(20),
                    url = safeFabUrl
                )
            ),
            splash = raw.splash.copy(durationMs = clampedSplashMs),
            banner = raw.banner.copy(
                text = raw.banner.text.trim().take(160),
                url = sanitizeWebUrl(raw.banner.url) ?: ""
            ),
            notifications = safeNotifications,
            emergencyAlert = safeEmergency,
            locationConfig = safeLocation,
            ispTools = safeTools,
            releaseInfo = safeReleaseInfo,
            autoSyncSeconds = clampedAutoSync
        )
    }
}
