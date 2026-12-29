package com.example.vpn.engine

import android.os.ParcelFileDescriptor
import com.example.core.model.ProtocolEngineStatus
import com.example.core.model.ProtocolGroup
import com.example.core.model.VpnProtocol
import com.example.core.model.VpnServer
import com.example.vpn.config.ServerConfigParser
import com.example.vpn.config.ServerConfigValidator
import libXray.DialerController
import libXray.LibXray
import org.amnezia.awg.hevtunnel.TProxyService
import org.json.JSONObject
import java.io.File
import java.net.Socket

/**
 * Callback bridge handed by ArminVpnService to a concrete native protocol engine.
 */
interface TunnelEnvironment {
    val appFilesDir: File
    val appCacheDir: File

    fun establishTun(
        sessionName: String,
        addressIpv4: String = "10.8.0.2",
        prefixLength: Int = 30,
        dnsServer: String = "1.1.1.1",
        mtu: Int = 1500
    ): ParcelFileDescriptor?

    fun protectSocket(socket: Socket): Boolean
    fun protectFd(fd: Int): Boolean
}

data class NativeTrafficCounters(
    val txBytes: Long,
    val rxBytes: Long
)

interface TunnelHandle {
    fun stop()
    fun readTrafficCounters(): NativeTrafficCounters? = null
}

sealed interface EngineStartResult {
    data class Started(val handle: TunnelHandle) : EngineStartResult
    data class CoreMissing(val requiredArtifact: String, val message: String) : EngineStartResult
    data class Failed(val message: String) : EngineStartResult
}

interface VpnProtocolAdapter {
    val group: ProtocolGroup
    val supportedProtocols: Set<VpnProtocol>
    val requiredArtifact: String
    fun isNativeCoreBundled(): Boolean
    fun status(): ProtocolEngineStatus
    suspend fun start(server: VpnServer, env: TunnelEnvironment): EngineStartResult
}

/**
 * Runtime wrapper around Maven Central `io.github.toolshubofficial:libxray:26.12.22` (XTLS/libXray)
 * paired with `com.zaneschepke:hevtunnel:1.0.1` (`hev-socks5-tunnel`).
 */
private object XrayRuntime {

    private fun invokeXray(method: String, payload: JSONObject = JSONObject()): JSONObject {
        val request = JSONObject().apply {
            put("apiVersion", LibXray.LibXrayAPIVersion)
            put("method", method)
            put("payload", payload)
        }
        val rawResponse = LibXray.invoke(request.toString())
        return JSONObject(rawResponse)
    }

    private fun buildConfigWithFallback(server: VpnServer, localSocksPort: Int): String {
        // First build our strict-TLS Xray JSON (preserves Reality, Vision, uTLS fp, ALPN, WS/gRPC/HTTPUpgrade/XHTTP).
        val customJson = ServerConfigParser.buildXrayJson(
            server = server,
            redactSecret = false,
            localSocksPort = localSocksPort
        )
        val primaryTest = runCatching {
            invokeXray("testXray", JSONObject().put("xrayJson", customJson))
        }.getOrNull()
        if (primaryTest?.optBoolean("success", false) == true) {
            return customJson
        }
        val primaryError = primaryTest?.optString("error").orEmpty()

        // If rawConfig is a share link, fall back to XTLS's official converter while still enforcing strict TLS.
        val raw = server.rawConfig.trim()
        val isShareLink = raw.startsWith("vless://", ignoreCase = true) ||
            raw.startsWith("vmess://", ignoreCase = true) ||
            raw.startsWith("trojan://", ignoreCase = true) ||
            raw.startsWith("ss://", ignoreCase = true)
        if (isShareLink) {
            val convertedRes = runCatching {
                invokeXray("convertShareLinksToXrayJson", JSONObject().put("text", raw))
            }.getOrNull()
            if (convertedRes?.optBoolean("success", false) == true) {
                val rawConverted = convertedRes.opt("data")?.toString().orEmpty()
                val patched = ensureLocalSocksInboundAndStrictTls(rawConverted, localSocksPort)
                if (patched != null) {
                    val fallbackTest = runCatching {
                        invokeXray("testXray", JSONObject().put("xrayJson", patched))
                    }.getOrNull()
                    if (fallbackTest?.optBoolean("success", false) == true) {
                        return patched
                    }
                }
            }
        }

        if (primaryError.isNotBlank()) {
            throw IllegalStateException("Xray config validation failed: $primaryError")
        }
        return customJson
    }

