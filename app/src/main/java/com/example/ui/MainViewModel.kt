package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.model.AppLanguage
import com.example.core.model.AppThemeMode
import com.example.core.model.ConnectionState
import com.example.core.model.ProbeResult
import com.example.core.model.ProtocolEngineStatus
import com.example.core.model.ProtocolGroup
import com.example.core.model.ServerAvailability
import com.example.core.model.SubscriptionSource
import com.example.core.model.TrafficTelemetry
import com.example.core.model.UserSettings
import com.example.core.model.ValidationResult
import com.example.core.model.VpnServer
import com.example.data.preferences.SettingsDataStore
import com.example.data.repository.ServerRepository
import com.example.vpn.engine.ProtocolEngineRegistry
import com.example.vpn.service.VpnSessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ArminVpnUiState(
    val servers: List<VpnServer> = emptyList(),
    val filteredServers: List<VpnServer> = emptyList(),
    val selectedServer: VpnServer? = null,
    val subscriptions: List<SubscriptionSource> = emptyList(),
    val settings: UserSettings = UserSettings(),
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val telemetry: TrafficTelemetry = TrafficTelemetry(),
    val isNetworkOnline: Boolean = true,
    val searchQuery: String = "",
    val selectedProtocolGroup: ProtocolGroup = ProtocolGroup.ALL,
    val favoritesOnly: Boolean = false,
    val isProbing: Boolean = false,
    val isSyncingSubscriptions: Boolean = false,
    val lastProbeMessage: ProbeResult? = null,
    val feedbackMessage: String? = null,
    val engineStatuses: List<ProtocolEngineStatus> = emptyList()
)

