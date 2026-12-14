package com.example.services

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.model.PingTargetConfig
import com.example.security.UrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class SpeedTestProgress(
    val isRunning: Boolean = false,
    val progressFraction: Float = 0f,
    val currentMbps: Double = 0.0,
    val peakMbps: Double = 0.0,
    val averageMbps: Double = 0.0,
    val latencyMs: Long = 0L,
    val bytesDownloaded: Long = 0L,
    val statusText: String = "Tap Start to measure live download speed",
    val errorText: String? = null
)

data class PingResultItem(
    val target: PingTargetConfig,
    val isTesting: Boolean = false,
    val minMs: Long? = null,
    val avgMs: Long? = null,
    val maxMs: Long? = null,
    val jitterMs: Long? = null,
    val packetLossPercent: Int = 0,
    val reachable: Boolean = false
)

data class NetworkInfoSnapshot(
    val isLoading: Boolean = false,
    val transportType: String = "Unknown",
    val isValidatedInternet: Boolean = false,
    val isMetered: Boolean = false,
    val isVpnActive: Boolean = false,
    val linkDownstreamMbps: Int = 0,
    val linkUpstreamMbps: Int = 0,
    val localIpv4: String = "Unavailable",
    val publicIp: String = "Checking…"
)

data class DnsCheckResult(
    val host: String,
    val resolvedIps: List<String> = emptyList(),
    val dnsLookupMs: Long = 0L,
    val port443Open: Boolean = false,
    val port80Open: Boolean = false,
    val port53Open: Boolean = false,
    val error: String? = null
)

