package com.example.ui.webview

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.net.Uri
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.model.DrawerItemConfig
import com.example.model.NativeToolAction
import com.example.model.RemoteAppConfig
import com.example.model.TabCategory
import com.example.model.TabItemConfig
import com.example.model.TabViewStyle
import com.example.security.RoleCredentialStore
import com.example.security.UrlValidator
import com.example.services.AppUpdaterService
import com.example.ui.components.DynamicAppLogo
import com.example.ui.components.DynamicIconMapper
import com.example.ui.tools.AppUpdateAvailableBanner
import com.example.ui.tools.SavedCredentialsDialog
import com.example.ui.tools.WhatsNewDialog
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DynamicAppShellScreen(
    uiState: WebPulseUiState,
    onSelectTab: (Int, String) -> Unit,
    onCloseGridDetail: () -> Unit,
    onNavigateUrl: (String) -> Unit,
    onPageMetadataChanged: (String, String) -> Unit,
    onOpenTool: (String) -> Unit,
    onSyncAndReboot: () -> Unit,
    onOpenStudio: () -> Unit,
    onOpenRoleSwitcher: () -> Unit,
    onOpenAppUpdater: () -> Unit,
    onDismissUpdateBanner: () -> Unit,
    onSaveRoleCredentials: (role: String, username: String, password: String) -> Unit,
    onClearRoleCredentials: (role: String) -> Unit,
    onClearAllCredentials: () -> Unit,
    onWebViewCredentialsCaptured: (role: String, username: String, password: String) -> Unit,
    onClearSnackbar: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val config = uiState.activeConfig
    val navConfig = config.navigation
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val webViewController = remember(uiState.rebootNonce) { WebViewController() }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showWhatsNewDialog by remember { mutableStateOf(false) }
    var showCredentialsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onClearSnackbar()
    }

    val viewStyle = navConfig.resolvedTabViewStyle()
    val allTabs = navConfig.bottomTabs
    val safeSelectedTabIndex = if (allTabs.isEmpty()) 0 else uiState.selectedTabIndex.coerceIn(0, allTabs.lastIndex)
    val activeTab = allTabs.getOrNull(safeSelectedTabIndex)
    val logoCacheSalt = "${config.updatedAt}_${uiState.rebootNonce}"
    val isGridLauncherVisible = viewStyle == TabViewStyle.GRID && uiState.gridOpenedTabIndex == null && allTabs.isNotEmpty()
    val isGridDetailOpen = viewStyle == TabViewStyle.GRID && uiState.gridOpenedTabIndex != null

    val showBottomNav = (viewStyle == TabViewStyle.BOTTOM || viewStyle == TabViewStyle.BOTH) && allTabs.isNotEmpty()
    val showTopTabs = viewStyle == TabViewStyle.TOP && allTabs.isNotEmpty()
    val showDrawer = viewStyle == TabViewStyle.SIDEBAR || viewStyle == TabViewStyle.BOTH || navConfig.drawerItems.isNotEmpty()

    val visibleBottomTabs = remember(allTabs) { allTabs.take(5) }
    val drawerTabList = remember(allTabs, viewStyle) {
        when (viewStyle) {
            TabViewStyle.SIDEBAR -> allTabs
            TabViewStyle.BOTTOM, TabViewStyle.BOTH -> if (allTabs.size > 5) allTabs.drop(5) else emptyList()
            else -> emptyList()
        }
    }

    BackHandler(enabled = isGridDetailOpen) {
        onCloseGridDetail()
    }

    val handleTabSelection: (Int, TabItemConfig) -> Unit = { idx, tab ->
        val cat = tab.resolvedCategory()
        if (cat == TabCategory.EXTERNAL_LINK && tab.openExternal) {
            openSafeExternalUri(context, tab.url)
        } else if (uiState.selectedTabIndex == idx && viewStyle != TabViewStyle.GRID && cat == TabCategory.WEBVIEW) {
            webViewController.loadUrl(tab.url)
        } else {
            onSelectTab(idx, tab.url)
        }
    }

    val shareCurrentPage: () -> Unit = {
        val shareUrl = webViewController.currentLoadedUrl() ?: uiState.currentUrl
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, config.appName)
            putExtra(Intent.EXTRA_TEXT, "${config.appName} — $shareUrl")
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Share via"))
        }
    }

    val handleMenuItemAction: (DrawerItemConfig) -> Unit = { item ->
        scope.launch { drawerState.close() }
        val action = item.actionType.lowercase()
        when {
            action == "app_updater" || action == "tool_app_updater" -> onOpenAppUpdater()
            action == "switch_role" -> onOpenRoleSwitcher()
            action == "saved_credentials" -> showCredentialsDialog = true
            action == "whats_new" || action == "tool_whats_new" -> showWhatsNewDialog = true
            action in NativeToolAction.all -> onOpenTool(action)
            action == "webview" -> if (item.url.isNotBlank()) onNavigateUrl(item.url)
            action in setOf("external", "call", "email") -> if (item.url.isNotBlank()) openSafeExternalUri(context, item.url)
            action == "share" -> shareCurrentPage()
            action == "sync" -> onSyncAndReboot()
            action == "clear_cache" -> {
                webViewController.clearCacheAndCookies()
                onShowMessage("Cleared WebView cache & cookies")
            }
            else -> if (item.url.isNotBlank()) onNavigateUrl(item.url)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (config.maintenance.enabled) {
            MaintenanceScreen(
                config = config,
                cacheKeySalt = logoCacheSalt,
                onCheckAgain = onSyncAndReboot,
                onOpenStudio = onOpenStudio
            )
        } else {
            val scaffoldContent: @Composable () -> Unit = {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isWideScreen = maxWidth >= 600.dp

                    val topBarBg = UrlValidator.parseHexColorOrNull(config.theme.topBarColor)
                        ?: MaterialTheme.colorScheme.surface
                    val topBarContentColor = if (topBarBg.luminance() > 0.45f) {
                        Color(0xFF0F172A)
                    } else {
                        Color.White
                    }

                    Scaffold(
                        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                        topBar = {
                            if (navConfig.showTopBar && viewStyle != TabViewStyle.FULLSCREEN) {
                                TopAppBar(
                                    colors = TopAppBarDefaults.topAppBarColors(
                                        containerColor = topBarBg,
                                        titleContentColor = topBarContentColor,
                                        navigationIconContentColor = topBarContentColor,
                                        actionIconContentColor = topBarContentColor
                                    ),
                                    navigationIcon = {
                                        if (isGridDetailOpen) {
                                            IconButton(
                                                onClick = onCloseGridDetail,
                                                modifier = Modifier.testTag("grid_back_to_dashboard_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                                    contentDescription = stringResource(R.string.action_back)
                                                )
                                            }
                                        } else if (showDrawer && !(viewStyle == TabViewStyle.SIDEBAR && isWideScreen)) {
                                            IconButton(
                                                onClick = { scope.launch { drawerState.open() } },
                                                modifier = Modifier.testTag("open_drawer_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Menu,
                                                    contentDescription = stringResource(R.string.action_open_menu)
                                                )
                                            }
                                        }
                                    },
                                    title = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier
                                                .combinedClickable(
                                                    onClick = {
                                                        if (isGridDetailOpen) {
                                                            onCloseGridDetail()
                                                        } else {
                                                            webViewController.loadUrl(config.baseUrl)
                                                        }
                                                    },
                                                    onLongClick = onOpenStudio
                                                )
                                                .testTag("topbar_brand_title")
                                        ) {
                                            DynamicAppLogo(
                                                logoUrl = config.logoUrl,
                                                size = 32.dp,
                                                cornerRadius = 8.dp,
                                                cacheKeySalt = logoCacheSalt
                                            )
                                            Column {
                                                Text(
                                                    text = if (isGridDetailOpen && activeTab != null) activeTab.title else config.appName,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (navConfig.showUrlSubtitle || isGridDetailOpen) {
                                                    val sub = if (isGridDetailOpen && activeTab != null) {
                                                        TabCategory.displayLabel(activeTab.resolvedCategory())
                                                    } else {
                                                        UrlValidator.extractHost(uiState.currentUrl) ?: config.tagline
                                                    }
                                                    Text(
                                                        text = sub,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = topBarContentColor.copy(alpha = 0.72f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    actions = {
                                        // Urgent Alerts & Notifications Bell with Unread Badge
                                        IconButton(
                                            onClick = { onOpenTool(NativeToolAction.NOTIFICATIONS) },
                                            modifier = Modifier.testTag("topbar_notifications_button")
                                        ) {
                                            if (uiState.unreadNotificationCount > 0) {
                                                BadgedBox(
                                                    badge = {
                                                        Badge {
                                                            Text(uiState.unreadNotificationCount.coerceAtMost(99).toString())
                                                        }
                                                    }
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Notifications,
                                                        contentDescription = "Urgent alerts and updates"
                                                    )
                                                }
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Filled.Notifications,
                                                    contentDescription = "Urgent alerts and updates"
                                                )
                                            }
                                        }

                                        if (navConfig.showRefreshAction && !isGridLauncherVisible &&
                                            (activeTab?.resolvedCategory() ?: TabCategory.WEBVIEW) == TabCategory.WEBVIEW
                                        ) {
                                            IconButton(
                                                onClick = { webViewController.reload() },
                                                modifier = Modifier.testTag("topbar_refresh_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Refresh,
                                                    contentDescription = stringResource(R.string.action_refresh)
                                                )
                                            }
                                        }

                                        // Dynamic Three-Dot ISP Tools & Panel Menu (Controlled via PHP JSON topMenuItems!)
                                        Box {
                                            IconButton(
                                                onClick = { showOverflowMenu = true },
                                                modifier = Modifier.testTag("topbar_tools_overflow_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.MoreVert,
                                                    contentDescription = "ISP tools and menu"
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = showOverflowMenu,
                                                onDismissRequest = { showOverflowMenu = false }
                                            ) {
                                                navConfig.topMenuItems.forEach { menuItem ->
                                                    DropdownMenuItem(
                                                        text = { Text(menuItem.title) },
                                                        leadingIcon = {
                                                            Icon(
                                                                imageVector = DynamicIconMapper.resolve(menuItem.icon, selected = true),
                                                                contentDescription = null,
                                                                modifier = Modifier.size(20.dp)
                                                            )
                                                        },
                                                        onClick = {
                                                            showOverflowMenu = false
                                                            handleMenuItemAction(menuItem)
                                                        },
                                                        modifier = Modifier.testTag("overflow_${menuItem.id}")
                                                    )
                                                }
                                                if (navConfig.topMenuItems.isNotEmpty()) {
                                                    HorizontalDivider()
                                                }
                                                DropdownMenuItem(
                                                    text = {
                                                        val vLabel = config.releaseInfo.versionName.ifBlank { config.configVersion }
                                                        Text("${stringResource(R.string.action_whats_new)} (v$vLabel)")
                                                    },
                                                    leadingIcon = {
                                                        Icon(Icons.Filled.NewReleases, contentDescription = null, modifier = Modifier.size(20.dp))
                                                    },
                                                    onClick = {
                                                        showOverflowMenu = false
                                                        showWhatsNewDialog = true
                                                    },
                                                    modifier = Modifier.testTag("overflow_whats_new_button")
                                                )
                                                DropdownMenuItem(
                                                    text = {
                                                        val updateReady = AppUpdaterService.shouldDisplayUpdateInfo(
                                                            info = uiState.updater.updateInfo,
                                                            installedVersionName = uiState.updater.installedVersionName,
                                                            installedVersionCode = uiState.updater.installedVersionCode,
                                                            dismissedPushId = uiState.updater.dismissedPushId
                                                        )
                                                        val label = stringResource(R.string.action_app_updater)
                                                        Text(if (updateReady) "$label (NEW)" else label)
                                                    },
                                                    leadingIcon = {
                                                        Icon(Icons.Filled.SystemUpdate, contentDescription = null, modifier = Modifier.size(20.dp))
                                                    },
                                                    onClick = {
                                                        showOverflowMenu = false
                                                        onOpenAppUpdater()
                                                    },
                                                    modifier = Modifier.testTag("overflow_app_updater_button")
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.action_switch_role)) },
                                                    leadingIcon = {
                                                        Icon(Icons.Filled.SwitchAccount, contentDescription = null, modifier = Modifier.size(20.dp))
                                                    },
                                                    onClick = {
                                                        showOverflowMenu = false
                                                        onOpenRoleSwitcher()
                                                    },
                                                    modifier = Modifier.testTag("overflow_switch_role_button")
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Saved Login Credentials") },
                                                    leadingIcon = {
                                                        Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(20.dp))
                                                    },
                                                    onClick = {
                                                        showOverflowMenu = false
                                                        showCredentialsDialog = true
                                                    },
                                                    modifier = Modifier.testTag("overflow_saved_credentials_button")
                                                )
                                                if (uiState.remoteEndpointUrl.isNotBlank()) {
                                                    DropdownMenuItem(
                                                        text = { Text("Sync & Reboot") },
                                                        leadingIcon = {
                                                            Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(20.dp))
                                                        },
                                                        onClick = {
                                                            showOverflowMenu = false
                                                            onSyncAndReboot()
                                                        }
                                                    )
                                                }
                                                if (navConfig.studioAccessMode == "toolbar") {
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.studio_title)) },
                                                        leadingIcon = {
                                                            Icon(Icons.Filled.Hub, contentDescription = null, modifier = Modifier.size(20.dp))
                                                        },
                                                        onClick = {
                                                            showOverflowMenu = false
                                                            onOpenStudio()
                                                        },
                                                        modifier = Modifier.testTag("open_studio_button")
                                                    )
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                        },
                        bottomBar = {
                            if (showBottomNav && !isWideScreen) {
                                NavigationBar(
                                    windowInsets = WindowInsets.navigationBars,
                                    tonalElevation = 3.dp,
                                    modifier = Modifier.testTag("dynamic_bottom_bar")
                                ) {
                                    visibleBottomTabs.forEachIndexed { index, tab ->
                                        val selected = safeSelectedTabIndex == index
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { handleTabSelection(index, tab) },
                                            icon = { DynamicTabIcon(tab = tab, selected = selected, cacheKeySalt = logoCacheSalt) },
                                            label = {
                                                Text(
                                                    text = tab.title,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            },
                                            modifier = Modifier.testTag("bottom_tab_${tab.id}")
                                        )
                                    }
                                }
                            }
                        },
                        floatingActionButton = {
                            if (navConfig.fab.enabled && navConfig.fab.url.isNotBlank()) {
                                val fabIcon = DynamicIconMapper.resolve(navConfig.fab.icon, selected = true)
                                val onFabClick = {
                                    if (navConfig.fab.openExternal) {
                                        openSafeExternalUri(context, navConfig.fab.url)
                                    } else {
                                        onNavigateUrl(navConfig.fab.url)
                                    }
                                }
                                if (navConfig.fab.label.isNotBlank()) {
                                    ExtendedFloatingActionButton(
                                        onClick = onFabClick,
                                        icon = { Icon(fabIcon, contentDescription = navConfig.fab.label) },
                                        text = { Text(navConfig.fab.label) },
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.testTag("dynamic_fab")
                                    )
                                } else {
                                    FloatingActionButton(
                                        onClick = onFabClick,
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.testTag("dynamic_fab")
                                    ) {
                                        Icon(fabIcon, contentDescription = "Quick action")
                                    }
                                }
                            } else if (viewStyle == TabViewStyle.FULLSCREEN || !navConfig.showTopBar) {
                                FloatingActionButton(
                                    onClick = onOpenStudio,
                                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                    contentColor = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("fullscreen_studio_fab")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Hub,
                                        contentDescription = stringResource(R.string.action_open_studio)
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            val showSideRail = isWideScreen && allTabs.isNotEmpty() &&
                                (viewStyle == TabViewStyle.BOTTOM || viewStyle == TabViewStyle.BOTH || viewStyle == TabViewStyle.SIDEBAR)
                            if (showSideRail) {
                                NavigationRail(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .testTag("dynamic_nav_rail")
                                ) {
                                    val railTabs = if (viewStyle == TabViewStyle.SIDEBAR) allTabs else visibleBottomTabs
                                    railTabs.forEachIndexed { index, tab ->
                                        val selected = safeSelectedTabIndex == index
                                        NavigationRailItem(
                                            selected = selected,
                                            onClick = { handleTabSelection(index, tab) },
                                            icon = { DynamicTabIcon(tab = tab, selected = selected, cacheKeySalt = logoCacheSalt) },
                                            label = {
                                                Text(
                                                    text = tab.title,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                val availableUpdate = uiState.updater.updateInfo
                                val updateBannerKey = availableUpdate?.let {
                                    "${it.remoteVersionName}_${it.remoteVersionCode}"
                                }.orEmpty()
                                val isBannerDismissed = availableUpdate != null && (
                                    uiState.updater.dismissedBannerVersion == updateBannerKey ||
                                        (availableUpdate.hasRemoteVersionCode &&
                                            availableUpdate.remoteVersionCode > 0L &&
                                            uiState.updater.dismissedBannerVersionCode >= availableUpdate.remoteVersionCode) ||
                                        (availableUpdate.isPushDriven &&
                                            availableUpdate.pushId.isNotBlank() &&
                                            uiState.updater.dismissedPushId == availableUpdate.pushId)
                                    )
                                val isEligibleUpdate = AppUpdaterService.shouldDisplayUpdateInfo(
                                    info = availableUpdate,
                                    installedVersionName = uiState.updater.installedVersionName,
                                    installedVersionCode = uiState.updater.installedVersionCode,
                                    dismissedPushId = uiState.updater.dismissedPushId
                                )
                                val showUpdateBanner = isEligibleUpdate &&
                                    !uiState.updater.showDialog &&
                                    (availableUpdate!!.forceUpdate || !isBannerDismissed)
                                if (showUpdateBanner && availableUpdate != null) {
                                    AppUpdateAvailableBanner(
                                        updateInfo = availableUpdate,
                                        dismissedPushId = uiState.updater.dismissedPushId,
                                        onOpenUpdater = onOpenAppUpdater,
                                        onDismissBanner = onDismissUpdateBanner
                                    )
                                }

                                if (config.banner.enabled && config.banner.text.isNotBlank()) {
                                    val bannerBg = UrlValidator.parseHexColorOrNull(config.banner.backgroundColor)
                                        ?: MaterialTheme.colorScheme.secondary
                                    val bannerFg = if (bannerBg.luminance() > 0.45f) Color(0xFF0F172A) else Color.White
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(bannerBg)
                                            .clickable(enabled = config.banner.url.isNotBlank()) {
                                                onNavigateUrl(config.banner.url)
                                            }
                                            .padding(horizontal = 16.dp, vertical = 10.dp)
                                            .testTag("remote_announcement_banner"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = config.banner.text,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = bannerFg,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }

                                if (showTopTabs) {
                                    SecondaryScrollableTabRow(
                                        selectedTabIndex = safeSelectedTabIndex,
                                        edgePadding = 12.dp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("dynamic_top_tab_bar")
                                    ) {
                                        allTabs.forEachIndexed { index, tab ->
                                            val selected = safeSelectedTabIndex == index
                                            Tab(
                                                selected = selected,
                                                onClick = { handleTabSelection(index, tab) },
                                                text = {
                                                    Text(
                                                        text = tab.title,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                },
                                                icon = { DynamicTabIcon(tab = tab, selected = selected, cacheKeySalt = logoCacheSalt) },
                                                modifier = Modifier.testTag("top_tab_${tab.id}")
                                            )
                                        }
                                    }
                                }

                                if (isGridLauncherVisible) {
                                    GridLauncherDashboard(
                                        config = config,
                                        tabs = allTabs,
                                        columns = if (isWideScreen) (navConfig.gridColumns + 1).coerceAtMost(4) else navConfig.gridColumns,
                                        cacheKeySalt = logoCacheSalt,
                                        onTabClick = handleTabSelection,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                    )
                                } else if (!uiState.isBooting && !uiState.isRebootingOverlay) {
                                    val activeCategory = activeTab?.resolvedCategory() ?: TabCategory.WEBVIEW
                                    key(uiState.rebootNonce, activeCategory) {
                                        TabCategoryRenderer(
                                            config = config,
                                            activeTab = activeTab,
                                            targetUrl = uiState.currentUrl,
                                            webViewController = webViewController,
                                            onPageMetadataChanged = onPageMetadataChanged,
                                            onOpenStudio = onOpenStudio,
                                            activeRole = RoleCredentialStore.normalizeRole(uiState.selectedRole),
                                            savedCredentials = uiState.activeRoleCredentials,
                                            onCredentialsCaptured = onWebViewCredentialsCaptured,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth()
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .background(MaterialTheme.colorScheme.background)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (showDrawer) {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = drawerState.isOpen,
                    drawerContent = {
                        DynamicDrawerSheet(
                            config = config,
                            endpointUrl = uiState.remoteEndpointUrl,
                            selectedRole = uiState.selectedRole,
                            activeTenantId = uiState.activeTenantId,
                            hasActiveRoleCredentials = uiState.activeRoleCredentials.isComplete,
                            installedVersionLabel = "${uiState.updater.installedVersionName} (${uiState.updater.installedVersionCode})",
                            availableUpdateLabel = uiState.updater.updateInfo
                                ?.takeIf { info ->
                                    AppUpdaterService.shouldDisplayUpdateInfo(
                                        info = info,
                                        installedVersionName = uiState.updater.installedVersionName,
                                        installedVersionCode = uiState.updater.installedVersionCode,
                                        dismissedPushId = uiState.updater.dismissedPushId
                                    )
                                }
                                ?.formattedAvailableVersion()
                                .orEmpty(),
                            cacheKeySalt = logoCacheSalt,
                            lastSyncMillis = uiState.lastSyncEpochMillis,
                            unreadNotifications = uiState.unreadNotificationCount,
                            drawerTabs = drawerTabList,
                            selectedTabIndex = uiState.selectedTabIndex,
                            tabIndexOffset = if (viewStyle == TabViewStyle.SIDEBAR) 0 else 5,
                            onSelectDrawerTab = { tabIndex, tab ->
                                scope.launch { drawerState.close() }
                                handleTabSelection(tabIndex, tab)
                            },
                            onDrawerItemClick = handleMenuItemAction,
                            onOpenWhatsNew = {
                                scope.launch { drawerState.close() }
                                showWhatsNewDialog = true
                            },
                            onOpenAppUpdater = {
                                scope.launch { drawerState.close() }
                                onOpenAppUpdater()
                            },
                            onOpenRoleSwitcher = {
                                scope.launch { drawerState.close() }
                                onOpenRoleSwitcher()
                            },
                            onOpenSavedCredentials = {
                                scope.launch { drawerState.close() }
                                showCredentialsDialog = true
                            },
                            onOpenStudio = {
                                scope.launch { drawerState.close() }
                                onOpenStudio()
                            }
                        )
                    },
                    content = scaffoldContent
                )
            } else {
                scaffoldContent()
            }
        }

        AnimatedVisibility(
            visible = uiState.isBooting || uiState.isRebootingOverlay,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            BrandedSplashOverlay(
                config = config,
                isRebooting = uiState.isRebootingOverlay,
                cacheKeySalt = logoCacheSalt
            )
        }

        if (showWhatsNewDialog) {
            WhatsNewDialog(
                config = config,
                onDismiss = { showWhatsNewDialog = false }
            )
        }

        if (showCredentialsDialog) {
            SavedCredentialsDialog(
                initialRole = RoleCredentialStore.normalizeRole(uiState.selectedRole),
                agentCredentials = uiState.agentCredentials,
                customerCredentials = uiState.customerCredentials,
                onSaveCredentials = onSaveRoleCredentials,
                onClearRoleCredentials = onClearRoleCredentials,
                onClearAllCredentials = onClearAllCredentials,
                onDismiss = { showCredentialsDialog = false }
            )
        }
    }
}

@Composable
private fun GridLauncherDashboard(
    config: RemoteAppConfig,
    tabs: List<TabItemConfig>,
    columns: Int,
    cacheKeySalt: String,
    onTabClick: (Int, TabItemConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns.coerceIn(2, 4)),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            .testTag("dynamic_grid_launcher")
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    DynamicAppLogo(
                        logoUrl = config.logoUrl,
                        size = 56.dp,
                        cornerRadius = 16.dp,
                        cacheKeySalt = cacheKeySalt.ifBlank { config.updatedAt }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = config.appName,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        if (config.tagline.isNotBlank()) {
                            Text(
                                text = config.tagline,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        itemsIndexed(tabs, key = { idx, item -> "${item.id}_$idx" }) { index, tab ->
            val categoryLabel = TabCategory.displayLabel(tab.resolvedCategory())
            Card(
                onClick = { onTabClick(index, tab) },
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("grid_tab_${tab.id}")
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
                        verticalAlignment = Alignment.Top
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                DynamicTabIcon(tab = tab, selected = true, cacheKeySalt = config.updatedAt)
                            }
                        }
                        if (tab.badgeText.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.secondary
                            ) {
                                Text(
                                    text = tab.badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = tab.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (tab.subtitle.isNotBlank()) {
                            Text(
                                text = tab.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = categoryLabel.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DynamicTabIcon(
    tab: TabItemConfig,
    selected: Boolean,
    cacheKeySalt: String = ""
) {
    val context = LocalContext.current
    val iconContent: @Composable () -> Unit = {
        if (tab.iconUrl.isNotBlank()) {
            val iconRequest = remember(tab.iconUrl, cacheKeySalt) {
                val versioned = if (cacheKeySalt.isNotBlank()) {
                    runCatching {
                        Uri.parse(tab.iconUrl)
                            .buildUpon()
                            .appendQueryParameter("_v", cacheKeySalt)
                            .build()
                            .toString()
                    }.getOrDefault(tab.iconUrl)
                } else {
                    tab.iconUrl
                }
                val cacheKey = "${tab.iconUrl}_$cacheKeySalt"
                ImageRequest.Builder(context)
                    .data(versioned)
                    .memoryCacheKey(cacheKey)
                    .diskCacheKey(cacheKey)
                    .build()
            }
            AsyncImage(
                model = iconRequest,
                contentDescription = tab.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(6.dp))
            )
        } else {
            Icon(
                imageVector = DynamicIconMapper.resolve(tab.icon, selected = selected),
                contentDescription = tab.title
            )
        }
    }

    if (tab.badgeText.isNotBlank()) {
        BadgedBox(
            badge = {
                Badge { Text(text = tab.badgeText) }
            }
        ) {
            iconContent()
        }
    } else {
        iconContent()
    }
}

@Composable
private fun DynamicDrawerSheet(
    config: RemoteAppConfig,
    endpointUrl: String,
    selectedRole: String,
    activeTenantId: String,
    hasActiveRoleCredentials: Boolean,
    installedVersionLabel: String,
    availableUpdateLabel: String,
    cacheKeySalt: String,
    lastSyncMillis: Long,
    unreadNotifications: Int,
    drawerTabs: List<TabItemConfig>,
    selectedTabIndex: Int,
    tabIndexOffset: Int,
    onSelectDrawerTab: (Int, TabItemConfig) -> Unit,
    onDrawerItemClick: (DrawerItemConfig) -> Unit,
    onOpenWhatsNew: () -> Unit,
    onOpenAppUpdater: () -> Unit,
    onOpenRoleSwitcher: () -> Unit,
    onOpenSavedCredentials: () -> Unit,
    onOpenStudio: () -> Unit
) {
    val formattedSync = remember(lastSyncMillis) {
        if (lastSyncMillis <= 0L) "Default Profile"
        else SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(lastSyncMillis))
    }
    val roleLabel = if (RoleCredentialStore.normalizeRole(selectedRole) == RoleCredentialStore.ROLE_CUSTOMER) {
        stringResource(R.string.role_label_customer)
    } else {
        stringResource(R.string.role_label_agent)
    }

    ModalDrawerSheet(
        modifier = Modifier
            .widthIn(max = 315.dp)
            .testTag("dynamic_drawer_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.secondary
                            )
                        )
                    )
                    .statusBarsPadding()
                    .padding(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DynamicAppLogo(
                        logoUrl = config.logoUrl,
                        size = 56.dp,
                        cornerRadius = 16.dp,
                        cacheKeySalt = cacheKeySalt.ifBlank { config.updatedAt }
                    )
                    Text(
                        text = config.appName,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    if (config.tagline.isNotBlank()) {
                        Text(
                            text = config.tagline,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = "v${config.releaseInfo.versionName.ifBlank { config.configVersion }} • $formattedSync",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        Surface(
                            onClick = onOpenWhatsNew,
                            color = Color.White.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("drawer_whats_new_chip")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.NewReleases,
                                    contentDescription = stringResource(R.string.action_whats_new),
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(R.string.action_whats_new),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (drawerTabs.isNotEmpty()) {
                Text(
                    text = if (tabIndexOffset == 0) "TABS & SERVICES" else "MORE TABS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
                )
                drawerTabs.forEachIndexed { localIdx, tab ->
                    val actualIndex = tabIndexOffset + localIdx
                    NavigationDrawerItem(
                        label = {
                            Column {
                                Text(tab.title)
                                Text(
                                    text = TabCategory.displayLabel(tab.resolvedCategory()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        selected = selectedTabIndex == actualIndex,
                        icon = { DynamicTabIcon(tab = tab, selected = selectedTabIndex == actualIndex) },
                        onClick = { onSelectDrawerTab(actualIndex, tab) },
                        modifier = Modifier
                            .padding(NavigationDrawerItemDefaults.ItemPadding)
                            .testTag("sidebar_tab_${tab.id}")
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            }

            // Remotely controlled Sidebar Items (Grouped by section from PHP Control Panel!)
            var lastSection = ""
            config.navigation.drawerItems.forEach { item ->
                if (item.section.isNotBlank() && item.section != lastSection) {
                    if (lastSection.isNotBlank()) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    }
                    lastSection = item.section
                    Text(
                        text = item.section.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
                    )
                }

                NavigationDrawerItem(
                    label = { Text(item.title) },
                    selected = false,
                    badge = if (item.actionType == NativeToolAction.NOTIFICATIONS && unreadNotifications > 0) {
                        { Badge { Text(unreadNotifications.toString()) } }
                    } else null,
                    icon = {
                        Icon(
                            imageVector = DynamicIconMapper.resolve(item.icon, selected = false),
                            contentDescription = item.title
                        )
                    },
                    onClick = { onDrawerItemClick(item) },
                    modifier = Modifier
                        .padding(NavigationDrawerItemDefaults.ItemPadding)
                        .testTag("drawer_item_${item.id}")
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            Spacer(modifier = Modifier.height(8.dp))

            NavigationDrawerItem(
                label = {
                    Column {
                        Text(stringResource(R.string.action_app_updater))
                        Text(
                            text = if (availableUpdateLabel.isNotBlank()) {
                                "Available: $availableUpdateLabel"
                            } else {
                                "Installed: $installedVersionLabel"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                selected = false,
                badge = if (availableUpdateLabel.isNotBlank()) {
                    { Badge { Text("NEW") } }
                } else null,
                icon = {
                    Icon(
                        imageVector = Icons.Filled.SystemUpdate,
                        contentDescription = stringResource(R.string.action_app_updater),
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                onClick = onOpenAppUpdater,
                modifier = Modifier
                    .padding(NavigationDrawerItemDefaults.ItemPadding)
                    .testTag("drawer_app_updater_button")
            )

            NavigationDrawerItem(
                label = {
                    Column {
                        Text(stringResource(R.string.action_switch_role))
                        Text(
                            text = "বর্তমান: $roleLabel ($activeTenantId)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                selected = false,
                icon = {
                    Icon(
                        imageVector = Icons.Filled.SwitchAccount,
                        contentDescription = stringResource(R.string.action_switch_role),
                        tint = MaterialTheme.colorScheme.secondary
                    )
                },
                onClick = onOpenRoleSwitcher,
                modifier = Modifier
                    .padding(NavigationDrawerItemDefaults.ItemPadding)
                    .testTag("drawer_switch_role_button")
            )

            NavigationDrawerItem(
                label = {
                    Column {
                        Text("Saved Login Credentials")
                        Text(
                            text = if (hasActiveRoleCredentials) {
                                "$roleLabel login auto-fill enabled"
                            } else {
                                "Manage encrypted Agent & Customer logins"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                selected = false,
                icon = {
                    Icon(
                        imageVector = Icons.Filled.Key,
                        contentDescription = "Saved Login Credentials",
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                onClick = onOpenSavedCredentials,
                modifier = Modifier
                    .padding(NavigationDrawerItemDefaults.ItemPadding)
                    .testTag("drawer_saved_credentials_button")
            )

            NavigationDrawerItem(
                label = {
                    Column {
                        Text(stringResource(R.string.studio_title))
                        Text(
                            text = if (endpointUrl.isNotBlank()) "Switch / Sync Admin Panel" else "Connect PHP Admin Panel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                selected = false,
                icon = {
                    Icon(
                        imageVector = Icons.Filled.Hub,
                        contentDescription = stringResource(R.string.studio_title),
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                onClick = onOpenStudio,
                modifier = Modifier
                    .padding(NavigationDrawerItemDefaults.ItemPadding)
                    .testTag("drawer_open_studio_button")
            )

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun BrandedSplashOverlay(
    config: RemoteAppConfig,
    isRebooting: Boolean,
    cacheKeySalt: String = ""
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = CircleShape,
                shadowElevation = 14.dp,
                color = Color.White
            ) {
                Box(modifier = Modifier.padding(14.dp)) {
                    DynamicAppLogo(
                        logoUrl = config.logoUrl,
                        size = 108.dp,
                        cornerRadius = 54.dp,
                        cacheKeySalt = cacheKeySalt.ifBlank { config.updatedAt }
                    )
                }
            }
            Text(
                text = config.appName,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (isRebooting) {
                    stringResource(R.string.status_rebooting)
                } else {
                    config.splash.subtitle.ifBlank {
                        config.tagline.ifBlank { stringResource(R.string.status_syncing) }
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(30.dp),
                strokeWidth = 3.dp,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun MaintenanceScreen(
    config: RemoteAppConfig,
    cacheKeySalt: String = "",
    onCheckAgain: () -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            DynamicAppLogo(
                logoUrl = config.logoUrl,
                size = 64.dp,
                cornerRadius = 18.dp,
                cacheKeySalt = cacheKeySalt.ifBlank { config.updatedAt }
            )
            Image(
                painter = painterResource(id = R.drawable.img_status_artwork_1797267089124),
                contentDescription = stringResource(R.string.cd_status_illustration),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 220.dp, height = 160.dp)
                    .clip(RoundedCornerShape(24.dp))
            )
            Text(
                text = config.maintenance.title.ifBlank { stringResource(R.string.status_maintenance_title) },
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = config.maintenance.message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onCheckAgain,
                    modifier = Modifier.testTag("maintenance_retry_button")
                ) {
                    Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Check Server")
                }
                OutlinedButton(
                    onClick = onOpenStudio,
                    modifier = Modifier.testTag("maintenance_studio_button")
                ) {
                    Icon(Icons.Filled.Hub, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Panels")
                }
            }
        }
    }
}
