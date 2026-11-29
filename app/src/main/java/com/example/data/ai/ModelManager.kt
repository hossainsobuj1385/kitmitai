package com.example.data.ai

import com.example.data.local.KitMitDao
import com.example.data.local.ProviderHealthEntity
import com.example.data.model.ProviderConfig
import com.example.data.model.ProviderType
import com.example.data.repository.KitMitRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

data class ProviderHealthRecord(
    val providerId: String,
    val consecutiveFailures: Int = 0,
    val lastError: String? = null,
    val lastStatusCode: Int? = null,
    val cooldownUntilMillis: Long = 0L,
    val networkInterrupted: Boolean = false,
    val lastSuccessAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
) {
    fun isCoolingDown(nowMillis: Long = System.currentTimeMillis()): Boolean =
        cooldownUntilMillis > nowMillis
}

/**
 * Coordinates AI provider registration, priority assignment, healthy candidate ranking,
 * and connectivity-aware failure tracking persisted to Room so state is preserved
 * across internet interruptions and app reloads.
 */
class ModelManager(
    private val repository: KitMitRepository,
    private val dao: KitMitDao? = null
) {

    private val _healthState = MutableStateFlow<Map<String, ProviderHealthRecord>>(emptyMap())
    val healthState: StateFlow<Map<String, ProviderHealthRecord>> = _healthState.asStateFlow()

    suspend fun loadPersistedHealth() {
        val localDao = dao ?: return
        try {
            val loaded = localDao.getAllProviderHealth().associate { entity ->
                entity.providerId to entity.toDomain()
            }
            _healthState.value = loaded
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep existing in-memory health state if Room read fails
        }
    }

    fun nextAvailablePriority(existingProviders: List<ProviderConfig>): Long {
        val maxPriority = existingProviders.maxOfOrNull { it.priority } ?: 0L
        return (maxPriority + 1L).coerceIn(1L, MAX_PRIORITY)
    }

    fun validateProvider(
        provider: ProviderConfig,
        existingProviders: List<ProviderConfig> = emptyList()
    ): Result<ProviderConfig> {
        val cleanName = provider.name.trim().take(60)
        val cleanModel = provider.modelName.trim().take(120)
        val cleanType = ProviderType.fromRaw(provider.providerType)
        val cleanBaseUrl = if (cleanType == ProviderType.FIREBASE_AI) "" else provider.baseUrl.trim().take(300)
        val cleanApiKey = if (cleanType == ProviderType.FIREBASE_AI) "" else provider.apiKey.trim().take(300)

        if (cleanName.isEmpty()) {
            return Result.failure(IllegalArgumentException("Provider name is required."))
        }
        if (cleanModel.isEmpty()) {
            return Result.failure(IllegalArgumentException("Model name is required."))
        }
        if (cleanType != ProviderType.FIREBASE_AI &&
            !cleanBaseUrl.startsWith("http://") &&
            !cleanBaseUrl.startsWith("https://")
        ) {
            return Result.failure(IllegalArgumentException("Base URL must start with http:// or https://"))
        }

        val resolvedPriority = if (provider.id.isBlank() && provider.priority <= 0L) {
            nextAvailablePriority(existingProviders)
        } else {
            provider.priority.coerceIn(1L, MAX_PRIORITY)
        }

        return Result.success(
            provider.copy(
                name = cleanName,
                providerType = cleanType.name,
                baseUrl = cleanBaseUrl,
                apiKey = cleanApiKey,
                modelName = cleanModel,
                priority = resolvedPriority
            )
        )
    }

    suspend fun registerProvider(
        userId: String,
        provider: ProviderConfig,
        existingProviders: List<ProviderConfig> = emptyList()
    ): Result<ProviderConfig> {
        val validated = validateProvider(provider, existingProviders).getOrElse {
            return Result.failure(it)
        }
        return repository.saveProvider(userId, validated).map { validated }
    }

    suspend fun assignPriority(
        userId: String,
        provider: ProviderConfig,
        newPriority: Long
    ): Result<Unit> {
        val clamped = newPriority.coerceIn(1L, MAX_PRIORITY)
        return repository.saveProvider(userId, provider.copy(priority = clamped))
    }

    suspend fun reorderProvider(
        userId: String,
        providers: List<ProviderConfig>,
        index: Int,
        direction: Int
    ): Result<Unit> {
        val targetIndex = index + direction
        if (index !in providers.indices || targetIndex !in providers.indices) {
            return Result.failure(IllegalArgumentException("Invalid provider reorder index."))
        }
        return repository.swapProviderPriorities(userId, providers[index], providers[targetIndex])
    }

    suspend fun toggleProviderActive(
        userId: String,
        providerId: String,
        active: Boolean
    ): Result<Unit> = repository.toggleProviderActive(userId, providerId, active)

    suspend fun unregisterProvider(
        userId: String,
        providerId: String
    ): Result<Unit> {
        clearProviderHealth(providerId)
        return repository.deleteProvider(userId, providerId)
    }

    /**
     * Ranks candidate providers using priority, recent health, and cooldown windows.
     * Cooled-down providers stay at the end rather than being dropped so recovery works cleanly.
     */
    fun resolveOrderedCandidates(
        providers: List<ProviderConfig>,
        manualProviderId: String?,
        isFinalPromptMode: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): List<ProviderConfig> {
        val baseList = when {
            isFinalPromptMode -> {
                val cloud = providers.filter { it.resolvedType == ProviderType.FIREBASE_AI && it.active }
                cloud.ifEmpty { listOf(defaultCloudAiConfig()) }
            }

            manualProviderId != null -> {
                val chosen = providers.firstOrNull { it.id == manualProviderId } ?: return emptyList()
                return listOf(chosen)
            }

            else -> {
                providers.filter { it.active && it.resolvedType != ProviderType.FIREBASE_AI }
            }
        }

        val healthMap = _healthState.value
        return baseList.sortedWith(
            compareBy<ProviderConfig>(
                { provider ->
                    val health = healthMap[provider.id]
                    if (health != null && health.isCoolingDown(nowMillis) && !health.networkInterrupted) 1 else 0
                },
                { it.priority },
                { healthMap[it.id]?.consecutiveFailures ?: 0 },
                { it.name.lowercase() }
            )
        )
    }

    /**
     * Ranks all active providers for Controller-guided multi-step execution.
     */
    fun resolveActiveWorkers(
        providers: List<ProviderConfig>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<ProviderConfig> {
        val active = providers.filter { it.active }.ifEmpty { listOf(defaultCloudAiConfig()) }
        val healthMap = _healthState.value
        return active.sortedWith(
            compareBy<ProviderConfig>(
                { provider ->
                    val health = healthMap[provider.id]
                    if (health != null && health.isCoolingDown(nowMillis) && !health.networkInterrupted) 1 else 0
                },
                { it.priority },
                { healthMap[it.id]?.consecutiveFailures ?: 0 },
                { it.name.lowercase() }
            )
        )
    }

    suspend fun recordSuccess(providerId: String, nowMillis: Long = System.currentTimeMillis()) {
        if (providerId.isBlank()) return
        val updated = ProviderHealthRecord(
            providerId = providerId,
            consecutiveFailures = 0,
            lastError = null,
            lastStatusCode = null,
            cooldownUntilMillis = 0L,
            networkInterrupted = false,
            lastSuccessAtMillis = nowMillis,
            updatedAtMillis = nowMillis
        )
        _healthState.value = _healthState.value + (providerId to updated)
        persistHealth(updated)
    }

    suspend fun recordFailure(
        providerId: String,
        statusCode: Int? = null,
        error: Throwable? = null,
        errorMessage: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (providerId.isBlank()) return
        val previous = _healthState.value[providerId]
        val connectivityLoss = isConnectivityInterruption(error, statusCode, errorMessage)

        val updated = if (connectivityLoss) {
            // Preserve priority and avoid blacklisting providers when device internet drops
            ProviderHealthRecord(
                providerId = providerId,
                consecutiveFailures = previous?.consecutiveFailures ?: 0,
                lastError = errorMessage.ifBlank { error?.localizedMessage ?: "Internet interrupted" }.take(180),
                lastStatusCode = statusCode,
                cooldownUntilMillis = previous?.cooldownUntilMillis ?: 0L,
                networkInterrupted = true,
                lastSuccessAtMillis = previous?.lastSuccessAtMillis ?: 0L,
                updatedAtMillis = nowMillis
            )
        } else {
            val failures = (previous?.consecutiveFailures ?: 0) + 1
            val cooldownMs = computeCooldownMillis(statusCode, failures)
            ProviderHealthRecord(
                providerId = providerId,
                consecutiveFailures = failures,
                lastError = errorMessage.ifBlank { error?.localizedMessage ?: "Provider error" }.take(180),
                lastStatusCode = statusCode,
                cooldownUntilMillis = nowMillis + cooldownMs,
                networkInterrupted = false,
                lastSuccessAtMillis = previous?.lastSuccessAtMillis ?: 0L,
                updatedAtMillis = nowMillis
            )
        }

        _healthState.value = _healthState.value + (providerId to updated)
        persistHealth(updated)
    }

    suspend fun onConnectivityRestored(nowMillis: Long = System.currentTimeMillis()) {
        val current = _healthState.value
        if (current.isNotEmpty()) {
            val refreshed = current.mapValues { (_, record) ->
                if (record.networkInterrupted) {
                    record.copy(
                        networkInterrupted = false,
                        cooldownUntilMillis = if (record.lastStatusCode == null) 0L else record.cooldownUntilMillis,
                        updatedAtMillis = nowMillis
                    )
                } else {
                    record
                }
            }
            _healthState.value = refreshed
        }
        try {
            dao?.clearNetworkInterruptions(nowMillis)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    suspend fun clearProviderHealth(providerId: String) {
        if (providerId.isBlank()) return
        _healthState.value = _healthState.value - providerId
        try {
            dao?.deleteProviderHealth(providerId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private suspend fun persistHealth(record: ProviderHealthRecord) {
        val localDao = dao ?: return
        try {
            localDao.upsertProviderHealth(
                ProviderHealthEntity(
                    providerId = record.providerId,
                    consecutiveFailures = record.consecutiveFailures,
                    lastError = record.lastError,
                    lastStatusCode = record.lastStatusCode,
                    cooldownUntilMillis = record.cooldownUntilMillis,
                    networkInterrupted = record.networkInterrupted,
                    lastSuccessAtMillis = record.lastSuccessAtMillis,
                    updatedAtMillis = record.updatedAtMillis
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun computeCooldownMillis(statusCode: Int?, consecutiveFailures: Int): Long {
        val base = when (statusCode) {
            429 -> 45_000L
            401, 403 -> 120_000L
            else -> 20_000L
        }
        val multiplier = 1L shl (consecutiveFailures - 1).coerceIn(0, 3)
        return (base * multiplier).coerceAtMost(300_000L)
    }

    companion object {
        const val MAX_PRIORITY = 1000L

        fun defaultCloudAiConfig(): ProviderConfig = ProviderConfig(
            id = "builtin_cloud_ai",
            name = "KitMit Cloud AI",
            providerType = ProviderType.FIREBASE_AI.name,
            modelName = "gemini-3.8-flash",
            priority = 1L,
            active = true
        )

        fun isConnectivityInterruption(
            error: Throwable?,
            statusCode: Int? = null,
            message: String = ""
        ): Boolean {
            if (statusCode != null && statusCode in 200..599) {
                return false
            }
            val chain = generateSequence(error) { it.cause }.toList()
            if (chain.any {
                    it is UnknownHostException ||
                        it is ConnectException ||
                        it is SocketException ||
                        it is SocketTimeoutException ||
                        it is InterruptedIOException ||
                        (it is IOException && it !is ProviderIoMarker)
                }
            ) {
                return true
            }
            val lower = (message + " " + (error?.message ?: "")).lowercase()
            return lower.contains("unable to resolve host") ||
                lower.contains("failed to connect") ||
                lower.contains("network is unreachable") ||
                lower.contains("connection reset") ||
                lower.contains("timeout") ||
                lower.contains("offline")
        }
    }
}

private interface ProviderIoMarker

private fun ProviderHealthEntity.toDomain(): ProviderHealthRecord = ProviderHealthRecord(
    providerId = providerId,
    consecutiveFailures = consecutiveFailures,
    lastError = lastError,
    lastStatusCode = lastStatusCode,
    cooldownUntilMillis = cooldownUntilMillis,
    networkInterrupted = networkInterrupted,
    lastSuccessAtMillis = lastSuccessAtMillis,
    updatedAtMillis = updatedAtMillis
)
