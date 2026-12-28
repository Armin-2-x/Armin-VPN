package com.example.vpn.engine

import android.os.ParcelFileDescriptor
import com.example.core.model.ProtocolEngineStatus
import com.example.core.model.ProtocolGroup
import com.example.core.model.VpnProtocol
import com.example.core.model.VpnServer
import com.example.vpn.config.ServerConfigParser
import com.example.vpn.config.ServerConfigValidator
import java.net.Socket

/**
 * Callback bridge handed by ArminVpnService to a concrete native protocol engine.
 */
interface TunnelEnvironment {
    fun establishTun(
        sessionName: String,
        addressIpv4: String = "10.8.0.2",
        prefixLength: Int = 24,
        dnsServer: String = "1.1.1.1",
        mtu: Int = 1500
    ): ParcelFileDescriptor?

    fun protectSocket(socket: Socket): Boolean
    fun protectFd(fd: Int): Boolean
}

interface TunnelHandle {
    fun stop()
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
 * Modular adapter for V2Ray / Xray protocols (VLESS, VMess, Trojan).
 * Ready to bind libv2ray.aar (AndroidLibXrayLite / Go mobile core) via reflection or direct bridge.
 */
class V2RayProtocolAdapter : VpnProtocolAdapter {
    override val group = ProtocolGroup.V2RAY
    override val supportedProtocols = setOf(VpnProtocol.VLESS, VpnProtocol.VMESS, VpnProtocol.TROJAN)
    override val requiredArtifact = "libv2ray.aar + hev-socks5-tunnel"

    override fun isNativeCoreBundled(): Boolean =
        isClassPresent("libv2ray.Libv2ray") || isClassPresent("go.libv2ray.Libv2ray")

    override fun status(): ProtocolEngineStatus = ProtocolEngineStatus(
        protocolGroup = group,
        title = "V2Ray / Xray (VLESS · VMess · Trojan)",
        parserSupported = true,
        realProbeSupported = true,
        nativeCoreBundled = isNativeCoreBundled(),
        requiredArtifact = requiredArtifact,
        technicalNote = "Generates strict-TLS Xray JSON (allowInsecure disabled). Attach libv2ray.aar + tun2socks for full L3 tunnel."
    )

    override suspend fun start(server: VpnServer, env: TunnelEnvironment): EngineStartResult {
        val validation = ServerConfigValidator.validate(server)
        if (!validation.isValid) {
            return EngineStartResult.Failed(validation.errors.first())
        }
        // Verify JSON generation succeeds cleanly before invoking native core
        ServerConfigParser.buildXrayJson(server, redactSecret = false)
        if (!isNativeCoreBundled()) {
            return EngineStartResult.CoreMissing(
                requiredArtifact = requiredArtifact,
                message = "libv2ray.aar is not bundled in this APK. Tunnel was NOT started."
            )
        }
        return EngineStartResult.Failed("Native libv2ray bridge initialization pending integration.")
    }
}

/**
 * Modular adapter for Shadowsocks (SIP002 / AEAD-2022).
 */
class ShadowsocksProtocolAdapter : VpnProtocolAdapter {
    override val group = ProtocolGroup.SHADOWSOCKS
    override val supportedProtocols = setOf(VpnProtocol.SHADOWSOCKS)
    override val requiredArtifact = "libsslocal.so (shadowsocks-rust) + tun2socks"

    override fun isNativeCoreBundled(): Boolean =
        isNativeLibPresent("sslocal") || isNativeLibPresent("shadowsocks")

    override fun status(): ProtocolEngineStatus = ProtocolEngineStatus(
        protocolGroup = group,
        title = "Shadowsocks (AEAD / 2022)",
        parserSupported = true,
        realProbeSupported = true,
        nativeCoreBundled = isNativeCoreBundled(),
        requiredArtifact = requiredArtifact,
        technicalNote = "Enforces AEAD ciphers only. Weak ciphers (rc4, none) are rejected before saving."
    )

