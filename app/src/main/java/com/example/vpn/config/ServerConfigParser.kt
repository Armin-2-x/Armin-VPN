package com.example.vpn.config

import com.example.core.model.VpnProtocol
import com.example.core.model.VpnServer
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID

/**
 * Pure Kotlin/JVM configuration parser for standard VPN share URIs and .ovpn profiles.
 * Uses java.util.Base64 so it runs cleanly in both Android runtime and JVM unit tests.
 */
object ServerConfigParser {

    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    fun parse(rawInput: String, subscriptionId: String? = null): Result<VpnServer> {
        val input = rawInput.trim()
        if (input.isEmpty()) {
            return Result.failure(IllegalArgumentException("Configuration text is empty."))
        }
        return runCatching {
            when {
                input.startsWith("vless://", ignoreCase = true) -> parseVless(input, subscriptionId)
                input.startsWith("vmess://", ignoreCase = true) -> parseVmess(input, subscriptionId)
                input.startsWith("trojan://", ignoreCase = true) -> parseTrojan(input, subscriptionId)
                input.startsWith("ss://", ignoreCase = true) -> parseShadowsocks(input, subscriptionId)
                input.startsWith("socks5://", ignoreCase = true) ||
                    input.startsWith("socks://", ignoreCase = true) -> parseSocks5(input, subscriptionId)
                looksLikeOpenVpn(input) -> parseOpenVpn(input, subscriptionId)
                else -> throw IllegalArgumentException(
                    "Unsupported format. Use vless://, vmess://, trojan://, ss://, socks5://, or an .ovpn profile."
                )
            }
        }
    }

    private fun parseVless(raw: String, subscriptionId: String?): VpnServer {
        val uri = URI(raw)
        val uuid = urlDecode(uri.rawUserInfo.orEmpty())
        val host = uri.host?.trim().orEmpty()
        val port = uri.port.takeIf { it > 0 } ?: 443
        val params = parseQueryParams(uri.rawQuery)
        val security = params["security"].orEmpty().lowercase()
        val tlsEnabled = security == "tls" || security == "reality" || port == 443
        val name = urlDecode(uri.rawFragment.orEmpty()).ifBlank { "VLESS · $host" }
        val transport = params["type"]?.lowercase().orEmpty().ifBlank { "tcp" }
        val pathOrService = params["path"] ?: params["serviceName"].orEmpty()
        val sni = params["sni"] ?: params["host"].orEmpty().ifBlank { host }

        return VpnServer(
            id = stableId("vless", host, port, name),
            name = name,
            protocol = VpnProtocol.VLESS,
            countryCode = extractCountryCode(name),
            city = "",
            host = host,
            port = port,
            secret = uuid,
            transport = transport,
            tlsEnabled = tlsEnabled,
            sni = sni,
            pathOrService = pathOrService,
            realityPublicKey = params["pbk"].orEmpty(),
            realityShortId = params["sid"].orEmpty(),
            rawConfig = raw,
            subscriptionId = subscriptionId
        )
    }

    private fun parseVmess(raw: String, subscriptionId: String?): VpnServer {
        val encoded = raw.substringAfter("://").trim()
        val decodedJson = decodeBase64Flexible(encoded)
        val map = mapAdapter.fromJson(decodedJson)
            ?: throw IllegalArgumentException("Invalid VMess JSON payload.")

        val host = map["add"]?.toString()?.trim().orEmpty()
        val port = map["port"]?.toString()?.toDoubleOrNull()?.toInt() ?: 443
        val id = map["id"]?.toString()?.trim().orEmpty()
        val name = map["ps"]?.toString()?.trim().orEmpty().ifBlank { "VMess · $host" }
        val net = map["net"]?.toString()?.trim()?.lowercase().orEmpty().ifBlank { "tcp" }
        val tls = map["tls"]?.toString()?.equals("tls", ignoreCase = true) == true
        val sni = map["sni"]?.toString()?.trim().orEmpty()
            .ifBlank { map["host"]?.toString()?.trim().orEmpty() }
            .ifBlank { host }
        val path = map["path"]?.toString()?.trim().orEmpty()

        return VpnServer(
            id = stableId("vmess", host, port, name),
            name = name,
            protocol = VpnProtocol.VMESS,
            countryCode = extractCountryCode(name),
            city = "",
            host = host,
            port = port,
            secret = id,
            transport = net,
            tlsEnabled = tls,
            sni = sni,
            pathOrService = path,
            rawConfig = raw,
            subscriptionId = subscriptionId
        )
    }

