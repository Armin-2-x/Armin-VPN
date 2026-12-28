package com.example.data.remote

import android.util.Base64
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.TlsVersion
import java.io.IOException
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class SubscriptionServerDto(
    val id: String? = null,
    val name: String,
    val protocol: String,
    val countryCode: String? = null,
    val city: String? = null,
    val host: String,
    val port: Int,
    val uri: String? = null,
    val rawConfig: String? = null,
    val tlsEnabled: Boolean? = null,
    val sni: String? = null,
    val transport: String? = null,
    val pathOrService: String? = null
)

@JsonClass(generateAdapter = true)
data class SubscriptionManifestDto(
    val version: Int = 1,
    val provider: String? = null,
    val servers: List<SubscriptionServerDto> = emptyList()
)

sealed interface SubscriptionFetchResult {
    data class JsonManifest(val manifest: SubscriptionManifestDto) : SubscriptionFetchResult
    data class RawEntries(val entries: List<String>) : SubscriptionFetchResult
}

/**
 * Strict HTTPS subscription delivery client.
 * - Rejects non-HTTPS endpoints before making any network request.
 * - Enforces TLS 1.2 / 1.3 with system-trusted certificate verification only.
 * - Caps payload size to prevent memory abuse.
 */
class SubscriptionApiClient {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val manifestAdapter = moshi.adapter(SubscriptionManifestDto::class.java)

    private val tlsSpec: ConnectionSpec = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
        .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
        .build()

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionSpecs(listOf(tlsSpec))
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun fetchSubscription(url: String, bearerToken: String): SubscriptionFetchResult =
        withContext(Dispatchers.IO) {
            val normalizedUrl = url.trim()
            require(normalizedUrl.startsWith("https://", ignoreCase = true)) {
                "Only HTTPS subscription endpoints are permitted"
            }

            val requestBuilder = Request.Builder()
                .url(normalizedUrl)
                .header("Accept", "application/json, text/plain;q=0.9")
                .header("User-Agent", "ArminVPN/1.0 Android")

            if (bearerToken.isNotBlank()) {
                requestBuilder.header("Authorization", "Bearer ${bearerToken.trim()}")
            }

            okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Server returned HTTP ${response.code}")
                }
                val contentLength = response.body?.contentLength() ?: 0L
                if (contentLength > MAX_RESPONSE_BYTES) {
                    throw IOException("Subscription payload exceeds 2 MB safety limit")
                }
                val rawBody = response.body?.string()?.trim().orEmpty()
                if (rawBody.length > MAX_RESPONSE_BYTES) {
                    throw IOException("Subscription payload exceeds 2 MB safety limit")
                }
                if (rawBody.isEmpty()) {
                    throw IOException("Subscription returned an empty response")
                }
                parseSubscriptionBody(rawBody)
            }
        }

    internal fun parseSubscriptionBody(body: String): SubscriptionFetchResult {
        if (body.startsWith("{")) {
            val manifest = manifestAdapter.fromJson(body)
                ?: throw IOException("Invalid JSON manifest structure")
            return SubscriptionFetchResult.JsonManifest(manifest)
        }

        val decoded = tryDecodeBase64IfEncoded(body)
        val lines = decoded
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()

        if (lines.isEmpty()) {
            throw IOException("No server entries found in subscription feed")
        }
        return SubscriptionFetchResult.RawEntries(lines)
    }

    private fun tryDecodeBase64IfEncoded(input: String): String {
        val looksLikePlainUri = SUPPORTED_SCHEMES.any { input.contains(it, ignoreCase = true) }
        if (looksLikePlainUri || input.contains("client") && input.contains("remote ")) {
            return input
        }
        return runCatching {
            val clean = input.replace("\\s".toRegex(), "")
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            String(bytes, Charsets.UTF_8)
        }.getOrDefault(input)
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
        private val SUPPORTED_SCHEMES = listOf("vless://", "vmess://", "trojan://", "ss://", "socks5://")
    }
}
