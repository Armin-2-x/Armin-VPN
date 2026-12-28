package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ArminVpnDao {

    @Query("SELECT * FROM vpn_servers ORDER BY isFavorite DESC, CASE WHEN latencyMs IS NULL THEN 1 ELSE 0 END, latencyMs ASC, name ASC")
    fun observeServers(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM vpn_servers WHERE id = :id LIMIT 1")
    suspend fun getServerById(id: String): ServerEntity?

    @Query("SELECT * FROM vpn_servers")
    suspend fun getAllServersOnce(): List<ServerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertServer(entity: ServerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertServers(entities: List<ServerEntity>)

    @Query("UPDATE vpn_servers SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE vpn_servers SET availability = :availability, latencyMs = :latencyMs, lastCheckedAt = :checkedAt, lastError = :lastError WHERE id = :id")
    suspend fun updateProbeResult(
        id: String,
        availability: String,
        latencyMs: Int?,
        checkedAt: Long,
        lastError: String?
    )

    @Query("DELETE FROM vpn_servers WHERE id = :id")
    suspend fun deleteServerById(id: String)

    @Query("DELETE FROM vpn_servers WHERE subscriptionId = :subscriptionId")
    suspend fun deleteServersBySubscription(subscriptionId: String)

    @Query("SELECT * FROM vpn_subscriptions ORDER BY name ASC")
    fun observeSubscriptions(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM vpn_subscriptions")
    suspend fun getAllSubscriptionsOnce(): List<SubscriptionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubscription(entity: SubscriptionEntity)

    @Query("DELETE FROM vpn_subscriptions WHERE id = :id")
    suspend fun deleteSubscriptionById(id: String)
}
