package com.example

import com.example.core.model.VpnProtocol
import com.example.core.model.VpnServer
import com.example.vpn.probe.RealLatencyProbe
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class RealSocks5ProbeTest {

    @Test
    fun `real socks5 handshake succeeds with valid credentials and fails with wrong password`() = runTest {
        val serverSocket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val port = serverSocket.localPort

        val serverThread = thread(start = true) {
            repeat(2) {
                serverSocket.accept().use { client ->
                    val input = DataInputStream(client.getInputStream())
                    val output = client.getOutputStream()
                    val ver = input.readUnsignedByte()
                    val nMethods = input.readUnsignedByte()
                    val methods = ByteArray(nMethods)
                    input.readFully(methods)
                    // Demand username/password auth (0x02)
                    if (ver == 0x05 && methods.contains(0x02.toByte())) {
                        output.write(byteArrayOf(0x05, 0x02))
                        output.flush()
                        val authVer = input.readUnsignedByte()
                        val uLen = input.readUnsignedByte()
                        val uBytes = ByteArray(uLen)
                        input.readFully(uBytes)
                        val pLen = input.readUnsignedByte()
                        val pBytes = ByteArray(pLen)
                        input.readFully(pBytes)
                        val ok = authVer == 0x01 &&
                            String(uBytes) == "armin" &&
                            String(pBytes) == "s3cr3t!"
                        output.write(byteArrayOf(0x01, if (ok) 0x00 else 0x01))
                        output.flush()
                    } else {
                        output.write(byteArrayOf(0x05, 0xFF.toByte()))
                        output.flush()
                    }
                }
            }
        }

        try {
            val probe = RealLatencyProbe(defaultTimeoutMs = 2_000)

            val goodServer = VpnServer(
                id = "s1",
                name = "Loopback SOCKS5",
                protocol = VpnProtocol.SOCKS5,
                countryCode = "XX",
                city = "Local",
                host = "127.0.0.1",
                port = port,
                username = "armin",
                secret = "s3cr3t!",
                tlsEnabled = false
            )
            val goodResult = probe.probe(goodServer)
            assertTrue(goodResult.reachable)
            assertTrue(goodResult.socks5AuthVerified)
            assertNotNull(goodResult.latencyMs)

            val badResult = probe.probe(goodServer.copy(secret = "wrong"))
            assertFalse(badResult.reachable)
        } finally {
            serverSocket.close()
            serverThread.join(1_000)
        }
    }
}
