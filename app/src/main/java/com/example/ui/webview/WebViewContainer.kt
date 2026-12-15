package com.example.ui.webview

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.model.RemoteAppConfig
import com.example.security.RoleCredentialStore
import com.example.security.SavedRoleCredentials
import com.example.security.UrlValidator
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.Collections
import java.util.WeakHashMap

private val destroyedWebViews: MutableSet<WebView> =
    Collections.newSetFromMap(WeakHashMap())

class WebViewController {
    internal var webView: WebView? = null

    fun reload() {
        runCatching { webView?.reload() }
    }

    fun loadUrl(url: String) {
        val safeUrl = UrlValidator.sanitizeWebUrl(url) ?: return
        runCatching { webView?.loadUrl(safeUrl) }
    }

    fun goBack(): Boolean {
        val wv = webView ?: return false
        return runCatching {
            if (wv.canGoBack()) {
                wv.goBack()
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    fun clearCacheAndCookies() {
        runCatching {
            webView?.clearCache(true)
            webView?.clearHistory()
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            webView?.context?.let { ctx ->
                com.example.BanglaItApplication.clearStaleWebViewVariationsSeeds(ctx)
            }
            webView?.reload()
        }
    }

    fun currentLoadedUrl(): String? = runCatching { webView?.url }.getOrNull()
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ManagedWebViewContainer(
    config: RemoteAppConfig,
    targetUrl: String,
    controller: WebViewController,
    onPageMetadataChanged: (url: String, title: String) -> Unit,
    onOpenStudio: () -> Unit,
    activeRole: String = RoleCredentialStore.ROLE_AGENT,
    savedCredentials: SavedRoleCredentials = SavedRoleCredentials(RoleCredentialStore.ROLE_AGENT),
    onCredentialsCaptured: (role: String, username: String, password: String) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentConfig by rememberUpdatedState(config)
    val currentActiveRole by rememberUpdatedState(RoleCredentialStore.normalizeRole(activeRole))
    val currentSavedCredentials by rememberUpdatedState(savedCredentials)
    val currentOnCredentialsCaptured by rememberUpdatedState(onCredentialsCaptured)
    val autoSubmittedPageKeys = remember(
        activeRole,
        savedCredentials.username,
        savedCredentials.password
    ) {
        mutableSetOf<String>()
    }
    var progress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var isRefreshing by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var hasLoadError by remember { mutableStateOf(false) }
    var errorDetail by remember { mutableStateOf("") }
    var lastRequestedUrl by remember { mutableStateOf("") }
    var rendererRecoveryNonce by remember { mutableIntStateOf(0) }
    var pendingRecoveryTrigger by remember { mutableIntStateOf(0) }
    var rendererCrashCount by remember { mutableIntStateOf(0) }
    var useSoftwareLayerFallback by remember { mutableStateOf(false) }

    // Zero-permission system file picker for HTML <input type="file">
    var fileUploadCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        fileUploadCallback?.onReceiveValue(uris.toTypedArray())
        fileUploadCallback = null
    }

    BackHandler(enabled = canGoBack) {
        controller.goBack()
    }

    val safeTargetUrl = remember(targetUrl) {
        UrlValidator.sanitizeWebUrl(targetUrl) ?: config.baseUrl
    }

    LaunchedEffect(pendingRecoveryTrigger) {
        if (pendingRecoveryTrigger > 0) {
            delay(450L)
            hasLoadError = false
            isLoading = true
            rendererRecoveryNonce += 1
        }
    }

    LaunchedEffect(safeTargetUrl) {
        if (lastRequestedUrl.isNotEmpty() && lastRequestedUrl != safeTargetUrl) {
            hasLoadError = false
            rendererCrashCount = 0
            controller.loadUrl(safeTargetUrl)
            lastRequestedUrl = safeTargetUrl
        }
    }

    // Properly pause/resume WebView with Activity lifecycle to prevent background renderer crashes
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> runCatching { controller.webView?.onResume() }
                Lifecycle.Event.ON_PAUSE -> runCatching { controller.webView?.onPause() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            fileUploadCallback?.onReceiveValue(null)
            fileUploadCallback = null
        }
    }

    val webContent: @Composable () -> Unit = {
        Box(modifier = Modifier.fillMaxSize()) {
            key(rendererRecoveryNonce) {
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("managed_webview"),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            if (useSoftwareLayerFallback) {
                                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                runCatching {
                                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                                }
                            }
                            applySafeWebSettings(this, config)
                            tag = config.webView

                            val credentialBridge = BanglaItCredentialBridge(
                                webView = this,
                                getConfig = { currentConfig },
                                getActiveRole = { currentActiveRole },
                                onCaptured = { role, user, pass ->
                                    currentOnCredentialsCaptured(role, user, pass)
                                }
                            )
                            addJavascriptInterface(credentialBridge, CREDENTIAL_BRIDGE_NAME)

                            setDownloadListener { url, _, _, _, _ ->
                                openSafeExternalUri(ctx, url)
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val rawUrl = request?.url?.toString() ?: return true
                                    val scheme = request.url?.scheme?.lowercase()

                                    if (scheme == "tel" || scheme == "mailto") {
                                        openSafeExternalUri(ctx, rawUrl)
                                        return true
                                    }

                                    val cleanHttpUrl = UrlValidator.sanitizeWebUrl(rawUrl) ?: return true
                                    val activeCfg = currentConfig

                                    if (activeCfg.webView.openExternalLinksInBrowser &&
                                        !UrlValidator.isSameOrAllowedHost(
                                            targetUrl = cleanHttpUrl,
                                            baseUrl = activeCfg.baseUrl,
                                            allowedHosts = activeCfg.webView.allowedInternalHosts
                                        )
                                    ) {
                                        openSafeExternalUri(ctx, cleanHttpUrl)
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    super.onPageStarted(view, url, favicon)
                                    isLoading = true
                                    hasLoadError = false
                                    canGoBack = view?.canGoBack() == true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    isLoading = false
                                    isRefreshing = false
                                    rendererCrashCount = 0
                                    canGoBack = view?.canGoBack() == true
                                    onPageMetadataChanged(
                                        url ?: safeTargetUrl,
                                        view?.title.orEmpty()
                                    )

                                    val activeCfg = currentConfig
                                    if (view != null && activeCfg.webView.javaScriptEnabled &&
                                        isTrustedPortalHttpsUrl(url, activeCfg)
                                    ) {
                                        injectLoginCaptureScript(view)
                                        val creds = currentSavedCredentials
                                        val role = currentActiveRole
                                        val pageKey = "$role|${url.orEmpty().substringBefore("?")}"
                                        if (creds.isComplete && !autoSubmittedPageKeys.contains(pageKey)) {
                                            injectAutoFillAndSubmitScript(
                                                webView = view,
                                                username = creds.username,
                                                password = creds.password,
                                                onSubmitted = { autoSubmittedPageKeys.add(pageKey) }
                                            )
                                        }
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    super.onReceivedError(view, request, error)
                                    if (request?.isForMainFrame == true) {
                                        isLoading = false
                                        isRefreshing = false
                                        hasLoadError = true
                                        errorDetail = error?.description?.toString().orEmpty()
                                    }
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    // Handle Chromium renderer crash cleanly so Android never kills the host app
                                    if (controller.webView === view) {
                                        controller.webView = null
                                    }
                                    view?.let { safeDestroyWebView(it) }
                                    isLoading = false
                                    isRefreshing = false
                                    useSoftwareLayerFallback = true

                                    if (rendererCrashCount < 2) {
                                        rendererCrashCount += 1
                                        pendingRecoveryTrigger += 1
                                    } else {
                                        hasLoadError = true
                                        errorDetail = "WebView renderer restarted. Tap Retry to reload."
                                    }
                                    return true
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                    if (newProgress >= 100) {
                                        isLoading = false
                                        isRefreshing = false
                                    }
                                }

                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    super.onReceivedTitle(view, title)
                                    onPageMetadataChanged(view?.url ?: safeTargetUrl, title.orEmpty())
                                }

                                override fun onShowFileChooser(
                                    webView: WebView?,
                                    filePathCallback: ValueCallback<Array<Uri>>?,
                                    fileChooserParams: FileChooserParams?
                                ): Boolean {
                                    fileUploadCallback?.onReceiveValue(null)
                                    fileUploadCallback = filePathCallback
                                    val mimeTypes = fileChooserParams?.acceptTypes
                                        ?.filter { it.isNotBlank() }
                                        ?.toTypedArray()
                                        ?.takeIf { it.isNotEmpty() }
                                        ?: arrayOf("*/*")
                                    return try {
                                        filePickerLauncher.launch(mimeTypes)
                                        true
                                    } catch (_: Exception) {
                                        fileUploadCallback = null
                                        false
                                    }
                                }
                            }

                            controller.webView = this
                            lastRequestedUrl = safeTargetUrl
                            loadUrl(safeTargetUrl)
                        }
                    },
                    update = { wv ->
                        // Only re-apply settings when remote WebViewSettingsConfig actually changed
                        if (wv.tag != config.webView) {
                            applySafeWebSettings(wv, config)
                            wv.tag = config.webView
                        }
                    },
                    onRelease = { wv ->
                        if (controller.webView === wv) {
                            controller.webView = null
                        }
                        safeDestroyWebView(wv)
                    }
                )
            }

            // Smooth top loading bar
            AnimatedVisibility(
                visible = config.navigation.showProgressBar && isLoading && progress in 1..99,
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }

            // Friendly offline / renderer recovery overlay
            if (hasLoadError) {
                OfflineFallbackOverlay(
                    url = safeTargetUrl,
                    detail = errorDetail,
                    onRetry = {
                        hasLoadError = false
                        isLoading = true
                        rendererCrashCount = 0
                        if (controller.webView == null) {
                            rendererRecoveryNonce += 1
                        } else {
                            controller.reload()
                        }
                    },
                    onOpenStudio = onOpenStudio
                )
            }
        }
    }

    if (config.webView.pullToRefresh) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                hasLoadError = false
                if (controller.webView == null) {
                    rendererRecoveryNonce += 1
                } else {
                    controller.reload()
                }
            },
            modifier = modifier.fillMaxSize()
        ) {
            webContent()
        }
    } else {
        Box(modifier = modifier.fillMaxSize()) {
            webContent()
        }
    }
}

