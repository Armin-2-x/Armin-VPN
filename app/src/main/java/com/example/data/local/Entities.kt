package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "vpn_servers")
data class ServerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val protocol: String,
    val countryCode: String,
    val city: String,
    val host: String,
    val port: Int,
    val encryptedSecret: String,
    val encryptedUsername: String,
    val cipherMethod: String,
    val transport: String,
    val tlsEnabled: Boolean,
    val sni: String,
    val pathOrService: String,
    val realityPublicKey: String,
    val realityShortId: String,
    val encryptedRawConfig: String,
    val isFavorite: Boolean,
    val availability: String,
    val latencyMs: Int?,
    val lastCheckedAt: Long?,
    val lastError: String?,
    val subscriptionId: String?,
    val createdAt: Long
)

@Entity(tableName = "vpn_subscriptions")
data class SubscriptionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val url: String,
    val encryptedAuthToken: String,
    val lastSyncedAt: Long?,
    val serverCount: Int,
    val lastError: String?
)