class MainViewModel(
    private val serverRepository: ServerRepository,
    private val settingsDataStore: SettingsDataStore,
    private val engineRegistry: ProtocolEngineRegistry
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val protocolGroup = MutableStateFlow(ProtocolGroup.ALL)
    private val favoritesOnly = MutableStateFlow(false)
    private val isProbing = MutableStateFlow(false)
    private val isSyncing = MutableStateFlow(false)
    private val lastProbeMessage = MutableStateFlow<ProbeResult?>(null)
    private val feedbackMessage = MutableStateFlow<String?>(null)

    private val filterFlow = combine(searchQuery, protocolGroup, favoritesOnly) { q, group, fav ->
        Triple(q, group, fav)
    }

    private val transientFlow = combine(isProbing, isSyncing, lastProbeMessage, feedbackMessage) { p, s, probe, msg ->
        TransientUiFlags(p, s, probe, msg)
    }

    private val sessionFlow = combine(
        VpnSessionManager.connectionState,
        VpnSessionManager.telemetry,
        VpnSessionManager.isNetworkOnline
    ) { conn, tel, online ->
        Triple(conn, tel, online)
    }

    val uiState: StateFlow<ArminVpnUiState> = combine(
        serverRepository.serversFlow,
        serverRepository.subscriptionsFlow,
        settingsDataStore.settingsFlow,
        filterFlow,
        combine(transientFlow, sessionFlow) { t, s -> t to s }
    ) { servers, subs, settings, filter, transientAndSession ->
        val (query, group, favOnly) = filter
        val (flags, session) = transientAndSession
        val (connState, telemetry, isOnline) = session

        val filtered = servers.filter { server ->
            val matchesFav = !favOnly || server.isFavorite
            val matchesGroup = group == ProtocolGroup.ALL || server.protocol.group == group
            val matchesQuery = query.isBlank() ||
                server.name.contains(query, ignoreCase = true) ||
                server.countryCode.contains(query, ignoreCase = true) ||
                server.city.contains(query, ignoreCase = true) ||
                server.host.contains(query, ignoreCase = true) ||
                server.protocol.displayName.contains(query, ignoreCase = true)
            matchesFav && matchesGroup && matchesQuery
        }

        val selected = servers.firstOrNull { it.id == settings.selectedServerId }
            ?: servers.firstOrNull()

        ArminVpnUiState(
            servers = servers,
            filteredServers = filtered,
            selectedServer = selected,
            subscriptions = subs,
            settings = settings,
            connectionState = connState,
            telemetry = telemetry,
            isNetworkOnline = isOnline,
            searchQuery = query,
            selectedProtocolGroup = group,
            favoritesOnly = favOnly,
            isProbing = flags.isProbing,
            isSyncingSubscriptions = flags.isSyncing,
            lastProbeMessage = flags.lastProbe,
            feedbackMessage = flags.feedback,
            engineStatuses = engineRegistry.allStatuses()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ArminVpnUiState(engineStatuses = engineRegistry.allStatuses())
    )

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setProtocolGroup(group: ProtocolGroup) {
        protocolGroup.value = group
    }

    fun toggleFavoritesOnly() {
        favoritesOnly.value = !favoritesOnly.value
    }

    fun selectServer(serverId: String) {
        lastProbeMessage.value = null
        viewModelScope.launch {
            settingsDataStore.setSelectedServerId(serverId)
        }
    }

    fun toggleFavorite(server: VpnServer) {
        viewModelScope.launch {
            serverRepository.toggleFavorite(server.id, !server.isFavorite)
        }
    }

    fun deleteServer(server: VpnServer) {
        viewModelScope.launch {
            serverRepository.deleteServer(server.id)
            if (uiState.value.settings.selectedServerId == server.id) {
                settingsDataStore.setSelectedServerId(null)
            }
        }
    }

    fun saveServer(server: VpnServer, onResult: (ValidationResult) -> Unit) {
        viewModelScope.launch {
            val result = serverRepository.saveServer(server)
            if (result.isValid) {
                settingsDataStore.setSelectedServerId(server.id)
            }
            onResult(result)
        }
    }

    fun probeSelectedServer() {
        val server = uiState.value.selectedServer ?: return
        probeServer(server)
    }

    fun probeServer(server: VpnServer) {
        if (isProbing.value) return
        viewModelScope.launch {
            isProbing.value = true
            val result = serverRepository.probeServer(server)
            lastProbeMessage.value = result
            isProbing.value = false
        }
    }

    fun probeAllServers() {
        if (isProbing.value) return
        viewModelScope.launch {
            isProbing.value = true
            serverRepository.probeAllServers()
            isProbing.value = false
        }
    }

    fun autoSelectFastest(onResult: (VpnServer?) -> Unit) {
        viewModelScope.launch {
            val best = uiState.value.servers
                .filter { it.availability == ServerAvailability.ONLINE && it.latencyMs != null }
                .minByOrNull { it.latencyMs ?: Int.MAX_VALUE }
            if (best != null) {
                settingsDataStore.setSelectedServerId(best.id)
            }
            onResult(best)
        }
    }

    fun addSubscription(name: String, url: String, token: String, onDone: (Result<Int>) -> Unit) {
        if (isSyncing.value) return
        viewModelScope.launch {
            isSyncing.value = true
            val result = serverRepository.addAndSyncSubscription(name, url, token)
            isSyncing.value = false
            onDone(result)
        }
    }

    fun syncAllSubscriptions(onDone: (Result<Int>) -> Unit) {
        if (isSyncing.value) return
        viewModelScope.launch {
            isSyncing.value = true
            val result = serverRepository.syncAllSubscriptions()
            isSyncing.value = false
            onDone(result)
        }
    }

    fun deleteSubscription(sub: SubscriptionSource) {
        viewModelScope.launch {
            serverRepository.deleteSubscription(sub.id)
        }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { settingsDataStore.setLanguage(language) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { settingsDataStore.setThemeMode(mode) }
    }

    fun setAutoConnect(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setAutoConnect(enabled) }
    }

    fun setReconnectGuard(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setReconnectGuard(enabled) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setNotificationsEnabled(enabled) }
    }

    fun onVpnPermissionDenied(message: String) {
        VpnSessionManager.updateState(ConnectionState.Error(message))
    }

    fun onPreparingPermission() {
        VpnSessionManager.updateState(ConnectionState.PreparingPermission)
    }

    fun clearConnectionError() {
        if (VpnSessionManager.connectionState.value is ConnectionState.Error ||
            VpnSessionManager.connectionState.value is ConnectionState.CoreUnavailable
        ) {
            VpnSessionManager.updateState(ConnectionState.Disconnected)
        }
    }

    fun showFeedback(message: String) {
        feedbackMessage.value = message
    }

    fun clearFeedback() {
        feedbackMessage.value = null
    }

    private data class TransientUiFlags(
        val isProbing: Boolean,
        val isSyncing: Boolean,
        val lastProbe: ProbeResult?,
        val feedback: String?
    )

    class Factory(
        private val serverRepository: ServerRepository,
        private val settingsDataStore: SettingsDataStore,
        private val engineRegistry: ProtocolEngineRegistry
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            MainViewModel(serverRepository, settingsDataStore, engineRegistry) as T
    }
}
