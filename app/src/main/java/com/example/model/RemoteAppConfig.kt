package com.example.model

import com.squareup.moshi.JsonClass

/**
 * Supported tab content categories controlled remotely by the PHP Web Hosting Admin Panel.
 */
object TabCategory {
    const val WEBVIEW = "webview"
    const val VIDEO_PLAYER = "video_player"
    const val AUDIO_STREAM = "audio_stream"
    const val PDF_VIEWER = "pdf_viewer"
    const val IMAGE_VIEWER = "image_viewer"
    const val EXTERNAL_LINK = "external_link"
    const val CONTACT_ACTION = "contact_action"

    val all: Set<String> = setOf(
        WEBVIEW,
        VIDEO_PLAYER,
        AUDIO_STREAM,
        PDF_VIEWER,
        IMAGE_VIEWER,
        EXTERNAL_LINK,
        CONTACT_ACTION
    )

    fun displayLabel(category: String): String = when (category.lowercase().trim()) {
        VIDEO_PLAYER -> "Video Player"
        AUDIO_STREAM -> "Audio Stream"
        PDF_VIEWER -> "PDF / Docs"
        IMAGE_VIEWER -> "Image View"
        EXTERNAL_LINK -> "External Link"
        CONTACT_ACTION -> "Quick Contact"
        else -> "WebView"
    }
}

/**
 * Supported tab view layout styles controlled remotely by the PHP Web Hosting Admin Panel.
 */
object TabViewStyle {
    const val BOTTOM = "bottom"
    const val TOP = "top"
    const val SIDEBAR = "sidebar"
    const val GRID = "grid"
    const val BOTH = "both"
    const val FULLSCREEN = "fullscreen"

    fun normalize(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "bottom", "bottom_bar", "bottom_tabs" -> BOTTOM
        "top", "top_bar", "top_tabs" -> TOP
        "sidebar", "drawer", "side_bar" -> SIDEBAR
        "grid", "grid_view", "grid_launcher" -> GRID
        "both", "bottom_and_sidebar" -> BOTH
        "fullscreen", "none" -> FULLSCREEN
        else -> BOTH
    }

    fun displayLabel(style: String): String = when (normalize(style)) {
        TOP -> "Top Tabs"
        SIDEBAR -> "Sidebar Menu"
        GRID -> "Grid Launcher"
        BOTH -> "Bottom + Sidebar"
        FULLSCREEN -> "Fullscreen"
        else -> "Bottom Tabs"
    }
}

/**
 * Built-in native tool action types that can be added, renamed, or removed from the PHP Control Panel.
 */
object NativeToolAction {
    const val SPEED_TEST = "tool_speed_test"
    const val ISP_PING = "tool_isp_ping"
    const val GAME_PING = "tool_game_ping"
    const val NETWORK_INFO = "tool_network_info"
    const val DNS_LOOKUP = "tool_dns_lookup"
    const val LOCATION = "tool_location"
    const val NOTIFICATIONS = "tool_notifications"

    val all: Set<String> = setOf(
        SPEED_TEST,
        ISP_PING,
        GAME_PING,
        NETWORK_INFO,
        DNS_LOOKUP,
        LOCATION,
        NOTIFICATIONS
    )
}

