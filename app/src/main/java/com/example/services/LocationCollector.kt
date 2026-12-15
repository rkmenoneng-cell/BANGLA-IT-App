package com.example.services

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.example.model.CapturedLocationData
import com.example.security.UrlValidator
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

sealed class LocationCaptureResult {
    data class Success(val data: CapturedLocationData) : LocationCaptureResult()
    data class Error(val message: String) : LocationCaptureResult()
}

class LocationCollector(private val context: Context) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    fun hasLocationPermission(): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return coarse || fine
    }

    fun isLocationProviderEnabled(): Boolean {
        return runCatching {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val gpsEnabled = runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
            val netEnabled = runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)
            gpsEnabled || netEnabled
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    suspend fun captureCurrentLocation(): LocationCaptureResult = withContext(Dispatchers.IO) {
        if (!hasLocationPermission()) {
            return@withContext LocationCaptureResult.Error("Location permission not granted yet.")
        }
        if (!isLocationProviderEnabled()) {
            return@withContext LocationCaptureResult.Error("Device GPS / Location Services are turned OFF. Please enable Location in Settings.")
        }

        // Try FusedLocationProviderClient first
        val fusedLocation = withTimeoutOrNull(8000L) {
            fetchFromFusedClient()
        }

        val resolved: Location? = fusedLocation ?: fetchFromLocationManagerFallback()
        if (resolved == null) {
            return@withContext LocationCaptureResult.Error(
                "Could not acquire GPS/network fix right now. Ensure device Location Services are turned on."
            )
        }

        LocationCaptureResult.Success(
            CapturedLocationData(
                latitude = resolved.latitude,
                longitude = resolved.longitude,
                accuracyMeters = resolved.accuracy,
                provider = resolved.provider ?: "fused",
                capturedAtMillis = System.currentTimeMillis()
            )
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchFromFusedClient(): Location? = suspendCancellableCoroutine { cont ->
        runCatching {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val cts = CancellationTokenSource()
            cont.invokeOnCancellation { cts.cancel() }

            client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token)
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        if (cont.isActive) cont.resume(loc)
                    } else {
                        client.lastLocation
                            .addOnSuccessListener { last -> if (cont.isActive) cont.resume(last) }
                            .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                    }
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        }.onFailure {
            if (cont.isActive) cont.resume(null)
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchFromLocationManagerFallback(): Location? {
        return runCatching {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val providers = listOf(
                LocationManager.FUSED_PROVIDER,
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER
            )
            providers.mapNotNull { provider ->
                runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
            }.maxByOrNull { it.time }
        }.getOrNull()
    }

    suspend fun uploadLocationToPanel(
        reportUrl: String,
        apiKey: String,
        panelId: String,
        role: String,
        location: CapturedLocationData
    ): Result<String> = withContext(Dispatchers.IO) {
        val effectiveReportUrl = reportUrl.trim().ifBlank { "https://banglait.net/appcon/api/report-location.php" }
        val safeUrl = UrlValidator.sanitizeWebUrl(effectiveReportUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("No valid PHP location report URL configured in Admin Panel."))

        val isoFormatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        val payload = JSONObject().apply {
            put("panelId", panelId.ifBlank { "banglait_default" })
            put("role", role.ifBlank { "agent" })
            put("latitude", location.latitude)
            put("longitude", location.longitude)
            put("accuracyMeters", location.accuracyMeters)
            put("provider", location.provider)
            put("timestampIso", isoFormatter.format(Date(location.capturedAtMillis)))
        }.toString()

        val requestBuilder = Request.Builder()
            .url(safeUrl)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache, no-store, must-revalidate")
            .header("X-WebPulse-Client", "android")

        if (apiKey.isNotBlank()) {
            requestBuilder.header("X-App-Key", apiKey.trim())
        }

        runCatching {
            httpClient.newCall(requestBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Server rejected location upload (HTTP ${resp.code})")
                }
                "Location uploaded to panel (HTTP ${resp.code})"
            }
        }
    }
}
