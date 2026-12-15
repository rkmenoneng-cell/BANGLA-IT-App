package com.example.ui.webview

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.SubcomposeAsyncImage
import com.example.model.RemoteAppConfig
import com.example.model.TabCategory
import com.example.model.TabItemConfig
import com.example.security.RoleCredentialStore
import com.example.security.SavedRoleCredentials
import com.example.security.UrlValidator
import com.example.ui.components.DynamicIconMapper
import kotlinx.coroutines.delay
import java.net.URLEncoder
import java.util.Locale

@Composable
fun TabCategoryRenderer(
    config: RemoteAppConfig,
    activeTab: TabItemConfig?,
    targetUrl: String,
    webViewController: WebViewController,
    onPageMetadataChanged: (url: String, title: String) -> Unit,
    onOpenStudio: () -> Unit,
    activeRole: String = RoleCredentialStore.ROLE_AGENT,
    savedCredentials: SavedRoleCredentials = SavedRoleCredentials(RoleCredentialStore.ROLE_AGENT),
    onCredentialsCaptured: (role: String, username: String, password: String) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val category = activeTab?.resolvedCategory() ?: TabCategory.WEBVIEW
    val effectiveUrl = targetUrl.ifBlank { activeTab?.url ?: config.baseUrl }
    val title = activeTab?.title ?: config.appName
    val subtitle = activeTab?.subtitle ?: ""
    val iconKey = activeTab?.icon ?: "globe"

    when (category) {
        TabCategory.VIDEO_PLAYER -> NativeVideoPlayerTab(
            title = title,
            subtitle = subtitle,
            streamUrl = effectiveUrl,
            config = config,
            webViewController = webViewController,
            onPageMetadataChanged = onPageMetadataChanged,
            onOpenStudio = onOpenStudio,
            activeRole = activeRole,
            savedCredentials = savedCredentials,
            onCredentialsCaptured = onCredentialsCaptured,
            modifier = modifier
        )

        TabCategory.AUDIO_STREAM -> NativeAudioStreamTab(
            title = title,
            subtitle = subtitle,
            streamUrl = effectiveUrl,
            iconKey = iconKey,
            modifier = modifier
        )

        TabCategory.PDF_VIEWER -> PdfDocumentTab(
            title = title,
            documentUrl = effectiveUrl,
            config = config,
            webViewController = webViewController,
            onPageMetadataChanged = onPageMetadataChanged,
            onOpenStudio = onOpenStudio,
            activeRole = activeRole,
            savedCredentials = savedCredentials,
            onCredentialsCaptured = onCredentialsCaptured,
            modifier = modifier
        )

        TabCategory.IMAGE_VIEWER -> ZoomableImageTab(
            title = title,
            subtitle = subtitle,
            imageUrl = effectiveUrl,
            modifier = modifier
        )

        TabCategory.EXTERNAL_LINK, TabCategory.CONTACT_ACTION -> ActionLaunchTab(
            title = title,
            subtitle = subtitle,
            actionUrl = effectiveUrl,
            category = category,
            iconKey = iconKey,
            modifier = modifier
        )

        else -> ManagedWebViewContainer(
            config = config,
            targetUrl = effectiveUrl,
            controller = webViewController,
            onPageMetadataChanged = onPageMetadataChanged,
            onOpenStudio = onOpenStudio,
            activeRole = activeRole,
            savedCredentials = savedCredentials,
            onCredentialsCaptured = onCredentialsCaptured,
            modifier = modifier
        )
    }
}

private fun isDirectNativeVideoUrl(url: String): Boolean {
    val lower = url.lowercase().substringBefore("?")
    return lower.endsWith(".mp4") ||
        lower.endsWith(".m3u8") ||
        lower.endsWith(".webm") ||
        lower.endsWith(".mkv") ||
        lower.endsWith(".3gp") ||
        lower.endsWith(".ts")
}

