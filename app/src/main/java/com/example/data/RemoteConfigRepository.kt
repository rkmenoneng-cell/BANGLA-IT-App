package com.example.data

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AdminPanelProfile
import com.example.model.AdminPanelProfileList
import com.example.model.CapturedLocationData
import com.example.model.RemoteAppConfig
import com.example.security.UrlValidator
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

private val Context.webPulseDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "webpulse_remote_store"
)

object DefaultControlServer {
    const val BASE_PANEL_URL = "https://banglait.net/appcon/"
    const val CONFIG_ENDPOINT_URL = "https://banglait.net/appcon/app-config.php"
    const val LOCATION_REPORT_URL = "https://banglait.net/appcon/api/report-location.php"
    const val DEFAULT_PANEL_ID = "banglait_main"

    fun defaultPanelProfile(): AdminPanelProfile = AdminPanelProfile(
        id = DEFAULT_PANEL_ID,
        panelName = "Bangla IT Control Panel",
        endpointUrl = CONFIG_ENDPOINT_URL,
        apiKey = "",
        tenantId = "default",
        cachedAppName = "Bangla IT",
        cachedLogoUrl = "",
        cachedVersion = "3.0.0",
        cachedTabViewStyle = "both",
        cachedTabCount = 4,
        lastSyncedMillis = 0L
    )
}

data class StoredAppSettings(
    val activePanelId: String = DefaultControlServer.DEFAULT_PANEL_ID,
    val remoteEndpointUrl: String = DefaultControlServer.CONFIG_ENDPOINT_URL,
    val apiKey: String = "",
    val tenantId: String = "default",
    val autoSyncOnLaunch: Boolean = true,
    val lastSyncEpochMillis: Long = 0L,
    val activeConfig: RemoteAppConfig = RemoteAppConfig.defaultConfig(),
    val adminPanels: List<AdminPanelProfile> = listOf(DefaultControlServer.defaultPanelProfile()),
    val lastSpokenEmergencyId: String = "",
    val dismissedEmergencyId: String = "",
    val readNotificationIds: Set<String> = emptySet(),
    val locationSharingEnabled: Boolean = false,
    val lastCapturedLocation: CapturedLocationData? = null
)

sealed class FetchConfigResult {
    data class Success(
        val config: RemoteAppConfig,
        val rawJson: String,
        val httpCode: Int,
        val latencyMs: Long
    ) : FetchConfigResult()

    data class Failure(
        val message: String,
        val httpCode: Int? = null
    ) : FetchConfigResult()
}

class RemoteConfigRepository(private val context: Context) {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val configAdapter = moshi.adapter(RemoteAppConfig::class.java)
    private val panelListAdapter = moshi.adapter(AdminPanelProfileList::class.java)
    private val locationAdapter = moshi.adapter(CapturedLocationData::class.java)

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private object Keys {
        val ACTIVE_PANEL_ID = stringPreferencesKey("active_panel_id")
        val ENDPOINT_URL = stringPreferencesKey("remote_endpoint_url")
        val API_KEY = stringPreferencesKey("remote_api_key")
        val TENANT_ID = stringPreferencesKey("remote_tenant_id")
        val AUTO_SYNC_ON_LAUNCH = booleanPreferencesKey("auto_sync_on_launch")
        val LAST_SYNC_MILLIS = longPreferencesKey("last_sync_millis")
        val CACHED_CONFIG_JSON = stringPreferencesKey("cached_config_json")
        val ADMIN_PANELS_JSON = stringPreferencesKey("admin_panels_json")
        val LAST_SPOKEN_EMERGENCY_ID = stringPreferencesKey("last_spoken_emergency_id")
        val DISMISSED_EMERGENCY_ID = stringPreferencesKey("dismissed_emergency_id")
        val READ_NOTIFICATION_IDS = stringSetPreferencesKey("read_notification_ids")
        val LOCATION_SHARING_ENABLED = booleanPreferencesKey("location_sharing_enabled")
        val LAST_CAPTURED_LOCATION_JSON = stringPreferencesKey("last_captured_location_json")
    }

