package com.example.services

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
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
    val remoteVersionName: String,
    val remoteVersionCode: Long,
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
)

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
    val versionName: String,
    val versionCode: Long,
    val title: String,
    val notes: String,
    val publishedAt: String,
    val apkUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val pageUrl: String,
    val sourceLabel: String
)

/**
 * Hybrid App Updater service:
 * Compares the installed Android PackageInfo versionCode/versionName against both:
 *  1. `releaseInfo` from the live PHP Control Panel JSON (`app-config.php`)
 *  2. Latest GitHub Release (`https://api.github.com/repos/rkmenoneng-cell/BANGLA-IT-App/releases/latest`)
 * Downloads verified HTTPS APK assets into an isolated app cache directory and launches
 * Android's Package Installer via FileProvider.
 */
class AppUpdaterService(private val context: Context) {

    companion object {
        const val DEFAULT_GITHUB_API_URL =
            "https://api.github.com/repos/rkmenoneng-cell/BANGLA-IT-App/releases/latest"
        const val DEFAULT_FALLBACK_PAGE_URL =
            "https://github.com/rkmenoneng-cell/BANGLA-IT-App/releases/latest"

        private const val UPDATES_SUBDIR = "app_updates"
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
            val pkgInfo = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            InstalledAppVersion(
                versionName = pkgInfo.versionName?.trim().orEmpty().ifBlank { "1.0" },
                versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
            )
        }.getOrElse {
            InstalledAppVersion(versionName = "1.0", versionCode = 1L)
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

    fun launchApkInstaller(apkFile: File): Result<Unit> {
        return runCatching {
            val updatesDir = File(appContext.cacheDir, UPDATES_SUBDIR)
            val canonicalBase = updatesDir.canonicalPath + File.separator
            if (!apkFile.exists() || !apkFile.canonicalPath.startsWith(canonicalBase)) {
                throw IllegalArgumentException("Update package file is missing or invalid.")
            }
            val apkUri = getApkContentUri(apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            appContext.startActivity(installIntent)
        }
    }

    suspend fun checkForUpdates(
        config: RemoteAppConfig,
        panelEndpointUrl: String,
        hasLiveSyncedPanel: Boolean
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val installed = getInstalledVersion()
        val updaterCfg = config.hybridAppUpdater
        val fallbackPage = UrlValidator.sanitizeHttpsUrl(updaterCfg.fallbackDownloadPageUrl)
            ?: DEFAULT_FALLBACK_PAGE_URL

        val candidates = mutableListOf<ReleaseCandidate>()

        // 1. Evaluate releaseInfo from app-config.php (when panel synced live or provides an explicit APK URL)
        val panelRelease = config.releaseInfo
        val panelApkUrl = panelRelease.apkUrl.takeIf { isTrustedApkDownloadUrl(it, panelEndpointUrl) }.orEmpty()
        val panelHasMeaningfulRelease = hasLiveSyncedPanel || panelApkUrl.isNotBlank()
        if (panelHasMeaningfulRelease && (panelRelease.versionCode > 0 || panelRelease.versionName.isNotBlank())) {
            val formattedNotes = buildString {
                if (panelRelease.summary.isNotBlank()) {
                    append(panelRelease.summary)
                }
                if (panelRelease.highlights.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    panelRelease.highlights.forEach { bullet ->
                        append("• ").append(bullet).append("\n")
                    }
                }
            }.trim()

            candidates += ReleaseCandidate(
                versionName = panelRelease.versionName.ifBlank { config.configVersion },
                versionCode = panelRelease.versionCode.toLong(),
                title = "${config.appName} v${panelRelease.versionName.ifBlank { config.configVersion }}",
                notes = formattedNotes,
                publishedAt = panelRelease.releasedAt,
                apkUrl = panelApkUrl,
                apkFileName = if (panelApkUrl.isNotBlank()) {
                    Uri.parse(panelApkUrl).lastPathSegment.orEmpty().ifBlank { "banglait-update.apk" }
                } else {
                    ""
                },
                apkSizeBytes = 0L,
                pageUrl = fallbackPage,
                sourceLabel = "Bangla IT Panel"
            )
        }

        // 2. Evaluate latest GitHub Release when hybridAppUpdater.enabled == true
        var githubError: String? = null
        if (updaterCfg.enabled) {
            fetchLatestGithubRelease(updaterCfg, panelEndpointUrl).fold(
                onSuccess = { ghCandidate ->
                    if (ghCandidate != null) {
                        candidates += ghCandidate
                    }
                },
                onFailure = { err ->
                    githubError = err.localizedMessage ?: "Unable to reach GitHub Releases"
                }
            )
        }

        if (candidates.isEmpty() && githubError != null) {
            return@withContext UpdateCheckResult.Error(
                message = githubError.orEmpty(),
                installed = installed
            )
        }

        val bestCandidate = pickBestCandidate(candidates)
        if (bestCandidate == null) {
            return@withContext UpdateCheckResult.Success(
                AppUpdateInfo(
                    isUpdateAvailable = false,
                    installedVersionName = installed.versionName,
                    installedVersionCode = installed.versionCode,
                    remoteVersionName = installed.versionName,
                    remoteVersionCode = installed.versionCode,
                    releaseTitle = config.appName,
                    releaseNotes = "",
                    publishedAt = "",
                    apkDownloadUrl = "",
                    apkFileName = "",
                    apkSizeBytes = 0L,
                    fallbackPageUrl = fallbackPage,
                    sourceLabel = if (updaterCfg.enabled) "GitHub Releases" else "Bangla IT Panel",
                    forceUpdate = false,
                    checkedAtMillis = System.currentTimeMillis()
                )
            )
        }

        val newerByCode = bestCandidate.versionCode > installed.versionCode
        val newerBySemVer = compareVersionNames(bestCandidate.versionName, installed.versionName) > 0
        val isNewer = newerByCode || newerBySemVer

        UpdateCheckResult.Success(
            AppUpdateInfo(
                isUpdateAvailable = isNewer,
                installedVersionName = installed.versionName,
                installedVersionCode = installed.versionCode,
                remoteVersionName = bestCandidate.versionName,
                remoteVersionCode = bestCandidate.versionCode,
                releaseTitle = bestCandidate.title.ifBlank { "${config.appName} v${bestCandidate.versionName}" },
                releaseNotes = bestCandidate.notes,
                publishedAt = bestCandidate.publishedAt,
                apkDownloadUrl = bestCandidate.apkUrl,
                apkFileName = bestCandidate.apkFileName,
                apkSizeBytes = bestCandidate.apkSizeBytes,
                fallbackPageUrl = bestCandidate.pageUrl.ifBlank { fallbackPage },
                sourceLabel = bestCandidate.sourceLabel,
                forceUpdate = isNewer && updaterCfg.forceUpdate,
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

        val updatesDir = File(appContext.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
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
        panelEndpointUrl: String
    ): Result<ReleaseCandidate?> {
        val apiUrl = updaterCfg.githubApiUrl
            .takeIf { UrlValidator.sanitizeHttpsUrl(it) != null && UrlValidator.extractHost(it) == "api.github.com" }
            ?: DEFAULT_GITHUB_API_URL

        val request = Request.Builder()
            .url(apiUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/vnd.github+json")
            .header("Cache-Control", "no-cache, no-store, must-revalidate")
            .header("Pragma", "no-cache")
            .header("User-Agent", "BanglaIT-Android-Updater")
            .build()

        return runCatching {
            apiClient.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    // No GitHub release published yet — not a fatal error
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
                val parsedVersionCode = extractVersionCode(tagName, releaseName, bodyNotes, cleanedVersionName)

                ReleaseCandidate(
                    versionName = cleanedVersionName,
                    versionCode = parsedVersionCode,
                    title = releaseName.ifBlank { "Bangla IT $tagName".trim() },
                    notes = bodyNotes,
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

    private fun pickBestCandidate(candidates: List<ReleaseCandidate>): ReleaseCandidate? {
        if (candidates.isEmpty()) return null
        return candidates.reduce { best, current ->
            val cmpCode = current.versionCode.compareTo(best.versionCode)
            val cmpSemVer = compareVersionNames(current.versionName, best.versionName)
            when {
                cmpCode > 0 -> current
                cmpCode < 0 -> best
                cmpSemVer > 0 -> current
                cmpSemVer < 0 -> best
                current.apkUrl.isNotBlank() && best.apkUrl.isBlank() -> current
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
        val stripped = raw.removePrefix("v").removePrefix("V").trim()
        val semverMatch = Regex("""(\d+(?:\.\d+){0,3})""").find(stripped)
        return semverMatch?.groupValues?.get(1) ?: stripped.ifBlank { "1.0" }
    }

    private fun extractVersionCode(
        tagName: String,
        releaseName: String,
        bodyNotes: String,
        cleanVersionName: String
    ): Long {
        val combined = "$tagName\n$releaseName\n$bodyNotes"
        val explicitCode = Regex(
            pattern = """(?:versionCode|version_code|build[\s_-]?code|build)[\s:=#-]*(\d{1,7})""",
            option = RegexOption.IGNORE_CASE
        ).find(combined)?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (explicitCode != null && explicitCode > 0L) {
            return explicitCode
        }

        // If tag is a plain integer like "v2" or "5", use it directly; otherwise derive comparable code from semver parts
        val parts = cleanVersionName.split(".").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            0 -> 1L
            1 -> parts[0].coerceAtLeast(1L)
            2 -> (parts[0] * 100L + parts[1]).coerceAtLeast(1L)
            else -> (parts[0] * 10000L + parts[1] * 100L + parts[2]).coerceAtLeast(1L)
        }
    }

    private fun compareVersionNames(remote: String, installed: String): Int {
        val rParts = remote.removePrefix("v").removePrefix("V")
            .split(Regex("[^0-9]+"))
            .filter { it.isNotBlank() }
            .mapNotNull { it.toLongOrNull() }
        val iParts = installed.removePrefix("v").removePrefix("V")
            .split(Regex("[^0-9]+"))
            .filter { it.isNotBlank() }
            .mapNotNull { it.toLongOrNull() }
        val maxLen = maxOf(rParts.size, iParts.size)
        for (idx in 0 until maxLen) {
            val rv = rParts.getOrElse(idx) { 0L }
            val iv = iParts.getOrElse(idx) { 0L }
            if (rv != iv) return rv.compareTo(iv)
        }
        return 0
    }
}
