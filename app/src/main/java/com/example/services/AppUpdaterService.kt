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
import com.example.model.HybridAppUpdaterConfig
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
    val publishedAt: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val fallbackPageUrl: String,
    val sourceLabel: String,
    val forceUpdate: Boolean,
    val checkedAtMillis: Long
) {
    fun formattedInstalledVersion(): String = "$installedVersionName ($installedVersionCode)"

    fun displayTagOrVersion(): String = releaseTagName.ifBlank { "v$remoteVersionName" }

    fun formattedAvailableVersion(): String {
        val label = releaseTagName.ifBlank { remoteVersionName }
        return if (hasRemoteVersionCode && remoteVersionCode > 0L) {
            "$label ($remoteVersionCode)"
        } else {
            label
        }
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

private data class GithubReleaseData(
    val tagName: String,
    val versionName: String,
    val versionCode: Long,
    val isExplicitVersionCode: Boolean,
    val title: String,
    val notes: String,
    val publishedAt: String,
    val apkUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val pageUrl: String
)

/**
 * Authoritative GitHub Releases App Updater service:
 * - Reads live installed PackageInfo longVersionCode (API 28+) / versionCode fallback (API < 28) & versionName.
 * - Uses GitHub Releases (`https://api.github.com/repos/rkmenoneng-cell/BANGLA-IT-App/releases/latest`)
 *   with cache-busting `?_t=<millis>` and `Cache-Control: no-cache, no-store, must-revalidate` as the
 *   single authoritative source for APK versions and updates.
 * - Strictly triggers updates ONLY when `releaseVersionCode > currentVersionCode` (preventing false prompts
 *   and post-update loops).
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

        private const val PREFS_NAME = "banglait_app_updater_prefs"
        private const val KEY_INSTALLED_VERSION_CODE = "installed_version_code"
        private const val KEY_LAST_PROMPTED_VERSION_CODE = "last_prompted_version_code"
        private const val KEY_LAST_NOTIFIED_VERSION_CODE = "last_notified_version_code"
        private const val KEY_DISMISSED_BANNER_VERSION_CODE = "dismissed_banner_version_code"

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
            val cleanName = normalizeDisplayVersionName(pkgInfo.versionName)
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
     * Checks GitHub Releases (`releases/latest`) as the single authoritative APK version source.
     * Triggers an update strictly when `releaseVersionCode > currentVersionCode`.
     */
    suspend fun checkForUpdates(
        config: RemoteAppConfig,
        panelEndpointUrl: String,
        hasLiveSyncedPanel: Boolean = true
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val installed = syncInstalledVersionAndCleanupIfUpgraded()
        val updaterCfg = config.hybridAppUpdater
        val fallbackPage = UrlValidator.sanitizeHttpsUrl(updaterCfg.fallbackDownloadPageUrl)
            ?: DEFAULT_FALLBACK_PAGE_URL

        val githubResult = fetchLatestGithubRelease(
            updaterCfg = updaterCfg,
            config = config,
            panelEndpointUrl = panelEndpointUrl
        )

        val release = githubResult.getOrElse { err ->
            return@withContext UpdateCheckResult.Error(
                message = err.localizedMessage ?: "Unable to reach GitHub Releases",
                installed = installed
            )
        }

        if (release == null) {
            clearDownloadedApks()
            return@withContext UpdateCheckResult.Success(
                AppUpdateInfo(
                    isUpdateAvailable = false,
                    installedVersionName = installed.versionName,
                    installedVersionCode = installed.versionCode,
                    releaseTagName = "v${installed.versionName}",
                    remoteVersionName = installed.versionName,
                    remoteVersionCode = installed.versionCode,
                    hasRemoteVersionCode = true,
                    releaseTitle = config.appName,
                    releaseNotes = "",
                    publishedAt = "",
                    apkDownloadUrl = "",
                    apkFileName = "",
                    apkSizeBytes = 0L,
                    fallbackPageUrl = fallbackPage,
                    sourceLabel = "GitHub Releases",
                    forceUpdate = false,
                    checkedAtMillis = System.currentTimeMillis()
                )
            )
        }

        // Strict comparison: ONLY trigger an update when releaseVersionCode > currentVersionCode.
        // When versionCode was synthesized from a semver tag (no explicit versionCode in release),
        // also require the normalized versionName to be newer so same-version tags never loop.
        val isNewerByCode = release.versionCode > installed.versionCode
        val isUpdateAvailable = if (release.isExplicitVersionCode) {
            isNewerByCode
        } else {
            isNewerByCode && compareNormalizedVersionNames(release.versionName, installed.versionName) > 0
        }

        if (!isUpdateAvailable) {
            clearDownloadedApks()
        }

        // Prefer the GitHub Release .apk asset; if none attached, allow trusted releaseInfo.apkUrl fallback
        val effectiveApkUrl = release.apkUrl.ifBlank {
            if (hasLiveSyncedPanel && isTrustedApkDownloadUrl(config.releaseInfo.apkUrl, panelEndpointUrl)) {
                config.releaseInfo.apkUrl.trim()
            } else {
                ""
            }
        }
        val effectiveApkName = release.apkFileName.ifBlank {
            if (effectiveApkUrl.isNotBlank()) {
                Uri.parse(effectiveApkUrl).lastPathSegment.orEmpty().ifBlank { UPDATE_APK_FILENAME }
            } else {
                ""
            }
        }

        UpdateCheckResult.Success(
            AppUpdateInfo(
                isUpdateAvailable = isUpdateAvailable,
                installedVersionName = installed.versionName,
                installedVersionCode = installed.versionCode,
                releaseTagName = release.tagName.ifBlank { "v${release.versionName}" },
                remoteVersionName = release.versionName,
                remoteVersionCode = release.versionCode,
                hasRemoteVersionCode = release.versionCode > 0L,
                releaseTitle = release.title.ifBlank { "${config.appName} ${release.tagName}" },
                releaseNotes = release.notes,
                publishedAt = release.publishedAt,
                apkDownloadUrl = effectiveApkUrl,
                apkFileName = effectiveApkName,
                apkSizeBytes = release.apkSizeBytes,
                fallbackPageUrl = release.pageUrl.ifBlank { fallbackPage },
                sourceLabel = "GitHub Release",
                forceUpdate = isUpdateAvailable && updaterCfg.forceUpdate,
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

    private fun fetchLatestGithubRelease(
        updaterCfg: HybridAppUpdaterConfig,
        config: RemoteAppConfig,
        panelEndpointUrl: String
    ): Result<GithubReleaseData?> {
        val baseApiUrl = updaterCfg.githubApiUrl
            .takeIf { UrlValidator.sanitizeHttpsUrl(it) != null && UrlValidator.extractHost(it) == "api.github.com" }
            ?: DEFAULT_GITHUB_API_URL

        // Cache-busting timestamp on every GitHub Releases check so stale CDN responses never cause false prompts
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
                val explicitFromRelease = extractExplicitVersionCode(tagName, releaseName, bodyNotes, apkName)
                val matchingPanelCode = config.releaseInfo.versionCode.toLong().takeIf { panelCode ->
                    panelCode > 0L &&
                        config.releaseInfo.versionName.isNotBlank() &&
                        compareNormalizedVersionNames(config.releaseInfo.versionName, cleanedVersionName) == 0
                }
                val resolvedExplicitCode = explicitFromRelease ?: matchingPanelCode
                val derivedSemVerCode = deriveNumericVersionCodeFromSemVer(cleanedVersionName)

                val finalVersionCode = resolvedExplicitCode ?: derivedSemVerCode
                val isExplicit = resolvedExplicitCode != null && resolvedExplicitCode > 0L

                GithubReleaseData(
                    tagName = tagName.ifBlank { "v$cleanedVersionName" },
                    versionName = cleanedVersionName,
                    versionCode = finalVersionCode,
                    isExplicitVersionCode = isExplicit,
                    title = releaseName.ifBlank { "Bangla IT ${tagName.ifBlank { "v$cleanedVersionName" }}" },
                    notes = bodyNotes,
                    publishedAt = publishedAt,
                    apkUrl = apkUrl,
                    apkFileName = apkName,
                    apkSizeBytes = apkSize,
                    pageUrl = htmlUrl
                )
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

    private fun normalizeDisplayVersionName(raw: String?): String {
        val cleaned = raw?.trim().orEmpty().removePrefix("v").removePrefix("V").trim()
        return cleaned.ifBlank { "1.0" }
    }

    private fun extractCleanVersionName(tagName: String, releaseName: String): String {
        val raw = tagName.ifBlank { releaseName }.trim()
        val stripped = raw.removePrefix("v").removePrefix("V").trim()
        val semverMatch = Regex("""(\d+(?:\.\d+){0,3})""").find(stripped)
        return semverMatch?.groupValues?.get(1) ?: stripped.ifBlank { "1.0" }
    }

    /**
     * Extracts an explicit integer Android `versionCode` from GitHub release metadata if present
     * (e.g., `versionCode: 107`, `version_code=107`, `build-107`, `vc107`, or pure integer tag `v12`).
     */
    private fun extractExplicitVersionCode(
        tagName: String,
        releaseName: String,
        bodyNotes: String,
        apkFileName: String
    ): Long? {
        val combined = "$tagName\n$releaseName\n$apkFileName\n$bodyNotes"
        val explicitLabelled = Regex(
            pattern = """(?:versionCode|version_code|build[\s_-]?code|vc|build)[\s:=#-]*(\d{1,7})\b""",
            option = RegexOption.IGNORE_CASE
        ).find(combined)?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (explicitLabelled != null && explicitLabelled > 0L) {
            return explicitLabelled
        }

        // Pure integer tag like "v7" or "12" (without dots)
        val pureIntTag = Regex("""^[vV]?(\d{1,7})$""").matchEntire(tagName.trim())
            ?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (pureIntTag != null && pureIntTag > 0L) {
            return pureIntTag
        }

        return null
    }

    /**
     * Derives a deterministic numeric versionCode from a semver/tag string when no explicit
     * `versionCode` is specified in the release body/assets (e.g., `1.0.7` -> `107`, `1.07` -> `107`).
     */
    private fun deriveNumericVersionCodeFromSemVer(versionName: String): Long {
        val cleaned = versionName.trim().removePrefix("v").removePrefix("V")
        val core = Regex("""\d+(?:\.\d+)*""").find(cleaned)?.value ?: return 0L
        val rawSegments = core.split(".")
        val parts = rawSegments.mapNotNull { it.toLongOrNull() }
        if (parts.isEmpty()) return 0L

        return when (parts.size) {
            1 -> parts[0]
            2 -> {
                val major = parts[0]
                val minor = parts[1]
                val minorStr = rawSegments[1]
                if (minorStr.length >= 2 || minor >= 10L) {
                    major * 100L + minor
                } else {
                    major * 100L + minor * 10L
                }
            }
            else -> {
                val major = parts[0]
                val minor = parts[1]
                val patch = parts[2]
                if (minor < 10L && patch < 10L) {
                    major * 100L + minor * 10L + patch
                } else {
                    major * 10000L + minor * 100L + patch
                }
            }
        }.coerceAtLeast(1L)
    }

    /**
     * Normalizes version strings into numeric semver parts (stripping leading `v`, splitting on dots,
     * converting each numeric segment to Long so `"1.07"` -> `[1, 7]`, and ignoring trailing zeros
     * so `"1.0"` equals `"1.0.0"`).
     */
    private fun compareNormalizedVersionNames(remote: String, installed: String): Int {
        val rParts = parseNormalizedSemVerParts(remote)
        val iParts = parseNormalizedSemVerParts(installed)
        if (rParts.isEmpty() || iParts.isEmpty()) return 0
        val maxLen = maxOf(rParts.size, iParts.size)
        for (idx in 0 until maxLen) {
            val rv = rParts.getOrElse(idx) { 0L }
            val iv = iParts.getOrElse(idx) { 0L }
            if (rv != iv) return rv.compareTo(iv)
        }
        return 0
    }

    private fun parseNormalizedSemVerParts(raw: String): List<Long> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val core = Regex("""\d+(?:\.\d+)*""").find(cleaned)?.value ?: return emptyList()
        val parts = core.split(".").mapNotNull { it.toLongOrNull() }.toMutableList()
        while (parts.size > 1 && parts.last() == 0L) {
            parts.removeAt(parts.lastIndex)
        }
        return parts
    }
}