    val settingsFlow: Flow<StoredAppSettings> = context.webPulseDataStore.data.map { prefs ->
        val cachedJson = prefs[Keys.CACHED_CONFIG_JSON]
        val parsedConfig = cachedJson?.let { json ->
            runCatching { configAdapter.fromJson(json) }.getOrNull()
        }?.let { UrlValidator.sanitizeConfig(it) } ?: RemoteAppConfig.defaultConfig()

        val panelsJson = prefs[Keys.ADMIN_PANELS_JSON]
        val hasSavedPanelsKey = prefs.contains(Keys.ADMIN_PANELS_JSON)
        val parsedPanels = if (hasSavedPanelsKey) {
            panelsJson?.let { json ->
                runCatching { panelListAdapter.fromJson(json)?.items }.getOrNull()
            } ?: emptyList()
        } else {
            listOf(DefaultControlServer.defaultPanelProfile())
        }

        val hasSavedEndpointKey = prefs.contains(Keys.ENDPOINT_URL)
        val resolvedEndpoint = if (hasSavedEndpointKey) {
            prefs[Keys.ENDPOINT_URL] ?: ""
        } else {
            DefaultControlServer.CONFIG_ENDPOINT_URL
        }
        val resolvedPanelId = if (hasSavedEndpointKey) {
            prefs[Keys.ACTIVE_PANEL_ID] ?: ""
        } else {
            DefaultControlServer.DEFAULT_PANEL_ID
        }

        val locJson = prefs[Keys.LAST_CAPTURED_LOCATION_JSON]
        val parsedLoc = locJson?.let { json ->
            runCatching { locationAdapter.fromJson(json) }.getOrNull()
        }

        StoredAppSettings(
            activePanelId = resolvedPanelId,
            remoteEndpointUrl = resolvedEndpoint,
            apiKey = prefs[Keys.API_KEY] ?: "",
            tenantId = prefs[Keys.TENANT_ID] ?: "default",
            autoSyncOnLaunch = prefs[Keys.AUTO_SYNC_ON_LAUNCH] ?: true,
            lastSyncEpochMillis = prefs[Keys.LAST_SYNC_MILLIS] ?: 0L,
            activeConfig = parsedConfig,
            adminPanels = parsedPanels,
            lastSpokenEmergencyId = prefs[Keys.LAST_SPOKEN_EMERGENCY_ID] ?: "",
            dismissedEmergencyId = prefs[Keys.DISMISSED_EMERGENCY_ID] ?: "",
            readNotificationIds = prefs[Keys.READ_NOTIFICATION_IDS] ?: emptySet(),
            locationSharingEnabled = prefs[Keys.LOCATION_SHARING_ENABLED] ?: false,
            lastCapturedLocation = parsedLoc
        )
    }

    suspend fun getCurrentSettings(): StoredAppSettings = settingsFlow.first()