@JsonClass(generateAdapter = true)
data class RemoteAppConfig(
    val configVersion: String = "3.0.0",
    val updatedAt: String = "",
    val panelId: String = "banglait_default",
    val appName: String = "Bangla IT",
    val tagline: String = "ISP Portal & Network Suite",
    val logoUrl: String = "",
    val baseUrl: String = "https://isp.tnrsoft.com/",
    val theme: ThemeConfig = ThemeConfig(),
    val navigation: NavigationConfig = NavigationConfig(),
    val webView: WebViewSettingsConfig = WebViewSettingsConfig(),
    val splash: SplashConfig = SplashConfig(),
    val banner: BannerConfig = BannerConfig(),
    val maintenance: MaintenanceConfig = MaintenanceConfig(),
    val notifications: List<RemoteNotificationItem> = emptyList(),
    val emergencyAlert: EmergencyAlertConfig = EmergencyAlertConfig(),
    val locationConfig: LocationTelemetryConfig = LocationTelemetryConfig(),
    val ispTools: IspToolsConfig = IspToolsConfig(),
    val releaseInfo: ReleaseNotesConfig = ReleaseNotesConfig(),
    val roleOnboarding: RoleOnboardingConfig = RoleOnboardingConfig(),
    val hybridAppUpdater: HybridAppUpdaterConfig = HybridAppUpdaterConfig(),
    val githubUpdatePush: GithubUpdatePushConfig = GithubUpdatePushConfig(),
    val autoSyncSeconds: Int = 30
) {
    companion object {
        fun defaultConfig(): RemoteAppConfig = RemoteAppConfig(
            configVersion = "3.0.0",
            updatedAt = "Bangla IT Default Profile",
            panelId = "banglait_default",
            appName = "Bangla IT",
            tagline = "ISP Portal & Network Suite",
            logoUrl = "",
            baseUrl = "https://isp.tnrsoft.com/",
            theme = ThemeConfig(
                primaryColor = "#2563EB",
                secondaryColor = "#0D9488",
                surfaceMode = "system"
            ),
            navigation = NavigationConfig(
                tabViewStyle = TabViewStyle.BOTH,
                gridColumns = 2,
                showTopBar = true,
                showProgressBar = true,
                showUrlSubtitle = false,
                showShareAction = false,
                showRefreshAction = true,
                studioAccessMode = "toolbar",
                bottomTabs = listOf(
                    TabItemConfig(
                        id = "isp",
                        title = "ISP",
                        subtitle = "ISP Management Portal",
                        url = "https://isp.tnrsoft.com/",
                        icon = "router",
                        category = TabCategory.WEBVIEW
                    ),
                    TabItemConfig(
                        id = "user",
                        title = "User",
                        subtitle = "Customer Self-Care",
                        url = "https://care.banglait.net",
                        icon = "profile",
                        category = TabCategory.WEBVIEW
                    ),
                    TabItemConfig(
                        id = "bangla_it",
                        title = "Bangla IT",
                        subtitle = "Official Website",
                        url = "https://banglait.net/",
                        icon = "globe",
                        category = TabCategory.WEBVIEW
                    ),
                    TabItemConfig(
                        id = "support",
                        title = "Support",
                        subtitle = "Contact & Help Desk",
                        url = "https://banglait.net/#contact",
                        icon = "support",
                        category = TabCategory.WEBVIEW
                    )
                ),
                topMenuItems = listOf(
                    DrawerItemConfig(
                        id = "top_speed_test",
                        title = "Speed Test",
                        icon = "speed",
                        actionType = NativeToolAction.SPEED_TEST
                    ),
                    DrawerItemConfig(
                        id = "top_isp_ping",
                        title = "ISP Ping Test",
                        icon = "ping",
                        actionType = NativeToolAction.ISP_PING
                    ),
                    DrawerItemConfig(
                        id = "top_game_ping",
                        title = "Game Ping Test",
                        icon = "game",
                        actionType = NativeToolAction.GAME_PING
                    ),
                    DrawerItemConfig(
                        id = "top_network_info",
                        title = "Network & IP Info",
                        icon = "wifi",
                        actionType = NativeToolAction.NETWORK_INFO
                    ),
                    DrawerItemConfig(
                        id = "top_dns_lookup",
                        title = "DNS & Port Check",
                        icon = "dns",
                        actionType = NativeToolAction.DNS_LOOKUP
                    ),
                    DrawerItemConfig(
                        id = "top_location",
                        title = "Location Check-In",
                        icon = "location",
                        actionType = NativeToolAction.LOCATION
                    ),
                    DrawerItemConfig(
                        id = "top_share",
                        title = "Share Current Link",
                        icon = "share",
                        actionType = "share"
                    )
                ),
                drawerItems = listOf(
                    DrawerItemConfig(
                        id = "drawer_alerts",
                        title = "Urgent Alerts & Updates",
                        icon = "notifications",
                        actionType = NativeToolAction.NOTIFICATIONS,
                        section = "ALERTS & STATUS"
                    ),
                    DrawerItemConfig(
                        id = "drawer_speed_test",
                        title = "Speed Test",
                        icon = "speed",
                        actionType = NativeToolAction.SPEED_TEST,
                        section = "ISP NETWORK TOOLS"
                    ),
                    DrawerItemConfig(
                        id = "drawer_isp_ping",
                        title = "ISP Ping Test",
                        icon = "ping",
                        actionType = NativeToolAction.ISP_PING,
                        section = "ISP NETWORK TOOLS"
                    ),
                    DrawerItemConfig(
                        id = "drawer_game_ping",
                        title = "Game Ping Test",
                        icon = "game",
                        actionType = NativeToolAction.GAME_PING,
                        section = "ISP NETWORK TOOLS"
                    ),
                    DrawerItemConfig(
                        id = "drawer_network_info",
                        title = "Network & IP Info",
                        icon = "wifi",
                        actionType = NativeToolAction.NETWORK_INFO,
                        section = "ISP NETWORK TOOLS"
                    ),
                    DrawerItemConfig(
                        id = "drawer_dns_lookup",
                        title = "DNS & Port Check",
                        icon = "dns",
                        actionType = NativeToolAction.DNS_LOOKUP,
                        section = "ISP NETWORK TOOLS"
                    ),
                    DrawerItemConfig(
                        id = "drawer_location",
                        title = "Location Data Check-In",
                        icon = "location",
                        actionType = NativeToolAction.LOCATION,
                        section = "ISP NETWORK TOOLS"
                    ),
                    DrawerItemConfig(
                        id = "drawer_sync",
                        title = "Sync Server & Reboot",
                        icon = "refresh",
                        actionType = "sync",
                        section = "SYSTEM"
                    ),
                    DrawerItemConfig(
                        id = "drawer_cache",
                        title = "Clear WebView Cache",
                        icon = "clear_cache",
                        actionType = "clear_cache",
                        section = "SYSTEM"
                    )
                ),
                fab = FabConfig(
                    enabled = false,
                    label = "Support",
                    icon = "chat",
                    url = "https://banglait.net/#contact",
                    openExternal = false
                )
            ),
            webView = WebViewSettingsConfig(
                javaScriptEnabled = true,
                domStorageEnabled = true,
                pullToRefresh = true,
                zoomControls = false,
                desktopMode = false,
                openExternalLinksInBrowser = false
            ),
            splash = SplashConfig(
                enabled = true,
                durationMs = 800L,
                subtitle = "Connecting to Bangla IT Network…"
            ),
            banner = BannerConfig(
                enabled = false,
                text = "",
                url = "",
                backgroundColor = "#0D9488"
            ),
            maintenance = MaintenanceConfig(
                enabled = false,
                title = "Scheduled Maintenance",
                message = "We are upgrading our network services. Please check back shortly."
            ),
            notifications = listOf(
                RemoteNotificationItem(
                    id = "welcome_notice_1",
                    title = "Bangla IT Remote Control Ready",
                    message = "Urgent ISP messages, outage alerts, voice emergency announcements, and software updates pushed from your PHP Control Panel will appear here automatically.",
                    type = "update",
                    timestamp = "Live Panel Sync",
                    actionUrl = "https://banglait.net/",
                    isUrgent = false
                )
            ),
            emergencyAlert = EmergencyAlertConfig(
                id = "",
                enabled = false,
                title = "",
                message = "",
                voiceText = "",
                voiceLanguage = "bn-BD",
                actionUrl = "",
                actionLabel = "View Details",
                updatedAt = ""
            ),
            locationConfig = LocationTelemetryConfig(
                enabled = true,
                reportUrl = "https://banglait.net/appcon/api/report-location.php",
                label = "ISP Service Location Telemetry"
            ),
            ispTools = IspToolsConfig.defaultTools(),
            releaseInfo = ReleaseNotesConfig.defaultReleaseNotes(),
            roleOnboarding = RoleOnboardingConfig(),
            hybridAppUpdater = HybridAppUpdaterConfig(),
            autoSyncSeconds = 30
        )

        fun defaultCustomerConfig(): RemoteAppConfig {
            val base = defaultConfig()
            val customerTabs = base.navigation.bottomTabs.filterNot { it.id.equals("isp", ignoreCase = true) }
            return base.copy(
                panelId = "banglait_customer",
                tagline = "Customer Portal & Network Tools",
                baseUrl = customerTabs.firstOrNull()?.url ?: "https://care.banglait.net",
                navigation = base.navigation.copy(bottomTabs = customerTabs)
            )
        }
    }
}

