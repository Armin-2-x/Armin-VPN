package com.example

import com.example.core.model.VpnProtocol
import com.example.vpn.config.ServerConfigParser
import com.example.vpn.config.ServerConfigValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ServerConfigTest {

    @Test
    fun `parse and validate vless tls uri`() {
        val uri = "vless://123e4567-e89b-12d3-a456-426614174000@vpn.example.com:443?security=tls&sni=vpn.example.com&type=ws&path=%2Fws#Frankfurt%20DE"
        val parsed = ServerConfigParser.parse(uri).getOrThrow()
        assertEquals(VpnProtocol.VLESS, parsed.protocol)
        assertEquals("vpn.example.com", parsed.host)
        assertEquals(443, parsed.port)
        assertEquals("DE", parsed.countryCode)
        assertTrue(parsed.tlsEnabled)
        assertTrue(ServerConfigValidator.validate(parsed).isValid)

        val redactedJson = ServerConfigParser.buildXrayJson(parsed, redactSecret = true)
        assertTrue(redactedJson.contains("<REDACTED>"))
        assertTrue(redactedJson.contains("\"allowInsecure\": false"))
        assertFalse(redactedJson.contains("123e4567-e89b-12d3-a456-426614174000"))
    }

    @Test
    fun `parse and validate vmess base64 uri`() {
        val json = """{"v":"2","ps":"Amsterdam NL","add":"nl.example.com","port":"443","id":"123e4567-e89b-12d3-a456-426614174000","net":"ws","tls":"tls","sni":"nl.example.com","path":"/v"}"""
        val b64 = Base64.getEncoder().encodeToString(json.toByteArray(Charsets.UTF_8))
        val parsed = ServerConfigParser.parse("vmess://$b64").getOrThrow()
        assertEquals(VpnProtocol.VMESS, parsed.protocol)
        assertEquals("nl.example.com", parsed.host)
        assertEquals("NL", parsed.countryCode)
        assertTrue(ServerConfigValidator.validate(parsed).isValid)
    }

    @Test
    fun `parse shadowsocks sip002 and reject weak cipher`() {
        val strongCreds = Base64.getEncoder().encodeToString("chacha20-ietf-poly1305:secretPass!".toByteArray())
        val strong = ServerConfigParser.parse("ss://$strongCreds@ss.example.com:8388#Zurich%20CH").getOrThrow()
        assertEquals(VpnProtocol.SHADOWSOCKS, strong.protocol)
        assertEquals("chacha20-ietf-poly1305", strong.cipherMethod)
        assertTrue(ServerConfigValidator.validate(strong).isValid)

        val weakCreds = Base64.getEncoder().encodeToString("rc4-md5:secretPass!".toByteArray())
        val weak = ServerConfigParser.parse("ss://$weakCreds@ss.example.com:8388#Weak").getOrThrow()
        assertFalse(ServerConfigValidator.validate(weak).isValid)
    }

    @Test
    fun `reject insecure tls and invalid openvpn directives`() {
        val insecureVless = "vless://123e4567-e89b-12d3-a456-426614174000@vpn.example.com:443?security=tls&allowInsecure=1#Bad"
        val parsed = ServerConfigParser.parse(insecureVless).getOrThrow()
        assertFalse(ServerConfigValidator.validate(parsed).isValid)

        val badOvpn = """
            client
            remote vpn.example.com 1194 tcp
            cipher none
            <ca>
            DUMMY
            </ca>
        """.trimIndent()
        val ovpn = ServerConfigParser.parse(badOvpn).getOrThrow()
        assertFalse(ServerConfigValidator.validate(ovpn).isValid)
    }

    @Test
    fun `subscription url enforces https only`() {
        assertTrue(ServerConfigValidator.isValidSubscriptionUrl("https://vpn.example.com/api/v1/servers"))
        assertFalse(ServerConfigValidator.isValidSubscriptionUrl("http://vpn.example.com/api/v1/servers"))
        assertFalse(ServerConfigValidator.isValidSubscriptionUrl("ftp://vpn.example.com/list"))
    }

    @Test
    fun `parse trojan and reject disabled tls`() {
        val insecureTrojan = "trojan://pass123@tr.example.com:443?security=none#Insecure"
        val parsed = ServerConfigParser.parse(insecureTrojan).getOrThrow()
        assertFalse(ServerConfigValidator.validate(parsed).isValid)

        val validTrojan = "trojan://pass123@tr.example.com:443?sni=tr.example.com#Helsinki%20FI"
        val valid = ServerConfigParser.parse(validTrojan).getOrThrow()
        assertEquals("FI", valid.countryCode)
        assertTrue(ServerConfigValidator.validate(valid).isValid)
    }

    @Test
    fun `extract country code from flag emoji and country names`() {
        assertEquals("DE", ServerConfigParser.extractCountryCode("\uD83C\uDDE9\uD83C\uDDEA Germany 2"))
        assertEquals("NL", ServerConfigParser.extractCountryCode("Amsterdam Fast"))
        assertEquals("FI", ServerConfigParser.extractCountryCode("Finland Node"))
    }

    @Test
    fun `build full xray reality vision json from vless uri`() {
        val uri = "vless://123e4567-e89b-12d3-a456-426614174000@ro97ii.example.net:443?security=reality&encryption=none&pbk=TESTPUBKEY123&fp=chrome&type=tcp&flow=xtls-rprx-vision&sni=www.cloudflare.com&sid=abcd1234#\uD83C\uDDE9\uD83C\uDDEA%20Germany%202"
        val parsed = ServerConfigParser.parse(uri).getOrThrow()
        assertEquals("DE", parsed.countryCode)
        assertEquals("ro97ii.example.net", parsed.host)
        assertTrue(ServerConfigValidator.validate(parsed).isValid)

        val fullJson = ServerConfigParser.buildXrayJson(parsed, redactSecret = false, localSocksPort = 10808)
        assertTrue(fullJson.contains("\"flow\": \"xtls-rprx-vision\""))
        assertTrue(fullJson.contains("\"security\": \"reality\""))
        assertTrue(fullJson.contains("\"fingerprint\": \"chrome\""))
        assertTrue(fullJson.contains("\"publicKey\": \"TESTPUBKEY123\""))
        assertTrue(fullJson.contains("\"shortId\": \"abcd1234\""))
        assertTrue(fullJson.contains("\"tag\": \"proxy\""))
        assertTrue(fullJson.contains("\"tag\": \"direct\""))
        assertTrue(fullJson.contains("\"port\": 10808"))
    }
}