    private fun parseTrojan(raw: String, subscriptionId: String?): VpnServer {
        val uri = URI(raw)
        val password = urlDecode(uri.rawUserInfo.orEmpty())
        val host = uri.host?.trim().orEmpty()
        val port = uri.port.takeIf { it > 0 } ?: 443
        val params = parseQueryParams(uri.rawQuery)
        val security = params["security"]?.lowercase()
        val tlsEnabled = security != "none"
        val name = urlDecode(uri.rawFragment.orEmpty()).ifBlank { "Trojan · $host" }
        val sni = params["sni"] ?: params["peer"].orEmpty().ifBlank { host }
        val transport = params["type"]?.lowercase().orEmpty().ifBlank { "tcp" }
        val path = params["path"] ?: params["serviceName"].orEmpty()

        return VpnServer(
            id = stableId("trojan", host, port, name),
            name = name,
            protocol = VpnProtocol.TROJAN,
            countryCode = extractCountryCode(name),
            city = "",
            host = host,
            port = port,
            secret = password,
            transport = transport,
            tlsEnabled = tlsEnabled,
            sni = sni,
            pathOrService = path,
            rawConfig = raw,
            subscriptionId = subscriptionId
        )
    }

    private fun parseShadowsocks(raw: String, subscriptionId: String?): VpnServer {
        val withoutScheme = raw.substringAfter("://")
        val fragment = if (withoutScheme.contains("#")) {
            urlDecode(withoutScheme.substringAfter("#"))
        } else ""
        val mainPart = withoutScheme.substringBefore("#").substringBefore("?")

        val method: String
        val password: String
        val host: String
        val port: Int

        if (mainPart.contains("@")) {
            // SIP002: base64(method:password)@host:port
            val userInfoRaw = mainPart.substringBefore("@")
            val hostPortRaw = mainPart.substringAfter("@")
            val userInfo = if (userInfoRaw.contains(":")) {
                urlDecode(userInfoRaw)
            } else {
                decodeBase64Flexible(userInfoRaw)
            }
            require(userInfo.contains(":")) { "Shadowsocks credentials must contain method:password." }
            method = userInfo.substringBefore(":")
            password = userInfo.substringAfter(":")
            val parsedHp = splitHostPort(hostPortRaw)
            host = parsedHp.first
            port = parsedHp.second
        } else {
            // Legacy: base64(method:password@host:port)
            val decoded = decodeBase64Flexible(mainPart)
            require(decoded.contains("@") && decoded.contains(":")) {
                "Invalid Shadowsocks URI format."
            }
            val userInfo = decoded.substringBefore("@")
            val hostPortRaw = decoded.substringAfter("@")
            method = userInfo.substringBefore(":")
            password = userInfo.substringAfter(":")
            val parsedHp = splitHostPort(hostPortRaw)
            host = parsedHp.first
            port = parsedHp.second
        }

        val name = fragment.ifBlank { "Shadowsocks · $host" }
        return VpnServer(
            id = stableId("ss", host, port, name),
            name = name,
            protocol = VpnProtocol.SHADOWSOCKS,
            countryCode = extractCountryCode(name),
            city = "",
            host = host,
            port = port,
            secret = password,
            cipherMethod = method.trim(),
            transport = "tcp+udp",
            tlsEnabled = false,
            rawConfig = raw,
            subscriptionId = subscriptionId
        )
    }

    private fun parseSocks5(raw: String, subscriptionId: String?): VpnServer {
        val uri = URI(raw)
        val userInfo = uri.rawUserInfo?.let { urlDecode(it) }.orEmpty()
        val username = if (userInfo.contains(":")) userInfo.substringBefore(":") else ""
        val password = if (userInfo.contains(":")) userInfo.substringAfter(":") else ""
        val host = uri.host?.trim().orEmpty()
        val port = uri.port.takeIf { it > 0 } ?: 1080
        val name = urlDecode(uri.rawFragment.orEmpty()).ifBlank { "SOCKS5 · $host" }

        return VpnServer(
            id = stableId("socks5", host, port, name),
            name = name,
            protocol = VpnProtocol.SOCKS5,
            countryCode = extractCountryCode(name),
            city = "",
            host = host,
            port = port,
            username = username,
            secret = password,
            transport = "tcp+udp",
            tlsEnabled = false,
            rawConfig = raw,
            subscriptionId = subscriptionId
        )
    }

