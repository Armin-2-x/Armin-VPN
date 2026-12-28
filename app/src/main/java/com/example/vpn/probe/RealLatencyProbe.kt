package com.example.vpn.probe

import com.example.core.model.ProbeResult
import com.example.core.model.VpnProtocol
import com.example.core.model.VpnServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Performs REAL network reachability, latency, TLS handshake, and RFC 1928/1929 SOCKS5
 * authentication probes. Never fabricates ping or availability values.
 */
class RealLatencyProbe(
    private val defaultTimeoutMs: Int = 5_000
) {

    suspend fun probe(server: VpnServer, timeoutMs: Int = defaultTimeoutMs): ProbeResult =
        withContext(Dispatchers.IO) {
            if (server.host.isBlank() || server.port !in 1..65535) {
                return@withContext ProbeResult(
                    reachable = false,
                    latencyMs = null,
                    detail = "Invalid host or port"
                )
            }

            if (server.protocol == VpnProtocol.OPENVPN && server.transport.startsWith("udp", ignoreCase = true)) {
                return@withContext ProbeResult(
                    reachable = false,
                    latencyMs = null,
                    detail = "UDP OpenVPN requires native OpenVPN handshake core"
                )
            }

            val startNs = System.nanoTime()
            try {
                Socket().use { socket ->
                    socket.soTimeout = timeoutMs
                    socket.connect(InetSocketAddress(server.host.trim(), server.port), timeoutMs)
                    val tcpRttMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)

                    return@withContext when {
                        server.protocol == VpnProtocol.SOCKS5 -> {
                            verifySocks5Handshake(socket, server.username, server.secret, startNs)
                        }

                        server.tlsEnabled && server.realityPublicKey.isBlank() -> {
                            verifyTlsHandshake(socket, server, startNs)
                        }

                        else -> ProbeResult(
                            reachable = true,
                            latencyMs = tcpRttMs,
                            detail = "TCP reachable ($tcpRttMs ms)"
                        )
                    }
                }
            } catch (_: UnknownHostException) {
                ProbeResult(false, null, "DNS resolution failed")
            } catch (_: SocketTimeoutException) {
                ProbeResult(false, null, "Connection timed out")
            } catch (e: SSLHandshakeException) {
                ProbeResult(false, null, "TLS verification failed: ${e.message ?: "handshake error"}")
            } catch (e: IOException) {
                ProbeResult(false, null, e.message?.take(80) ?: "Connection refused")
            }
        }

    private fun verifyTlsHandshake(
        rawSocket: Socket,
        server: VpnServer,
        startNs: Long
    ): ProbeResult {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val sniHost = server.sni.ifBlank { server.host }.trim()
        val sslSocket = factory.createSocket(
            rawSocket,
            sniHost,
            server.port,
            true
        ) as SSLSocket

        sslSocket.use { tls ->
            val params = tls.sslParameters
            if (!sniHost.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}$""")) && !sniHost.contains(":")) {
                params.serverNames = listOf(SNIHostName(sniHost))
            }
            params.endpointIdentificationAlgorithm = "HTTPS"
            tls.sslParameters = params
            tls.startHandshake()
            val totalMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
            return ProbeResult(
                reachable = true,
                latencyMs = totalMs,
                detail = "TCP + TLS verified ($totalMs ms)"
            )
        }
    }

    /**
     * Real RFC 1928 method negotiation + RFC 1929 username/password authentication.
     */
    private fun verifySocks5Handshake(
        socket: Socket,
        username: String,
        password: String,
        startNs: Long
    ): ProbeResult {
        val output = socket.getOutputStream()
        val input = DataInputStream(socket.getInputStream())
        val useAuth = username.isNotBlank()

        if (useAuth) {
            output.write(byteArrayOf(0x05, 0x02, 0x00, 0x02))
        } else {
            output.write(byteArrayOf(0x05, 0x01, 0x00))
        }
        output.flush()

        val ver = input.readUnsignedByte()
        val method = input.readUnsignedByte()
        if (ver != 0x05) {
            return ProbeResult(false, null, "Remote host did not respond with SOCKS5")
        }
        if (method == 0xFF) {
            return ProbeResult(false, null, "SOCKS5 server rejected authentication methods")
        }

        if (method == 0x02) {
            if (!useAuth) {
                return ProbeResult(false, null, "SOCKS5 server requires username/password")
            }
            val uBytes = username.toByteArray(Charsets.UTF_8)
            val pBytes = password.toByteArray(Charsets.UTF_8)
            if (uBytes.size > 255 || pBytes.size > 255) {
                return ProbeResult(false, null, "SOCKS5 credentials exceed 255-byte protocol limit")
            }
            val packet = ByteArray(3 + uBytes.size + pBytes.size)
            packet[0] = 0x01
            packet[1] = uBytes.size.toByte()
            System.arraycopy(uBytes, 0, packet, 2, uBytes.size)
            packet[2 + uBytes.size] = pBytes.size.toByte()
            System.arraycopy(pBytes, 0, packet, 3 + uBytes.size, pBytes.size)
            output.write(packet)
            output.flush()

            val authVer = input.readUnsignedByte()
            val authStatus = input.readUnsignedByte()
            if (authVer != 0x01 || authStatus != 0x00) {
                return ProbeResult(false, null, "SOCKS5 authentication failed")
            }
        }

        val totalMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
        return ProbeResult(
            reachable = true,
            latencyMs = totalMs,
            detail = if (method == 0x02) "SOCKS5 auth verified ($totalMs ms)" else "SOCKS5 ready ($totalMs ms)",
            socks5AuthVerified = true
        )
    }
}
