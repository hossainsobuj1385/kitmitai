package com.example.data.repository

import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.ProviderConfig
import kotlinx.coroutines.flow.Flow

interface KitMitRepository {
    fun observeProviders(userId: String): Flow<List<ProviderConfig>>
    fun observeSessions(userId: String): Flow<List<ChatSession>>
    fun observeMessages(userId: String, sessionId: String): Flow<List<ChatMessage>>
    suspend fun seedDefaultFreeProviderIfEmpty(userId: String): Result<Unit>
    suspend fun saveProvider(userId: String, provider: ProviderConfig): Result<Unit>
    suspend fun toggleProviderActive(userId: String, providerId: String, active: Boolean): Result<Unit>
    suspend fun swapProviderPriorities(userId: String, first: ProviderConfig, second: ProviderConfig): Result<Unit>
    suspend fun deleteProvider(userId: String, providerId: String): Result<Unit>
    suspend fun createSessionWithUserMessage(
        userId: String,
        promptText: String,
        localImagePath: String = ""
    ): Result<String>
    suspend fun appendMessageToSession(
        userId: String,
        sessionId: String,
        role: String,
        content: String,
        providerName: String = "",
        modelUsed: String = "",
        fallbackNote: String = "",
        localImagePath: String = ""
    ): Result<Unit>
    suspend fun deleteSession(userId: String, sessionId: String): Result<Unit>
}
