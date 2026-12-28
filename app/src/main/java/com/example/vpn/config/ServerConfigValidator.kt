package com.example.vpn.config

import com.example.core.model.ValidationResult
import com.example.core.model.VpnProtocol
import com.example.core.model.VpnServer
import java.util.UUID

/**
 * Strict structural and security validator for VPN server configurations.
 * Rejects insecure TLS downgrades, weak/plaintext ciphers, invalid ports,
 * malformed UUIDs, and header/config injection characters.
 */
object ServerConfigValidator {

    private val HOST_REGEX = Regex("^[a-zA-Z0-9._:\\-\\[\\]]+$")
    private val COUNTRY_REGEX = Regex("^[A-Za-z]{2}$")
    private val SAFE_CIPHERS_SS = setOf(
        "aes-128-gcm",
        "aes-256-gcm",
        "chacha20-ietf-poly1305",
        "xchacha20-ietf-poly1305",
        "2022-blake3-aes-128-gcm",
        "2022-blake3-aes-256-gcm",
        "2022-blake3-chacha20-poly1305"
    )
    private val WEAK_CIPHERS = setOf("none", "rc4", "rc4-md5", "des-ede3-cbc", "bf-cbc", "table")

    fun validate(server: VpnServer): ValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val host = server.host.trim()
        if (host.isEmpty()) {
            errors.add("Server host/IP cannot be empty.")
        } else if (containsControlChars(host) || !HOST_REGEX.matches(host)) {
            errors.add("Server host contains invalid characters.")
        }

        if (server.port !in 1..65535) {
            errors.add("Port must be between 1 and 65535.")
        }

        if (server.name.isBlank()) {
            errors.add("Display name is required.")
        }

        if (server.countryCode.isNotBlank() && !COUNTRY_REGEX.matches(server.countryCode.trim())) {
            warnings.add("Country code should be a 2-letter ISO code (e.g., DE, NL, FI).")
        }

        if (containsControlChars(server.sni) || containsControlChars(server.pathOrService)) {
            errors.add("SNI or transport path contains illegal control characters.")
        }

        if (server.rawConfig.contains("allowInsecure=1", ignoreCase = true) ||
            server.rawConfig.contains("allowInsecure=true", ignoreCase = true) ||
            server.rawConfig.contains("\"allowInsecure\":true", ignoreCase = true) ||
            server.rawConfig.contains("\"allowInsecure\": true", ignoreCase = true)
        ) {
            errors.add("Insecure TLS (allowInsecure=true) is blocked by security policy.")
        }

        when (server.protocol) {
            VpnProtocol.VLESS, VpnProtocol.VMESS -> {
                if (server.secret.isBlank()) {
                    errors.add("${server.protocol.displayName} requires a valid UUID.")
                } else {
                    val parsedUuid = runCatching { UUID.fromString(server.secret.trim()) }.getOrNull()
                    if (parsedUuid == null) {
                        errors.add("${server.protocol.displayName} UUID format is invalid.")
                    }
                }
                if (!server.tlsEnabled && server.realityPublicKey.isBlank()) {
                    warnings.add("TLS/Reality is disabled; traffic metadata may be exposed.")
                }
                if (server.realityPublicKey.isNotBlank() && server.sni.isBlank()) {
                    errors.add("Reality mode requires a valid SNI server name.")
                }
            }

            VpnProtocol.TROJAN -> {
                if (server.secret.isBlank()) {
                    errors.add("Trojan requires a non-empty password.")
                }
                if (!server.tlsEnabled) {
                    errors.add("Trojan requires TLS encryption to remain enabled.")
                }
            }

            VpnProtocol.SHADOWSOCKS -> {
                if (server.secret.isBlank()) {
                    errors.add("Shadowsocks requires a password or base64 pre-shared key.")
                }
                val cipher = server.cipherMethod.trim().lowercase()
                if (cipher.isEmpty()) {
                    errors.add("Shadowsocks requires an AEAD cipher method.")
                } else if (cipher in WEAK_CIPHERS) {
                    errors.add("Insecure cipher '$cipher' is rejected. Use AEAD (e.g., aes-256-gcm or chacha20-ietf-poly1305).")
                } else if (cipher !in SAFE_CIPHERS_SS) {
                    warnings.add("Non-standard Shadowsocks cipher '$cipher'. Prefer AEAD-2022 or GCM/ChaCha20.")
                }
            }

            VpnProtocol.OPENVPN -> {
                val cfg = server.rawConfig
                if (cfg.isBlank()) {
                    errors.add("OpenVPN requires an imported .ovpn profile.")
                } else {
                    val lower = cfg.lowercase()
                    if (!lower.contains("remote ")) {
                        errors.add("OpenVPN profile is missing a 'remote' directive.")
                    }
                    if (!lower.contains("<ca>") && !lower.contains("ca ")) {
                        errors.add("OpenVPN profile must include a CA certificate (<ca>).")
                    }
                    if (Regex("""(?m)^\s*cipher\s+none\b""").containsMatchIn(lower)) {
                        errors.add("OpenVPN 'cipher none' is rejected by security policy.")
                    }
                    if (Regex("""(?m)^\s*auth\s+none\b""").containsMatchIn(lower)) {
                        errors.add("OpenVPN 'auth none' is rejected by security policy.")
                    }
                    if (!lower.contains("<tls-auth>") && !lower.contains("<tls-crypt>") && !lower.contains("tls-crypt")) {
                        warnings.add("Profile lacks tls-auth or tls-crypt hardening key.")
                    }
                    if (!lower.contains("verify-x509-name") && !lower.contains("remote-cert-tls server")) {
                        warnings.add("Consider adding 'remote-cert-tls server' to enforce server certificate verification.")
                    }
                }
            }

            VpnProtocol.SOCKS5 -> {
                if (server.username.isNotBlank() && server.secret.isBlank()) {
                    errors.add("SOCKS5 password is required when a username is provided.")
                }
                if (server.username.isBlank() && server.secret.isBlank()) {
                    warnings.add("SOCKS5 proxy has no authentication; ensure it is only used over a trusted private link.")
                }
            }
        }

        return ValidationResult(
            isValid = errors.isEmpty(),
            errors = errors,
            warnings = warnings
        )
    }

    fun isValidSubscriptionUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        if (containsControlChars(trimmed)) return false
        val withoutScheme = trimmed.removePrefix("https://").removePrefix("HTTPS://")
        val hostPart = withoutScheme.substringBefore("/").substringBefore("?").substringBefore(":")
        return hostPart.isNotBlank() && HOST_REGEX.matches(hostPart)
    }

    private fun containsControlChars(input: String): Boolean =
        input.any { it.code < 0x20 || it.code == 0x7F }
}