private const val CREDENTIAL_BRIDGE_NAME = "BanglaItAuthBridge"

private class BanglaItCredentialBridge(
    private val webView: WebView,
    private val getConfig: () -> RemoteAppConfig,
    private val getActiveRole: () -> String,
    private val onCaptured: (role: String, username: String, password: String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onFormLoginSubmitted(username: String?, password: String?) {
        val cleanUser = username?.trim().orEmpty()
        val cleanPass = password.orEmpty()
        if (cleanUser.isBlank() || cleanPass.isBlank()) return
        if (cleanUser.length > 256 || cleanPass.length > 256) return

        mainHandler.post {
            val currentUrl = runCatching { webView.url }.getOrNull()
            if (isTrustedPortalHttpsUrl(currentUrl, getConfig())) {
                onCaptured(getActiveRole(), cleanUser, cleanPass)
            }
        }
    }
}

private fun isTrustedPortalHttpsUrl(url: String?, config: RemoteAppConfig): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    val host = uri.host?.lowercase() ?: return false
    if (host.isBlank()) return false

    val tabHosts = config.navigation.bottomTabs.mapNotNull { tab ->
        UrlValidator.extractHost(tab.url)?.lowercase()
    }
    val trustedHosts = (config.webView.allowedInternalHosts + tabHosts).distinct()
    return UrlValidator.isSameOrAllowedHost(
        targetUrl = url,
        baseUrl = config.baseUrl,
        allowedHosts = trustedHosts
    )
}

