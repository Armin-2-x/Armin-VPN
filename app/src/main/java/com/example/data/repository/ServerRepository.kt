package com.example.data.repository

import com.example.core.model.ProbeResult
import com.example.core.model.ServerAvailability
import com.example.core.model.SubscriptionSource
import com.example.core.model.ValidationResult
import com.example.core.model.VpnProtocol
import com.example.core.model.VpnServer
import com.example.core.security.CredentialCipher
import com.example.data.local.ArminVpnDao
import com.example.data.local.ServerEntity
import com.example.data.local.SubscriptionEntity
import com.example.data.remote.SubscriptionApiClient
import com.example.data.remote.SubscriptionFetchResult
import com.example.vpn.config.ServerConfigParser
import com.example.vpn.config.ServerConfigValidator
import com.example.vpn.probe.RealLatencyProbe
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class ServerRepository(
    private val dao: ArminVpnDao,
    private val cipher: CredentialCipher,
    private val subscriptionApiClient: SubscriptionApiClient,
    private val latencyProbe: RealLatencyProbe
) {

    val serversFlow: Flow<List<VpnServer>> = dao.observeServers().map { list ->
        list.mapNotNull { entity -> runCatching { entity.toDomain() }.getOrNull() }
    }

    val subscriptionsFlow: Flow<List<SubscriptionSource>> = dao.observeSubscriptions().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun getServerById(id: String): VpnServer? =
        dao.getServerById(id)?.let { runCatching { it.toDomain() }.getOrNull() }

    suspend fun saveServer(server: VpnServer): ValidationResult {
        val validation = ServerConfigValidator.validate(server)
        if (!validation.isValid) return validation
        dao.upsertServer(server.toEntity())
        return validation
    }

    suspend fun toggleFavorite(serverId: String, favorite: Boolean) {
        dao.setFavorite(serverId, favorite)
    }

    suspend fun deleteServer(serverId: String) {
        dao.deleteServerById(serverId)
    }

    suspend fun probeServer(server: VpnServer): ProbeResult {
        val result = latencyProbe.probe(server)
        val availability = if (result.reachable) ServerAvailability.ONLINE else ServerAvailability.OFFLINE
        dao.updateProbeResult(
            id = server.id,
            availability = availability.name,
            latencyMs = result.latencyMs,
            checkedAt = System.currentTimeMillis(),
            lastError = if (result.reachable) null else result.detail
        )
        return result
    }

    suspend fun probeAllServers(): Map<String, ProbeResult> = coroutineScope {
        val entities = dao.getAllServersOnce()
        val servers = entities.mapNotNull { runCatching { it.toDomain() }.getOrNull() }
        servers.map { server ->
            async { server.id to probeServer(server) }
        }.awaitAll().toMap()
    }

    suspend fun addAndSyncSubscription(name: String, url: String, authToken: String): Result<Int> {
        val trimmedUrl = url.trim()
        if (!ServerConfigValidator.isValidSubscriptionUrl(trimmedUrl)) {
            return Result.failure(IllegalArgumentException("Only valid HTTPS subscription URLs are allowed."))
        }
        val subId = UUID.nameUUIDFromBytes(trimmedUrl.toByteArray(Charsets.UTF_8)).toString()
        val source = SubscriptionEntity(
            id = subId,
            name = name.trim().ifBlank { trimmedUrl.removePrefix("https://").substringBefore("/") },
            url = trimmedUrl,
            encryptedAuthToken = cipher.encrypt(authToken.trim()),
            lastSyncedAt = null,
            serverCount = 0,
            lastError = null
        )
        dao.upsertSubscription(source)
        return syncSubscription(source.toDomain())
    }

    suspend fun syncAllSubscriptions(): Result<Int> {
        val subs = dao.getAllSubscriptionsOnce().map { it.toDomain() }
        var totalSynced = 0
        var lastError: Throwable? = null
        for (sub in subs) {
            syncSubscription(sub)
                .onSuccess { totalSynced += it }
                .onFailure { lastError = it }
        }
        return if (lastError != null && totalSynced == 0) Result.failure(lastError!!)
        else Result.success(totalSynced)
    }

    suspend fun syncSubscription(source: SubscriptionSource): Result<Int> = runCatching {
        val fetchResult = subscriptionApiClient.fetchSubscription(source.url, source.authToken)
        val parsedServers = mutableListOf<VpnServer>()

        when (fetchResult) {
            is SubscriptionFetchResult.JsonManifest -> {
                for (dto in fetchResult.manifest.servers) {
                    val parsed = if (!dto.uri.isNullOrBlank()) {
                        ServerConfigParser.parse(dto.uri, source.id).getOrNull()?.copy(
                            name = dto.name.ifBlank { dto.host },
                            countryCode = dto.countryCode.orEmpty(),
                            city = dto.city.orEmpty()
                        )
                    } else if (!dto.rawConfig.isNullOrBlank()) {
                        ServerConfigParser.parse(dto.rawConfig, source.id).getOrNull()?.copy(
                            name = dto.name.ifBlank { dto.host },
                            countryCode = dto.countryCode.orEmpty(),
                            city = dto.city.orEmpty()
                        )
                    } else {
                        null
                    }
                    if (parsed != null && ServerConfigValidator.validate(parsed).isValid) {
                        parsedServers.add(parsed)
                    }
                }
            }

            is SubscriptionFetchResult.RawEntries -> {
                for (entry in fetchResult.entries) {
                    val parsed = ServerConfigParser.parse(entry, source.id).getOrNull()
                    if (parsed != null && ServerConfigValidator.validate(parsed).isValid) {
                        parsedServers.add(parsed)
                    }
                }
            }
        }

        dao.deleteServersBySubscription(source.id)
        if (parsedServers.isNotEmpty()) {
            dao.upsertServers(parsedServers.map { it.toEntity() })
        }

        dao.upsertSubscription(
            SubscriptionEntity(
                id = source.id,
                name = source.name,
                url = source.url,
                encryptedAuthToken = cipher.encrypt(source.authToken),
                lastSyncedAt = System.currentTimeMillis(),
                serverCount = parsedServers.size,
                lastError = null
            )
        )
        parsedServers.size
    }.onFailure { error ->
        dao.upsertSubscription(
            SubscriptionEntity(
                id = source.id,
                name = source.name,
                url = source.url,
                encryptedAuthToken = cipher.encrypt(source.authToken),
                lastSyncedAt = source.lastSyncedAt,
                serverCount = source.serverCount,
                lastError = error.message ?: "Sync failed"
            )
        )
    }

    suspend fun deleteSubscription(subscriptionId: String) {
        dao.deleteServersBySubscription(subscriptionId)
        dao.deleteSubscriptionById(subscriptionId)
    }

    private fun VpnServer.toEntity(): ServerEntity = ServerEntity(
        id = id,
        name = name,
        protocol = protocol.name,
        countryCode = countryCode,
        city = city,
        host = host,
        port = port,
        encryptedSecret = cipher.encrypt(secret),
        encryptedUsername = cipher.encrypt(username),
        cipherMethod = cipherMethod,
        transport = transport,
        tlsEnabled = tlsEnabled,
        sni = sni,
        pathOrService = pathOrService,
        realityPublicKey = realityPublicKey,
        realityShortId = realityShortId,
        encryptedRawConfig = cipher.encrypt(rawConfig),
        isFavorite = isFavorite,
        availability = availability.name,
        latencyMs = latencyMs,
        lastCheckedAt = lastCheckedAt,
        lastError = lastError,
        subscriptionId = subscriptionId,
        createdAt = createdAt
    )

    private fun ServerEntity.toDomain(): VpnServer = VpnServer(
        id = id,
        name = name,
        protocol = VpnProtocol.fromWireName(protocol) ?: VpnProtocol.VLESS,
        countryCode = countryCode,
        city = city,
        host = host,
        port = port,
        secret = cipher.decrypt(encryptedSecret),
        username = cipher.decrypt(encryptedUsername),
        cipherMethod = cipherMethod,
        transport = transport,
        tlsEnabled = tlsEnabled,
        sni = sni,
        pathOrService = pathOrService,
        realityPublicKey = realityPublicKey,
        realityShortId = realityShortId,
        rawConfig = cipher.decrypt(encryptedRawConfig),
        isFavorite = isFavorite,
        availability = ServerAvailability.entries.firstOrNull { it.name == availability }
            ?: ServerAvailability.UNKNOWN,
        latencyMs = latencyMs,
        lastCheckedAt = lastCheckedAt,
        lastError = lastError,
        subscriptionId = subscriptionId,
        createdAt = createdAt
    )

    private fun SubscriptionEntity.toDomain(): SubscriptionSource = SubscriptionSource(
        id = id,
        name = name,
        url = url,
        authToken = cipher.decrypt(encryptedAuthToken),
        lastSyncedAt = lastSyncedAt,
        serverCount = serverCount,
        lastError = lastError
    )
}