    suspend fun saveActivePanelState(
        panelId: String,
        endpointUrl: String,
        apiKey: String,
        tenantId: String,
        autoSyncOnLaunch: Boolean,
        config: RemoteAppConfig,
        adminPanels: List<AdminPanelProfile>,
        syncTimestamp: Long? = null
    ) {
        val sanitized = UrlValidator.sanitizeConfig(config)
        val encodedJson = configAdapter.toJson(sanitized)
        val encodedPanels = panelListAdapter.toJson(AdminPanelProfileList(adminPanels))
        context.webPulseDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_PANEL_ID] = panelId
            prefs[Keys.ENDPOINT_URL] = endpointUrl.trim()
            prefs[Keys.API_KEY] = apiKey.trim()
            prefs[Keys.TENANT_ID] = tenantId.trim()
            prefs[Keys.AUTO_SYNC_ON_LAUNCH] = autoSyncOnLaunch
            prefs[Keys.CACHED_CONFIG_JSON] = encodedJson
            prefs[Keys.ADMIN_PANELS_JSON] = encodedPanels
            if (syncTimestamp != null) {
                prefs[Keys.LAST_SYNC_MILLIS] = syncTimestamp
            }
        }
    }

    suspend fun saveActiveConfigAndPanels(
        config: RemoteAppConfig,
        adminPanels: List<AdminPanelProfile>,
        syncTimestamp: Long? = null
    ) {
        val sanitized = UrlValidator.sanitizeConfig(config)
        val encodedJson = configAdapter.toJson(sanitized)
        val encodedPanels = panelListAdapter.toJson(AdminPanelProfileList(adminPanels))
        context.webPulseDataStore.edit { prefs ->
            prefs[Keys.CACHED_CONFIG_JSON] = encodedJson
            prefs[Keys.ADMIN_PANELS_JSON] = encodedPanels
            if (syncTimestamp != null) {
                prefs[Keys.LAST_SYNC_MILLIS] = syncTimestamp
            }
        }
    }

    suspend fun saveAdminPanelsOnly(adminPanels: List<AdminPanelProfile>) {
        val encodedPanels = panelListAdapter.toJson(AdminPanelProfileList(adminPanels))
        context.webPulseDataStore.edit { prefs ->
            prefs[Keys.ADMIN_PANELS_JSON] = encodedPanels
        }
    }

    suspend fun saveAutoSyncOnLaunch(enabled: Boolean) {
        context.webPulseDataStore.edit { prefs ->
            prefs[Keys.AUTO_SYNC_ON_LAUNCH] = enabled
        }
    }

    suspend fun markEmergencySpoken(emergencyId: String) {
        context.webPulseDataStore.edit { prefs ->
            prefs[Keys.LAST_SPOKEN_EMERGENCY_ID] = emergencyId
        }
    }

    suspend fun markEmergencyDismissed(emergencyId: String) {
        context.webPulseDataStore.edit { prefs ->
            prefs[Keys.DISMISSED_EMERGENCY_ID] = emergencyId
        }
    }

    suspend fun markNotificationsRead(ids: Set<String>) {
        context.webPulseDataStore.edit { prefs ->
            val current = prefs[Keys.READ_NOTIFICATION_IDS] ?: emptySet()
            prefs[Keys.READ_NOTIFICATION_IDS] = (current + ids).take(100).toSet()
        }
    }

    suspend fun saveLocationSharingEnabled(enabled: Boolean) {
        context.webPulseDataStore.edit { prefs ->
            prefs[Keys.LOCATION_SHARING_ENABLED] = enabled
        }
    }

    suspend fun saveCapturedLocation(location: CapturedLocationData) {
        val encoded = locationAdapter.toJson(location)
        context.webPulseDataStore.edit { prefs ->
            prefs[Keys.LAST_CAPTURED_LOCATION_JSON] = encoded
        }
    }

    suspend fun fetchRemoteConfig(
        endpointUrl: String,
        apiKey: String = "",
        tenantId: String = ""
    ): FetchConfigResult = withContext(Dispatchers.IO) {
        val cleanUrl = UrlValidator.sanitizeWebUrl(endpointUrl)
            ?: return@withContext FetchConfigResult.Failure("Invalid PHP config URL. Use https://...")

        val uriBuilder = Uri.parse(cleanUrl).buildUpon()
        if (tenantId.isNotBlank() && Uri.parse(cleanUrl).getQueryParameter("tenant").isNullOrBlank()) {
            uriBuilder.appendQueryParameter("tenant", tenantId.trim())
        }
        uriBuilder.appendQueryParameter("_wp_ts", System.currentTimeMillis().toString())
        val requestUrl = uriBuilder.build().toString()

        val requestBuilder = Request.Builder()
            .url(requestUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/json")
            .header("X-WebPulse-Client", "android")

        if (apiKey.isNotBlank()) {
            requestBuilder.header("X-App-Key", apiKey.trim())
        }

        val startMs = System.currentTimeMillis()
        try {
            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                val latency = System.currentTimeMillis() - startMs
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext FetchConfigResult.Failure(
                        message = "Server returned HTTP ${response.code}",
                        httpCode = response.code
                    )
                }
                if (bodyString.isBlank()) {
                    return@withContext FetchConfigResult.Failure(
                        message = "Server returned an empty response body",
                        httpCode = response.code
                    )
                }
                val parsed = try {
                    configAdapter.fromJson(bodyString)
                } catch (e: Exception) {
                    return@withContext FetchConfigResult.Failure(
                        message = "Invalid JSON schema: ${e.localizedMessage ?: "parse error"}",
                        httpCode = response.code
                    )
                }
                if (parsed == null) {
                    return@withContext FetchConfigResult.Failure("Could not decode configuration JSON")
                }
                val sanitized = UrlValidator.sanitizeConfig(parsed)
                FetchConfigResult.Success(
                    config = sanitized,
                    rawJson = bodyString,
                    httpCode = response.code,
                    latencyMs = latency
                )
            }
        } catch (e: IOException) {
            FetchConfigResult.Failure("Network error: ${e.localizedMessage ?: "Unable to reach PHP server"}")
        } catch (e: Exception) {
            FetchConfigResult.Failure("Sync failed: ${e.localizedMessage ?: "Unexpected error"}")
        }
    }
}
