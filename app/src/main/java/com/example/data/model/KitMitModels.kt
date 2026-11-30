package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ProviderType(val label: String) {
    FIREBASE_AI("Cloud AI (Final Prompt)"),
    OPENAI_COMPATIBLE("OpenAI / ChatGPT API"),
    GEMINI_REST("Gemini Account Key");

    companion object {
        fun fromRaw(raw: String): ProviderType =
            entries.firstOrNull { it.name == raw } ?: OPENAI_COMPATIBLE
    }
}

@Keep
@IgnoreExtraProperties
data class ProviderConfig(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val providerType: String = ProviderType.OPENAI_COMPATIBLE.name,
    val baseUrl: String = "",
    val apiKey: String = "",
    val modelName: String = "",
    val priority: Long = 1L,
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val resolvedType: ProviderType
        get() = ProviderType.fromRaw(providerType)
}

@Keep
@IgnoreExtraProperties
data class ChatSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "New Chat",
    val lastMessagePreview: String = "",
    val lastModelUsed: String = "",
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sessionId: String = "",
    val role: String = "user",
    val content: String = "",
    val providerName: String = "",
    val modelUsed: String = "",
    val fallbackNote: String = "",
    @get:Exclude val localImagePath: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

enum class ConnectionStatus(val label: String) {
    UNTESTED("Untested"),
    TESTING("Testing…"),
    CONNECTED("Connected"),
    FAILED("Failed")
}

data class ProviderConnectionState(
    val status: ConnectionStatus = ConnectionStatus.UNTESTED,
    val message: String = "",
    val activeModel: String = "",
    val discoveredModels: List<String> = emptyList(),
    val statusCode: Int? = null,
    val lastTestedAtMillis: Long = 0L
)

data class FreeProviderPreset(
    val title: String,
    val badge: String,
    val providerName: String,
    val providerType: ProviderType,
    val baseUrl: String,
    val modelName: String,
    val freeTierNote: String
)

object FreeProviderPresets {
    val all = listOf(
        FreeProviderPreset(
            title = "Gemini",
            badge = "FREE KEY",
            providerName = "Gemini",
            providerType = ProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
            modelName = "",
            freeTierNote = "Official Gemini OpenAI-compatible endpoint. Enter your Gemini API key from aistudio.google.com/apikey — model is auto-detected."
        ),
        FreeProviderPreset(
            title = "Gemini (Native REST)",
            badge = "MULTI-SLOT",
            providerName = "Gemini Native",
            providerType = ProviderType.GEMINI_REST,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            modelName = "",
            freeTierNote = "Add multiple Gemini slots using separate keys for automatic quota rotation."
        ),
        FreeProviderPreset(
            title = "ChatGPT (OpenAI)",
            badge = "API KEY",
            providerName = "ChatGPT",
            providerType = ProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://api.openai.com/v1",
            modelName = "",
            freeTierNote = "Use your OpenAI API key from platform.openai.com — model is selected automatically."
        ),
        FreeProviderPreset(
            title = "Groq (Free Tier)",
            badge = "FREE API KEY",
            providerName = "Groq",
            providerType = ProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://api.groq.com/openai/v1",
            modelName = "",
            freeTierNote = "100% free fast API key from console.groq.com. Model is auto-discovered."
        ),
        FreeProviderPreset(
            title = "OpenRouter (:free)",
            badge = "FREE MODELS",
            providerName = "OpenRouter",
            providerType = ProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://openrouter.ai/api/v1",
            modelName = "",
            freeTierNote = "Use any :free model on openrouter.ai/keys without adding credit."
        ),
        FreeProviderPreset(
            title = "Mistral (Free Tier)",
            badge = "FREE API KEY",
            providerName = "Mistral",
            providerType = ProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://api.mistral.ai/v1",
            modelName = "",
            freeTierNote = "Free experiment tier API key from console.mistral.ai."
        ),
        FreeProviderPreset(
            title = "Claude (Anthropic)",
            badge = "NATIVE API",
            providerName = "Claude",
            providerType = ProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://api.anthropic.com/v1",
            modelName = "",
            freeTierNote = "Automatically adapts to Anthropic's native Messages API."
        ),
        FreeProviderPreset(
            title = "HuggingFace Free",
            badge = "FREE TOKEN",
            providerName = "HuggingFace",
            providerType = ProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://router.huggingface.co/v1",
            modelName = "",
            freeTierNote = "Free read token from huggingface.co/settings/tokens."
        ),
        FreeProviderPreset(
            title = "KitMit Cloud AI",
            badge = "FINAL PROMPT",
            providerName = "KitMit Cloud AI",
            providerType = ProviderType.FIREBASE_AI,
            baseUrl = "",
            modelName = "gemini-3.8-flash",
            freeTierNote = "Built-in Cloud AI reserved for your Final Prompt step (no API key needed)."
        )
    )
}
