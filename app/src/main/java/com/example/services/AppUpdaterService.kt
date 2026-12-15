package com.example.services

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.data.DefaultControlServer
import com.example.model.GithubUpdatePushConfig
import com.example.model.HybridAppUpdaterConfig
import com.example.model.ReleaseNotesConfig
import com.example.model.RemoteAppConfig
import com.example.security.UrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class InstalledAppVersion(
    val versionName: String,
    val versionCode: Long
)

data class AppUpdateInfo(
    val isUpdateAvailable: Boolean,
    val installedVersionName: String,
    val installedVersionCode: Long,
    val releaseTagName: String,
    val remoteVersionName: String,
    val remoteVersionCode: Long,
    val hasRemoteVersionCode: Boolean,
    val releaseTitle: String,
    val releaseNotes: String,
    val changelogItems: List<String> = emptyList(),
    val publishedAt: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val fallbackPageUrl: String,
    val sourceLabel: String,
    val forceUpdate: Boolean,
    val checkedAtMillis: Long,
    val pushId: String = "",
    val pushMessage: String = "",
    val isPushDriven: Boolean = false
) {
    fun formattedCurrentVersion(): String = "$installedVersionName (Code: $installedVersionCode)"

    fun formattedNewVersion(): String {
        val cleanRemote = AppUpdaterService.normalizeVersionName(remoteVersionName)
        return when {
            cleanRemote.isNotBlank() && remoteVersionCode > 0L -> "$cleanRemote (Code: $remoteVersionCode)"
            cleanRemote.isNotBlank() -> cleanRemote
            else -> "Latest Release"
        }
    }

    fun formattedInstalledVersion(): String = formattedCurrentVersion()

    fun displayTagOrVersion(): String = when {
        releaseTagName.isNotBlank() -> releaseTagName
        remoteVersionName.isNotBlank() -> "v${AppUpdaterService.normalizeVersionName(remoteVersionName)}"
        else -> "New Update"
    }

    fun formattedAvailableVersion(): String = formattedNewVersion()

    fun resolvedChangelogLines(): List<String> {
        val cleaned = changelogItems.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isNotEmpty()) return cleaned
        val parsed = AppUpdaterService.parseChangelogBullets(releaseNotes)
        return parsed.ifEmpty { listOf(AppUpdaterService.DEFAULT_FALLBACK_CHANGELOG) }
    }
}

sealed class UpdateCheckResult {
    data class Success(val info: AppUpdateInfo) : UpdateCheckResult()
    data class Error(val message: String, val installed: InstalledAppVersion) : UpdateCheckResult()
}

sealed class ApkDownloadProgress {
    data object Idle : ApkDownloadProgress()
    data class Downloading(
        val percent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : ApkDownloadProgress()

    data class ReadyToInstall(val apkFile: File) : ApkDownloadProgress()
    data class Error(val message: String) : ApkDownloadProgress()
}

private data class ReleaseCandidate(
    val tagName: String,
    val versionName: String,
    val versionCode: Long,
    val hasExplicitVersionCode: Boolean,
    val title: String,
    val notes: String,
    val highlights: List<String>,
    val publishedAt: String,
    val apkUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val pageUrl: String,
    val sourceLabel: String
)

/**
 * In-App Updater service with strict semantic + versionCode verification:
 * - Reads live installed PackageInfo `versionName` and `longVersionCode` (API 28+) / `versionCode` (< API 28).
 * - Fetches live no-cache release metadata from both:
 *   1) `https://banglait.net/appcon/app-config.php?tenant=<active_tenant_id>&_t=<timestamp>`
 *   2) `https://api.github.com/repos/rkmenoneng-cell/BANGLA-IT-App/releases/latest?_t=<timestamp>`
 * - Uses strict comparison:
 *   - Parses numeric semantic version parts (stripping leading `v`/`V`, e.g. `1.0.9` -> `[1, 0, 9]`).
 *   - When an explicit remote `versionCode > 0` is present, requires BOTH `remoteVersionCode > currentVersionCode`
 *     AND `compareSemVer(remoteVersionName, currentVersionName) > 0`.
 *   - When no explicit `versionCode` is present, requires `compareSemVer(remoteVersionName, currentVersionName) > 0`.
 * - Downloads the APK to app-specific external Downloads (`getExternalFilesDir(DIRECTORY_DOWNLOADS)`)
 *   or `cacheDir/updates/` fallback and launches Android's standard in-place package installer via
 *   `FileProvider` without calling `Intent.ACTION_DELETE`.
 */
class AppUpdaterService(private val context: Context) {

    companion object {
        const val DEFAULT_GITHUB_API_URL =
            "https://api.github.com/repos/rkmenoneng-cell/BANGLA-IT-App/releases/latest"
        const val DEFAULT_FALLBACK_PAGE_URL =
            "https://github.com/rkmenoneng-cell/BANGLA-IT-App/releases/latest"
        const val DEFAULT_FALLBACK_CHANGELOG =
            "Bug fixes and performance improvements"

        private const val PREFS_NAME = "banglait_app_updater_prefs"
        private const val KEY_INSTALLED_VERSION_CODE = "installed_version_code"
        private const val KEY_LAST_PROMPTED_VERSION_CODE = "last_prompted_version_code"
        private const val KEY_LAST_NOTIFIED_VERSION_CODE = "last_notified_version_code"
        private const val KEY_DISMISSED_BANNER_VERSION_CODE = "dismissed_banner_version_code"
        private const val KEY_DISMISSED_PUSH_ID = "dismissed_push_id"
        private const val KEY_LAST_NOTIFIED_PUSH_ID = "last_notified_push_id"

        private const val CACHE_UPDATES_SUBDIR = "updates"
        private const val LEGACY_CACHE_UPDATES_SUBDIR = "app_updates"
        private const val UPDATE_APK_FILENAME = "banglait-update.apk"
        private const val MAX_APK_SIZE_BYTES = 200L * 1024L * 1024L

        private val TRUSTED_APK_BASE_HOSTS = setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "github-releases.githubusercontent.com",
            "banglait.net"
        )