    private fun parseOpenVpn(content: String, subscriptionId: String?): VpnServer {
        val remoteMatch = Regex("""(?m)^\s*remote\s+([^\s]+)(?:\s+(\d+))?(?:\s+(udp|tcp|udp4|tcp4|udp6|tcp6|tcp-client))?""")
            .find(content)
        val protoMatch = Regex("""(?m)^\s*proto\s+([^\s]+)""").find(content)
        val cipherMatch = Regex("""(?m)^\s*(?:data-ciphers|cipher)\s+([^\r\n]+)""").find(content)

        val host = remoteMatch?.groupValues?.get(1).orEmpty()
        val port = remoteMatch?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 1194
        val transport = remoteMatch?.groupValues?.getOrNull(3)?.ifBlank { null }
            ?: protoMatch?.groupValues?.get(1)?.ifBlank { null }
            ?: "udp"
        val cipher = cipherMatch?.groupValues?.get(1)?.trim()?.split(":")?.firstOrNull().orEmpty()
        val name = if (host.isNotBlank()) "OpenVPN · $host" else "OpenVPN Profile"

        return VpnServer(
            id = stableId("ovpn", host, port, name),
            name = name,
            protocol = VpnProtocol.OPENVPN,
            countryCode = extractCountryCode(name),
            city = "",
            host = host,
            port = port,
            cipherMethod = cipher.ifBlank { "AES-256-GCM" },
            transport = transport,
            tlsEnabled = true,
            rawConfig = content,
            subscriptionId = subscriptionId
        )
    }