@JsonClass(generateAdapter = true)
data class RoleOnboardingConfig(
    val enabled: Boolean = true,
    val promptTitle: String = "আপনি কি একজন গ্রাহক নাকি একজন এজেন্ট?",
    val promptSubtitle: String = "সঠিক পোর্টাল ও সেটিংস লোড করতে আপনার ধরন নির্বাচন করুন।",
    val agentLabel: String = "আমি একজন এজেন্ট",
    val agentDescription: String = "ISP পোর্টাল, নেটওয়ার্ক টুলস ও পূর্ণাঙ্গ অ্যাক্সেস",
    val agentTenantId: String = "banglait_default",
    val customerLabel: String = "আমি একজন গ্রাহক",
    val customerDescription: String = "কাস্টমার কেয়ার, বাংলা আইটি ওয়েবসাইট ও সাপোর্ট",
    val customerTenantId: String = "banglait_customer"
)

@JsonClass(generateAdapter = true)
data class HybridAppUpdaterConfig(
    val enabled: Boolean = true,
    val githubOwner: String = "rkmenoneng-cell",
    val githubRepo: String = "BANGLA-IT-App",
    val githubApiUrl: String = "https://api.github.com/repos/rkmenoneng-cell/BANGLA-IT-App/releases/latest",
    val fallbackDownloadPageUrl: String = "https://github.com/rkmenoneng-cell/BANGLA-IT-App/releases/latest",
    val forceUpdate: Boolean = false,
    val autoCheckOnLaunch: Boolean = false
)