        /**
         * Normalizes a version string by trimming whitespace and stripping any leading "v" or "V"
         * (e.g., " v1.10 " -> "1.10", "V1.10.1" -> "1.10.1").
         */
        fun normalizeVersionName(raw: String?): String {
            return raw
                ?.trim()
                .orEmpty()
                .replaceFirst(Regex("""^[vV]+\s*"""), "")
                .trim()
        }

        /**
         * Splits a normalized version string by "." into integer segments from left to right
         * (e.g., "1.10" -> [1, 10], "1.9" -> [1, 9], "1.10.1" -> [1, 10, 1]).
         */
        fun parseVersionSegments(raw: String?): List<Int> {
            val normalized = normalizeVersionName(raw)
            if (normalized.isBlank()) return emptyList()
            val dottedCore = Regex("""\d+(?:\.\d+)*""").find(normalized)?.value ?: return emptyList()
            return dottedCore.split(".").mapNotNull { it.toIntOrNull() }
        }

        /**
         * Compares two version strings numerically segment by segment from left to right.
         * Never uses raw string comparison or float parsing (so "1.10" > "1.9" and "v1.10" == "1.10").
         * Returns > 0 if [remoteVersionName] is strictly newer than [installedVersionName],
         * 0 if equal (including trailing-zero equivalents like "1.10.0" vs "1.10"),
         * and < 0 if [remoteVersionName] is older.
         */
        fun compareVersionSegments(remoteVersionName: String?, installedVersionName: String?): Int {
            val remoteSegments = parseVersionSegments(remoteVersionName)
            val installedSegments = parseVersionSegments(installedVersionName)
            if (remoteSegments.isEmpty() || installedSegments.isEmpty()) return 0

            val maxLen = maxOf(remoteSegments.size, installedSegments.size)
            for (index in 0 until maxLen) {
                val remoteVal = remoteSegments.getOrElse(index) { 0 }
                val installedVal = installedSegments.getOrElse(index) { 0 }
                if (remoteVal != installedVal) {
                    return remoteVal.compareTo(installedVal)
                }
            }
            return 0
        }

        fun compareSemVer(remoteVersionName: String?, currentVersionName: String?): Int {
            return compareVersionSegments(remoteVersionName, currentVersionName)
        }

        /**
         * Strict update eligibility helper:
         * - Normalizes both version names (trim + strip leading "v"/"V").
         * - If `installedVersionName == remoteVersionName` OR `compareVersionSegments(remote, installed) <= 0`:
         *   the app is ALREADY UP TO DATE -> strictly returns `false`.
         * - Do NOT trust `remoteVersionCode` if `remoteVersionCode <= 0`.
         * - Only returns `true` when `compareVersionSegments(remote, installed) > 0`
         *   (and if an explicit `remoteVersionCode > 0` is provided, also requires `remoteVersionCode > currentVersionCode`).
         */
        fun isStrictUpdateAvailable(
            currentVersionName: String,
            currentVersionCode: Long,
            remoteVersionName: String,
            remoteVersionCode: Long,
            hasExplicitRemoteVersionCode: Boolean
        ): Boolean {
            val normInstalled = normalizeVersionName(currentVersionName)
            val normRemote = normalizeVersionName(remoteVersionName)
            if (normInstalled.isBlank() || normRemote.isBlank()) return false

            if (normInstalled.equals(normRemote, ignoreCase = true)) return false
            val segmentCmp = compareVersionSegments(normRemote, normInstalled)
            if (segmentCmp <= 0) return false

            return if (hasExplicitRemoteVersionCode && remoteVersionCode > 0L) {
                remoteVersionCode > currentVersionCode
            } else {
                true
            }
        }

        /**
         * Returns true if the version advertised by an admin `githubUpdatePush` is already installed
         * on this device (matches or is older than the live PackageManager version).
         */
        fun isPushAlreadyInstalled(
            installedVersionName: String,
            installedVersionCode: Long,
            pushVersionName: String,
            pushVersionCode: Long
        ): Boolean {
            val normInstalled = normalizeVersionName(installedVersionName)
            val normPush = normalizeVersionName(pushVersionName)

            if (normPush.isNotBlank() && normInstalled.isNotBlank()) {
                if (normInstalled.equals(normPush, ignoreCase = true)) return true
                if (compareVersionSegments(normPush, normInstalled) <= 0) return true
            }
            if (pushVersionCode > 0L && pushVersionCode <= installedVersionCode) {
                return true
            }
            return false
        }

        /**
         * Admin push update gate:
         * Shows ONLY when `githubUpdatePush.active == true` AND `pushId` is non-empty AND
         * `pushId != dismissed_push_id` (unless ignored for manual view) AND not already installed.
         */
        fun shouldShowAdminPush(
            push: GithubUpdatePushConfig,
            installedVersionName: String,
            installedVersionCode: Long,
            dismissedPushId: String,
            ignoreDismissed: Boolean = false
        ): Boolean {
            if (!push.active) return false
            val cleanPushId = push.pushId.trim()
            if (cleanPushId.isBlank()) return false
            if (!ignoreDismissed && cleanPushId == dismissedPushId.trim()) return false

            val alreadyInstalled = isPushAlreadyInstalled(
                installedVersionName = installedVersionName,
                installedVersionCode = installedVersionCode,
                pushVersionName = push.versionName,
                pushVersionCode = push.versionCode.toLong()
            )
            return !alreadyInstalled
        }

