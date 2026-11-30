package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.firebase.OperationType
import com.example.data.firebase.handleFirestoreError
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.ProviderConfig
import com.example.data.model.ProviderType
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class FirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : KitMitRepository {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    override fun observeProviders(userId: String): Flow<List<ProviderConfig>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch." }
        val path = "users/$uid/providers"
        emitAll(
            db.collection("users").document(uid).collection("providers")
                .orderBy("priority", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ProviderConfig::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(compareBy<ProviderConfig> { it.priority }.thenBy { it.name.lowercase() })
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override fun observeSessions(userId: String): Flow<List<ChatSession>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch." }
        val path = "users/$uid/sessions"
        emitAll(
            db.collection("users").document(uid).collection("sessions")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatSession::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override fun observeMessages(userId: String, sessionId: String): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch." }
        require(sessionId.isNotBlank()) { "Session ID must not be blank." }
        val path = "users/$uid/sessions/$sessionId/messages"
        emitAll(
            db.collection("users").document(uid)
                .collection("sessions").document(sessionId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override suspend fun seedDefaultFreeProviderIfEmpty(userId: String): Result<Unit> {
        val path = "users/$userId/providers"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            val collectionRef = db.collection("users").document(uid).collection("providers")
            val existing = collectionRef.limit(1).get().await()
            if (existing.isEmpty) {
                val docRef = collectionRef.document("kitmit_free_gemini")
                val payload = mapOf(
                    "userId" to uid,
                    "name" to "KitMit Free Gemini",
                    "providerType" to ProviderType.FIREBASE_AI.name,
                    "baseUrl" to "",
                    "apiKey" to "",
                    "modelName" to "gemini-3.8-flash",
                    "priority" to 1L,
                    "active" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    override suspend fun saveProvider(userId: String, provider: ProviderConfig): Result<Unit> {
        var docPath = "users/$userId/providers"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }

            val cleanName = provider.name.trim().take(60)
            val cleanType = ProviderType.fromRaw(provider.providerType).name
            val cleanBaseUrl = if (cleanType == ProviderType.FIREBASE_AI.name) {
                ""
            } else {
                com.example.data.ai.ApiCompatibilityEngine.normalizeBaseUrl(provider.baseUrl).take(300)
            }
            val cleanApiKey = if (cleanType == ProviderType.FIREBASE_AI.name) {
                ""
            } else {
                provider.apiKey.trim().take(300)
            }
            val cleanModel = provider.modelName.trim().take(120).ifBlank {
                if (cleanType == ProviderType.FIREBASE_AI.name) "gemini-3.8-flash" else com.example.data.ai.ModelManager.AUTO_MODEL_MARKER
            }
            val cleanPriority = provider.priority.coerceIn(1L, 1000L)

            require(cleanName.isNotEmpty()) { "Provider name is required." }
            if (cleanType != ProviderType.FIREBASE_AI.name) {
                require(com.example.data.ai.ApiCompatibilityEngine.isValidHttpUrl(cleanBaseUrl)) {
                    "Base URL must start with http:// or https://"
                }
            }

            val collectionRef = db.collection("users").document(uid).collection("providers")

            if (provider.id.isBlank()) {
                val docRef = collectionRef.document()
                docPath = docRef.path
                val payload = mapOf(
                    "userId" to uid,
                    "name" to cleanName,
                    "providerType" to cleanType,
                    "baseUrl" to cleanBaseUrl,
                    "apiKey" to cleanApiKey,
                    "modelName" to cleanModel,
                    "priority" to cleanPriority,
                    "active" to provider.active,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                val docRef = collectionRef.document(provider.id)
                docPath = docRef.path
                val existingDoc = docRef.get().await()
                if (!existingDoc.exists()) {
                    val payload = mapOf(
                        "userId" to uid,
                        "name" to cleanName,
                        "providerType" to cleanType,
                        "baseUrl" to cleanBaseUrl,
                        "apiKey" to cleanApiKey,
                        "modelName" to cleanModel,
                        "priority" to cleanPriority,
                        "active" to provider.active,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    docRef.set(payload).await()
                } else {
                    docRef.update(
                        mapOf(
                            "name" to cleanName,
                            "providerType" to cleanType,
                            "baseUrl" to cleanBaseUrl,
                            "apiKey" to cleanApiKey,
                            "modelName" to cleanModel,
                            "priority" to cleanPriority,
                            "active" to provider.active,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun toggleProviderActive(userId: String, providerId: String, active: Boolean): Result<Unit> {
        val docPath = "users/$userId/providers/$providerId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            require(providerId.isNotBlank()) { "Provider ID cannot be blank." }
            db.collection("users").document(uid)
                .collection("providers").document(providerId)
                .update(
                    mapOf(
                        "active" to active,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun swapProviderPriorities(
        userId: String,
        first: ProviderConfig,
        second: ProviderConfig
    ): Result<Unit> {
        val path = "users/$userId/providers"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            val collectionRef = db.collection("users").document(uid).collection("providers")
            val firstPriority = second.priority.coerceIn(1L, 1000L)
            val secondPriority = first.priority.coerceIn(1L, 1000L)
            val batch = db.batch()
            batch.update(
                collectionRef.document(first.id),
                mapOf("priority" to firstPriority, "updatedAt" to FieldValue.serverTimestamp())
            )
            batch.update(
                collectionRef.document(second.id),
                mapOf("priority" to secondPriority, "updatedAt" to FieldValue.serverTimestamp())
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteProvider(userId: String, providerId: String): Result<Unit> {
        val docPath = "users/$userId/providers/$providerId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            require(providerId.isNotBlank()) { "Provider ID cannot be blank." }
            db.collection("users").document(uid)
                .collection("providers").document(providerId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun createSessionWithUserMessage(
        userId: String,
        promptText: String,
        localImagePath: String
    ): Result<String> {
        var path = "users/$userId/sessions"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            val cleanPrompt = promptText.trim().take(100_000).ifEmpty {
                if (localImagePath.isNotBlank()) "Analyze this image." else ""
            }
            require(cleanPrompt.isNotEmpty()) { "Prompt cannot be empty." }

            val title = cleanPrompt.lineSequence().firstOrNull().orEmpty()
                .trim()
                .ifEmpty { "New Chat" }
                .take(60)
            val preview = cleanPrompt.replace('\n', ' ').take(200)

            val sessionRef = db.collection("users").document(uid).collection("sessions").document()
            val messageRef = sessionRef.collection("messages").document()
            path = sessionRef.path

            val batch = db.batch()
            batch.set(
                sessionRef,
                mapOf(
                    "userId" to uid,
                    "title" to title,
                    "lastMessagePreview" to preview,
                    "lastModelUsed" to "",
                    "messageCount" to 1L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                messageRef,
                mapOf(
                    "userId" to uid,
                    "sessionId" to sessionRef.id,
                    "role" to "user",
                    "content" to cleanPrompt,
                    "providerName" to "",
                    "modelUsed" to "",
                    "fallbackNote" to "",
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(sessionRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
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
        val path = "users/$userId/sessions/$sessionId/messages"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            require(sessionId.isNotBlank()) { "Session ID cannot be blank." }
            val cleanContent = content.trim().take(100_000).ifEmpty {
                if (localImagePath.isNotBlank()) "Analyze this image." else ""
            }
            require(cleanContent.isNotEmpty()) { "Message content cannot be empty." }

            val sessionRef = db.collection("users").document(uid)
                .collection("sessions").document(sessionId)
            val messageRef = sessionRef.collection("messages").document()
            val preview = cleanContent.replace('\n', ' ').take(200)

            val batch = db.batch()
            batch.set(
                messageRef,
                mapOf(
                    "userId" to uid,
                    "sessionId" to sessionId,
                    "role" to role,
                    "content" to cleanContent,
                    "providerName" to providerName.take(60),
                    "modelUsed" to modelUsed.take(120),
                    "fallbackNote" to fallbackNote.take(300),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            val sessionUpdates = mutableMapOf<String, Any>(
                "lastMessagePreview" to preview,
                "messageCount" to FieldValue.increment(1L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (modelUsed.isNotBlank()) {
                sessionUpdates["lastModelUsed"] = modelUsed.take(120)
            }
            batch.update(sessionRef, sessionUpdates)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteSession(userId: String, sessionId: String): Result<Unit> {
        val sessionPath = "users/$userId/sessions/$sessionId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            require(sessionId.isNotBlank()) { "Session ID cannot be blank." }
            val sessionRef = db.collection("users").document(uid)
                .collection("sessions").document(sessionId)
            val messagesSnapshot = sessionRef.collection("messages").get().await()

            val chunks = messagesSnapshot.documents.chunked(400)
            for (chunk in chunks) {
                val batch = db.batch()
                for (doc in chunk) {
                    batch.delete(doc.reference)
                }
                batch.commit().await()
            }
            sessionRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, sessionPath)
            Result.failure(e)
        }
    }

}
