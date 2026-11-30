package com.example.data.local

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class CheckpointStatus {
    RUNNING,
    PAUSED_ERROR
}

data class PlannedStep(
    val index: Int,
    val title: String,
    val instruction: String,
    val providerId: String,
    val providerName: String,
    val reason: String = "",
    val completedOutput: String? = null
)

data class TaskCheckpoint(
    val taskId: String,
    val userId: String,
    val sessionId: String,
    val originalPrompt: String,
    val executionMode: String,
    val manualProviderId: String?,
    val controllerProviderId: String?,
    val steps: List<PlannedStep>,
    val currentStepIndex: Int,
    val status: CheckpointStatus,
    val lastError: String? = null,
    val localImagePath: String? = null,
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val totalSteps: Int get() = steps.size.coerceAtLeast(1)
    val completedStepsCount: Int get() = currentStepIndex.coerceIn(0, totalSteps)
}

/**
 * Crash-safe, zero-bloat local checkpoint store.
 * Persists task progress atomically to app filesDir so if the phone powers off
 * or internet drops mid-task, execution resumes cleanly from the exact stopped step.
 */
class TaskCheckpointStore(private val context: Context) {

    private val checkpointFile: File
        get() = File(context.applicationContext.filesDir, CHECKPOINT_FILE_NAME)

    private val tempFile: File
        get() = File(context.applicationContext.filesDir, "$CHECKPOINT_FILE_NAME.tmp")

    suspend fun save(checkpoint: TaskCheckpoint) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            runCatching {
                val json = encode(checkpoint).toString()
                tempFile.writeText(json, Charsets.UTF_8)
                if (!tempFile.renameTo(checkpointFile)) {
                    checkpointFile.writeText(json, Charsets.UTF_8)
                    tempFile.delete()
                }
            }
        }
    }

    suspend fun loadForUser(userId: String): TaskCheckpoint? = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            runCatching {
                if (!checkpointFile.exists()) return@withContext null
                val raw = checkpointFile.readText(Charsets.UTF_8)
                if (raw.isBlank()) return@withContext null
                val parsed = decode(JSONObject(raw))
                if (parsed.userId == userId) parsed else null
            }.getOrNull()
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            runCatching {
                if (tempFile.exists()) tempFile.delete()
                if (checkpointFile.exists()) checkpointFile.delete()
            }
        }
    }

    companion object {
        private const val CHECKPOINT_FILE_NAME = "kitmit_task_checkpoint.json"
        private val LOCK = Any()

        internal fun encode(cp: TaskCheckpoint): JSONObject = JSONObject().apply {
            put("taskId", cp.taskId)
            put("userId", cp.userId)
            put("sessionId", cp.sessionId)
            put("originalPrompt", cp.originalPrompt)
            put("executionMode", cp.executionMode)
            put("manualProviderId", cp.manualProviderId ?: JSONObject.NULL)
            put("controllerProviderId", cp.controllerProviderId ?: JSONObject.NULL)
            put("currentStepIndex", cp.currentStepIndex)
            put("status", cp.status.name)
            put("lastError", cp.lastError ?: JSONObject.NULL)
            put("localImagePath", cp.localImagePath ?: JSONObject.NULL)
            put("updatedAtMillis", cp.updatedAtMillis)
            put(
                "steps",
                JSONArray().apply {
                    cp.steps.forEach { step ->
                        put(
                            JSONObject().apply {
                                put("index", step.index)
                                put("title", step.title)
                                put("instruction", step.instruction)
                                put("providerId", step.providerId)
                                put("providerName", step.providerName)
                                put("reason", step.reason)
                                put("completedOutput", step.completedOutput ?: JSONObject.NULL)
                            }
                        )
                    }
                }
            )
        }

        internal fun decode(json: JSONObject): TaskCheckpoint {
            val stepsArr = json.optJSONArray("steps") ?: JSONArray()
            val steps = buildList {
                for (i in 0 until stepsArr.length()) {
                    val obj = stepsArr.optJSONObject(i) ?: continue
                    add(
                        PlannedStep(
                            index = obj.optInt("index", i),
                            title = obj.optString("title", "Step ${i + 1}"),
                            instruction = obj.optString("instruction", ""),
                            providerId = obj.optString("providerId", ""),
                            providerName = obj.optString("providerName", ""),
                            reason = obj.optString("reason", ""),
                            completedOutput = obj.optNullableString("completedOutput")
                        )
                    )
                }
            }
            val statusRaw = json.optString("status", CheckpointStatus.PAUSED_ERROR.name)
            val status = CheckpointStatus.entries.firstOrNull { it.name == statusRaw }
                ?: CheckpointStatus.PAUSED_ERROR

            return TaskCheckpoint(
                taskId = json.optString("taskId", ""),
                userId = json.optString("userId", "local"),
                sessionId = json.optString("sessionId", ""),
                originalPrompt = json.optString("originalPrompt", ""),
                executionMode = json.optString("executionMode", "IDEA_APIS"),
                manualProviderId = json.optNullableString("manualProviderId"),
                controllerProviderId = json.optNullableString("controllerProviderId"),
                steps = steps,
                currentStepIndex = json.optInt("currentStepIndex", 0),
                status = status,
                lastError = json.optNullableString("lastError"),
                localImagePath = json.optNullableString("localImagePath"),
                updatedAtMillis = json.optLong("updatedAtMillis", System.currentTimeMillis())
            )
        }

        private fun JSONObject.optNullableString(key: String): String? {
            if (!has(key) || isNull(key)) return null
            return optString(key).takeIf { it.isNotBlank() && it != "null" }
        }
    }
}