        /**
         * Unified UI visibility guard for update dialogs, banners, and notifications.
         */
        fun shouldDisplayUpdateInfo(
            info: AppUpdateInfo?,
            installedVersionName: String,
            installedVersionCode: Long,
            dismissedPushId: String,
            ignoreDismissedPush: Boolean = false
        ): Boolean {
            if (info == null || !info.isUpdateAvailable) return false
            return if (info.isPushDriven) {
                val cleanPushId = info.pushId.trim()
                if (cleanPushId.isBlank()) return false
                if (!ignoreDismissedPush && cleanPushId == dismissedPushId.trim()) return false
                !isPushAlreadyInstalled(
                    installedVersionName = installedVersionName,
                    installedVersionCode = installedVersionCode,
                    pushVersionName = info.remoteVersionName,
                    pushVersionCode = info.remoteVersionCode
                )
            } else {
                isStrictUpdateAvailable(
                    currentVersionName = installedVersionName,
                    currentVersionCode = installedVersionCode,
                    remoteVersionName = info.remoteVersionName,
                    remoteVersionCode = info.remoteVersionCode,
                    hasExplicitRemoteVersionCode = info.hasRemoteVersionCode
                )
            }
        }

        fun parseChangelogBullets(rawText: String?): List<String> {
            val text = rawText?.trim().orEmpty()
            if (text.isBlank()) return emptyList()
            return text
                .lineSequence()
                .map { line ->
                    line.trim()
                        .removePrefix("- ")
                        .removePrefix("* ")
                        .removePrefix("• ")
                        .removePrefix("▪ ")
                        .replace(Regex("""^#{1,6}\s+"""), "")
                        .trim()
                }
                .filter { it.isNotBlank() }
                .distinct()
                .take(12)
                .toList()
        }
    }

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences = appContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val apiClient: OkHttpClient = OkHttpClient.Builder()
        .cache(null)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val downloadClient: OkHttpClient = OkHttpClient.Builder()
        .cache(null)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun getInstalledVersion(): InstalledAppVersion {
        return runCatching {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.getPackageInfo(
                    appContext.packageName,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            }

            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
            val cleanName = normalizeVersionName(pkgInfo.versionName).ifBlank { "1.0" }
            InstalledAppVersion(
                versionName = cleanName,
                versionCode = code.coerceAtLeast(1L)
            )
        }.getOrElse {
            InstalledAppVersion(versionName = "1.0", versionCode = 1L)
        }
    }

    /**
     * Reads live installed versionCode and compares against stored `installed_version_code`.
     * When the app has been upgraded to a newer versionCode, cleans up leftover APK files
     * and advances stored prompt/notification markers cleanly.
     */
    fun syncInstalledVersionAndCleanupIfUpgraded(): InstalledAppVersion {
        val live = getInstalledVersion()
        val storedInstalled = prefs.getLong(KEY_INSTALLED_VERSION_CODE, 0L)
        if (storedInstalled != live.versionCode) {
            if (live.versionCode > storedInstalled && storedInstalled > 0L) {
                clearDownloadedApks()
            }
            val editor = prefs.edit().putLong(KEY_INSTALLED_VERSION_CODE, live.versionCode)
            if (prefs.getLong(KEY_LAST_PROMPTED_VERSION_CODE, 0L) < live.versionCode) {
                editor.putLong(KEY_LAST_PROMPTED_VERSION_CODE, live.versionCode)
            }
            if (prefs.getLong(KEY_LAST_NOTIFIED_VERSION_CODE, 0L) < live.versionCode) {
                editor.putLong(KEY_LAST_NOTIFIED_VERSION_CODE, live.versionCode)
            }
            if (prefs.getLong(KEY_DISMISSED_BANNER_VERSION_CODE, 0L) <= live.versionCode) {
                editor.remove(KEY_DISMISSED_BANNER_VERSION_CODE)
            }
            editor.apply()
        }
        return live
    }

    fun getLastPromptedVersionCode(): Long = prefs.getLong(KEY_LAST_PROMPTED_VERSION_CODE, 0L)

    fun saveLastPromptedVersionCode(versionCode: Long) {
        if (versionCode <= 0L) return
        val existing = getLastPromptedVersionCode()
        if (versionCode > existing) {
            prefs.edit().putLong(KEY_LAST_PROMPTED_VERSION_CODE, versionCode).apply()
        }
    }

    fun getLastNotifiedVersionCode(): Long = prefs.getLong(KEY_LAST_NOTIFIED_VERSION_CODE, 0L)

    fun saveLastNotifiedVersionCode(versionCode: Long) {
        if (versionCode <= 0L) return
        val existing = getLastNotifiedVersionCode()
        if (versionCode > existing) {
            prefs.edit().putLong(KEY_LAST_NOTIFIED_VERSION_CODE, versionCode).apply()
        }
    }

    fun getDismissedBannerVersionCode(): Long = prefs.getLong(KEY_DISMISSED_BANNER_VERSION_CODE, 0L)

    fun saveDismissedBannerVersionCode(versionCode: Long) {
        if (versionCode <= 0L) return
        prefs.edit().putLong(KEY_DISMISSED_BANNER_VERSION_CODE, versionCode).apply()
    }

    fun getDismissedPushId(): String = prefs.getString(KEY_DISMISSED_PUSH_ID, "")?.trim().orEmpty()

    fun saveDismissedPushId(pushId: String) {
        val clean = pushId.trim()
        if (clean.isBlank()) return
        prefs.edit().putString(KEY_DISMISSED_PUSH_ID, clean).apply()
    }

    fun getLastNotifiedPushId(): String = prefs.getString(KEY_LAST_NOTIFIED_PUSH_ID, "")?.trim().orEmpty()

