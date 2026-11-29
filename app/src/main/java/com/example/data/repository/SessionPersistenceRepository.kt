package com.example.data.repository

import com.example.data.local.KitMitDao
import com.example.data.local.SessionPersistenceEntity
import com.example.data.model.ChatSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class PersistedSessionContext(
    val userId: String,
    val activeSessionId: String? = null,
    val activeSessionIndex: Int = -1,
    val selectedProviderId: String? = null,
    val controllerProviderId: String? = null,
    val executionMode: String = "IDEA_APIS",
    val activeModelContext: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

/**
 * Room-backed repository that persists the active chat index, session ID, and
 * current AI model context so conversations and routing context restore automatically on reload.
 */
class SessionPersistenceRepository(
    private val dao: KitMitDao
) {

    fun observePersistedContext(userId: String): Flow<PersistedSessionContext?> =
        dao.observeSessionPersistenceState(userId).map { entity -> entity?.toDomain() }

    suspend fun loadPersistedContext(userId: String): PersistedSessionContext? {
        return try {
            dao.getSessionPersistenceState(userId)?.toDomain()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveActiveChatContext(
        userId: String,
        activeSessionId: String?,
        activeSessionIndex: Int,
        selectedProviderId: String?,
        controllerProviderId: String?,
        executionMode: String,
        activeModelContext: String
    ): Result<Unit> {
        return try {
            dao.upsertSessionPersistenceState(
                SessionPersistenceEntity(
                    userId = userId,
                    activeSessionId = activeSessionId?.takeIf { it.isNotBlank() },
                    activeSessionIndex = activeSessionIndex,
                    selectedProviderId = selectedProviderId?.takeIf { it.isNotBlank() },
                    controllerProviderId = controllerProviderId?.takeIf { it.isNotBlank() },
                    executionMode = executionMode.ifBlank { "IDEA_APIS" },
                    activeModelContext = activeModelContext.take(2_000),
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveActiveSessionSelection(
        userId: String,
        sessionId: String?,
        chatIndex: Int
    ): Result<Unit> {
        return try {
            val existing = dao.getSessionPersistenceState(userId)
            val now = System.currentTimeMillis()
            dao.upsertSessionPersistenceState(
                SessionPersistenceEntity(
                    userId = userId,
                    activeSessionId = sessionId?.takeIf { it.isNotBlank() },
                    activeSessionIndex = chatIndex,
                    selectedProviderId = existing?.selectedProviderId,
                    controllerProviderId = existing?.controllerProviderId,
                    executionMode = existing?.executionMode ?: "IDEA_APIS",
                    activeModelContext = existing?.activeModelContext.orEmpty(),
                    updatedAtMillis = now
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveModelContext(
        userId: String,
        selectedProviderId: String?,
        controllerProviderId: String?,
        executionMode: String,
        activeModelContext: String
    ): Result<Unit> {
        return try {
            val existing = dao.getSessionPersistenceState(userId)
            val now = System.currentTimeMillis()
            dao.upsertSessionPersistenceState(
                SessionPersistenceEntity(
                    userId = userId,
                    activeSessionId = existing?.activeSessionId,
                    activeSessionIndex = existing?.activeSessionIndex ?: -1,
                    selectedProviderId = selectedProviderId?.takeIf { it.isNotBlank() },
                    controllerProviderId = controllerProviderId?.takeIf { it.isNotBlank() },
                    executionMode = executionMode.ifBlank { "IDEA_APIS" },
                    activeModelContext = activeModelContext.take(2_000),
                    updatedAtMillis = now
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun clearContext(userId: String): Result<Unit> {
        return try {
            dao.deleteSessionPersistenceState(userId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        /**
         * Resolves which chat session should be restored upon reload using the persisted
         * session ID first, then falling back to the persisted chat index if needed.
         */
        fun resolveRestoredSessionId(
            sessions: List<ChatSession>,
            persisted: PersistedSessionContext?
        ): String? {
            if (sessions.isEmpty() || persisted == null) return null
            val byId = persisted.activeSessionId?.takeIf { it.isNotBlank() }?.let { savedId ->
                sessions.firstOrNull { it.id == savedId }?.id
            }
            if (byId != null) return byId
            if (persisted.activeSessionIndex in sessions.indices) {
                return sessions[persisted.activeSessionIndex].id
            }
            return null
        }
    }
}

private fun SessionPersistenceEntity.toDomain(): PersistedSessionContext = PersistedSessionContext(
    userId = userId,
    activeSessionId = activeSessionId,
    activeSessionIndex = activeSessionIndex,
    selectedProviderId = selectedProviderId,
    controllerProviderId = controllerProviderId,
    executionMode = executionMode,
    activeModelContext = activeModelContext,
    updatedAtMillis = updatedAtMillis
)
