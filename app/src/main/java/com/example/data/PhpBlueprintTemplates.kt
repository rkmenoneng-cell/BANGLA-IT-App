package com.example.data

import com.example.model.RemoteAppConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

object PhpBlueprintTemplates {

    private val prettyMoshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    fun formatConfigJson(config: RemoteAppConfig): String {
        val adapter = prettyMoshi.adapter(RemoteAppConfig::class.java).indent("  ")
        return adapter.toJson(config)
    }

    fun generateStarterPhpCode(): String = """
<?php
// app-config.php — Multi-Tenant ISP & Media Control Panel Endpoint
// Supports: Tabs + Categories, Tab View Styles, Sidebar/Top-Bar ISP Tools,
// Urgent Notifications, One-Time Voice Emergency Alerts, and Location Telemetry!
header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store, no-cache, must-revalidate, max-age=0');

${'$'}expectedKey = '';
if (${'$'}expectedKey !== '') {
    ${'$'}incomingKey = ${'$'}_SERVER['HTTP_X_APP_KEY'] ?? '';
    if (!hash_equals(${'$'}expectedKey, ${'$'}incomingKey)) {
        http_response_code(401);
        echo json_encode(['error' => 'Unauthorized']);
        exit;
    }
}

${'$'}tenant = preg_replace('/[^a-zA-Z0-9_-]/', '', ${'$'}_GET['tenant'] ?? 'default');
if (${'$'}tenant === '') { ${'$'}tenant = 'default'; }

${'$'}configFile = __DIR__ . "/configs/{${'$'}tenant}.json";
if (file_exists(${'$'}configFile)) {
    readfile(${'$'}configFile);
    exit;
}

echo json_encode([
    'configVersion' => '3.0.1',
    'updatedAt' => gmdate('c'),
    'panelId' => ${'$'}tenant,
    'appName' => 'Bangla IT',
    'tagline' => 'ISP Portal & Network Suite',
    'logoUrl' => 'https://banglait.net/logo.png',
    'baseUrl' => 'https://isp.tnrsoft.com/',
    'theme' => [
        'primaryColor' => '#2563EB',
        'secondaryColor' => '#0D9488',
        'surfaceMode' => 'system'
    ],
    'navigation' => [
        'tabViewStyle' => 'both', // bottom | top | sidebar | grid | both | fullscreen
        'gridColumns' => 2,
        'showTopBar' => true,
        'showProgressBar' => true,
        'showRefreshAction' => true,
        'studioAccessMode' => 'toolbar',
        'bottomTabs' => [
            ['id' => 'isp', 'title' => 'ISP', 'subtitle' => 'ISP Portal', 'url' => 'https://isp.tnrsoft.com/', 'icon' => 'router', 'category' => 'webview'],
            ['id' => 'user', 'title' => 'User', 'subtitle' => 'Customer Care', 'url' => 'https://care.banglait.net', 'icon' => 'profile', 'category' => 'webview'],
            ['id' => 'bangla_it', 'title' => 'Bangla IT', 'subtitle' => 'Website', 'url' => 'https://banglait.net/', 'icon' => 'globe', 'category' => 'webview'],
            ['id' => 'support', 'title' => 'Support', 'subtitle' => 'Contact Us', 'url' => 'https://banglait.net/#contact', 'icon' => 'support', 'category' => 'webview']
        ],
        'topMenuItems' => [
            ['id' => 'top_speed', 'title' => 'Speed Test', 'icon' => 'speed', 'actionType' => 'tool_speed_test'],
            ['id' => 'top_isp_ping', 'title' => 'ISP Ping Test', 'icon' => 'ping', 'actionType' => 'tool_isp_ping'],
            ['id' => 'top_game_ping', 'title' => 'Game Ping Test', 'icon' => 'game', 'actionType' => 'tool_game_ping'],
            ['id' => 'top_net', 'title' => 'Network & IP Info', 'icon' => 'wifi', 'actionType' => 'tool_network_info'],
            ['id' => 'top_dns', 'title' => 'DNS & Port Check', 'icon' => 'dns', 'actionType' => 'tool_dns_lookup'],
            ['id' => 'top_loc', 'title' => 'Location Check-In', 'icon' => 'location', 'actionType' => 'tool_location']
        ],
        'drawerItems' => [
            ['id' => 'd_alerts', 'title' => 'Urgent Alerts', 'icon' => 'notifications', 'actionType' => 'tool_notifications', 'section' => 'ALERTS'],
            ['id' => 'd_speed', 'title' => 'Speed Test', 'icon' => 'speed', 'actionType' => 'tool_speed_test', 'section' => 'ISP TOOLS'],
            ['id' => 'd_isp_ping', 'title' => 'ISP Ping Test', 'icon' => 'ping', 'actionType' => 'tool_isp_ping', 'section' => 'ISP TOOLS'],
            ['id' => 'd_game_ping', 'title' => 'Game Ping Test', 'icon' => 'game', 'actionType' => 'tool_game_ping', 'section' => 'ISP TOOLS'],
            ['id' => 'd_net', 'title' => 'Network & IP Info', 'icon' => 'wifi', 'actionType' => 'tool_network_info', 'section' => 'ISP TOOLS'],
            ['id' => 'd_dns', 'title' => 'DNS & Port Check', 'icon' => 'dns', 'actionType' => 'tool_dns_lookup', 'section' => 'ISP TOOLS'],
            ['id' => 'd_loc', 'title' => 'Location Check-In', 'icon' => 'location', 'actionType' => 'tool_location', 'section' => 'ISP TOOLS'],
            ['id' => 'd_sync', 'title' => 'Sync & Reboot', 'icon' => 'refresh', 'actionType' => 'sync', 'section' => 'SYSTEM']
        ]
    ],
    'notifications' => [
        [
            'id' => 'msg_001',
            'title' => 'Fiber Line Maintenance Tonight',
            'message' => 'Scheduled core router upgrade from 02:00 AM to 02:20 AM.',
            'type' => 'urgent',
            'timestamp' => gmdate('Y-m-d H:i'),
            'actionUrl' => 'https://banglait.net/',
            'isUrgent' => true
        ]
    ],
    'emergencyAlert' => [
        'id' => '', // Set a unique ID (e.g. "emg_2026_01") & enabled=true to trigger one-time Voice TTS + persistent Popup!
        'enabled' => false,
        'title' => 'Emergency Network Alert',
        'message' => 'Upstream fiber cut detected. Engineers are restoring connectivity.',
        'voiceText' => 'জরুরি ঘোষণা: ফাইবার লাইনে সাময়িক সমস্যা হয়েছে, আমাদের টিম দ্রুত কাজ করছে।',
        'voiceLanguage' => 'bn-BD',
        'actionUrl' => 'https://banglait.net/#contact',
        'actionLabel' => 'Contact Support'
    ],
    'locationConfig' => [
        'enabled' => true,
        'reportUrl' => 'https://banglait.net/appcon/api/report-location.php',
        'label' => 'ISP Customer Location Telemetry'
    ],
    'ispTools' => [
        'speedTestUrl' => 'https://speed.cloudflare.com/__down?bytes=8000000',
        'ispPingTargets' => [
            ['name' => 'Bangla IT', 'host' => 'banglait.net', 'port' => 443, 'region' => 'Local ISP'],
            ['name' => 'ISP Portal', 'host' => 'isp.tnrsoft.com', 'port' => 443, 'region' => 'Billing'],
            ['name' => 'Cloudflare DNS', 'host' => '1.1.1.1', 'port' => 443, 'region' => 'Anycast']
        ],
        'gamePingTargets' => [
            ['name' => 'PUBG Mobile (SG)', 'host' => 'dynamodb.ap-southeast-1.amazonaws.com', 'port' => 443, 'region' => 'Singapore'],
            ['name' => 'Valorant (Mumbai)', 'host' => 'dynamodb.ap-south-1.amazonaws.com', 'port' => 443, 'region' => 'Mumbai']
        ]
    ],
    'releaseInfo' => [
        'versionName' => '3.0.1',
        'versionCode' => 3,
        'buildNumber' => 'BUILD-103',
        'releasedAt' => gmdate('Y-m-d H:i') . ' UTC',
        'summary' => 'Latest Bangla IT panel release with live ISP portal & network diagnostics.',
        'highlights' => [
            'Updated Bangla IT launcher icon & splash screen branding',
            'Added What\'s New changelog viewer synced from banglait.net/appcon/',
            'Improved WebView stability & ISP network diagnostics'
        ],
        'history' => [
            [
                'versionName' => '3.0.0',
                'buildNumber' => 'BUILD-100',
                'releasedAt' => 'Initial Release',
                'highlights' => ['Initial Bangla IT remote-controlled Android build']
            ]
        ]
    ],
    'autoSyncSeconds' => 30
], JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE);
""".trimIndent()