    fun saveLastNotifiedPushId(pushId: String) {
        val clean = pushId.trim()
        if (clean.isBlank()) return
        prefs.edit().putString(KEY_LAST_NOTIFIED_PUSH_ID, clean).apply()
    }

    /**
     * Evaluates the admin-controlled `githubUpdatePush` block from `app-config.php`.
     * Returns an [AppUpdateInfo] ONLY when `active == true`, `pushId` is non-empty,
     * `pushId != dismissed_push_id` (unless [ignoreDismissed] is true for manual taps),
     * and the target version is not already installed.
     */
    fun evaluateAdminPushUpdate(
        config: RemoteAppConfig,
        panelEndpointUrl: String,
        ignoreDismissed: Boolean = false
    ): AppUpdateInfo? {
        val installed = syncInstalledVersionAndCleanupIfUpgraded()
        val push = config.githubUpdatePush
        val dismissedId = getDismissedPushId()

        val eligible = shouldShowAdminPush(
            push = push,
            installedVersionName = installed.versionName,
            installedVersionCode = installed.versionCode,
            dismissedPushId = dismissedId,
            ignoreDismissed = ignoreDismissed
        )
        if (!eligible) {
            if (isPushAlreadyInstalled(
                    installedVersionName = installed.versionName,
                    installedVersionCode = installed.versionCode,
                    pushVersionName = push.versionName,
                    pushVersionCode = push.versionCode.toLong()
                )
            ) {
                clearDownloadedApks()
            }
            return null
        }

        val cleanRemoteName = normalizeVersionName(push.versionName)
        val trustedApkUrl = push.apkUrl.takeIf { isTrustedApkDownloadUrl(it, panelEndpointUrl) }.orEmpty()
        val releasePageUrl = UrlValidator.sanitizeHttpsUrl(push.githubReleaseUrl)
            ?: UrlValidator.sanitizeHttpsUrl(config.hybridAppUpdater.fallbackDownloadPageUrl)
            ?: DEFAULT_FALLBACK_PAGE_URL

        val changelogLines = buildList {
            push.highlights.map { it.trim() }.filter { it.isNotBlank() }.forEach { add(it) }
            if (isEmpty() && push.releaseNotes.isNotBlank()) {
                addAll(parseChangelogBullets(push.releaseNotes))
            }
            if (isEmpty()) {
                add(DEFAULT_FALLBACK_CHANGELOG)
            }
        }

        val apkName = if (trustedApkUrl.isNotBlank()) {
            Uri.parse(trustedApkUrl).lastPathSegment.orEmpty().ifBlank { UPDATE_APK_FILENAME }
        } else {
            ""
        }

        return AppUpdateInfo(
            isUpdateAvailable = true,
            installedVersionName = installed.versionName,
            installedVersionCode = installed.versionCode,
            releaseTagName = if (cleanRemoteName.isNotBlank()) "v$cleanRemoteName" else "New Release",
            remoteVersionName = cleanRemoteName,
            remoteVersionCode = push.versionCode.toLong().coerceAtLeast(0L),
            hasRemoteVersionCode = push.versionCode > 0,
            releaseTitle = push.title.ifBlank { "${config.appName} Update" },
            releaseNotes = push.releaseNotes.ifBlank { changelogLines.joinToString("\n") },
            changelogItems = changelogLines,
            publishedAt = push.pushedAt,
            apkDownloadUrl = trustedApkUrl,
            apkFileName = apkName,
            apkSizeBytes = 0L,
            fallbackPageUrl = releasePageUrl,
            sourceLabel = "Admin Push Update",
            forceUpdate = push.forceUpdate,
            checkedAtMillis = System.currentTimeMillis(),
            pushId = push.pushId.trim(),
            pushMessage = push.message.trim(),
            isPushDriven = true
        )
    }

    private fun resolveUpdatesDirectory(): File {
        val externalDownloads = runCatching {
            appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        }.getOrNull()
        val chosen = externalDownloads ?: File(appContext.cacheDir, CACHE_UPDATES_SUBDIR)
        if (!chosen.exists()) {
            chosen.mkdirs()
        }
        return chosen
    }

