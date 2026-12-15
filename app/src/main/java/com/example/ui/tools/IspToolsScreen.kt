package com.example.ui.tools

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.NativeToolAction
import com.example.model.PingTargetConfig
import com.example.security.UrlValidator
import com.example.services.DnsCheckResult
import com.example.services.NetworkDiagnosticsEngine
import com.example.services.NetworkInfoSnapshot
import com.example.services.PingResultItem
import com.example.services.SpeedTestProgress
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.webview.WebPulseUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IspToolScreen(
    activeToolAction: String,
    uiState: WebPulseUiState,
    onClose: () -> Unit,
    onNavigateUrl: (String) -> Unit,
    onToggleLocationSharing: (Boolean) -> Unit,
    onCaptureLocationNow: () -> Unit,
    onUploadLocationNow: () -> Unit,
    onTriggerDemoEmergencyAlert: () -> Unit,
    onSyncNow: () -> Unit,
    onOpenAppUpdater: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val engine = remember(context) { NetworkDiagnosticsEngine(context) }

    val screenTitle = when (activeToolAction) {
        NativeToolAction.SPEED_TEST -> "ISP Speed Test"
        NativeToolAction.ISP_PING -> "ISP Ping Test"
        NativeToolAction.GAME_PING -> "Game Ping Test"
        NativeToolAction.NETWORK_INFO -> "Network & IP Info"
        NativeToolAction.DNS_LOOKUP -> "DNS & Port Check"
        NativeToolAction.LOCATION -> "Location Data Check-In"
        NativeToolAction.NOTIFICATIONS -> "Urgent Alerts & Updates"
        else -> "ISP Diagnostics"
    }

    val topBarBg = UrlValidator.parseHexColorOrNull(uiState.activeConfig.theme.topBarColor)
        ?: MaterialTheme.colorScheme.surface
    val topBarContentColor = if (topBarBg.luminance() > 0.45f) {
        Color(0xFF0F172A)
    } else {
        Color.White
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = topBarBg,
                    titleContentColor = topBarContentColor,
                    navigationIconContentColor = topBarContentColor,
                    actionIconContentColor = topBarContentColor
                ),
                title = { Text(screenTitle, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("isp_tool_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
            ) {
                when (activeToolAction) {
                    NativeToolAction.SPEED_TEST -> SpeedTestToolView(
                        engine = engine,
                        speedTestUrl = uiState.activeConfig.ispTools.speedTestUrl
                    )
                    NativeToolAction.ISP_PING -> PingSuiteToolView(
                        engine = engine,
                        title = "ISP & DNS Servers",
                        subtitle = "Real TCP round-trip latency, jitter, and packet loss to your ISP and global DNS nodes.",
                        targets = uiState.activeConfig.ispTools.ispPingTargets
                    )
                    NativeToolAction.GAME_PING -> PingSuiteToolView(
                        engine = engine,
                        title = "Game Server Latency",
                        subtitle = "Live TCP ping to regional gaming servers (Singapore, Mumbai & Asia). Customizable from your PHP Control Panel.",
                        targets = uiState.activeConfig.ispTools.gamePingTargets
                    )
                    NativeToolAction.NETWORK_INFO -> NetworkInfoToolView(
                        engine = engine,
                        onCopied = onShowMessage
                    )
                    NativeToolAction.DNS_LOOKUP -> DnsLookupToolView(
                        engine = engine,
                        defaultHost = UrlValidator.extractHost(uiState.activeConfig.baseUrl) ?: "banglait.net"
                    )
                    NativeToolAction.LOCATION -> LocationTelemetryView(
                        uiState = uiState,
                        onToggleLocationSharing = onToggleLocationSharing,
                        onCaptureLocationNow = onCaptureLocationNow,
                        onUploadLocationNow = onUploadLocationNow
                    )
                    NativeToolAction.NOTIFICATIONS -> NotificationsPanelView(
                        uiState = uiState,
                        onOpenUrl = { url ->
                            onClose()
                            onNavigateUrl(url)
                        },
                        onTriggerDemoEmergency = onTriggerDemoEmergencyAlert,
                        onSyncNow = onSyncNow,
                        onOpenAppUpdater = onOpenAppUpdater
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedTestToolView(
    engine: NetworkDiagnosticsEngine,
    speedTestUrl: String
) {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(SpeedTestProgress()) }
    var testJob by remember { mutableStateOf<Job?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Live Speedometer Arc Gauge
        Card(
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val primaryColor = MaterialTheme.colorScheme.primary
                val secondaryColor = MaterialTheme.colorScheme.secondary
                val trackColor = MaterialTheme.colorScheme.surfaceVariant
                val gaugeFraction = (state.currentMbps / 100.0).toFloat().coerceIn(0f, 1f)

                Box(
                    modifier = Modifier.size(210.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeWidth = 18.dp.toPx()
                        val pad = strokeWidth / 2f
                        val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                        drawArc(
                            color = trackColor,
                            startAngle = 140f,
                            sweepAngle = 260f,
                            useCenter = false,
                            topLeft = Offset(pad, pad),
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = if (state.currentMbps >= 30.0) secondaryColor else primaryColor,
                            startAngle = 140f,
                            sweepAngle = 260f * gaugeFraction,
                            useCenter = false,
                            topLeft = Offset(pad, pad),
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = String.format(Locale.US, "%.1f", state.currentMbps),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Mbps",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (state.isRunning) {
                    LinearProgressIndicator(
                        progress = { state.progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                    )
                }

                Text(
                    text = state.errorText ?: state.statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.errorText != null) StatusError else MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricPillCard(
                        label = "Avg Speed",
                        value = "${String.format(Locale.US, "%.1f", state.averageMbps)} Mbps",
                        modifier = Modifier.weight(1f)
                    )
                    MetricPillCard(
                        label = "Peak Speed",
                        value = "${String.format(Locale.US, "%.1f", state.peakMbps)} Mbps",
                        modifier = Modifier.weight(1f)
                    )
                    MetricPillCard(
                        label = "Ping",
                        value = if (state.latencyMs > 0) "${state.latencyMs} ms" else "--",
                        modifier = Modifier.weight(0.85f)
                    )
                }

                Button(
                    onClick = {
                        if (state.isRunning) {
                            testJob?.cancel()
                            state = state.copy(isRunning = false, statusText = "Test stopped")
                        } else {
                            testJob = scope.launch {
                                engine.runDownloadSpeedTest(speedTestUrl) { progress ->
                                    state = progress
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("start_speed_test_button")
                ) {
                    Icon(
                        imageVector = if (state.isRunning) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.isRunning) "Stop Test" else "Start Live Speed Test")
                }
            }
        }
    }
}

@Composable
private fun MetricPillCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun PingSuiteToolView(
    engine: NetworkDiagnosticsEngine,
    title: String,
    subtitle: String,
    targets: List<PingTargetConfig>
) {
    val scope = rememberCoroutineScope()
    var results by remember(targets) {
        mutableStateOf(targets.map { PingResultItem(target = it) })
    }
    var isRunningAll by remember { mutableStateOf(false) }
    var customHost by remember { mutableStateOf("") }

    fun runAllPings() {
        if (isRunningAll) return
        scope.launch {
            isRunningAll = true
            results = results.map { it.copy(isTesting = true) }
            val currentList = results.toMutableList()
            for (idx in currentList.indices) {
                val res = engine.pingTarget(currentList[idx].target)
                currentList[idx] = res
                results = currentList.toList()
            }
            isRunningAll = false
        }
    }

    LaunchedEffect(targets) {
        runAllPings()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { runAllPings() },
                        enabled = !isRunningAll,
                        modifier = Modifier.testTag("run_all_pings_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retest")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customHost,
                        onValueChange = { customHost = it },
                        label = { Text("Ping custom host / IP") },
                        placeholder = { Text("e.g. 1.1.1.1 or banglait.net") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            val clean = UrlValidator.sanitizeHost(customHost) ?: return@OutlinedButton
                            val customTarget = PingTargetConfig(name = clean, host = clean, port = 443, region = "Custom")
                            customHost = ""
                            scope.launch {
                                val temp = PingResultItem(target = customTarget, isTesting = true)
                                results = listOf(temp) + results
                                val measured = engine.pingTarget(customTarget)
                                results = results.map { if (it.target == customTarget) measured else it }
                            }
                        }
                    ) {
                        Text("Ping")
                    }
                }
            }
        }

        results.forEach { item ->
            PingResultCard(item = item)
        }
    }
}

@Composable
private fun PingResultCard(item: PingResultItem) {
    val badgeColor = when {
        item.isTesting -> MaterialTheme.colorScheme.surfaceVariant
        !item.reachable -> StatusError
        (item.avgMs ?: 999L) < 60L -> StatusSuccess
        (item.avgMs ?: 999L) <= 120L -> StatusWarning
        else -> StatusError
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = item.target.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (item.target.region.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = item.target.region,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = "${item.target.host}:${item.target.port}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!item.isTesting && item.reachable) {
                    Text(
                        text = "Min ${item.minMs}ms • Max ${item.maxMs}ms • Jitter ${item.jitterMs}ms • Loss ${item.packetLossPercent}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (item.isTesting) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = badgeColor
                ) {
                    Text(
                        text = if (item.reachable) "${item.avgMs} ms" else "Timeout",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun NetworkInfoToolView(
    engine: NetworkDiagnosticsEngine,
    onCopied: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var snapshot by remember { mutableStateOf(NetworkInfoSnapshot(isLoading = true)) }

    fun refreshInfo() {
        scope.launch {
            snapshot = snapshot.copy(isLoading = true)
            snapshot = engine.collectNetworkInfo()
        }
    }

    LaunchedEffect(Unit) { refreshInfo() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Live Connection Telemetry", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { refreshInfo() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Refresh")
                    }
                }

                if (snapshot.isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                NetInfoRow("Transport", snapshot.transportType)
                NetInfoRow("Internet Validated", if (snapshot.isValidatedInternet) "Yes (Online)" else "No")
                NetInfoRow("Public IP", snapshot.publicIp)
                NetInfoRow("Local IPv4", snapshot.localIpv4)
                NetInfoRow("Link Downstream Cap", "${snapshot.linkDownstreamMbps} Mbps")
                NetInfoRow("Link Upstream Cap", "${snapshot.linkUpstreamMbps} Mbps")
                NetInfoRow("Metered Connection", if (snapshot.isMetered) "Yes" else "No")
                NetInfoRow("VPN Active", if (snapshot.isVpnActive) "Yes" else "No")

                Button(
                    onClick = {
                        val summary = "Transport: ${snapshot.transportType}, Public IP: ${snapshot.publicIp}, Local IP: ${snapshot.localIpv4}"
                        clipboard.setText(AnnotatedString(summary))
                        onCopied("Copied network diagnostics summary")
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Copy Network Info for Support")
                }
            }
        }
    }
}

@Composable
private fun NetInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun DnsLookupToolView(
    engine: NetworkDiagnosticsEngine,
    defaultHost: String
) {
    val scope = rememberCoroutineScope()
    var hostInput by remember { mutableStateOf(defaultHost) }
    var isChecking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<DnsCheckResult?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("DNS Resolution & Port Probe", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Verify whether your ISP DNS resolves a domain and whether standard HTTPS/HTTP/DNS ports are reachable.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = hostInput,
                    onValueChange = { hostInput = it },
                    label = { Text("Domain or IP") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        scope.launch {
                            isChecking = true
                            result = engine.runDnsAndPortCheck(hostInput)
                            isChecking = false
                        }
                    },
                    enabled = hostInput.isNotBlank() && !isChecking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("run_dns_check_button")
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("Run DNS & Port Check")
                }
            }
        }

        result?.let { res ->
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Result for ${res.host}", style = MaterialTheme.typography.titleMedium)
                    if (res.error != null) {
                        Text(res.error, color = StatusError, style = MaterialTheme.typography.bodyMedium)
                    } else {
                        NetInfoRow("DNS Lookup Time", "${res.dnsLookupMs} ms")
                        Text("Resolved IP Addresses:", style = MaterialTheme.typography.labelMedium)
                        res.resolvedIps.forEach { ip ->
                            Text("• $ip", style = MaterialTheme.typography.labelSmall)
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PortStatusChip("HTTPS :443", res.port443Open)
                            PortStatusChip("HTTP :80", res.port80Open)
                            PortStatusChip("DNS :53", res.port53Open)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PortStatusChip(label: String, isOpen: Boolean) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isOpen) StatusSuccess else StatusError
    ) {
        Text(
            text = "$label ${if (isOpen) "OPEN" else "CLOSED"}",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}