    private fun ensureLocalSocksInboundAndStrictTls(jsonText: String, localSocksPort: Int): String? {
        if (jsonText.isBlank()) return null
        return runCatching {
            val root = JSONObject(jsonText)
            // Never permit allowInsecure: true even in converted fallback configs.
            if (jsonText.contains("\"allowInsecure\":true") || jsonText.contains("\"allowInsecure\": true")) {
                return@runCatching null
            }
            val socksInbound = JSONObject()
                .put("tag", "socks-in")
                .put("port", localSocksPort)
                .put("listen", "127.0.0.1")
                .put("protocol", "socks")
                .put(
                    "settings",
                    JSONObject()
                        .put("auth", "noauth")
                        .put("udp", true)
                )
                .put(
                    "sniffing",
                    JSONObject()
                        .put("enabled", true)
                        .put("destOverride", org.json.JSONArray(listOf("http", "tls", "quic")))
                )
            root.put("inbounds", org.json.JSONArray().put(socksInbound))
            if (!root.has("dns")) {
                root.put(
                    "dns",
                    JSONObject().put("servers", org.json.JSONArray(listOf("1.1.1.1", "8.8.8.8")))
                )
            }
            root.toString()
        }.getOrNull()
    }

    fun startXrayWithHevTunnel(
        server: VpnServer,
        env: TunnelEnvironment,
        localSocksPort: Int = 10808
    ): EngineStartResult {
        // Register kernel socket protection so Xray's own outbound traffic never loops back into TUN.
        runCatching {
            LibXray.registerDialerController(object : DialerController {
                override fun protectFd(fd: Long): Boolean = env.protectFd(fd.toInt())
            })
        }

        // Clean up any stale Xray instance before starting fresh.
        runCatching { invokeXray("stopXray") }

        val configJson = try {
            buildConfigWithFallback(server, localSocksPort)
        } catch (e: Throwable) {
            return EngineStartResult.Failed(e.message ?: "Invalid Xray configuration")
        }

        val startRes = runCatching {
            invokeXray("runXray", JSONObject().put("xrayJson", configJson))
        }.getOrElse { err ->
            return EngineStartResult.Failed(err.message ?: "libXray invoke failed")
        }

        if (!startRes.optBoolean("success", false)) {
            val errorText = startRes.optString("error").ifBlank { "Xray-core failed to start" }
            return EngineStartResult.Failed(errorText)
        }

        val tunPfd = env.establishTun(
            sessionName = "ArminVPN · ${server.name}",
            addressIpv4 = "10.8.0.2",
            prefixLength = 30,
            dnsServer = "1.1.1.1",
            mtu = 1500
        )
        if (tunPfd == null) {
            runCatching { invokeXray("stopXray") }
            return EngineStartResult.Failed("Failed to create Android VPN TUN interface")
        }

        val hevConfigFile = File(env.appCacheDir, "arminvpn_hev_tunnel.yml")
        return try {
            hevConfigFile.writeText(
                buildHevYaml(
                    mtu = 1500,
                    ipv4 = "10.8.0.2",
                    socksHost = "127.0.0.1",
                    socksPort = localSocksPort
                )
            )
            TProxyService.TProxyStartService(hevConfigFile.absolutePath, tunPfd.fd)

            EngineStartResult.Started(object : TunnelHandle {
                override fun stop() {
                    runCatching { TProxyService.TProxyStopService() }
                    runCatching { tunPfd.close() }
                    runCatching { invokeXray("stopXray") }
                    runCatching { hevConfigFile.delete() }
                }

                override fun readTrafficCounters(): NativeTrafficCounters? = runCatching {
                    val stats = TProxyService.TProxyGetStats() ?: return@runCatching null
                    // hev-socks5-tunnel returns [txPackets, txBytes, rxPackets, rxBytes]
                    if (stats.size >= 4) {
                        NativeTrafficCounters(
                            txBytes = stats[1].coerceAtLeast(0L),
                            rxBytes = stats[3].coerceAtLeast(0L)
                        )
                    } else null
                }.getOrNull()
            })
        } catch (e: Throwable) {
            runCatching { TProxyService.TProxyStopService() }
            runCatching { tunPfd.close() }
            runCatching { invokeXray("stopXray") }
            runCatching { hevConfigFile.delete() }
            EngineStartResult.Failed(e.message ?: "Tunnel bridge error")
        }
    }
}

internal fun buildHevYaml(
    mtu: Int,
    ipv4: String,
    socksHost: String,
    socksPort: Int,
    username: String = "",
    password: String = ""
): String = buildString {
    appendLine("tunnel:")
    appendLine("  name: tun0")
    appendLine("  mtu: $mtu")
    appendLine("  multi-queue: false")
    appendLine("  ipv4: $ipv4")
    appendLine("socks5:")
    appendLine("  port: $socksPort")
    appendLine("  address: ${yamlQuote(socksHost)}")
    appendLine("  udp: 'udp'")
    if (username.isNotBlank()) {
        appendLine("  username: ${yamlQuote(username)}")
        appendLine("  password: ${yamlQuote(password)}")
    }
    appendLine("misc:")
    appendLine("  task-stack-size: 81920")
    appendLine("  tcp-buffer-size: 65536")
    appendLine("  connect-timeout: 10000")
    appendLine("  tcp-read-write-timeout: 300000")
    appendLine("  udp-read-write-timeout: 60000")
    appendLine("  log-level: warn")
}