    override suspend fun start(server: VpnServer, env: TunnelEnvironment): EngineStartResult {
        val validation = ServerConfigValidator.validate(server)
        if (!validation.isValid) {
            return EngineStartResult.Failed(validation.errors.first())
        }
        if (!isNativeCoreBundled()) {
            return EngineStartResult.CoreMissing(
                requiredArtifact = requiredArtifact,
                message = "libsslocal.so is not bundled in this APK. Tunnel was NOT started."
            )
        }
        return EngineStartResult.Failed("Native shadowsocks-rust bridge pending integration.")
    }
}

/**
 * Modular adapter for OpenVPN (.ovpn profiles).
 */
class OpenVpnProtocolAdapter : VpnProtocolAdapter {
    override val group = ProtocolGroup.OPENVPN
    override val supportedProtocols = setOf(VpnProtocol.OPENVPN)
    override val requiredArtifact = "ics-openvpn core module (libovpnexec.so)"

    override fun isNativeCoreBundled(): Boolean =
        isClassPresent("de.blinkt.openvpn.core.OpenVPNService") || isNativeLibPresent("ovpnexec")

    override fun status(): ProtocolEngineStatus = ProtocolEngineStatus(
        protocolGroup = group,
        title = "OpenVPN (.ovpn)",
        parserSupported = true,
        realProbeSupported = true,
        nativeCoreBundled = isNativeCoreBundled(),
        requiredArtifact = requiredArtifact,
        technicalNote = "Validates <ca>, remote, cipher, and auth directives; blocks cipher none / auth none."
    )

    override suspend fun start(server: VpnServer, env: TunnelEnvironment): EngineStartResult {
        val validation = ServerConfigValidator.validate(server)
        if (!validation.isValid) {
            return EngineStartResult.Failed(validation.errors.first())
        }
        if (!isNativeCoreBundled()) {
            return EngineStartResult.CoreMissing(
                requiredArtifact = requiredArtifact,
                message = "OpenVPN native core (ics-openvpn) is not bundled in this APK. Tunnel was NOT started."
            )
        }
        return EngineStartResult.Failed("Native OpenVPN core bridge pending integration.")
    }
}

/**
 * Modular adapter for SOCKS5 (RFC 1928/1929 handshake probe is implemented directly in pure Kotlin;
 * full device-wide L3 IP-to-SOCKS5 routing requires hev-socks5-tunnel native library).
 */
class Socks5ProtocolAdapter : VpnProtocolAdapter {
    override val group = ProtocolGroup.SOCKS5
    override val supportedProtocols = setOf(VpnProtocol.SOCKS5)
    override val requiredArtifact = "libhev-socks5-tunnel.so (tun2socks)"

    override fun isNativeCoreBundled(): Boolean =
        isNativeLibPresent("hev-socks5-tunnel") || isNativeLibPresent("tun2socks")

    override fun status(): ProtocolEngineStatus = ProtocolEngineStatus(
        protocolGroup = group,
        title = "SOCKS5 (RFC 1928 / 1929)",
        parserSupported = true,
        realProbeSupported = true,
        nativeCoreBundled = isNativeCoreBundled(),
        requiredArtifact = requiredArtifact,
        technicalNote = "Live RFC 1928/1929 handshake & authentication works natively. Full-device TUN routing requires libhev-socks5-tunnel.so."
    )

    override suspend fun start(server: VpnServer, env: TunnelEnvironment): EngineStartResult {
        val validation = ServerConfigValidator.validate(server)
        if (!validation.isValid) {
            return EngineStartResult.Failed(validation.errors.first())
        }
        if (!isNativeCoreBundled()) {
            return EngineStartResult.CoreMissing(
                requiredArtifact = requiredArtifact,
                message = "libhev-socks5-tunnel.so is not bundled in this APK. Use 'Verify Real Reachability' to test SOCKS5 auth."
            )
        }
        return EngineStartResult.Failed("Native tun2socks bridge pending integration.")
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
    runCatching { Class.forName(className); true }.getOrDefault(false)

private fun isNativeLibPresent(libName: String): Boolean =
    runCatching { System.loadLibrary(libName); true }.getOrDefault(false)