    /**
     * Generates a clean, strict-TLS Xray-core JSON configuration preview for V2Ray/SS/SOCKS5.
     * Never emits `allowInsecure: true`.
     */
    fun buildXrayJson(server: VpnServer, redactSecret: Boolean = true): String {
        val displaySecret = if (redactSecret && server.secret.isNotEmpty()) "<REDACTED>" else server.secret
        val streamSecurity = when {
            server.realityPublicKey.isNotBlank() -> "reality"
            server.tlsEnabled -> "tls"
            else -> "none"
        }
        val streamSettings = buildString {
            append("""      "network": "${escapeJson(server.transport)}", """.trimEnd())
            append("\n")
            append("""      "security": "$streamSecurity"""")
            if (streamSecurity == "tls") {
                append(",\n      \"tlsSettings\": {\n")
                append("""        "serverName": "${escapeJson(server.sni.ifBlank { server.host })}", """.trimEnd())
                append("\n")
                append("""        "allowInsecure": false""")
                append("\n      }")
            } else if (streamSecurity == "reality") {
                append(",\n      \"realitySettings\": {\n")
                append("""        "serverName": "${escapeJson(server.sni)}", """.trimEnd())
                append("\n")
                append("""        "publicKey": "${escapeJson(server.realityPublicKey)}", """.trimEnd())
                append("\n")
                append("""        "shortId": "${escapeJson(server.realityShortId)}"""")
                append("\n      }")
            }
            if (server.transport == "ws" && server.pathOrService.isNotBlank()) {
                append(",\n      \"wsSettings\": {\n")
                append("""        "path": "${escapeJson(server.pathOrService)}"""")
                append("\n      }")
            } else if (server.transport == "grpc" && server.pathOrService.isNotBlank()) {
                append(",\n      \"grpcSettings\": {\n")
                append("""        "serviceName": "${escapeJson(server.pathOrService)}"""")
                append("\n      }")
            }
        }

        val outbound = when (server.protocol) {
            VpnProtocol.VLESS -> """
  "outbounds": [{
    "protocol": "vless",
    "settings": {
      "vnext": [{
        "address": "${escapeJson(server.host)}",
        "port": ${server.port},
        "users": [{ "id": "${escapeJson(displaySecret)}", "encryption": "none" }]
      }]
    },
    "streamSettings": {
$streamSettings
    }
  }]""".trimIndent()

            VpnProtocol.VMESS -> """
  "outbounds": [{
    "protocol": "vmess",
    "settings": {
      "vnext": [{
        "address": "${escapeJson(server.host)}",
        "port": ${server.port},
        "users": [{ "id": "${escapeJson(displaySecret)}", "security": "auto" }]
      }]
    },
    "streamSettings": {
$streamSettings
    }
  }]""".trimIndent()

            VpnProtocol.TROJAN -> """
  "outbounds": [{
    "protocol": "trojan",
    "settings": {
      "servers": [{
        "address": "${escapeJson(server.host)}",
        "port": ${server.port},
        "password": "${escapeJson(displaySecret)}"
      }]
    },
    "streamSettings": {
$streamSettings
    }
  }]""".trimIndent()

            VpnProtocol.SHADOWSOCKS -> """
  "outbounds": [{
    "protocol": "shadowsocks",
    "settings": {
      "servers": [{
        "address": "${escapeJson(server.host)}",
        "port": ${server.port},
        "method": "${escapeJson(server.cipherMethod)}",
        "password": "${escapeJson(displaySecret)}"
      }]
    }
  }]""".trimIndent()

            VpnProtocol.SOCKS5 -> """
  "outbounds": [{
    "protocol": "socks",
    "settings": {
      "servers": [{
        "address": "${escapeJson(server.host)}",
        "port": ${server.port}
      }]
    }
  }]""".trimIndent()

            VpnProtocol.OPENVPN -> return "// OpenVPN uses .ovpn profile via ics-openvpn core."
        }

        return """
{
  "log": { "loglevel": "warning" },
  "inbounds": [{
    "port": 10808,
    "listen": "127.0.0.1",
    "protocol": "socks",
    "settings": { "udp": true }
  }],
$outbound
}
        """.trimIndent()
    }

    private fun looksLikeOpenVpn(input: String): Boolean {
        val lower = input.lowercase()
        return lower.contains("remote ") && (lower.contains("client") || lower.contains("<ca>"))
    }

    private fun splitHostPort(hostPort: String): Pair<String, Int> {
        val cleaned = hostPort.trim()
        return if (cleaned.startsWith("[")) {
            val endBracket = cleaned.indexOf(']')
            require(endBracket > 1) { "Invalid IPv6 host format." }
            val host = cleaned.substring(1, endBracket)
            val port = cleaned.substring(endBracket + 1).removePrefix(":").toIntOrNull()
                ?: throw IllegalArgumentException("Invalid port.")
            host to port
        } else {
            val idx = cleaned.lastIndexOf(':')
            require(idx > 0) { "Missing port in host:port." }
            val host = cleaned.substring(0, idx)
            val port = cleaned.substring(idx + 1).toIntOrNull()
                ?: throw IllegalArgumentException("Invalid port.")
            host to port
        }
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split("&")
            .mapNotNull { pair ->
                val key = pair.substringBefore("=")
                if (key.isBlank()) null
                else urlDecode(key) to urlDecode(pair.substringAfter("=", ""))
            }
            .toMap()
    }

    private fun urlDecode(value: String): String =
        runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }.getOrDefault(value)

    private fun decodeBase64Flexible(input: String): String {
        val normalized = input.replace("\\s".toRegex(), "")
            .replace('-', '+')
            .replace('_', '/')
        val padded = when (normalized.length % 4) {
            2 -> "$normalized=="
            3 -> "$normalized="
            else -> normalized
        }
        val bytes = Base64.getDecoder().decode(padded)
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun extractCountryCode(name: String): String {
        val match = Regex("""\b(DE|NL|FI|SE|FR|GB|UK|US|CA|CH|AT|TR|JP|SG|AE|PL|IT|ES|RO|NO|DK|CZ)\b""", RegexOption.IGNORE_CASE)
            .find(name)
        return match?.value?.uppercase()?.let { if (it == "UK") "GB" else it } ?: ""
    }

    private fun stableId(prefix: String, host: String, port: Int, name: String): String =
        UUID.nameUUIDFromBytes("$prefix|$host|$port|$name".toByteArray(StandardCharsets.UTF_8)).toString()

    private fun escapeJson(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
}