private fun yamlQuote(value: String): String =
    "'" + value.replace("'", "''") + "'"

/**
 * Real V2Ray / Xray engine (VLESS, VMess, Trojan) backed by Maven Central
 * `io.github.toolshubofficial:libxray:26.12.22` + `com.zaneschepke:hevtunnel:1.0.1`.
 */
class V2RayProtocolAdapter : VpnProtocolAdapter {
    override val group = ProtocolGroup.V2RAY
    override val supportedProtocols = setOf(VpnProtocol.VLESS, VpnProtocol.VMESS, VpnProtocol.TROJAN)
    override val requiredArtifact = "io.github.toolshubofficial:libxray:26.12.22 + hevtunnel:1.0.1"

    override fun isNativeCoreBundled(): Boolean =
        isClassPresent("libXray.LibXray") && isClassPresent("org.amnezia.awg.hevtunnel.TProxyService")

    override fun status(): ProtocolEngineStatus = ProtocolEngineStatus(
        protocolGroup = group,
        title = "V2Ray / Xray (VLESS · VMess · Trojan)",
        parserSupported = true,
        realProbeSupported = true,
        nativeCoreBundled = isNativeCoreBundled(),
        requiredArtifact = requiredArtifact,
        technicalNote = "Powered by Maven Central XTLS/libXray (26.12.22) + hev-socks5-tunnel with DialerController socket protection and strict TLS."
    )

    override suspend fun start(server: VpnServer, env: TunnelEnvironment): EngineStartResult {
        val validation = ServerConfigValidator.validate(server)
        if (!validation.isValid) {
            return EngineStartResult.Failed(validation.errors.first())
        }
        if (!isNativeCoreBundled()) {
            return EngineStartResult.CoreMissing(
                requiredArtifact = requiredArtifact,
                message = "Native Xray core is missing."
            )
        }
        return XrayRuntime.startXrayWithHevTunnel(server, env)
    }
}

/**
 * Real Shadowsocks (SIP002 / AEAD / 2022) engine powered by XTLS/libXray + hev-socks5-tunnel.
 */
class ShadowsocksProtocolAdapter : VpnProtocolAdapter {
    override val group = ProtocolGroup.SHADOWSOCKS
    override val supportedProtocols = setOf(VpnProtocol.SHADOWSOCKS)
    override val requiredArtifact = "io.github.toolshubofficial:libxray:26.12.22 + hevtunnel:1.0.1"

    override fun isNativeCoreBundled(): Boolean =
        isClassPresent("libXray.LibXray") && isClassPresent("org.amnezia.awg.hevtunnel.TProxyService")

    override fun status(): ProtocolEngineStatus = ProtocolEngineStatus(
        protocolGroup = group,
        title = "Shadowsocks (AEAD / 2022)",
        parserSupported = true,
        realProbeSupported = true,
        nativeCoreBundled = isNativeCoreBundled(),
        requiredArtifact = requiredArtifact,
        technicalNote = "Powered by embedded XTLS/libXray + hev-socks5-tunnel. Weak ciphers (rc4, none) are blocked."
    )

    override suspend fun start(server: VpnServer, env: TunnelEnvironment): EngineStartResult {
        val validation = ServerConfigValidator.validate(server)
        if (!validation.isValid) {
            return EngineStartResult.Failed(validation.errors.first())
        }
        if (!isNativeCoreBundled()) {
            return EngineStartResult.CoreMissing(
                requiredArtifact = requiredArtifact,
                message = "Native Shadowsocks core is missing."
            )
        }
        return XrayRuntime.startXrayWithHevTunnel(server, env)
    }
}

/**
 * Modular adapter for OpenVPN (.ovpn profiles). Requires separate GPL ics-openvpn module.
 */
class OpenVpnProtocolAdapter : VpnProtocolAdapter {
    override val group = ProtocolGroup.OPENVPN
    override val supportedProtocols = setOf(VpnProtocol.OPENVPN)
    override val requiredArtifact = "ics-openvpn core module (libovpnexec.so)"

    override fun isNativeCoreBundled(): Boolean =
        isClassPresent("de.blinkt.openvpn.core.OpenVPNService")