@Composable
private fun NativeVideoPlayerTab(
    title: String,
    subtitle: String,
    streamUrl: String,
    config: RemoteAppConfig,
    webViewController: WebViewController,
    onPageMetadataChanged: (String, String) -> Unit,
    onOpenStudio: () -> Unit,
    activeRole: String,
    savedCredentials: SavedRoleCredentials,
    onCredentialsCaptured: (String, String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeUrl = UrlValidator.sanitizeWebUrl(streamUrl)
    if (safeUrl == null) {
        InvalidLinkCard(title = title, rawUrl = streamUrl, modifier = modifier)
        return
    }

    // If admin pasted a web video portal link (e.g., YouTube/Vimeo/embed page), render via ManagedWebViewContainer
    if (!isDirectNativeVideoUrl(safeUrl)) {
        ManagedWebViewContainer(
            config = config,
            targetUrl = safeUrl,
            controller = webViewController,
            onPageMetadataChanged = onPageMetadataChanged,
            onOpenStudio = onOpenStudio,
            activeRole = activeRole,
            savedCredentials = savedCredentials,
            onCredentialsCaptured = onCredentialsCaptured,
            modifier = modifier
        )
        return
    }

    val context = LocalContext.current
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var isMuted by remember { mutableStateOf(false) }
    var durationMs by remember { mutableIntStateOf(0) }
    var positionMs by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    val isLiveHls = remember(safeUrl) { safeUrl.lowercase().contains(".m3u8") }

    LaunchedEffect(isPlaying, videoViewRef) {
        while (isPlaying) {
            val vv = videoViewRef
            if (vv != null && vv.isPlaying) {
                positionMs = vv.currentPosition
                if (vv.duration > 0) durationMs = vv.duration
            }
            delay(500L)
        }
    }

    DisposableEffect(safeUrl, reloadNonce) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
            mediaPlayerRef = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF090D14))
            .padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp)
        ) {
            Column {
                // Native Video Viewport
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("native_video_player"),
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                videoViewRef = this
                                setOnPreparedListener { mp ->
                                    mediaPlayerRef = mp
                                    isBuffering = false
                                    errorMessage = null
                                    durationMs = if (mp.duration > 0) mp.duration else 0
                                    val vol = if (isMuted) 0f else 1f
                                    mp.setVolume(vol, vol)
                                    start()
                                    isPlaying = true
                                }
                                setOnCompletionListener {
                                    isPlaying = false
                                }
                                setOnInfoListener { _, what, _ ->
                                    if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) isBuffering = true
                                    if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) isBuffering = false
                                    false
                                }
                                setOnErrorListener { _, what, extra ->
                                    isBuffering = false
                                    isPlaying = false
                                    errorMessage = "Unable to play stream (code $what/$extra)"
                                    true
                                }
                                setVideoURI(Uri.parse(safeUrl))
                            }
                        },
                        update = { vv ->
                            if (vv.tag != "$safeUrl#$reloadNonce") {
                                vv.tag = "$safeUrl#$reloadNonce"
                                isBuffering = true
                                errorMessage = null
                                vv.setVideoURI(Uri.parse(safeUrl))
                            }
                        }
                    )

                    if (isLiveHls) {
                        Surface(
                            color = Color(0xFFDC2626),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = "● LIVE STREAM",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (isBuffering && errorMessage == null) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                    }

                    if (errorMessage != null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(20.dp)
                        ) {
                            Text(
                                text = errorMessage.orEmpty(),
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center
                            )
                            Button(onClick = { reloadNonce++ }) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Retry Stream")
                            }
                        }
                    }
                }

                // Player Controls Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = subtitle.ifBlank { UrlValidator.extractHost(safeUrl) ?: safeUrl },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF94A3B8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                        ) {
                            Text(
                                text = "VIDEO PLAYER",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF93C5FD),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (durationMs > 0 && !isLiveHls) {
                        Slider(
                            value = positionMs.coerceIn(0, durationMs).toFloat(),
                            onValueChange = { newVal ->
                                positionMs = newVal.toInt()
                                videoViewRef?.seekTo(positionMs)
                            },
                            valueRange = 0f..durationMs.toFloat(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatMediaTime(positionMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8)
                            )
                            Text(
                                text = formatMediaTime(durationMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledIconButton(
                                onClick = {
                                    val vv = videoViewRef ?: return@FilledIconButton
                                    if (vv.isPlaying) {
                                        vv.pause()
                                        isPlaying = false
                                    } else {
                                        vv.start()
                                        isPlaying = true
                                    }
                                },
                                modifier = Modifier.testTag("video_play_pause_button")
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play"
                                )
                            }
                            IconButton(
                                onClick = {
                                    isMuted = !isMuted
                                    val vol = if (isMuted) 0f else 1f
                                    runCatching { mediaPlayerRef?.setVolume(vol, vol) }
                                }
                            ) {
                                Icon(
                                    imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = if (isMuted) "Unmute" else "Mute",
                                    tint = Color.White
                                )
                            }
                            IconButton(onClick = { reloadNonce++ }) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = "Reload stream",
                                    tint = Color.White
                                )
                            }
                        }
                        OutlinedButton(onClick = { openSafeExternalUri(context, safeUrl) }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("External", color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NativeAudioStreamTab(
    title: String,
    subtitle: String,
    streamUrl: String,
    iconKey: String,
    modifier: Modifier = Modifier
) {
    val safeUrl = UrlValidator.sanitizeWebUrl(streamUrl)
    if (safeUrl == null) {
        InvalidLinkCard(title = title, rawUrl = streamUrl, modifier = modifier)
        return
    }

    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val pulse = rememberInfiniteTransition(label = "audio_pulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    fun startOrToggleStream() {
        val current = player
        if (current != null && isPrepared) {
            if (current.isPlaying) {
                current.pause()
                isPlaying = false
            } else {
                current.start()
                isPlaying = true
            }
            return
        }
        runCatching { current?.release() }
        isBuffering = true
        errorText = null
        val mp = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            setOnPreparedListener {
                isPrepared = true
                isBuffering = false
                start()
                isPlaying = true
            }
            setOnCompletionListener {
                isPlaying = false
            }
            setOnErrorListener { _, what, extra ->
                isBuffering = false
                isPlaying = false
                isPrepared = false
                errorText = "Stream error ($what/$extra)"
                true
            }
            setDataSource(safeUrl)
            prepareAsync()
        }
        player = mp
    }

    DisposableEffect(safeUrl) {
        onDispose {
            runCatching {
                player?.stop()
                player?.release()
            }
            player = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = if (isPlaying) "NOW PLAYING • LIVE AUDIO" else "AUDIO STREAM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(112.dp)
                        .scale(if (isPlaying) pulseScale else 1f)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.secondary
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isBuffering) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(36.dp))
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.GraphicEq else DynamicIconMapper.resolve(iconKey, true),
                            contentDescription = title,
                            tint = Color.White,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }

                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = subtitle.ifBlank { UrlValidator.extractHost(safeUrl) ?: safeUrl },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                if (errorText != null) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { startOrToggleStream() },
                        modifier = Modifier.testTag("audio_play_pause_button")
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (isPlaying) "Pause" else "Play Stream")
                    }
                    if (isPrepared || isPlaying) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    player?.stop()
                                    player?.release()
                                }
                                player = null
                                isPrepared = false
                                isPlaying = false
                                isBuffering = false
                            }
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Stop")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfDocumentTab(
    title: String,
    documentUrl: String,
    config: RemoteAppConfig,
    webViewController: WebViewController,
    onPageMetadataChanged: (String, String) -> Unit,
    onOpenStudio: () -> Unit,
    activeRole: String,
    savedCredentials: SavedRoleCredentials,
    onCredentialsCaptured: (String, String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val safeUrl = UrlValidator.sanitizeWebUrl(documentUrl)
    if (safeUrl == null) {
        InvalidLinkCard(title = title, rawUrl = documentUrl, modifier = modifier)
        return
    }

    val encodedDocUrl = remember(safeUrl) {
        val encoded = URLEncoder.encode(safeUrl, "UTF-8")
        "https://docs.google.com/gview?embedded=true&url=$encoded"
    }

    Column(modifier = modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(onClick = { openSafeExternalUri(context, safeUrl) }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open PDF")
                }
            }
        }

        ManagedWebViewContainer(
            config = config,
            targetUrl = encodedDocUrl,
            controller = webViewController,
            onPageMetadataChanged = onPageMetadataChanged,
            onOpenStudio = onOpenStudio,
            activeRole = activeRole,
            savedCredentials = savedCredentials,
            onCredentialsCaptured = onCredentialsCaptured,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )
    }
}