class NetworkDiagnosticsEngine(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun runDownloadSpeedTest(
        speedTestUrl: String,
        onProgress: (SpeedTestProgress) -> Unit
    ) = withContext(Dispatchers.IO) {
        val safeUrl = UrlValidator.sanitizeWebUrl(speedTestUrl)
            ?: "https://speed.cloudflare.com/__down?bytes=8000000"

        onProgress(SpeedTestProgress(isRunning = true, statusText = "Measuring latency…"))

        // 1. Measure baseline TCP RTT latency
        val host = UrlValidator.extractHost(safeUrl) ?: "1.1.1.1"
        val rtt = probeTcpOnce(host, 443, 2500) ?: 0L

        onProgress(
            SpeedTestProgress(
                isRunning = true,
                latencyMs = rtt,
                statusText = "Testing download throughput…"
            )
        )

        val request = Request.Builder()
            .url(safeUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept-Encoding", "identity")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    onProgress(
                        SpeedTestProgress(
                            isRunning = false,
                            latencyMs = rtt,
                            errorText = "Speed test server returned HTTP ${response.code}"
                        )
                    )
                    return@withContext
                }
                val body = response.body ?: run {
                    onProgress(SpeedTestProgress(isRunning = false, errorText = "Empty test stream"))
                    return@withContext
                }
                val expectedBytes = body.contentLength().takeIf { it > 0 } ?: 8_000_000L
                val stream = body.byteStream()
                val buffer = ByteArray(32 * 1024)

                var totalBytes = 0L
                var windowBytes = 0L
                val startNs = System.nanoTime()
                var lastReportNs = startNs
                var peakMbps = 0.0

                while (currentCoroutineContext().isActive) {
                    val read = stream.read(buffer)
                    if (read == -1) break
                    totalBytes += read
                    windowBytes += read

                    val nowNs = System.nanoTime()
                    val windowSec = (nowNs - lastReportNs) / 1_000_000_000.0
                    if (windowSec >= 0.25) {
                        val elapsedSec = ((nowNs - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                        val instantMbps = (windowBytes * 8.0) / (windowSec * 1_000_000.0)
                        val avgMbps = (totalBytes * 8.0) / (elapsedSec * 1_000_000.0)
                        if (instantMbps > peakMbps) peakMbps = instantMbps
                        val frac = (totalBytes.toFloat() / expectedBytes.toFloat()).coerceIn(0f, 0.99f)

                        onProgress(
                            SpeedTestProgress(
                                isRunning = true,
                                progressFraction = frac,
                                currentMbps = instantMbps,
                                peakMbps = peakMbps,
                                averageMbps = avgMbps,
                                latencyMs = rtt,
                                bytesDownloaded = totalBytes,
                                statusText = "Downloading ${(totalBytes / 1024)} KB…"
                            )
                        )
                        windowBytes = 0L
                        lastReportNs = nowNs
                    }
                }

                val totalSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                val finalAvgMbps = (totalBytes * 8.0) / (totalSec * 1_000_000.0)
                if (finalAvgMbps > peakMbps) peakMbps = finalAvgMbps

                onProgress(
                    SpeedTestProgress(
                        isRunning = false,
                        progressFraction = 1f,
                        currentMbps = finalAvgMbps,
                        peakMbps = peakMbps,
                        averageMbps = finalAvgMbps,
                        latencyMs = rtt,
                        bytesDownloaded = totalBytes,
                        statusText = "Completed (${(totalBytes / (1024.0 * 1024.0)).format1()} MB tested)"
                    )
                )
            }
        } catch (e: Exception) {
            onProgress(
                SpeedTestProgress(
                    isRunning = false,
                    latencyMs = rtt,
                    errorText = e.localizedMessage ?: "Speed test interrupted"
                )
            )
        }
    }

    suspend fun pingTarget(target: PingTargetConfig, attempts: Int = 4): PingResultItem =
        withContext(Dispatchers.IO) {
            val samples = mutableListOf<Long>()
            repeat(attempts) {
                if (!currentCoroutineContext().isActive) return@repeat
                val rtt = probeTcpOnce(target.host, target.port, 2500)
                if (rtt != null) samples.add(rtt)
            }
            if (samples.isEmpty()) {
                PingResultItem(
                    target = target,
                    isTesting = false,
                    packetLossPercent = 100,
                    reachable = false
                )
            } else {
                val minVal = samples.min()
                val maxVal = samples.max()
                val avgVal = samples.average().toLong()
                val jitterVal = if (samples.size > 1) {
                    samples.zipWithNext { a, b -> abs(a - b) }.average().toLong()
                } else {
                    0L
                }
                val loss = (((attempts - samples.size) * 100.0) / attempts).toInt()
                PingResultItem(
                    target = target,
                    isTesting = false,
                    minMs = minVal,
                    avgMs = avgVal,
                    maxMs = maxVal,
                    jitterMs = jitterVal,
                    packetLossPercent = loss,
                    reachable = true
                )
            }
        }

    private fun probeTcpOnce(host: String, port: Int, timeoutMs: Int): Long? {
        return runCatching {
            val startNs = System.nanoTime()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            }
            ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        }.getOrNull()
    }

    suspend fun collectNetworkInfo(): NetworkInfoSnapshot = withContext(Dispatchers.IO) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNet = cm.activeNetwork
        val caps = cm.getNetworkCapabilities(activeNet)

        val transport = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }

        val localIp = findLocalIpv4()
        val publicIp = fetchPublicIp()

        NetworkInfoSnapshot(
            isLoading = false,
            transportType = transport,
            isValidatedInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
            isMetered = cm.isActiveNetworkMetered,
            isVpnActive = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
            linkDownstreamMbps = (caps?.linkDownstreamBandwidthKbps ?: 0) / 1000,
            linkUpstreamMbps = (caps?.linkUpstreamBandwidthKbps ?: 0) / 1000,
            localIpv4 = localIp,
            publicIp = publicIp
        )
    }

    private fun findLocalIpv4(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress
                        if (!ip.isNullOrBlank()) return ip
                    }
                }
            }
            "Unavailable"
        }.getOrDefault("Unavailable")
    }

    private fun fetchPublicIp(): String {
        return runCatching {
            val req = Request.Builder()
                .url("https://api.ipify.org?format=json")
                .cacheControl(CacheControl.FORCE_NETWORK)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return "Unavailable"
                val json = JSONObject(resp.body?.string().orEmpty())
                json.optString("ip", "Unavailable").ifBlank { "Unavailable" }
            }
        }.getOrDefault("Unavailable")
    }

    suspend fun runDnsAndPortCheck(rawHost: String): DnsCheckResult = withContext(Dispatchers.IO) {
        val cleanHost = UrlValidator.sanitizeHost(rawHost)
            ?: return@withContext DnsCheckResult(host = rawHost, error = "Invalid domain or IP address")

        val startNs = System.nanoTime()
        val ips = runCatching {
            InetAddress.getAllByName(cleanHost).mapNotNull { it.hostAddress }.distinct()
        }.getOrElse { err ->
            return@withContext DnsCheckResult(
                host = cleanHost,
                error = "DNS resolution failed: ${err.localizedMessage ?: "Host not found"}"
            )
        }
        val lookupMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

        DnsCheckResult(
            host = cleanHost,
            resolvedIps = ips,
            dnsLookupMs = lookupMs,
            port443Open = probeTcpOnce(cleanHost, 443, 2000) != null,
            port80Open = probeTcpOnce(cleanHost, 80, 2000) != null,
            port53Open = probeTcpOnce(cleanHost, 53, 1500) != null
        )
    }

    private fun Double.format1(): String = String.format(java.util.Locale.US, "%.1f", this)
}