@JsonClass(generateAdapter = true)
data class GithubUpdatePushConfig(
    val active: Boolean = false,
    val pushId: String = "",
    val versionName: String = "",
    val versionCode: Int = 0,
    val title: String = "",
    val message: String = "",
    val releaseNotes: String = "",
    val highlights: List<String> = emptyList(),
    val apkUrl: String = "",
    val githubReleaseUrl: String = "https://github.com/rkmenoneng-cell/BANGLA-IT-App/releases/latest",
    val pushedAt: String = "",
    val forceUpdate: Boolean = false
)

@JsonClass(generateAdapter = true)
data class ReleaseNotesConfig(
    val versionName: String = "1.0",
    val versionCode: Int = 1,
    val buildNumber: String = "BUILD-100",
    val apkUrl: String = "",
    val releasedAt: String = "",
    val summary: String = "",
    val highlights: List<String> = emptyList(),
    val history: List<ReleaseHistoryItem> = emptyList()
) {
    companion object {
        fun defaultReleaseNotes(): ReleaseNotesConfig = ReleaseNotesConfig(
            versionName = "1.0",
            versionCode = 1,
            buildNumber = "BUILD-100",
            apkUrl = "",
            releasedAt = "Live Bangla IT Release",
            summary = "Remote-controlled Bangla IT ISP Portal & Network Diagnostics Suite synced with banglait.net/appcon.",
            highlights = listOf(
                "Hybrid Update System combining instant Live Config OTA sync with GitHub & Panel App Updater",
                "Role-separated Customer & Agent profiles with AES-256 encrypted login credential auto-fill",
                "Configured ISP, User, Bangla IT, and Support tabs with dynamic remote layouts",
                "Included Speed Test, ISP Ping, Game Ping, DNS Check, Location Check-In & Voice Emergency Alerts"
            ),
            history = listOf(
                ReleaseHistoryItem(
                    versionName = "1.0",
                    buildNumber = "BUILD-100",
                    releasedAt = "Initial Release",
                    highlights = listOf(
                        "Launched remote PHP Control Panel engine with multi-panel switching",
                        "Added WebView renderer crash protection and automatic recovery"
                    )
                )
            )
        )
    }
}

