package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.ProviderConfig
import com.google.firebase.Timestamp
import java.util.Date

@Entity(tableName = "providers")
data class LocalProviderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val providerType: String,
    val baseUrl: String,
    val apiKey: String,
    val modelName: String,
    val priority: Long,
    val active: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun toDomain(): ProviderConfig = ProviderConfig(
        id = id,
        userId = "local",
        name = name,
        providerType = providerType,
        baseUrl = baseUrl,
        apiKey = apiKey,
        modelName = modelName,
        priority = priority,
        active = active,
        createdAt = Timestamp(Date(createdAtMillis)),
        updatedAt = Timestamp(Date(updatedAtMillis))
    )
}

@Entity(tableName = "sessions")
data class LocalSessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val lastMessagePreview: String,
    val lastModelUsed: String,
    val messageCount: Long,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun toDomain(): ChatSession = ChatSession(
        id = id,
        userId = "local",
        title = title,
        lastMessagePreview = lastMessagePreview,
        lastModelUsed = lastModelUsed,
        messageCount = messageCount,
        createdAt = Timestamp(Date(createdAtMillis)),
        updatedAt = Timestamp(Date(updatedAtMillis))
    )
}

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = LocalSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"])]
)
data class LocalMessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val role: String,
    val content: String,
    val providerName: String,
    val modelUsed: String,
    val fallbackNote: String,
    val createdAtMillis: Long,
    val localImagePath: String = ""
) {
    fun toDomain(): ChatMessage = ChatMessage(
        id = id,
        userId = "local",
        sessionId = sessionId,
        role = role,
        content = content,
        providerName = providerName,
        modelUsed = modelUsed,
        fallbackNote = fallbackNote,
        localImagePath = localImagePath,
        createdAt = Timestamp(Date(createdAtMillis))
    )
}

@Entity(tableName = "session_persistence_state")
data class SessionPersistenceEntity(
    @PrimaryKey val userId: String,
    val activeSessionId: String?,
    val activeSessionIndex: Int,
    val selectedProviderId: String?,
    val controllerProviderId: String?,
    val executionMode: String,
    val activeModelContext: String,
    val updatedAtMillis: Long
)

@Entity(tableName = "provider_health")
data class ProviderHealthEntity(
    @PrimaryKey val providerId: String,
    val consecutiveFailures: Int,
    val lastError: String?,
    val lastStatusCode: Int?,
    val cooldownUntilMillis: Long,
    val networkInterrupted: Boolean,
    val lastSuccessAtMillis: Long,
    val updatedAtMillis: Long
)