private fun injectLoginCaptureScript(webView: WebView) {
    val script = """
        (function() {
          if (window.__banglaItAuthCaptureBound) return;
          window.__banglaItAuthCaptureBound = true;
          function findUsernameInput(scope) {
            var inputs = scope.querySelectorAll('input');
            for (var i = 0; i < inputs.length; i++) {
              var inp = inputs[i];
              var t = (inp.type || 'text').toLowerCase();
              if (t === 'text' || t === 'email' || t === 'tel') {
                if (inp.offsetParent !== null && !inp.disabled && !inp.readOnly) {
                  return inp;
                }
              }
            }
            return null;
          }
          function captureFromScope(scope) {
            try {
              var passInput = scope.querySelector('input[type="password"]');
              if (!passInput || !passInput.value) return;
              var userInput = findUsernameInput(scope) || findUsernameInput(document);
              if (!userInput || !userInput.value) return;
              if (window.$CREDENTIAL_BRIDGE_NAME && window.$CREDENTIAL_BRIDGE_NAME.onFormLoginSubmitted) {
                window.$CREDENTIAL_BRIDGE_NAME.onFormLoginSubmitted(String(userInput.value), String(passInput.value));
              }
            } catch (e) {}
          }
          document.addEventListener('submit', function(ev) {
            captureFromScope(ev.target && ev.target.querySelector ? ev.target : document);
          }, true);
          document.addEventListener('click', function(ev) {
            var btn = ev.target && ev.target.closest ? ev.target.closest('button, input[type="submit"]') : null;
            if (!btn) return;
            var scope = btn.form || document;
            captureFromScope(scope);
          }, true);
        })();
    """.trimIndent()
    runCatching { webView.evaluateJavascript(script, null) }
}