    fun generateAdminPanelBuilderPrompt(currentConfig: RemoteAppConfig): String = """
Build a complete, secure, production-ready PHP 8+ Multi-Tenant ISP Web Hosting Control Panel & APK Release Manager deployable directly at `https://banglait.net/appcon/` (standard cPanel / shared PHP hosting, no heavy framework required, clean modern Tailwind/Bootstrap responsive UI, JSON/SQLite storage).

Core Endpoints:
- Live Config API: `https://banglait.net/appcon/app-config.php?tenant={panelId}` (`Content-Type: application/json; charset=utf-8`, `Cache-Control: no-store, no-cache, must-revalidate`) with optional `X-App-Key` header validation (`hash_equals`).
- Location Telemetry API: `https://banglait.net/appcon/api/report-location.php` (POST JSON `{latitude, longitude, accuracyMeters, panelId, timestampIso}`).
- Build Callback Webhook API: `https://banglait.net/appcon/api/build-callback.php` (receives newly built signed `.apk` upload/URL from GitHub Actions CI or local Gradle builder, validates HMAC/Bearer build token, archives previous APK, updates latest release).
- Public App Download & What's New Page: `https://banglait.net/appcon/download.php?tenant={panelId}` (clean customer-facing page with App Logo, Latest APK Download button, **"What's New"** modal button right beside the app, and expandable Previous Versions archive).

Required Admin Panel Modules:
1. Secure Admin Authentication & Security:
   - Session-based login with `password_hash()`/`password_verify()`, CSRF token on all POST forms, `.htaccess` blocking direct access to `/configs/`, `/storage/`, and `.env`, strict filename sanitization for uploads and tenant IDs.
2. Multi-Admin / Multi-Tenant App Manager (`/configs/{tenant}.json`):
   - Create & manage multiple independent apps/brands (pre-seed default tenant `banglait_default` named `Bangla IT`).
   - Edit `appName`, `tagline`, upload/change App Icon & Splash `logoUrl`, primary/secondary/topBar colors, `surfaceMode` (`system`/`light`/`dark`), `baseUrl`, `autoSyncSeconds`, Splash Screen settings, Announcement Banner, Maintenance Mode, and optional `X-App-Key`.
3. Dynamic Tabs, Per-Tab Categories & Tab View Layout:
   - Pre-seed Bangla IT default 4 tabs:
     * `ISP` -> `https://isp.tnrsoft.com/`
     * `User` -> `https://care.banglait.net`
     * `Bangla IT` -> `https://banglait.net/`
     * `Support` -> `https://banglait.net/#contact`
   - Select `navigation.tabViewStyle`: `bottom` | `top` | `sidebar` | `grid` (+ `gridColumns` 2–4) | `both` | `fullscreen`.
   - Add/Edit/Delete/Reorder unlimited tabs, each with `category`: `webview`, `video_player`, `audio_stream`, `pdf_viewer`, `image_viewer`, `external_link`, `contact_action`, plus `icon`, `iconUrl`, `subtitle`, `badgeText`, `openExternal`.
4. Editable Sidebar (`navigation.drawerItems`), Top Three-Dot Menu (`navigation.topMenuItems`) & ISP Tools (`ispTools`):
   - Add, rename, reorder, group by `section`, or remove custom URL links AND built-in native ISP tools (`actionType`: `tool_speed_test`, `tool_isp_ping`, `tool_game_ping`, `tool_network_info`, `tool_dns_lookup`, `tool_location`, `tool_notifications`, `whats_new`, `webview`, `external`, `call`, `email`, `share`, `sync`, `clear_cache`).
   - Manage `ispTools.speedTestUrl`, `ispTools.ispPingTargets[]`, and `ispTools.gamePingTargets[]`.
5. Urgent Notifications & One-Time Voice Emergency Alert Dispatcher:
   - Manage `notifications[]` (`id`, `title`, `message`, `type`: `urgent`|`update`|`notice`, `timestamp`, `actionUrl`, `isUrgent`).
   - Emergency Alert Broadcast (`emergencyAlert`): toggle `enabled`, auto-generate a fresh unique `id` on each dispatch, enter `title`, `message`, `voiceText` (Bangla/English), `voiceLanguage` (`bn-BD`/`en-US`), `actionUrl`, `actionLabel`. (The Android app speaks `voiceText` ONCE per unique ID and keeps a persistent popup + background heads-up notification visible until acknowledged.)
6. Customer Location Telemetry Dashboard (`/api/report-location.php`):
   - Stores incoming coordinates in `/storage/locations.json` (or SQLite), displays searchable table + Leaflet map markers + CSV export.
7. "Save & Build" APK Builder, Automatic APK Archive List & "What's New" Changelog System:
   - Inside Panel Settings, provide BOTH **"Save Live Config"** (instant OTA sync on app reboot/polling) AND a prominent **"Save & Build"** button (`Save & Build APK`).
   - Clicking **"Save & Build"**:
     a) Opens a quick confirmation/changelog drawer pre-filled with an **automatic diff** of what changed since the last build (e.g., added/edited tabs, layout change, logo change, menu/tool updates) and lets the admin edit/add custom bullet points for **"What's New"** (`releaseInfo.summary` & `releaseInfo.highlights[]`), auto-incrementing `versionName` (e.g., `3.0.1` -> `3.0.2`), `versionCode`, and `buildNumber` (`BUILD-104`).
     b) Appends the previous release into `releaseInfo.history[]` and writes the updated `/configs/{tenant}.json` so the Android app's built-in **"What's New"** button immediately displays the latest changes.
     c) Triggers an automated APK build with live AJAX status tracking (`Queued` -> `Building` -> `Ready` / `Failed`) via a configurable Build Engine tab supporting:
        - **GitHub Actions Cloud Builder (Recommended for shared PHP hosting)**: Calls GitHub `workflow_dispatch` REST API passing `tenant`, `config_url`, `app_name`, `version_name`, `version_code`, `logo_url`, and callback webhook `/api/build-callback.php` so GitHub Actions builds the signed `.apk` and uploads it directly back into `/builds/{tenant}/`. Also include a ready-to-copy `.github/workflows/build-banglait-apk.yml` template inside the panel!
        - **Local Server Gradle / Manual Signed APK Upload Fallback**: Supports running a whitelisted local build command on VPS or uploading a compiled `.apk` directly into the release pipeline.
     d) **Automatic APK Archive List (`/builds/{tenant}/archive.json` & `/builds/{tenant}/*.apk`)**:
        - As soon as a new APK finishes building, it becomes the **"Latest Downloadable APK"** at the top, and **all previous APK files automatically move into the Archive List** (newest-first, never overwritten).
        - Every app/release card (both Latest and Archived) displays: App Logo & Name, Version & Build Number, Release Date/Time, File Size, SHA-256 hash, **Download APK** button, a **"What's New"** button right beside the app (opens a clean modal showing all updates made in that exact build), **Restore Settings Snapshot** button, and **Delete** button.

Exact JSON Schema served by `https://banglait.net/appcon/app-config.php`:
${formatConfigJson(currentConfig)}
""".trimIndent()
}
