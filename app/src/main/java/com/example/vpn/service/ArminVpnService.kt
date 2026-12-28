package com.example.vpn.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.example.ArminVpnApplication
import com.example.MainActivity
import com.example.R
import com.example.core.model.ConnectionState
import com.example.core.model.TrafficTelemetry
import com.example.core.model.VpnServer
import com.example.vpn.engine.EngineStartResult
import com.example.vpn.engine.TunnelEnvironment
import com.example.vpn.engine.TunnelHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.net.Socket

/**
 * Production Android VpnService managing:
 * - Real Xray-core (libv2ray.aar) + hev-socks5-tunnel native packet routing
 * - Foreground service lifecycle and persistent notification (with Disconnect action)
 * - ConnectivityManager.NetworkCallback for real network drop / recovery handling
 * - Real TUN packet counter metering (from hev-socks5-tunnel, with TrafficStats fallback)
 * - Honest refusal to fake a connected state for unbundled cores (e.g. OpenVPN)
 */
class ArminVpnService : VpnService(), TunnelEnvironment {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeTunnelHandle: TunnelHandle? = null
    private var tunInterface: ParcelFileDescriptor? = null
    private var telemetryJob: Job? = null
    private var connectJob: Job? = null
    private var currentServer: VpnServer? = null
    private var networkCallbackRegistered = false
    private var notificationsEnabled = true
    private var reconnectGuardEnabled = true

    override val appFilesDir: File
        get() = applicationContext.filesDir

    override val appCacheDir: File
        get() = applicationContext.cacheDir

    private val connectivityManager by lazy {
        getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            VpnSessionManager.updateNetworkOnline(true)
            val server = currentServer
            val currentState = VpnSessionManager.connectionState.value
            if (reconnectGuardEnabled && server != null && currentState is ConnectionState.Reconnecting) {
                connectJob?.cancel()
                connectJob = serviceScope.launch {
                    initiateTunnel(server)
                }
            }
        }