    private fun allowedUpdateDirectories(): List<File> {
        return buildList {
            runCatching { appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) }
                .getOrNull()
                ?.let { add(it) }
            add(File(appContext.cacheDir, CACHE_UPDATES_SUBDIR))
            add(File(appContext.cacheDir, LEGACY_CACHE_UPDATES_SUBDIR))
        }
    }

    fun clearDownloadedApks() {
        allowedUpdateDirectories().forEach { dir ->
            runCatching {
                if (dir.exists() && dir.isDirectory) {
                    dir.listFiles()?.forEach { file ->
                        if (file.isFile && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
                            runCatching { file.delete() }
                        }
                    }
                }
            }
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { appContext.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun buildUnknownSourcesSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun getApkContentUri(apkFile: File): Uri {
        return FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile
        )
    }

    /**
     * Standard Android in-place APK installer via FileProvider (`Intent.ACTION_VIEW`).
     * Never calls `Intent.ACTION_DELETE` — Android upgrades directly over the existing app
     * when the APK shares the same `applicationId`, keystore signature, and higher `versionCode`.
     */
    fun launchApkInstaller(apkFile: File): Result<Unit> {
        return runCatching {
            if (!apkFile.exists() || !apkFile.isFile) {
                throw IllegalArgumentException("Update package file is missing.")
            }
            val canonicalApkPath = apkFile.canonicalPath
            val isInAllowedDir = allowedUpdateDirectories().any { dir ->
                val base = dir.canonicalPath + File.separator
                canonicalApkPath.startsWith(base)
            }
            if (!isInAllowedDir) {
                throw SecurityException("Update package file path is outside allowed storage.")
            }
            val apkUri = getApkContentUri(apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(installIntent)
        }
    }

    /**
     * Fetches the latest live release info from BOTH:
     * 1) `https://banglait.net/appcon/app-config.php?tenant=<active_tenant_id>&_t=<timestamp>`
     * 2) `https://api.github.com/repos/rkmenoneng-cell/BANGLA-IT-App/releases/latest?_t=<timestamp>`
     * with `Cache-Control: no-cache, no-store, must-revalidate`, and applies strict semantic +
     * versionCode comparison so an already-updated app NEVER triggers an update popup/banner.
     */
    suspend fun checkForUpdates(
        config: RemoteAppConfig,
        panelEndpointUrl: String,
        activeTenantId: String = DefaultControlServer.DEFAULT_TENANT_ID,
        apiKey: String = "",
        hasLiveSyncedPanel: Boolean = true
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val installed = syncInstalledVersionAndCleanupIfUpgraded()
        val updaterCfg = config.hybridAppUpdater
        val fallbackPage = UrlValidator.sanitizeHttpsUrl(updaterCfg.fallbackDownloadPageUrl)
            ?: DEFAULT_FALLBACK_PAGE_URL

        val candidates = mutableListOf<ReleaseCandidate>()
        var lastError: String? = null

        // 1. Live no-cache fetch of releaseInfo from app-config.php?tenant=<active_tenant_id>&_t=<timestamp>
        val livePanelRelease = fetchLivePanelReleaseInfo(
            panelEndpointUrl = panelEndpointUrl,
            activeTenantId = activeTenantId,
            apiKey = apiKey
        ).getOrElse { err ->
            lastError = err.localizedMessage
            if (hasLiveSyncedPanel) config.releaseInfo else null
        }

        // Only treat app-config.php releaseInfo as a standalone APK update candidate when it actually
        // specifies a trusted downloadable APK URL (prevents panel configVersion like "3.0.1" from
        // triggering false APK update popups when GitHub's installed APK is e.g. "1.10").
        val panelCandidate = livePanelRelease?.let {
            buildPanelCandidate(
                release = it,
                appName = config.appName,
                panelEndpointUrl = panelEndpointUrl,
                fallbackPage = fallbackPage
            )
        }
        if (panelCandidate != null && panelCandidate.apkUrl.isNotBlank()) {
            candidates += panelCandidate
        }

        // 2. Live no-cache fetch of latest GitHub Release
        if (updaterCfg.enabled) {
            fetchLatestGithubRelease(
                updaterCfg = updaterCfg,
                panelEndpointUrl = panelEndpointUrl
            ).fold(
                onSuccess = { ghCandidate ->
                    if (ghCandidate != null) {
                        candidates += ghCandidate
                    }
                },
                onFailure = { err ->
                    lastError = err.localizedMessage ?: "Unable to reach GitHub Releases"
                }
            )
        }

        if (candidates.isEmpty() && lastError != null) {
            return@withContext UpdateCheckResult.Error(
                message = lastError.orEmpty(),
                installed = installed
            )
        }

        // Filter candidates strictly using numeric segment SemVer AND explicit versionCode rules
        val strictlyNewerCandidates = candidates.filter { candidate ->
            isStrictUpdateAvailable(
                currentVersionName = installed.versionName,
                currentVersionCode = installed.versionCode,
                remoteVersionName = candidate.versionName,
                remoteVersionCode = candidate.versionCode,
                hasExplicitRemoteVersionCode = candidate.hasExplicitVersionCode
            )
        }

        if (strictlyNewerCandidates.isEmpty()) {
            // App is already on the latest version (or newer) — clean up any leftover APKs
            clearDownloadedApks()
            val latestChecked = pickHighestCandidate(candidates)
            return@withContext UpdateCheckResult.Success(
                AppUpdateInfo(
                    isUpdateAvailable = false,
                    installedVersionName = installed.versionName,
                    installedVersionCode = installed.versionCode,
                    releaseTagName = latestChecked?.tagName ?: "v${installed.versionName}",
                    remoteVersionName = latestChecked?.versionName ?: installed.versionName,
                    remoteVersionCode = latestChecked?.versionCode ?: installed.versionCode,
                    hasRemoteVersionCode = latestChecked?.hasExplicitVersionCode ?: true,
                    releaseTitle = latestChecked?.title ?: config.appName,
                    releaseNotes = latestChecked?.notes.orEmpty(),
                    changelogItems = latestChecked?.highlights.orEmpty(),
                    publishedAt = latestChecked?.publishedAt.orEmpty(),
                    apkDownloadUrl = "",
                    apkFileName = "",
                    apkSizeBytes = 0L,
                    fallbackPageUrl = latestChecked?.pageUrl ?: fallbackPage,
                    sourceLabel = latestChecked?.sourceLabel ?: "GitHub Releases",
                    forceUpdate = false,
                    checkedAtMillis = System.currentTimeMillis()
                )
            )
        }

        // Pick the newest genuine release and merge companion metadata (APK URL, notes, code) if both sources match
        val primary = pickHighestCandidate(strictlyNewerCandidates)!!
        val allPeers = buildList {
            addAll(candidates)
            if (panelCandidate != null && panelCandidate !in candidates) add(panelCandidate)
        }
        val sameVersionPeers = allPeers.filter {
            it !== primary && compareVersionSegments(it.versionName, primary.versionName) == 0
        }

        val mergedApkUrl = primary.apkUrl.ifBlank {
            sameVersionPeers.firstOrNull { it.apkUrl.isNotBlank() }?.apkUrl.orEmpty()
        }
        val mergedApkName = primary.apkFileName.ifBlank {
            sameVersionPeers.firstOrNull { it.apkFileName.isNotBlank() }?.apkFileName
                ?: if (mergedApkUrl.isNotBlank()) {
                    Uri.parse(mergedApkUrl).lastPathSegment.orEmpty().ifBlank { UPDATE_APK_FILENAME }
                } else {
                    ""
                }
        }
        val mergedApkSize = if (primary.apkSizeBytes > 0L) {
            primary.apkSizeBytes
        } else {
            sameVersionPeers.firstOrNull { it.apkSizeBytes > 0L }?.apkSizeBytes ?: 0L
        }
        val mergedVersionCode = when {
            primary.hasExplicitVersionCode && primary.versionCode > 0L -> primary.versionCode
            else -> sameVersionPeers.firstOrNull { it.hasExplicitVersionCode && it.versionCode > 0L }?.versionCode
                ?: primary.versionCode
        }
        val mergedHasExplicitCode = primary.hasExplicitVersionCode ||
            sameVersionPeers.any { it.hasExplicitVersionCode && it.versionCode > 0L }

        val mergedHighlights = buildList {
            addAll(primary.highlights)
            sameVersionPeers.forEach { peer -> addAll(peer.highlights) }
        }.map { it.trim() }.filter { it.isNotBlank() }.distinct()

        val mergedNotes = primary.notes.ifBlank {
            sameVersionPeers.firstOrNull { it.notes.isNotBlank() }?.notes.orEmpty()
        }.ifBlank {
            mergedHighlights.joinToString("\n")
        }.ifBlank {
            DEFAULT_FALLBACK_CHANGELOG
        }

        val finalChangelogItems = mergedHighlights
            .ifEmpty { parseChangelogBullets(mergedNotes) }
            .ifEmpty { listOf(DEFAULT_FALLBACK_CHANGELOG) }

        // Final strict verification after merging peer versionCode
        val finalStrictlyNewer = isStrictUpdateAvailable(
            currentVersionName = installed.versionName,
            currentVersionCode = installed.versionCode,
            remoteVersionName = primary.versionName,
            remoteVersionCode = mergedVersionCode,
            hasExplicitRemoteVersionCode = mergedHasExplicitCode
        )
        if (!finalStrictlyNewer) {
            clearDownloadedApks()
        }

        UpdateCheckResult.Success(
            AppUpdateInfo(
                isUpdateAvailable = finalStrictlyNewer,
                installedVersionName = installed.versionName,
                installedVersionCode = installed.versionCode,
                releaseTagName = primary.tagName.ifBlank { "v${primary.versionName}" },
                remoteVersionName = primary.versionName,
                remoteVersionCode = mergedVersionCode,
                hasRemoteVersionCode = mergedHasExplicitCode,
                releaseTitle = primary.title.ifBlank { "${config.appName} v${primary.versionName}" },
                releaseNotes = mergedNotes,
                changelogItems = finalChangelogItems,
                publishedAt = primary.publishedAt.ifBlank {
                    sameVersionPeers.firstOrNull { it.publishedAt.isNotBlank() }?.publishedAt.orEmpty()
                },
                apkDownloadUrl = mergedApkUrl,
                apkFileName = mergedApkName,
                apkSizeBytes = mergedApkSize,
                fallbackPageUrl = primary.pageUrl.ifBlank { fallbackPage },
                sourceLabel = primary.sourceLabel,
                forceUpdate = finalStrictlyNewer && updaterCfg.forceUpdate,
                checkedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun downloadApk(
        apkUrl: String,
        panelEndpointUrl: String,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!isTrustedApkDownloadUrl(apkUrl, panelEndpointUrl)) {
            return@withContext Result.failure(
                SecurityException("APK URL must use HTTPS from GitHub Releases or your Bangla IT server.")
            )
        }

        val updatesDir = resolveUpdatesDirectory()
        val targetFile = File(updatesDir, UPDATE_APK_FILENAME)
        val tempFile = File(updatesDir, "$UPDATE_APK_FILENAME.part")
        val canonicalBase = updatesDir.canonicalPath + File.separator
        if (!targetFile.canonicalPath.startsWith(canonicalBase) ||
            !tempFile.canonicalPath.startsWith(canonicalBase)
        ) {
            return@withContext Result.failure(SecurityException("Invalid local update path."))
        }

        val request = Request.Builder()
            .url(apkUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Cache-Control", "no-cache, no-store, must-revalidate")
            .header("Pragma", "no-cache")
            .header("User-Agent", "BanglaIT-Android-Updater")
            .build()

        try {
            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IOException("Download failed (HTTP ${response.code})"))
                }
                val finalUrl = response.request.url.toString()
                if (!isTrustedApkDownloadUrl(finalUrl, panelEndpointUrl)) {
                    return@withContext Result.failure(
                        SecurityException("Blocked redirect to untrusted host.")
                    )
                }

                val body = response.body ?: return@withContext Result.failure(IOException("Empty APK response"))
                val totalBytes = body.contentLength()
                if (totalBytes > MAX_APK_SIZE_BYTES) {
                    return@withContext Result.failure(IOException("APK exceeds maximum allowed size (200 MB)."))
                }

                if (tempFile.exists()) tempFile.delete()
                var downloaded = 0L
                var lastReportedPercent = -1
                val headerBytes = ByteArray(4)
                var headerRead = 0

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            if (headerRead < 4) {
                                val toCopy = minOf(read, 4 - headerRead)
                                System.arraycopy(buffer, 0, headerBytes, headerRead, toCopy)
                                headerRead += toCopy
                            }
                            downloaded += read
                            if (downloaded > MAX_APK_SIZE_BYTES) {
                                tempFile.delete()
                                return@withContext Result.failure(IOException("APK exceeds 200 MB limit."))
                            }
                            output.write(buffer, 0, read)
                            val percent = if (totalBytes > 0L) {
                                ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                -1
                            }
                            if (percent != lastReportedPercent || percent == -1) {
                                lastReportedPercent = percent
                                onProgress(percent, downloaded, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }

                // Verify standard ZIP/APK magic bytes (PK\x03\x04) so HTML error pages are never passed to installer
                val isValidZipMagic = headerRead == 4 &&
                    headerBytes[0] == 0x50.toByte() &&
                    headerBytes[1] == 0x4B.toByte() &&
                    headerBytes[2] == 0x03.toByte() &&
                    headerBytes[3] == 0x04.toByte()
                if (!isValidZipMagic || downloaded < 1024L) {
                    tempFile.delete()
                    return@withContext Result.failure(
                        IOException("Downloaded file is not a valid Android APK package.")
                    )
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                onProgress(100, downloaded, if (totalBytes > 0L) totalBytes else downloaded)
                Result.success(targetFile)
            }
        } catch (e: Exception) {
            tempFile.delete()
            Result.failure(e)
        }
    }

    private fun fetchLivePanelReleaseInfo(
        panelEndpointUrl: String,
        activeTenantId: String,
        apiKey: String
    ): Result<ReleaseNotesConfig?> {
        val base = panelEndpointUrl.ifBlank { DefaultControlServer.CONFIG_BASE_URL }
        val tenantEndpoint = DefaultControlServer.buildTenantEndpointUrl(
            baseEndpointUrl = base,
            tenantId = activeTenantId.ifBlank { DefaultControlServer.DEFAULT_TENANT_ID }
        )
        val safeHttps = UrlValidator.sanitizeHttpsUrl(tenantEndpoint)
            ?: return Result.success(null)

        val cacheBustedUrl = Uri.parse(safeHttps)
            .buildUpon()
            .appendQueryParameter("_t", System.currentTimeMillis().toString())
            .build()
            .toString()

        val reqBuilder = Request.Builder()
            .url(cacheBustedUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache, no-store, must-revalidate")
            .header("Pragma", "no-cache")
            .header("Expires", "0")
            .header("User-Agent", "BanglaIT-Android-Updater")
        if (apiKey.isNotBlank()) {
            reqBuilder.header("X-API-Key", apiKey.trim())
        }

        return runCatching {
            apiClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Config server returned HTTP ${response.code}")
                }
                val raw = response.body?.string().orEmpty()
                if (raw.isBlank()) return@use null
                val root = JSONObject(raw)
                val releaseJson = root.optJSONObject("releaseInfo") ?: return@use null

                val highlightsList = buildList {
                    val arr = releaseJson.optJSONArray("highlights")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val item = arr.optString(i, "").trim()
                            if (item.isNotBlank()) add(item)
                        }
                    }
                }

                ReleaseNotesConfig(
                    versionName = releaseJson.optString("versionName", "").trim(),
                    versionCode = releaseJson.optInt("versionCode", 0),
                    buildNumber = releaseJson.optString("buildNumber", "").trim(),
                    apkUrl = releaseJson.optString("apkUrl", "").trim(),
                    releasedAt = releaseJson.optString("releasedAt", "").trim(),
                    summary = releaseJson.optString("summary", "").trim(),
                    highlights = highlightsList
                )
            }
        }
    }

    private fun buildPanelCandidate(
        release: ReleaseNotesConfig,
        appName: String,
        panelEndpointUrl: String,
        fallbackPage: String
    ): ReleaseCandidate? {
        val rawVerName = release.versionName.trim()
        if (rawVerName.isBlank()) return null
        val cleanVerName = normalizeVersionName(rawVerName)
        if (parseVersionSegments(cleanVerName).isEmpty()) return null

        val explicitCode = release.versionCode.toLong()
        val panelApkUrl = release.apkUrl.takeIf { isTrustedApkDownloadUrl(it, panelEndpointUrl) }.orEmpty()

        val bulletItems = buildList {
            if (release.summary.isNotBlank()) add(release.summary.trim())
            release.highlights.map { it.trim() }.filter { it.isNotBlank() }.forEach { add(it) }
        }.distinct()

        val notesText = buildString {
            if (release.summary.isNotBlank()) append(release.summary.trim())
            if (release.highlights.isNotEmpty()) {
                if (isNotEmpty()) append("\n")
                release.highlights.forEach { bullet ->
                    val trimmed = bullet.trim()
                    if (trimmed.isNotBlank()) append("• ").append(trimmed).append("\n")
                }
            }
        }.trim()

        return ReleaseCandidate(
            tagName = "v$cleanVerName",
            versionName = cleanVerName,
            versionCode = explicitCode.coerceAtLeast(0L),
            hasExplicitVersionCode = explicitCode > 0L,
            title = "$appName v$cleanVerName",
            notes = notesText,
            highlights = bulletItems,
            publishedAt = release.releasedAt,
            apkUrl = panelApkUrl,
            apkFileName = if (panelApkUrl.isNotBlank()) {
                Uri.parse(panelApkUrl).lastPathSegment.orEmpty().ifBlank { UPDATE_APK_FILENAME }
            } else {
                ""
            },
            apkSizeBytes = 0L,
            pageUrl = fallbackPage,
            sourceLabel = "Bangla IT Panel"
        )
    }

    private fun fetchLatestGithubRelease(
        updaterCfg: HybridAppUpdaterConfig,
        panelEndpointUrl: String
    ): Result<ReleaseCandidate?> {
        val baseApiUrl = updaterCfg.githubApiUrl
            .takeIf { UrlValidator.sanitizeHttpsUrl(it) != null && UrlValidator.extractHost(it) == "api.github.com" }
            ?: DEFAULT_GITHUB_API_URL

        val cacheBustedUrl = Uri.parse(baseApiUrl)
            .buildUpon()
            .appendQueryParameter("_t", System.currentTimeMillis().toString())
            .build()
            .toString()

        val request = Request.Builder()
            .url(cacheBustedUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/vnd.github+json")
            .header("Cache-Control", "no-cache, no-store, must-revalidate")
            .header("Pragma", "no-cache")
            .header("Expires", "0")
            .header("User-Agent", "BanglaIT-Android-Updater")
            .build()

        return runCatching {
            apiClient.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    return@use null
                }
                if (!response.isSuccessful) {
                    throw IOException("GitHub API returned HTTP ${response.code}")
                }
                val rawBody = response.body?.string().orEmpty()
                if (rawBody.isBlank()) return@use null

                val json = JSONObject(rawBody)
                if (json.optBoolean("draft", false)) return@use null

                val tagName = json.optString("tag_name", "").trim()
                val releaseName = json.optString("name", "").trim()
                val bodyNotes = json.optString("body", "").trim()
                val htmlUrl = UrlValidator.sanitizeHttpsUrl(json.optString("html_url", ""))
                    ?: updaterCfg.fallbackDownloadPageUrl.ifBlank { DEFAULT_FALLBACK_PAGE_URL }
                val publishedAt = json.optString("published_at", "").trim().take(10)

                var apkUrl = ""
                var apkName = ""
                var apkSize = 0L
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "").trim()
                        val downloadUrl = asset.optString("browser_download_url", "").trim()
                        if (name.lowercase().endsWith(".apk") &&
                            isTrustedApkDownloadUrl(downloadUrl, panelEndpointUrl)
                        ) {
                            apkUrl = downloadUrl
                            apkName = name
                            apkSize = asset.optLong("size", 0L)
                            break
                        }
                    }
                }

                val cleanedVersionName = extractCleanVersionName(tagName, releaseName)
                val explicitCode = extractExplicitVersionCode(tagName, releaseName, bodyNotes, apkName)

                ReleaseCandidate(
                    tagName = tagName.ifBlank { "v$cleanedVersionName" },
                    versionName = cleanedVersionName,
                    versionCode = explicitCode ?: 0L,
                    hasExplicitVersionCode = explicitCode != null && explicitCode > 0L,
                    title = releaseName.ifBlank { "Bangla IT ${tagName.ifBlank { "v$cleanedVersionName" }}" },
                    notes = bodyNotes,
                    highlights = parseChangelogBullets(bodyNotes),
                    publishedAt = publishedAt,
                    apkUrl = apkUrl,
                    apkFileName = apkName,
                    apkSizeBytes = apkSize,
                    pageUrl = htmlUrl,
                    sourceLabel = "GitHub Release"
                )
            }
        }
    }

    private fun pickHighestCandidate(candidates: List<ReleaseCandidate>): ReleaseCandidate? {
        if (candidates.isEmpty()) return null
        return candidates.reduce { best, current ->
            val semVerCmp = compareVersionSegments(current.versionName, best.versionName)
            when {
                semVerCmp > 0 -> current
                semVerCmp < 0 -> best
                current.apkUrl.isNotBlank() && best.apkUrl.isBlank() -> current
                !current.apkUrl.isNotBlank() && best.apkUrl.isNotBlank() -> best
                current.hasExplicitVersionCode && !best.hasExplicitVersionCode -> current
                current.versionCode > best.versionCode -> current
                else -> best
            }
        }
    }

    private fun isTrustedApkDownloadUrl(url: String?, panelEndpointUrl: String): Boolean {
        val cleanHttps = UrlValidator.sanitizeHttpsUrl(url) ?: return false
        val host = UrlValidator.extractHost(cleanHttps)?.lowercase() ?: return false
        val panelHost = UrlValidator.extractHost(panelEndpointUrl)?.lowercase()

        val allowedHosts = buildSet {
            addAll(TRUSTED_APK_BASE_HOSTS)
            if (!panelHost.isNullOrBlank()) add(panelHost)
        }
        return allowedHosts.any { allowed ->
            host == allowed || host.endsWith(".$allowed")
        }
    }

    private fun extractCleanVersionName(tagName: String, releaseName: String): String {
        val raw = tagName.ifBlank { releaseName }.trim()
        val normalized = normalizeVersionName(raw)
        val semverMatch = Regex("""(\d+(?:\.\d+){0,3})""").find(normalized)
        return semverMatch?.groupValues?.get(1) ?: normalized.ifBlank { "1.0" }
    }

    /**
     * Extracts an explicit integer Android `versionCode` from GitHub release metadata ONLY when
     * unambiguously labelled (`versionCode: 110`, `version_code=110`, `buildCode: 110`) or when
     * the tag itself is a pure integer (`v12`). Never guesses from generic prose words like "build".
     */
    private fun extractExplicitVersionCode(
        tagName: String,
        releaseName: String,
        bodyNotes: String,
        apkFileName: String
    ): Long? {
        val combined = "$tagName\n$releaseName\n$apkFileName\n$bodyNotes"
        val explicitLabelled = Regex(
            pattern = """(?:versionCode|version_code|buildCode|build_code)[\s:=#-]*(\d{1,7})\b""",
            option = RegexOption.IGNORE_CASE
        ).find(combined)?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (explicitLabelled != null && explicitLabelled > 0L) {
            return explicitLabelled
        }

        // Pure integer tag like "v12" or "12" (without dots)
        val pureIntTag = Regex("""^[vV]?(\d{1,7})$""").matchEntire(tagName.trim())
            ?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (pureIntTag != null && pureIntTag > 0L) {
            return pureIntTag
        }

        return null
    }
}
