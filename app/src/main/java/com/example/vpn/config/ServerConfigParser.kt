package com.example.vpn.config

import com.example.core.model.V2RayExtraParams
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

    private val COUNTRY_NAME_TO_ISO = mapOf(
        "germany" to "DE", "frankfurt" to "DE", "munich" to "DE", "berlin" to "DE",
        "netherlands" to "NL", "amsterdam" to "NL",
        "finland" to "FI", "helsinki" to "FI",
        "sweden" to "SE", "stockholm" to "SE",
        "france" to "FR", "paris" to "FR",
        "united kingdom" to "GB", "london" to "GB", "england" to "GB",
        "united states" to "US", "usa" to "US", "new york" to "US", "los angeles" to "US",
        "canada" to "CA", "toronto" to "CA",
        "switzerland" to "CH", "zurich" to "CH",
        "austria" to "AT", "vienna" to "AT",
        "turkey" to "TR", "istanbul" to "TR",
        "japan" to "JP", "tokyo" to "JP",
        "singapore" to "SG",
        "uae" to "AE", "dubai" to "AE",
        "poland" to "PL", "warsaw" to "PL",
        "italy" to "IT", "milan" to "IT",
        "spain" to "ES", "madrid" to "ES",
        "romania" to "RO", "bucharest" to "RO",
        "norway" to "NO", "oslo" to "NO",
        "denmark" to "DK", "copenhagen" to "DK",
        "czech" to "CZ", "prague" to "CZ",
        "russia" to "RU", "moscow" to "RU",
        "ireland" to "IE", "dublin" to "IE",
        "belgium" to "BE", "brussels" to "BE"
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
        val uri = URI(sanitizeUriForJava(raw))
        val uuid = urlDecode(uri.rawUserInfo.orEmpty())
        val host = uri.host?.trim().orEmpty().removeSurrounding("[", "]")
        val port = uri.port.takeIf { it > 0 } ?: 443
        val params = parseQueryParams(uri.rawQuery)
        val security = params["security"].orEmpty().lowercase()
        val tlsEnabled = when (security) {
            "none", "plain" -> false
            "tls", "reality", "xtls" -> true
            else -> port == 443
        }
        val name = extractFragment(raw).ifBlank { "VLESS · $host" }
        val transport = params["type"]?.lowercase().orEmpty().ifBlank { "tcp" }
        val pathOrService = params["path"] ?: params["serviceName"].orEmpty()
        val sni = params["sni"]?.takeIf { it.isNotBlank() }
            ?: params["host"]?.takeIf { it.isNotBlank() }
            ?: host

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
        val encoded = raw.substringAfter("://").substringBefore("#").trim()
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
        val uri = URI(sanitizeUriForJava(raw))
        val password = urlDecode(uri.rawUserInfo.orEmpty())
        val host = uri.host?.trim().orEmpty().removeSurrounding("[", "]")
        val port = uri.port.takeIf { it > 0 } ?: 443
        val params = parseQueryParams(uri.rawQuery)
        val security = params["security"]?.lowercase()
        val tlsEnabled = security != "none"
        val name = extractFragment(raw).ifBlank { "Trojan · $host" }
        val sni = params["sni"]?.takeIf { it.isNotBlank() }
            ?: params["peer"]?.takeIf { it.isNotBlank() }
            ?: host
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
        val uri = URI(sanitizeUriForJava(raw))
        val userInfo = uri.rawUserInfo?.let { urlDecode(it) }.orEmpty()
        val username = if (userInfo.contains(":")) userInfo.substringBefore(":") else ""
        val password = if (userInfo.contains(":")) userInfo.substringAfter(":") else ""
        val host = uri.host?.trim().orEmpty().removeSurrounding("[", "]")
        val port = uri.port.takeIf { it > 0 } ?: 1080
        val name = extractFragment(raw).ifBlank { "SOCKS5 · $host" }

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
     * Re-extracts advanced Xray parameters directly from `server.rawConfig` (if present).
     */
    fun extractExtraParams(server: VpnServer): V2RayExtraParams {
        val raw = server.rawConfig.trim()
        if (raw.isEmpty()) return V2RayExtraParams()

        return runCatching {
            when (server.protocol) {
                VpnProtocol.VLESS, VpnProtocol.TROJAN -> {
                    val uri = URI(sanitizeUriForJava(raw))
                    val params = parseQueryParams(uri.rawQuery)
                    V2RayExtraParams(
                        flow = params["flow"].orEmpty(),
                        encryption = params["encryption"].orEmpty().ifBlank { "none" },
                        fingerprint = params["fp"].orEmpty(),
                        alpn = params["alpn"].orEmpty()
                            .split(",")
                            .map { it.trim() }
                            .filter { it.isNotEmpty() },
                        wsHost = params["host"].orEmpty(),
                        headerType = params["headerType"].orEmpty(),
                        spiderX = params["spx"].orEmpty(),
                        mode = params["mode"].orEmpty()
                    )
                }

                VpnProtocol.VMESS -> {
                    val encoded = raw.substringAfter("://").substringBefore("#").trim()
                    val map = mapAdapter.fromJson(decodeBase64Flexible(encoded)) ?: return V2RayExtraParams()
                    V2RayExtraParams(
                        fingerprint = map["fp"]?.toString()?.trim().orEmpty(),
                        alpn = map["alpn"]?.toString().orEmpty()
                            .split(",")
                            .map { it.trim() }
                            .filter { it.isNotEmpty() },
                        wsHost = map["host"]?.toString()?.trim().orEmpty(),
                        headerType = map["type"]?.toString()?.trim().orEmpty(),
                        alterId = map["aid"]?.toString()?.toDoubleOrNull()?.toInt() ?: 0,
                        vmessSecurity = map["scy"]?.toString()?.trim().orEmpty().ifBlank { "auto" }
                    )
                }

                else -> V2RayExtraParams()
            }
        }.getOrDefault(V2RayExtraParams())
    }

    /**
     * Generates a complete, strict-TLS Xray-core JSON configuration suitable for `libv2ray.aar`.
     * Never emits `allowInsecure: true`.
     */
    fun buildXrayJson(
        server: VpnServer,
        redactSecret: Boolean = true,
        localSocksPort: Int = 10808
    ): String {
        val extra = extractExtraParams(server)
        val displaySecret = if (redactSecret && server.secret.isNotEmpty()) "<REDACTED>" else server.secret
        val network = when (server.transport.lowercase()) {
            "websocket" -> "ws"
            "splithttp" -> "xhttp"
            "h2" -> "http"
            "raw" -> "tcp"
            "" -> "tcp"
            else -> server.transport.lowercase()
        }
        val streamSecurity = when {
            server.realityPublicKey.isNotBlank() -> "reality"
            server.tlsEnabled -> "tls"
            else -> "none"
        }

        val streamSettings = buildString {
            append("""      "network": "${escapeJson(network)}",""")
            append("\n")
            append("""      "security": "$streamSecurity"""")

            if (streamSecurity == "tls") {
                append(",\n      \"tlsSettings\": {\n")
                append("""        "serverName": "${escapeJson(server.sni.ifBlank { server.host })}",""")
                append("\n")
                if (extra.fingerprint.isNotBlank()) {
                    append("""        "fingerprint": "${escapeJson(extra.fingerprint)}",""")
                    append("\n")
                }
                if (extra.alpn.isNotEmpty()) {
                    val alpnJson = extra.alpn.joinToString(", ") { "\"${escapeJson(it)}\"" }
                    append("""        "alpn": [$alpnJson],""")
                    append("\n")
                }
                append("""        "allowInsecure": false""")
                append("\n      }")
            } else if (streamSecurity == "reality") {
                append(",\n      \"realitySettings\": {\n")
                append("""        "serverName": "${escapeJson(server.sni.ifBlank { server.host })}",""")
                append("\n")
                append("""        "fingerprint": "${escapeJson(extra.fingerprint.ifBlank { "chrome" })}",""")
                append("\n")
                append("""        "publicKey": "${escapeJson(server.realityPublicKey)}",""")
                append("\n")
                append("""        "shortId": "${escapeJson(server.realityShortId)}"""")
                if (extra.spiderX.isNotBlank()) {
                    append(",\n        \"spiderX\": \"${escapeJson(extra.spiderX)}\"")
                }
                append("\n      }")
            }

            when (network) {
                "ws" -> {
                    val path = server.pathOrService.ifBlank { "/" }
                    append(",\n      \"wsSettings\": {\n")
                    append("""        "path": "${escapeJson(path)}"""")
                    val wsHost = extra.wsHost.ifBlank { server.sni }
                    if (wsHost.isNotBlank()) {
                        append(",\n        \"host\": \"${escapeJson(wsHost)}\"")
                    }
                    append("\n      }")
                }

                "httpupgrade" -> {
                    val path = server.pathOrService.ifBlank { "/" }
                    append(",\n      \"httpupgradeSettings\": {\n")
                    append("""        "path": "${escapeJson(path)}"""")
                    val hHost = extra.wsHost.ifBlank { server.sni }
                    if (hHost.isNotBlank()) {
                        append(",\n        \"host\": \"${escapeJson(hHost)}\"")
                    }
                    append("\n      }")
                }

                "xhttp" -> {
                    val path = server.pathOrService.ifBlank { "/" }
                    append(",\n      \"xhttpSettings\": {\n")
                    append("""        "path": "${escapeJson(path)}"""")
                    val xHost = extra.wsHost.ifBlank { server.sni }
                    if (xHost.isNotBlank()) {
                        append(",\n        \"host\": \"${escapeJson(xHost)}\"")
                    }
                    if (extra.mode.isNotBlank()) {
                        append(",\n        \"mode\": \"${escapeJson(extra.mode)}\"")
                    }
                    append("\n      }")
                }

                "grpc" -> {
                    append(",\n      \"grpcSettings\": {\n")
                    append("""        "serviceName": "${escapeJson(server.pathOrService)}"""")
                    if (extra.mode.equals("multi", ignoreCase = true)) {
                        append(",\n        \"multiMode\": true")
                    }
                    append("\n      }")
                }

                "tcp" -> {
                    if (extra.headerType.equals("http", ignoreCase = true)) {
                        val path = server.pathOrService.ifBlank { "/" }
                        val hostHeader = extra.wsHost.ifBlank { server.host }
                        append(",\n      \"tcpSettings\": {\n")
                        append("""        "header": {
          "type": "http",
          "request": {
            "version": "1.1",
            "method": "GET",
            "path": ["${escapeJson(path)}"],
            "headers": {
              "Host": ["${escapeJson(hostHeader)}"],
              "Connection": ["keep-alive"]
            }
          }
        }""")
                        append("\n      }")
                    }
                }
            }
        }

        val proxyOutbound = when (server.protocol) {
            VpnProtocol.VLESS -> {
                val flowPart = if (extra.flow.isNotBlank()) {
                    """, "flow": "${escapeJson(extra.flow)}""""
                } else ""
                """    {
      "tag": "proxy",
      "protocol": "vless",
      "settings": {
        "vnext": [{
          "address": "${escapeJson(server.host)}",
          "port": ${server.port},
          "users": [{
            "id": "${escapeJson(displaySecret)}",
            "encryption": "${escapeJson(extra.encryption)}"$flowPart
          }]
        }]
      },
      "streamSettings": {
$streamSettings
      }
    }"""
            }

            VpnProtocol.VMESS -> """    {
      "tag": "proxy",
      "protocol": "vmess",
      "settings": {
        "vnext": [{
          "address": "${escapeJson(server.host)}",
          "port": ${server.port},
          "users": [{
            "id": "${escapeJson(displaySecret)}",
            "alterId": ${extra.alterId},
            "security": "${escapeJson(extra.vmessSecurity)}"
          }]
        }]
      },
      "streamSettings": {
$streamSettings
      }
    }"""

            VpnProtocol.TROJAN -> """    {
      "tag": "proxy",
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
    }"""

            VpnProtocol.SHADOWSOCKS -> """    {
      "tag": "proxy",
      "protocol": "shadowsocks",
      "settings": {
        "servers": [{
          "address": "${escapeJson(server.host)}",
          "port": ${server.port},
          "method": "${escapeJson(server.cipherMethod)}",
          "password": "${escapeJson(displaySecret)}"
        }]
      }
    }"""

            VpnProtocol.SOCKS5 -> {
                val usersBlock = if (server.username.isNotBlank()) {
                    """,
            "users": [{ "user": "${escapeJson(server.username)}", "pass": "${escapeJson(displaySecret)}" }]"""
                } else ""
                """    {
      "tag": "proxy",
      "protocol": "socks",
      "settings": {
        "servers": [{
          "address": "${escapeJson(server.host)}",
          "port": ${server.port}$usersBlock
        }]
      }
    }"""
            }

            VpnProtocol.OPENVPN -> return "// OpenVPN uses .ovpn profile via ics-openvpn core."
        }

        return """
{
  "log": { "loglevel": "warning" },
  "dns": {
    "servers": ["1.1.1.1", "8.8.8.8"]
  },
  "inbounds": [{
    "tag": "socks-in",
    "port": $localSocksPort,
    "listen": "127.0.0.1",
    "protocol": "socks",
    "settings": {
      "auth": "noauth",
      "udp": true
    },
    "sniffing": {
      "enabled": true,
      "destOverride": ["http", "tls", "quic"]
    }
  }],
  "outbounds": [
$proxyOutbound,
    {
      "tag": "direct",
      "protocol": "freedom"
    },
    {
      "tag": "block",
      "protocol": "blackhole"
    }
  ],
  "routing": {
    "domainStrategy": "AsIs",
    "rules": [
      {
        "type": "field",
        "ip": ["10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "127.0.0.0/8", "::1/128", "fc00::/7", "fe80::/10"],
        "outboundTag": "direct"
      }
    ]
  }
}
        """.trimIndent()
    }

    /**
     * Resolves ISO 2-letter country code from Unicode flag emoji (e.g. 🇩🇪 -> DE),
     * explicit 2-letter code, or common English country/city names (e.g. "Germany 2" -> DE).
     */
    fun extractCountryCode(name: String): String {
        // 1. Check Unicode regional indicator flag emojis (U+1F1E6..U+1F1FF)
        val codePoints = name.codePoints().toArray()
        for (i in 0 until codePoints.size - 1) {
            val first = codePoints[i]
            val second = codePoints[i + 1]
            if (first in 0x1F1E6..0x1F1FF && second in 0x1F1E6..0x1F1FF) {
                val c1 = ('A'.code + (first - 0x1F1E6)).toChar()
                val c2 = ('A'.code + (second - 0x1F1E6)).toChar()
                return "$c1$c2"
            }
        }
        // 2. Check explicit 2-letter ISO tokens
        val isoMatch = Regex(
            """\b(DE|NL|FI|SE|FR|GB|UK|US|CA|CH|AT|TR|JP|SG|AE|PL|IT|ES|RO|NO|DK|CZ|RU|IE|BE)\b""",
            RegexOption.IGNORE_CASE
        ).find(name)
        if (isoMatch != null) {
            return isoMatch.value.uppercase().let { if (it == "UK") "GB" else it }
        }
        // 3. Check common English country/city keywords
        val lower = name.lowercase()
        COUNTRY_NAME_TO_ISO.entries.firstOrNull { (keyword, _) -> lower.contains(keyword) }?.let {
            return it.value
        }
        return ""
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

    private fun sanitizeUriForJava(raw: String): String {
        // Strip fragment before java.net.URI parsing so spaces/emojis in #Name never throw URISyntaxException
        return raw.substringBefore("#").trim()
    }

    private fun extractFragment(raw: String): String =
        if (raw.contains("#")) urlDecode(raw.substringAfter("#").trim()) else ""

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
        return String(bytes, Charsets.UTF_8)
    }

    private fun stableId(prefix: String, host: String, port: Int, name: String): String =
        UUID.nameUUIDFromBytes("$prefix|$host|$port|$name".toByteArray(StandardCharsets.UTF_8)).toString()

    private fun escapeJson(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
}