        override fun onLost(network: Network) {
            val hasActiveNetwork = isAnyInternetNetworkAvailable()
            VpnSessionManager.updateNetworkOnline(hasActiveNetwork)
            if (!hasActiveNetwork) {
                val server = currentServer
                if (server != null && VpnSessionManager.connectionState.value is ConnectionState.Connected) {
                    VpnSessionManager.updateState(
                        ConnectionState.Reconnecting(server.name, getString(R.string.home_network_offline))
                    )
                    updateNotification(
                        getString(R.string.notif_title_reconnecting),
                        server.name
                    )
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        registerNetworkMonitor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                disconnectAndStop()
                return START_NOT_STICKY
            }

            ACTION_CONNECT -> {
                val serverId = intent.getStringExtra(EXTRA_SERVER_ID)
                notificationsEnabled = intent.getBooleanExtra(EXTRA_NOTIFICATIONS_ENABLED, true)
                reconnectGuardEnabled = intent.getBooleanExtra(EXTRA_RECONNECT_GUARD, true)
                if (serverId.isNullOrBlank()) {
                    VpnSessionManager.updateState(ConnectionState.Error(getString(R.string.home_no_server_selected)))
                    stopSelf()
                    return START_NOT_STICKY
                }
                promoteToForeground(getString(R.string.notif_title_connecting), getString(R.string.status_connecting))
                connectJob?.cancel()
                connectJob = serviceScope.launch {
                    val container = (application as ArminVpnApplication).container
                    val server = container.serverRepository.getServerById(serverId)
                    if (server == null) {
                        VpnSessionManager.updateState(ConnectionState.Error(getString(R.string.home_no_server_selected)))
                        stopForegroundSafely()
                        stopSelf()
                        return@launch
                    }
                    currentServer = server
                    initiateTunnel(server)
                }
                return START_REDELIVER_INTENT
            }

            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    private suspend fun initiateTunnel(server: VpnServer) {
        VpnSessionManager.updateState(ConnectionState.Connecting(server.name, server.protocol))
        updateNotification(getString(R.string.notif_title_connecting), "${server.name} · ${server.protocol.displayName}")

        // Stop any previously active handle cleanly before establishing a new tunnel
        runCatching { activeTunnelHandle?.stop() }
        activeTunnelHandle = null
        closeTunSafely()

        val container = (application as ArminVpnApplication).container
        val adapter = container.engineRegistry.adapterFor(server.protocol)

        when (val result = adapter.start(server, this)) {
            is EngineStartResult.Started -> {
                activeTunnelHandle = result.handle
                val startedAt = SystemClock.elapsedRealtime()
                VpnSessionManager.updateState(
                    ConnectionState.Connected(
                        serverName = server.name,
                        protocol = server.protocol,
                        serverId = server.id,
                        startedAtElapsedMs = startedAt
                    )
                )
                updateNotification(
                    getString(R.string.notif_title_connected),
                    "${server.name} · ${server.protocol.displayName}"
                )
                startTelemetryLoop(startedAt)
            }

            is EngineStartResult.CoreMissing -> {
                closeTunSafely()
                VpnSessionManager.resetTelemetry()
                VpnSessionManager.updateState(
                    ConnectionState.CoreUnavailable(
                        protocol = server.protocol,
                        requiredArtifact = result.requiredArtifact,
                        message = result.message
                    )
                )
                stopForegroundSafely()
                stopSelf()
            }

            is EngineStartResult.Failed -> {
                closeTunSafely()
                VpnSessionManager.resetTelemetry()
                VpnSessionManager.updateState(ConnectionState.Error(result.message))
                stopForegroundSafely()
                stopSelf()
            }
        }
    }

    override fun establishTun(
        sessionName: String,
        addressIpv4: String,
        prefixLength: Int,
        dnsServer: String,
        mtu: Int
    ): ParcelFileDescriptor? {
        closeTunSafely()
        val builder = Builder()
            .setSession(sessionName)
            .setMtu(mtu)
            .addAddress(addressIpv4, prefixLength)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(dnsServer)
            .addDnsServer("8.8.8.8")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }
        // Exclude ArminVPN's own UID so outbound Xray/SOCKS5 sockets never loop into the TUN.
        runCatching { builder.addDisallowedApplication(packageName) }
        return builder.establish().also { tunInterface = it }
    }

    override fun protectSocket(socket: Socket): Boolean = protect(socket)

    override fun protectFd(fd: Int): Boolean = protect(fd)

    private fun startTelemetryLoop(startedAtElapsedMs: Long) {
        telemetryJob?.cancel()
        val uid = Process.myUid()
        val baselineTx = TrafficStats.getUidTxBytes(uid).takeIf { it >= 0 } ?: 0L
        val baselineRx = TrafficStats.getUidRxBytes(uid).takeIf { it >= 0 } ?: 0L
        var prevTx = 0L
        var prevRx = 0L

        telemetryJob = serviceScope.launch {
            while (isActive) {
                delay(1_000L)
                val nativeCounters = activeTunnelHandle?.readTrafficCounters()
                val totalTx: Long
                val totalRx: Long
                if (nativeCounters != null) {
                    totalTx = nativeCounters.txBytes
                    totalRx = nativeCounters.rxBytes
                } else {
                    totalTx = ((TrafficStats.getUidTxBytes(uid).takeIf { it >= 0 } ?: baselineTx) - baselineTx).coerceAtLeast(0L)
                    totalRx = ((TrafficStats.getUidRxBytes(uid).takeIf { it >= 0 } ?: baselineRx) - baselineRx).coerceAtLeast(0L)
                }
                val durationSec = ((SystemClock.elapsedRealtime() - startedAtElapsedMs) / 1_000L).coerceAtLeast(0L)
                VpnSessionManager.updateTelemetry(
                    TrafficTelemetry(
                        durationSeconds = durationSec,
                        txBytesPerSec = (totalTx - prevTx).coerceAtLeast(0L),
                        rxBytesPerSec = (totalRx - prevRx).coerceAtLeast(0L),
                        totalTxBytes = totalTx,
                        totalRxBytes = totalRx
                    )
                )
                prevTx = totalTx
                prevRx = totalRx
            }
        }
    }

    private fun disconnectAndStop() {
        VpnSessionManager.updateState(ConnectionState.Disconnecting)
        connectJob?.cancel()
        telemetryJob?.cancel()
        runCatching { activeTunnelHandle?.stop() }
        activeTunnelHandle = null
        closeTunSafely()
        currentServer = null
        VpnSessionManager.resetTelemetry()
        VpnSessionManager.updateState(ConnectionState.Disconnected)
        stopForegroundSafely()
        stopSelf()
    }

    private fun closeTunSafely() {
        runCatching { tunInterface?.close() }
        tunInterface = null
    }

    override fun onRevoke() {
        disconnectAndStop()
        super.onRevoke()
    }

    override fun onDestroy() {
        unregisterNetworkMonitor()
        connectJob?.cancel()
        telemetryJob?.cancel()
        runCatching { activeTunnelHandle?.stop() }
        activeTunnelHandle = null
        closeTunSafely()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun registerNetworkMonitor() {
        if (networkCallbackRegistered) return
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, networkCallback)
            networkCallbackRegistered = true
            VpnSessionManager.updateNetworkOnline(isAnyInternetNetworkAvailable())
        }
    }

    private fun unregisterNetworkMonitor() {
        if (!networkCallbackRegistered) return
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
        networkCallbackRegistered = false
    }

    private fun isAnyInternetNetworkAvailable(): Boolean {
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, content: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ArminVpnService::class.java).apply { action = ACTION_DISCONNECT },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_notification)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, getString(R.string.notif_action_disconnect), disconnectIntent)
            .build()
    }

    private fun promoteToForeground(title: String, content: String) {
        val notification = buildNotification(title, content)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, content: String) {
        if (!notificationsEnabled) return
        runCatching {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(title, content))
        }
    }

    private fun stopForegroundSafely() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    companion object {
        private const val CHANNEL_ID = "arminvpn_tunnel_status"
        private const val NOTIFICATION_ID = 4107

        const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"
        const val EXTRA_SERVER_ID = "extra_server_id"
        const val EXTRA_NOTIFICATIONS_ENABLED = "extra_notifications_enabled"
        const val EXTRA_RECONNECT_GUARD = "extra_reconnect_guard"

        fun startConnect(
            context: Context,
            serverId: String,
            notificationsEnabled: Boolean,
            reconnectGuard: Boolean
        ) {
            val intent = Intent(context, ArminVpnService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_SERVER_ID, serverId)
                putExtra(EXTRA_NOTIFICATIONS_ENABLED, notificationsEnabled)
                putExtra(EXTRA_RECONNECT_GUARD, reconnectGuard)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun sendDisconnect(context: Context) {
            val intent = Intent(context, ArminVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            context.startService(intent)
        }
    }
}