private fun injectAutoFillAndSubmitScript(
    webView: WebView,
    username: String,
    password: String,
    onSubmitted: () -> Unit
) {
    val safeUserJs = JSONObject.quote(username)
    val safePassJs = JSONObject.quote(password)
    val script = """
        (function() {
          try {
            var passInputs = document.querySelectorAll('input[type="password"]');
            var passInput = null;
            for (var i = 0; i < passInputs.length; i++) {
              if (passInputs[i].offsetParent !== null && !passInputs[i].disabled && !passInputs[i].readOnly) {
                passInput = passInputs[i];
                break;
              }
            }
            if (!passInput) return 'no_login_form';
            var form = passInput.form || passInput.closest('form') || document;
            var userInputs = form.querySelectorAll('input[type="text"], input[type="email"], input[type="tel"], input:not([type])');
            var userInput = null;
            for (var j = 0; j < userInputs.length; j++) {
              var cand = userInputs[j];
              if (cand !== passInput && cand.offsetParent !== null && !cand.disabled && !cand.readOnly) {
                userInput = cand;
                break;
              }
            }
            if (!userInput) return 'no_user_input';
            var nativeSetter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
            function setInputVal(el, val) {
              if (nativeSetter) {
                nativeSetter.call(el, val);
              } else {
                el.value = val;
              }
              el.dispatchEvent(new Event('input', { bubbles: true }));
              el.dispatchEvent(new Event('change', { bubbles: true }));
            }
            setInputVal(userInput, $safeUserJs);
            setInputVal(passInput, $safePassJs);
            if (passInput.form) {
              var submitBtn = passInput.form.querySelector('button[type="submit"], input[type="submit"], button:not([type])');
              if (submitBtn && !submitBtn.disabled) {
                submitBtn.click();
                return 'submitted';
              }
              if (passInput.form.requestSubmit) {
                passInput.form.requestSubmit();
              } else {
                passInput.form.submit();
              }
              return 'submitted';
            }
            var fallbackBtn = document.querySelector('button[type="submit"], input[type="submit"]');
            if (fallbackBtn && !fallbackBtn.disabled) {
              fallbackBtn.click();
              return 'submitted';
            }
            return 'filled';
          } catch (e) {
            return 'error';
          }
        })();
    """.trimIndent()
    runCatching {
        webView.evaluateJavascript(script) { result ->
            if (result != null && (result.contains("submitted") || result.contains("filled"))) {
                onSubmitted()
            }
        }
    }
}

private fun safeDestroyWebView(webView: WebView) {
    if (!destroyedWebViews.add(webView)) return
    runCatching {
        webView.stopLoading()
        webView.onPause()
        webView.removeJavascriptInterface(CREDENTIAL_BRIDGE_NAME)
        webView.webChromeClient = null
        webView.webViewClient = WebViewClient()
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.removeAllViews()
        webView.destroy()
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun applySafeWebSettings(webView: WebView, config: RemoteAppConfig) {
    val ws = webView.settings
    ws.javaScriptEnabled = config.webView.javaScriptEnabled
    ws.domStorageEnabled = config.webView.domStorageEnabled
    ws.loadWithOverviewMode = true
    ws.useWideViewPort = true
    ws.builtInZoomControls = config.webView.zoomControls
    ws.displayZoomControls = false
    ws.setSupportZoom(config.webView.zoomControls)
    ws.cacheMode = WebSettings.LOAD_DEFAULT
    ws.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

    // Security hardening: disable local file & content access from web pages
    ws.allowFileAccess = false
    ws.allowContentAccess = false
    @Suppress("DEPRECATION")
    ws.allowFileAccessFromFileURLs = false
    @Suppress("DEPRECATION")
    ws.allowUniversalAccessFromFileURLs = false

    val desiredUa = if (config.webView.desktopMode) {
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    } else {
        WebSettings.getDefaultUserAgent(webView.context)
    }
    if (ws.userAgentString != desiredUa) {
        ws.userAgentString = desiredUa
    }

    runCatching {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
    }
}

fun openSafeExternalUri(context: Context, rawUrl: String) {
    val safeUri = UrlValidator.sanitizeExternalIntentUri(rawUrl) ?: return
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, safeUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

@Composable
private fun OfflineFallbackOverlay(
    url: String,
    detail: String,
    onRetry: () -> Unit,
    onOpenStudio: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_status_artwork_1797267089124),
                contentDescription = stringResource(R.string.cd_status_illustration),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 210.dp, height = 156.dp)
                    .clip(RoundedCornerShape(24.dp))
            )
            Text(
                text = stringResource(R.string.status_offline_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.status_offline_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (detail.isNotBlank()) "$url\n($detail)" else url,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onRetry,
                    modifier = Modifier.testTag("offline_retry_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.action_retry))
                }
                OutlinedButton(
                    onClick = onOpenStudio,
                    modifier = Modifier.testTag("offline_open_studio_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Panels")
                }
            }
        }
    }
}