@JsonClass(generateAdapter = true)
data class ReleaseHistoryItem(
    val versionName: String = "",
    val buildNumber: String = "",
    val releasedAt: String = "",
    val highlights: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class RemoteNotificationItem(
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val type: String = "notice", // "urgent", "update", "notice"
    val timestamp: String = "",
    val actionUrl: String = "",
    val isUrgent: Boolean = false
)

@JsonClass(generateAdapter = true)
data class EmergencyAlertConfig(
    val id: String = "",
    val enabled: Boolean = false,
    val title: String = "Emergency Alert",
    val message: String = "",
    val voiceText: String = "",
    val voiceLanguage: String = "bn-BD", // "bn-BD" or "en-US"
    val actionUrl: String = "",
    val actionLabel: String = "Open Details",
    val updatedAt: String = ""
)

@JsonClass(generateAdapter = true)
data class LocationTelemetryConfig(
    val enabled: Boolean = true,
    val reportUrl: String = "",
    val label: String = "Customer Location Telemetry"
)

@JsonClass(generateAdapter = true)
data class PingTargetConfig(
    val name: String = "",
    val host: String = "",
    val port: Int = 443,
    val region: String = ""
)

@JsonClass(generateAdapter = true)
data class IspToolsConfig(
    val speedTestUrl: String = "https://speed.cloudflare.com/__down?bytes=8000000",
    val ispPingTargets: List<PingTargetConfig> = defaultIspTargets(),
    val gamePingTargets: List<PingTargetConfig> = defaultGameTargets()
) {
    companion object {
        fun defaultIspTargets(): List<PingTargetConfig> = listOf(
            PingTargetConfig("Bangla IT", "banglait.net", 443, "Local ISP"),
            PingTargetConfig("ISP Portal", "isp.tnrsoft.com", 443, "Billing"),
            PingTargetConfig("User Care", "care.banglait.net", 443, "Portal"),
            PingTargetConfig("Cloudflare DNS", "1.1.1.1", 443, "Global Anycast"),
            PingTargetConfig("Google DNS", "8.8.8.8", 443, "Global Anycast")
        )

        fun defaultGameTargets(): List<PingTargetConfig> = listOf(
            PingTargetConfig("PUBG Mobile (SG)", "dynamodb.ap-southeast-1.amazonaws.com", 443, "Singapore"),
            PingTargetConfig("Free Fire (Asia)", "sgp-ping.vultr.com", 443, "Singapore"),
            PingTargetConfig("Valorant (Mumbai)", "dynamodb.ap-south-1.amazonaws.com", 443, "Mumbai"),
            PingTargetConfig("Valorant (SG)", "dynamodb.ap-southeast-1.amazonaws.com", 443, "Singapore"),
            PingTargetConfig("COD Mobile (India)", "bom-ping.vultr.com", 443, "Mumbai"),
            PingTargetConfig("Steam Asia", "store.steampowered.com", 443, "Asia CDN")
        )

        fun defaultTools(): IspToolsConfig = IspToolsConfig()
    }
}

@JsonClass(generateAdapter = true)
data class CapturedLocationData(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val provider: String = "",
    val capturedAtMillis: Long = 0L,
    val lastUploadedAtMillis: Long = 0L
)

@JsonClass(generateAdapter = true)
data class ThemeConfig(
    val primaryColor: String = "#2563EB",
    val secondaryColor: String = "#0D9488",
    val surfaceMode: String = "system", // "system", "light", "dark"
    val topBarColor: String = ""
)

@JsonClass(generateAdapter = true)
data class NavigationConfig(
    val tabViewStyle: String = TabViewStyle.BOTH,
    val layoutMode: String = "",
    val gridColumns: Int = 2,
    val showTopBar: Boolean = true,
    val showProgressBar: Boolean = true,
    val showUrlSubtitle: Boolean = false,
    val showShareAction: Boolean = false,
    val showRefreshAction: Boolean = true,
    val studioAccessMode: String = "toolbar", // "toolbar", "drawer_only", "long_press_logo"
    val bottomTabs: List<TabItemConfig> = emptyList(),
    val topMenuItems: List<DrawerItemConfig> = emptyList(),
    val drawerItems: List<DrawerItemConfig> = emptyList(),
    val fab: FabConfig = FabConfig()
) {
    fun resolvedTabViewStyle(): String {
        val raw = tabViewStyle.ifBlank { layoutMode }
        return TabViewStyle.normalize(raw)
    }
}

@JsonClass(generateAdapter = true)
data class TabItemConfig(
    val id: String = "",
    val title: String = "Tab",
    val subtitle: String = "",
    val url: String = "",
    val icon: String = "globe",
    val iconUrl: String = "",
    val category: String = TabCategory.WEBVIEW,
    val badgeText: String = "",
    val openExternal: Boolean = false
) {
    fun resolvedCategory(): String {
        if (openExternal && category == TabCategory.WEBVIEW) {
            return TabCategory.EXTERNAL_LINK
        }
        val normalized = category.trim().lowercase()
        return if (normalized in TabCategory.all) normalized else TabCategory.WEBVIEW
    }
}

@JsonClass(generateAdapter = true)
data class DrawerItemConfig(
    val id: String = "",
    val title: String = "Menu Item",
    val url: String = "",
    val icon: String = "link",
    val actionType: String = "webview", // "webview", "external", "share", "call", "email", "sync", "clear_cache", "tool_speed_test", "tool_isp_ping", "tool_game_ping", "tool_network_info", "tool_dns_lookup", "tool_location", "tool_notifications"
    val section: String = ""
)

@JsonClass(generateAdapter = true)
data class FabConfig(
    val enabled: Boolean = false,
    val label: String = "",
    val icon: String = "chat",
    val url: String = "",
    val openExternal: Boolean = false
)

@JsonClass(generateAdapter = true)
data class WebViewSettingsConfig(
    val javaScriptEnabled: Boolean = true,
    val domStorageEnabled: Boolean = true,
    val pullToRefresh: Boolean = true,
    val zoomControls: Boolean = false,
    val desktopMode: Boolean = false,
    val openExternalLinksInBrowser: Boolean = false,
    val allowedInternalHosts: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class SplashConfig(
    val enabled: Boolean = true,
    val durationMs: Long = 800L,
    val subtitle: String = "Syncing remote configuration…"
)

@JsonClass(generateAdapter = true)
data class BannerConfig(
    val enabled: Boolean = false,
    val text: String = "",
    val url: String = "",
    val backgroundColor: String = "#0D9488"
)

@JsonClass(generateAdapter = true)
data class MaintenanceConfig(
    val enabled: Boolean = false,
    val title: String = "Maintenance In Progress",
    val message: String = "We are updating our services. Please try again shortly."
)

@JsonClass(generateAdapter = true)
data class AdminPanelProfile(
    val id: String,
    val panelName: String,
    val endpointUrl: String,
    val apiKey: String = "",
    val tenantId: String = "",
    val cachedAppName: String = "",
    val cachedLogoUrl: String = "",
    val cachedVersion: String = "",
    val cachedTabViewStyle: String = "",
    val cachedTabCount: Int = 0,
    val lastSyncedMillis: Long = 0L
)

@JsonClass(generateAdapter = true)
data class AdminPanelProfileList(
    val items: List<AdminPanelProfile> = emptyList()
)
