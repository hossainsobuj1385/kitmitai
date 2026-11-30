package com.example.data.ai

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Separates and protects provider API credentials on-device using Android Keystore AES-GCM
 * encryption, and redacts secret tokens before any logging or error display.
 */
class ProviderCredentialVault(context: Context? = null) {

    private val prefs: SharedPreferences? = context?.applicationContext?.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )
    private val memoryFallback = ConcurrentHashMap<String, String>()

    fun saveKey(providerId: String, rawApiKey: String) {
        if (providerId.isBlank()) return
        val clean = rawApiKey.trim()
        if (clean.isEmpty()) {
            deleteKey(providerId)
            return
        }
        memoryFallback[providerId] = clean
        val encrypted = encryptForStorage(clean)
        prefs?.edit()?.putString(keyPrefName(providerId), encrypted)?.apply()
    }

    fun getKey(providerId: String, inlineFallback: String = ""): String {
        if (providerId.isBlank()) return inlineFallback.trim()
        memoryFallback[providerId]?.let { if (it.isNotBlank()) return it }

        val stored = prefs?.getString(keyPrefName(providerId), null)
        if (!stored.isNullOrBlank()) {
            val decrypted = decryptFromStorage(stored)
            if (!decrypted.isNullOrBlank()) {
                memoryFallback[providerId] = decrypted
                return decrypted
            }
        }

        val fallback = inlineFallback.trim()
        if (fallback.isNotBlank() && !isMaskedSentinel(fallback)) {
            saveKey(providerId, fallback)
            return fallback
        }
        return ""
    }

    fun deleteKey(providerId: String) {
        if (providerId.isBlank()) return
        memoryFallback.remove(providerId)
        prefs?.edit()?.remove(keyPrefName(providerId))?.apply()
    }

    private fun keyPrefName(providerId: String): String = "cred_${providerId.trim()}"

    private fun encryptForStorage(plainText: String): String {
        return runCatching {
            val secretKey = getOrCreateKeystoreKey() ?: return@runCatching "$FALLBACK_PREFIX${encodeBase64(plainText.toByteArray(Charsets.UTF_8))}"
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            "$KEYSTORE_PREFIX${encodeBase64(iv)}:${encodeBase64(cipherBytes)}"
        }.getOrElse {
            "$FALLBACK_PREFIX${encodeBase64(plainText.toByteArray(Charsets.UTF_8))}"
        }
    }

    private fun decryptFromStorage(stored: String): String? {
        return runCatching {
            when {
                stored.startsWith(KEYSTORE_PREFIX) -> {
                    val payload = stored.removePrefix(KEYSTORE_PREFIX)
                    val parts = payload.split(':', limit = 2)
                    if (parts.size != 2) return null
                    val iv = decodeBase64(parts[0])
                    val cipherBytes = decodeBase64(parts[1])
                    val secretKey = getOrCreateKeystoreKey() ?: return null
                    val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
                    String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
                }

                stored.startsWith(FALLBACK_PREFIX) -> {
                    val raw = stored.removePrefix(FALLBACK_PREFIX)
                    String(decodeBase64(raw), Charsets.UTF_8)
                }

                else -> stored
            }
        }.getOrNull()
    }

    private fun getOrCreateKeystoreKey(): SecretKey? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return@runCatching it }
            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        }.getOrNull()
    }

    private fun encodeBase64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun decodeBase64(text: String): ByteArray =
        Base64.decode(text, Base64.NO_WRAP)

    companion object {
        private const val PREFS_NAME = "kitmit_provider_credentials"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "kitmit_provider_vault_aes_key"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEYSTORE_PREFIX = "enc_v1:"
        private const val FALLBACK_PREFIX = "b64_v1:"
        private const val MASKED_PLACEHOLDER = "__VAULT_STORED__"

        fun isMaskedSentinel(value: String): Boolean =
            value == MASKED_PLACEHOLDER

        fun maskApiKey(apiKey: String): String {
            val clean = apiKey.trim()
            if (clean.isEmpty()) return "None set"
            if (clean.length <= 4) return "••••"
            return "••••${clean.takeLast(4)}"
        }

        fun redactSecrets(message: String, knownSecrets: Collection<String> = emptyList()): String {
            var sanitized = message
            knownSecrets.filter { it.trim().length >= 4 }.forEach { secret ->
                sanitized = sanitized.replace(secret.trim(), "[REDACTED_KEY]")
            }
            sanitized = sanitized
                .replace(Regex("Bearer\\s+[A-Za-z0-9._\\-+/=]{6,}", RegexOption.IGNORE_CASE), "Bearer [REDACTED]")
                .replace(Regex("([?&]key=)[^&\\s]+", RegexOption.IGNORE_CASE), "$1[REDACTED]")
                .replace(Regex("\\bAIza[0-9A-Za-z_\\-]{16,}\\b"), "[REDACTED_KEY]")
                .replace(Regex("\\bsk-[A-Za-z0-9_\\-]{10,}\\b"), "[REDACTED_KEY]")
                .replace(Regex("\\bgsk_[A-Za-z0-9_\\-]{10,}\\b"), "[REDACTED_KEY]")
                .replace(Regex("\\bhf_[A-Za-z0-9_\\-]{10,}\\b"), "[REDACTED_KEY]")
            return sanitized
        }
    }
}
