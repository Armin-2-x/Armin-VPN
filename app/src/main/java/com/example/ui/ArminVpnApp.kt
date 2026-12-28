package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.core.model.ConnectionState
import com.example.core.model.VpnServer
import com.example.ui.screens.EnginesStatusScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ImportServerScreen
import com.example.ui.screens.PrivacyPolicyScreen
import com.example.ui.screens.ServerDetailScreen
import com.example.ui.screens.ServersScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SubscriptionsScreen
import com.example.vpn.service.ArminVpnService

private enum class MainTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    HOME(R.string.nav_home, Icons.Rounded.Shield, Icons.Outlined.Shield, "nav_tab_home"),
    SERVERS(R.string.nav_servers, Icons.Rounded.Dns, Icons.Outlined.Dns, "nav_tab_servers"),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_tab_settings")
}

private sealed interface SubRoute {
    data object None : SubRoute
    data object ImportServer : SubRoute
    data object Subscriptions : SubRoute
    data object PrivacyPolicy : SubRoute
    data object EnginesStatus : SubRoute
    data class ServerDetail(val server: VpnServer) : SubRoute
}

@Composable
fun ArminVpnApp(
    uiState: ArminVpnUiState,
    viewModel: MainViewModel
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var currentTab by remember { mutableStateOf(MainTab.HOME) }
    var subRoute by remember { mutableStateOf<SubRoute>(SubRoute.None) }
    var pendingConnectServerId by remember { mutableStateOf<String?>(null) }
    var notificationGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationGranted = granted
    }

    val permissionDeniedMsg = stringResource(R.string.home_subtitle_permission_denied)
    val copiedMsg = stringResource(R.string.common_copied)
    val autoSelectNoneMsg = stringResource(R.string.servers_auto_select_none)

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val serverId = pendingConnectServerId
        pendingConnectServerId = null
        if (result.resultCode == Activity.RESULT_OK && serverId != null) {
            ArminVpnService.startConnect(
                context = context,
                serverId = serverId,
                notificationsEnabled = uiState.settings.notificationsEnabled,
                reconnectGuard = uiState.settings.reconnectGuard
            )
        } else {
            viewModel.onVpnPermissionDenied(permissionDeniedMsg)
        }
    }

    fun triggerConnectOrDisconnect() {
        val conn = uiState.connectionState
        if (conn is ConnectionState.Connected || conn is ConnectionState.Connecting || conn is ConnectionState.Reconnecting) {
            ArminVpnService.sendDisconnect(context)
            return
        }
        val selected = uiState.selectedServer
        if (selected == null) {
            subRoute = SubRoute.ImportServer
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationGranted && uiState.settings.notificationsEnabled) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) {
            pendingConnectServerId = selected.id
            viewModel.onPreparingPermission()
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            ArminVpnService.startConnect(
                context = context,
                serverId = selected.id,
                notificationsEnabled = uiState.settings.notificationsEnabled,
                reconnectGuard = uiState.settings.reconnectGuard
            )
        }
    }

    // Honest auto-connect on launch only if permission already granted & selected server exists
    var autoConnectAttempted by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.settings.autoConnect, uiState.selectedServer?.id) {
        if (!autoConnectAttempted && uiState.settings.autoConnect && uiState.selectedServer != null) {
            autoConnectAttempted = true
            if (VpnService.prepare(context) == null && uiState.connectionState is ConnectionState.Disconnected) {
                ArminVpnService.startConnect(
                    context = context,
                    serverId = uiState.selectedServer.id,
                    notificationsEnabled = uiState.settings.notificationsEnabled,
                    reconnectGuard = uiState.settings.reconnectGuard
                )
            }
        }
    }

    LaunchedEffect(uiState.feedbackMessage) {
        uiState.feedbackMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!isExpanded && subRoute is SubRoute.None) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isExpanded && subRoute is SubRoute.None) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (val route = subRoute) {
                        SubRoute.ImportServer -> ImportServerScreen(
                            onSaveServer = viewModel::saveServer,
                            onBack = { subRoute = SubRoute.None }
                        )

                        SubRoute.Subscriptions -> SubscriptionsScreen(
                            uiState = uiState,
                            onAddAndSync = viewModel::addSubscription,
                            onSyncAll = viewModel::syncAllSubscriptions,
                            onDeleteSubscription = viewModel::deleteSubscription,
                            onBack = { subRoute = SubRoute.None }
                        )

                        SubRoute.PrivacyPolicy -> PrivacyPolicyScreen(
                            onBack = { subRoute = SubRoute.None }
                        )

                        SubRoute.EnginesStatus -> EnginesStatusScreen(
                            statuses = uiState.engineStatuses,
                            onBack = { subRoute = SubRoute.None }
                        )

                        is SubRoute.ServerDetail -> {
                            val latest = uiState.servers.firstOrNull { it.id == route.server.id } ?: route.server
                            val engineStatus = uiState.engineStatuses.first {
                                it.protocolGroup == latest.protocol.group
                            }
                            ServerDetailScreen(
                                server = latest,
                                engineStatus = engineStatus,
                                isProbing = uiState.isProbing,
                                lastProbe = uiState.lastProbeMessage,
                                onProbeNow = { viewModel.probeServer(latest) },
                                onSelectForConnect = {
                                    viewModel.selectServer(latest.id)
                                    currentTab = MainTab.HOME
                                },
                                onCopiedFeedback = { viewModel.showFeedback(copiedMsg) },
                                onBack = { subRoute = SubRoute.None }
                            )
                        }

                        SubRoute.None -> when (currentTab) {
                            MainTab.HOME -> HomeScreen(
                                uiState = uiState,
                                onPrimaryAction = ::triggerConnectOrDisconnect,
                                onOpenServers = { currentTab = MainTab.SERVERS },
                                onOpenImport = { subRoute = SubRoute.ImportServer },
                                onOpenSettings = { currentTab = MainTab.SETTINGS },
                                onProbeSelected = viewModel::probeSelectedServer,
                                onOpenEngines = { subRoute = SubRoute.EnginesStatus }
                            )

                            MainTab.SERVERS -> ServersScreen(
                                uiState = uiState,
                                onSearchChanged = viewModel::setSearchQuery,
                                onGroupSelected = viewModel::setProtocolGroup,
                                onToggleFavoritesFilter = viewModel::toggleFavoritesOnly,
                                onSelectServer = { server ->
                                    viewModel.selectServer(server.id)
                                    currentTab = MainTab.HOME
                                },
                                onToggleFavorite = viewModel::toggleFavorite,
                                onDeleteServer = viewModel::deleteServer,
                                onInspectServer = { server -> subRoute = SubRoute.ServerDetail(server) },
                                onProbeAll = viewModel::probeAllServers,
                                onAutoSelect = {
                                    viewModel.autoSelectFastest { best ->
                                        if (best != null && best.latencyMs != null) {
                                            viewModel.showFeedback("${best.name} (${best.latencyMs} ms)")
                                        } else {
                                            viewModel.showFeedback(autoSelectNoneMsg)
                                        }
                                    }
                                },
                                onOpenImport = { subRoute = SubRoute.ImportServer },
                                onOpenSubscriptions = { subRoute = SubRoute.Subscriptions }
                            )

                            MainTab.SETTINGS -> SettingsScreen(
                                uiState = uiState,
                                notificationPermissionGranted = notificationGranted,
                                onRequestNotificationPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onLanguageSelected = viewModel::setLanguage,
                                onThemeSelected = viewModel::setThemeMode,
                                onAutoConnectChanged = viewModel::setAutoConnect,
                                onReconnectGuardChanged = viewModel::setReconnectGuard,
                                onNotificationsChanged = viewModel::setNotificationsEnabled,
                                onOpenEngines = { subRoute = SubRoute.EnginesStatus },
                                onOpenPrivacy = { subRoute = SubRoute.PrivacyPolicy }
                            )
                        }
                    }
                }
            }
        }
    }
}