    override fun status(): ProtocolEngineStatus = ProtocolEngineStatus(
        protocolGroup = group,
        title = "OpenVPN (.ovpn)",
        parserSupported = true,
        realProbeSupported = true,
        nativeCoreBundled = isNativeCoreBundled(),
        requiredArtifact = requiredArtifact,
        technicalNote = "Validates <ca>, remote, cipher, and auth directives; attach ics-openvpn to enable OpenVPN tunnel execution."
    )

    override suspend fun start(server: VpnServer, env: TunnelEnvironment): EngineStartResult {
        val validation = ServerConfigValidator.validate(server)
        if (!validation.isValid) {
            return EngineStartResult.Failed(validation.errors.first())
        }
        if (!isNativeCoreBundled()) {
            return EngineStartResult.CoreMissing(
                requiredArtifact = requiredArtifact,
                message = "OpenVPN native core (ics-openvpn) is not bundled in this APK."
            )
        }
        return EngineStartResult.Failed("Native OpenVPN core bridge pending integration.")
    }
}

/**
 * Real full-device SOCKS5 tunnel powered directly by `com.zaneschepke:hevtunnel:1.0.1`.
 */
class Socks5ProtocolAdapter : VpnProtocolAdapter {
    override val group = ProtocolGroup.SOCKS5
    override val supportedProtocols = setOf(VpnProtocol.SOCKS5)
    override val requiredArtifact = "com.zaneschepke:hevtunnel:1.0.1"

    override fun isNativeCoreBundled(): Boolean =
        isClassPresent("org.amnezia.awg.hevtunnel.TProxyService")

    override fun status(): ProtocolEngineStatus = ProtocolEngineStatus(
        protocolGroup = group,
        title = "SOCKS5 (RFC 1928 / 1929)",
        parserSupported = true,
        realProbeSupported = true,
        nativeCoreBundled = isNativeCoreBundled(),
        requiredArtifact = requiredArtifact,
        technicalNote = "Direct device-wide L3 IP-to-SOCKS5 tunneling via bundled hev-socks5-tunnel."
    )

    override suspend fun start(server: VpnServer, env: TunnelEnvironment): EngineStartResult {
        val validation = ServerConfigValidator.validate(server)
        if (!validation.isValid) {
            return EngineStartResult.Failed(validation.errors.first())
        }
        if (!isNativeCoreBundled()) {
            return EngineStartResult.CoreMissing(
                requiredArtifact = requiredArtifact,
                message = "hevtunnel native library is missing."
            )
        }

        val tunPfd = env.establishTun(
            sessionName = "ArminVPN · ${server.name}",
            addressIpv4 = "10.8.0.2",
            prefixLength = 30,
            dnsServer = "1.1.1.1",
            mtu = 1500
        ) ?: return EngineStartResult.Failed("Failed to create Android VPN TUN interface")

        val hevConfigFile = File(env.appCacheDir, "arminvpn_hev_tunnel.yml")
        return try {
            hevConfigFile.writeText(
                buildHevYaml(
                    mtu = 1500,
                    ipv4 = "10.8.0.2",
                    socksHost = server.host,
                    socksPort = server.port,
                    username = server.username,
                    password = server.secret
                )
            )
            TProxyService.TProxyStartService(hevConfigFile.absolutePath, tunPfd.fd)

            EngineStartResult.Started(object : TunnelHandle {
                override fun stop() {
                    runCatching { TProxyService.TProxyStopService() }
                    runCatching { tunPfd.close() }
                    runCatching { hevConfigFile.delete() }
                }

                override fun readTrafficCounters(): NativeTrafficCounters? = runCatching {
                    val stats = TProxyService.TProxyGetStats() ?: return@runCatching null
                    if (stats.size >= 4) {
                        NativeTrafficCounters(
                            txBytes = stats[1].coerceAtLeast(0L),
                            rxBytes = stats[3].coerceAtLeast(0L)
                        )
                    } else null
                }.getOrNull()
            })
        } catch (e: Throwable) {
            runCatching { TProxyService.TProxyStopService() }
            runCatching { tunPfd.close() }
            runCatching { hevConfigFile.delete() }
            EngineStartResult.Failed(e.message ?: "SOCKS5 tunnel bridge error")
        }
    }
}

class ProtocolEngineRegistry(
    private val adapters: List<VpnProtocolAdapter> = listOf(
        V2RayProtocolAdapter(),
        ShadowsocksProtocolAdapter(),
        OpenVpnProtocolAdapter(),
        Socks5ProtocolAdapter()
    )
) {
    fun adapterFor(protocol: VpnProtocol): VpnProtocolAdapter =
        adapters.first { protocol in it.supportedProtocols }

    fun allStatuses(): List<ProtocolEngineStatus> = adapters.map { it.status() }
}

private fun isClassPresent(className: String): Boolean =
    runCatching {
        Class.forName(className, false, ProtocolEngineRegistry::class.java.classLoader)
        true
    }.getOrDefault(false)