@Composable
private fun ZoomableImageTab(
    title: String,
    subtitle: String,
    imageUrl: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val safeUrl = UrlValidator.sanitizeWebUrl(imageUrl)
    if (safeUrl == null) {
        InvalidLinkCard(title = title, rawUrl = imageUrl, modifier = modifier)
        return
    }

    var scale by remember(safeUrl) { mutableFloatStateOf(1f) }
    var offset by remember(safeUrl) { mutableStateOf(Offset.Zero) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (scale > 1.05f) {
                        OutlinedButton(onClick = {
                            scale = 1f
                            offset = Offset.Zero
                        }) {
                            Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Reset")
                        }
                    }
                    OutlinedButton(onClick = { openSafeExternalUri(context, safeUrl) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(safeUrl) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        offset = if (nextScale > 1f) offset + pan else Offset.Zero
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            SubcomposeAsyncImage(
                model = safeUrl,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                loading = { CircularProgressIndicator() },
                error = {
                    Text(
                        text = "Could not load remote image.\n$safeUrl",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(24.dp)
                    )
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
            )
        }
    }
}

@Composable
private fun ActionLaunchTab(
    title: String,
    subtitle: String,
    actionUrl: String,
    category: String,
    iconKey: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = DynamicIconMapper.resolve(iconKey, true),
                            contentDescription = title,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
                Text(
                    text = actionUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = { openSafeExternalUri(context, actionUrl) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("action_launch_external_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (category == TabCategory.CONTACT_ACTION) "Launch Contact Action"
                        else "Open External Link"
                    )
                }
            }
        }
    }
}

@Composable
private fun InvalidLinkCard(
    title: String,
    rawUrl: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(
                text = "This tab needs a valid https:// URL configured from your PHP Hosting Admin Panel.\n($rawUrl)",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun formatMediaTime(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
