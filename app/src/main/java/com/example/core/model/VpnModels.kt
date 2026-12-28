package com.example.core.model

enum class ProtocolGroup {
    ALL,
    V2RAY,
    SHADOWSOCKS,
    OPENVPN,
    SOCKS5
}

enum class VpnProtocol(
    val displayName: String,
    val group: ProtocolGroup,
    val scheme: String
) {
    VLESS("VLESS", ProtocolGroup.V2RAY, "vless"),
    VMESS("VMess", ProtocolGroup.V2RAY, "vmess"),
    TROJAN("Trojan", ProtocolGroup.V2RAY, "trojan"),
    SHADOWSOCKS("Shadowsocks", ProtocolGroup.SHADOWSOCKS, "ss"),
    OPENVPN("OpenVPN", ProtocolGroup.OPENVPN, "ovpn"),
    SOCKS5("SOCKS5", ProtocolGroup.SOCKS5, "socks5");

    companion object {
        fun fromWireName(value: String): VpnProtocol? = entries.firstOrNull {
            it.name.equals(value.trim(), ignoreCase = true) ||
                it.scheme.equals(value.trim(), ignoreCase = true)
        }
    }
}

enum class ServerAvailability {
    UNKNOWN,
    ONLINE,
    OFFLINE
}

enum class AppLanguage(val code: String, val isRtl: Boolean) {
    PERSIAN("fa", true),
    ENGLISH("en", false);

    companion object {
        fun fromCode(code: String?): AppLanguage =
            if (code.equals("en", ignoreCase = true)) ENGLISH else PERSIAN
    }
}

enum class AppThemeMode {
    DARK,
    LIGHT,
    SYSTEM;

    companion object {
        fun fromName(name: String?): AppThemeMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: DARK
    }
}

data class ValidationResult(
    val isValid: Boolean,
    val errors: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
)

data class VpnServer(
    val id: String,
    val name: String,
    val protocol: VpnProtocol,
    val countryCode: String,
    val city: String,
    val host: String,
    val port: Int,
    val secret: String = "",
    val username: String = "",
    val cipherMethod: String = "",
    val transport: String = "tcp",
    val tlsEnabled: Boolean = true,
    val sni: String = "",
    val pathOrService: String = "",
    val realityPublicKey: String = "",
    val realityShortId: String = "",
    val rawConfig: String = "",
    val isFavorite: Boolean = false,
    val availability: ServerAvailability = ServerAvailability.UNKNOWN,
    val latencyMs: Int? = null,
    val lastCheckedAt: Long? = null,
    val lastError: String? = null,
    val subscriptionId: String? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val displayLocation: String
        get() = listOf(city, countryCode.uppercase()).filter { it.isNotBlank() }.joinToString(", ")
}

/**
 * Rich Xray/V2Ray outbound parameters parsed directly from raw URI at runtime so existing
 * Room DB records automatically benefit from new fields without requiring schema migration.
 */
data class V2RayExtraParams(
    val flow: String = "",
    val encryption: String = "none",
    val fingerprint: String = "",
    val alpn: List<String> = emptyList(),
    val wsHost: String = "",
    val headerType: String = "",
    val spiderX: String = "",
    val mode: String = "",
    val alterId: Int = 0,
    val vmessSecurity: String = "auto"
)

data class SubscriptionSource(
    val id: String,
    val name: String,
    val url: String,
    val authToken: String = "",
    val lastSyncedAt: Long? = null,
    val serverCount: Int = 0,
    val lastError: String? = null
)

data class UserSettings(
    val language: AppLanguage = AppLanguage.PERSIAN,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val autoConnect: Boolean = false,
    val reconnectGuard: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val selectedServerId: String? = null
)

data class TrafficTelemetry(
    val durationSeconds: Long = 0L,
    val txBytesPerSec: Long = 0L,
    val rxBytesPerSec: Long = 0L,
    val totalTxBytes: Long = 0L,
    val totalRxBytes: Long = 0L
)

data class ProtocolEngineStatus(
    val protocolGroup: ProtocolGroup,
    val title: String,
    val parserSupported: Boolean,
    val realProbeSupported: Boolean,
    val nativeCoreBundled: Boolean,
    val requiredArtifact: String,
    val technicalNote: String
)

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object PreparingPermission : ConnectionState
    data class Connecting(val serverName: String, val protocol: VpnProtocol) : ConnectionState
    data class Connected(
        val serverName: String,
        val protocol: VpnProtocol,
        val serverId: String,
        val startedAtElapsedMs: Long
    ) : ConnectionState
    data class Reconnecting(val serverName: String, val reason: String) : ConnectionState
    data object Disconnecting : ConnectionState
    data class CoreUnavailable(
        val protocol: VpnProtocol,
        val requiredArtifact: String,
        val message: String
    ) : ConnectionState
    data class Error(val message: String) : ConnectionState
}

data class ProbeResult(
    val reachable: Boolean,
    val latencyMs: Int? = null,
    val detail: String,
    val socks5AuthVerified: Boolean = false
)
