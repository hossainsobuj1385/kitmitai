package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface KitMitDao {

    @Query("SELECT * FROM providers ORDER BY priority ASC, name COLLATE NOCASE ASC")
    fun observeProviders(): Flow<List<LocalProviderEntity>>

    @Query("SELECT COUNT(*) FROM providers")
    suspend fun getProviderCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProvider(provider: LocalProviderEntity)

    @Query("SELECT * FROM providers WHERE id = :providerId LIMIT 1")
    suspend fun getProviderById(providerId: String): LocalProviderEntity?

    @Query("UPDATE providers SET active = :active, updatedAtMillis = :updatedAtMillis WHERE id = :providerId")
    suspend fun updateProviderActive(providerId: String, active: Boolean, updatedAtMillis: Long)

    @Query("UPDATE providers SET priority = :priority, updatedAtMillis = :updatedAtMillis WHERE id = :providerId")
    suspend fun updateProviderPriority(providerId: String, priority: Long, updatedAtMillis: Long)

    @Query("DELETE FROM providers WHERE id = :providerId")
    suspend fun deleteProviderById(providerId: String)

    @Transaction
    suspend fun swapPriorities(
        firstId: String,
        firstNewPriority: Long,
        secondId: String,
        secondNewPriority: Long,
        nowMillis: Long
    ) {
        updateProviderPriority(firstId, firstNewPriority, nowMillis)
        updateProviderPriority(secondId, secondNewPriority, nowMillis)
    }

    @Query("SELECT * FROM sessions ORDER BY updatedAtMillis DESC")
    fun observeSessions(): Flow<List<LocalSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: LocalSessionEntity)

    @Query(
        "UPDATE sessions SET lastMessagePreview = :preview, " +
            "lastModelUsed = CASE WHEN :modelUsed != '' THEN :modelUsed ELSE lastModelUsed END, " +
            "messageCount = messageCount + 1, updatedAtMillis = :updatedAtMillis WHERE id = :sessionId"
    )
    suspend fun updateSessionOnNewMessage(
        sessionId: String,
        preview: String,
        modelUsed: String,
        updatedAtMillis: Long
    )

    @Query("DELETE FROM sessions WHERE id = :sessionId")
    suspend fun deleteSessionById(sessionId: String)

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY createdAtMillis ASC")
    fun observeMessages(sessionId: String): Flow<List<LocalMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: LocalMessageEntity)

    @Transaction
    suspend fun createSessionWithFirstMessage(
        session: LocalSessionEntity,
        firstMessage: LocalMessageEntity
    ) {
        insertSession(session)
        insertMessage(firstMessage)
    }

    @Transaction
    suspend fun appendMessageAndUpdateSession(
        message: LocalMessageEntity,
        preview: String,
        modelUsed: String,
        nowMillis: Long
    ) {
        insertMessage(message)
        updateSessionOnNewMessage(message.sessionId, preview, modelUsed, nowMillis)
    }

    @Query("SELECT * FROM session_persistence_state WHERE userId = :userId LIMIT 1")
    fun observeSessionPersistenceState(userId: String): Flow<SessionPersistenceEntity?>

    @Query("SELECT * FROM session_persistence_state WHERE userId = :userId LIMIT 1")
    suspend fun getSessionPersistenceState(userId: String): SessionPersistenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSessionPersistenceState(state: SessionPersistenceEntity)

    @Query("DELETE FROM session_persistence_state WHERE userId = :userId")
    suspend fun deleteSessionPersistenceState(userId: String)

    @Query("SELECT * FROM provider_health")
    fun observeAllProviderHealth(): Flow<List<ProviderHealthEntity>>

    @Query("SELECT * FROM provider_health")
    suspend fun getAllProviderHealth(): List<ProviderHealthEntity>

    @Query("SELECT * FROM provider_health WHERE providerId = :providerId LIMIT 1")
    suspend fun getProviderHealth(providerId: String): ProviderHealthEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProviderHealth(health: ProviderHealthEntity)

    @Query(
        "UPDATE provider_health SET networkInterrupted = 0, " +
            "cooldownUntilMillis = CASE WHEN lastStatusCode IS NULL THEN 0 ELSE cooldownUntilMillis END, " +
            "updatedAtMillis = :nowMillis WHERE networkInterrupted = 1"
    )
    suspend fun clearNetworkInterruptions(nowMillis: Long)

    @Query("DELETE FROM provider_health WHERE providerId = :providerId")
    suspend fun deleteProviderHealth(providerId: String)
}
