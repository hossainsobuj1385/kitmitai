package com.example.data.repository

import com.example.data.ai.ApiCompatibilityEngine
import com.example.data.ai.ModelManager
import com.example.data.ai.ProviderCredentialVault
import com.example.data.local.KitMitDao
import com.example.data.local.LocalMessageEntity
import com.example.data.local.LocalProviderEntity
import com.example.data.local.LocalSessionEntity
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.ProviderConfig
import com.example.data.model.ProviderType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class LocalRoomRepository(
    private val dao: KitMitDao,
    private val credentialVault: ProviderCredentialVault? = null
) : KitMitRepository {

    override fun observeProviders(userId: String): Flow<List<ProviderConfig>> =
        dao.observeProviders().map { list ->
            list.map { entity ->
                val domain = entity.toDomain()
                val resolvedKey = credentialVault?.getKey(domain.id, domain.apiKey) ?: domain.apiKey
                if (resolvedKey != domain.apiKey) domain.copy(apiKey = resolvedKey) else domain
            }
        }

    override fun observeSessions(userId: String): Flow<List<ChatSession>> =
        dao.observeSessions().map { list -> list.map { it.toDomain() } }

    override fun observeMessages(userId: String, sessionId: String): Flow<List<ChatMessage>> =
        dao.observeMessages(sessionId).map { list -> list.map { it.toDomain() } }

    override suspend fun seedDefaultFreeProviderIfEmpty(userId: String): Result<Unit> {
        return try {
            if (dao.getProviderCount() == 0) {
                val now = System.currentTimeMillis()
                dao.upsertProvider(
                    LocalProviderEntity(
                        id = "kitmit_free_gemini",
                        name = "KitMit Free Gemini",
                        providerType = ProviderType.FIREBASE_AI.name,
                        baseUrl = "",
                        apiKey = "",
                        modelName = "gemini-3.8-flash",
                        priority = 1L,
                        active = true,
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun saveProvider(userId: String, provider: ProviderConfig): Result<Unit> {
        return try {
            val cleanName = provider.name.trim().take(60)
            val cleanType = ProviderType.fromRaw(provider.providerType).name
            val cleanBaseUrl = if (cleanType == ProviderType.FIREBASE_AI.name) {
                ""
            } else {
                ApiCompatibilityEngine.normalizeBaseUrl(provider.baseUrl).take(300)
            }
            val cleanApiKey = if (cleanType == ProviderType.FIREBASE_AI.name) {
                ""
            } else {
                provider.apiKey.trim().take(300)
            }
            val cleanModel = provider.modelName.trim().take(120).ifBlank {
                if (cleanType == ProviderType.FIREBASE_AI.name) "gemini-3.8-flash" else ModelManager.AUTO_MODEL_MARKER
            }
            val cleanPriority = provider.priority.coerceIn(1L, 1000L)

            require(cleanName.isNotEmpty()) { "Provider name is required." }
            if (cleanType != ProviderType.FIREBASE_AI.name) {
                require(ApiCompatibilityEngine.isValidHttpUrl(cleanBaseUrl)) {
                    "Base URL must start with http:// or https://"
                }
            }

            val now = System.currentTimeMillis()
            val isNew = provider.id.isBlank()

            val existingCreatedAt = if (!isNew) {
                dao.getProviderById(provider.id)?.createdAtMillis ?: now
            } else {
                now
            }

            val id = if (isNew) UUID.randomUUID().toString() else provider.id
            if (cleanApiKey.isNotBlank()) {
                credentialVault?.saveKey(id, cleanApiKey)
            } else {
                credentialVault?.deleteKey(id)
            }
            // Store key in vault separately when available, keeping Room empty of raw key if vault is active
            val dbStoredKey = if (credentialVault != null && cleanApiKey.isNotBlank()) "" else cleanApiKey

            dao.upsertProvider(
                LocalProviderEntity(
                    id = id,
                    name = cleanName,
                    providerType = cleanType,
                    baseUrl = cleanBaseUrl,
                    apiKey = dbStoredKey,
                    modelName = cleanModel,
                    priority = cleanPriority,
                    active = provider.active,
                    createdAtMillis = existingCreatedAt,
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

    override suspend fun toggleProviderActive(
        userId: String,
        providerId: String,
        active: Boolean
    ): Result<Unit> {
        return try {
            dao.updateProviderActive(providerId, active, System.currentTimeMillis())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun swapProviderPriorities(
        userId: String,
        first: ProviderConfig,
        second: ProviderConfig
    ): Result<Unit> {
        return try {
            dao.swapPriorities(
                firstId = first.id,
                firstNewPriority = second.priority.coerceIn(1L, 1000L),
                secondId = second.id,
                secondNewPriority = first.priority.coerceIn(1L, 1000L),
                nowMillis = System.currentTimeMillis()
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteProvider(userId: String, providerId: String): Result<Unit> {
        return try {
            credentialVault?.deleteKey(providerId)
            dao.deleteProviderById(providerId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun createSessionWithUserMessage(
        userId: String,
        promptText: String,
        localImagePath: String
    ): Result<String> {
        return try {
            val cleanPrompt = promptText.trim().take(100_000)
            require(cleanPrompt.isNotEmpty() || localImagePath.isNotBlank()) {
                "Prompt or image cannot be empty."
            }
            val effectiveText = cleanPrompt.ifEmpty { "Analyze this image." }
            val sessionId = UUID.randomUUID().toString()
            val messageId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val title = effectiveText.lineSequence().firstOrNull().orEmpty()
                .trim()
                .ifEmpty { "Image Chat" }
                .take(60)
            val preview = effectiveText.replace('\n', ' ').take(200)

            dao.createSessionWithFirstMessage(
                session = LocalSessionEntity(
                    id = sessionId,
                    title = title,
                    lastMessagePreview = preview,
                    lastModelUsed = "",
                    messageCount = 1L,
                    createdAtMillis = now,
                    updatedAtMillis = now
                ),
                firstMessage = LocalMessageEntity(
                    id = messageId,
                    sessionId = sessionId,
                    role = "user",
                    content = effectiveText,
                    providerName = "",
                    modelUsed = "",
                    fallbackNote = "",
                    createdAtMillis = now,
                    localImagePath = localImagePath.take(500)
                )
            )
            Result.success(sessionId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun appendMessageToSession(
        userId: String,
        sessionId: String,
        role: String,
        content: String,
        providerName: String,
        modelUsed: String,
        fallbackNote: String,
        localImagePath: String
    ): Result<Unit> {
        return try {
            val cleanContent = content.trim().take(100_000)
            require(cleanContent.isNotEmpty() || localImagePath.isNotBlank()) {
                "Message content cannot be empty."
            }
            val effectiveText = cleanContent.ifEmpty { "Analyze this image." }
            val now = System.currentTimeMillis()
            val preview = effectiveText.replace('\n', ' ').take(200)

            dao.appendMessageAndUpdateSession(
                message = LocalMessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = role,
                    content = effectiveText,
                    providerName = providerName.take(60),
                    modelUsed = modelUsed.take(120),
                    fallbackNote = fallbackNote.take(300),
                    createdAtMillis = now,
                    localImagePath = localImagePath.take(500)
                ),
                preview = preview,
                modelUsed = modelUsed.take(120),
                nowMillis = now
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteSession(userId: String, sessionId: String): Result<Unit> {
        return try {
            dao.deleteSessionById(sessionId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
