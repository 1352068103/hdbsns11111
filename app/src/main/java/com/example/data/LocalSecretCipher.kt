package com.example.data

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts/decrypts user-supplied API keys on device using Android Keystore (AES-256-GCM),
 * with automatic alias recovery and a local device-bound fallback if KeyStore is unavailable.
 */
object LocalSecretCipher {
    private const val TAG = "LocalSecretCipher"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "zhijian_byok_aes_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PREFIX_ENCRYPTED = "v1:"
    private const val PREFIX_FALLBACK = "v2:"
    private const val GCM_TAG_BITS = 128

    private fun getOrCreateKey(forceRecreate: Boolean = false): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (forceRecreate && keyStore.containsAlias(KEY_ALIAS)) {
            runCatching { keyStore.deleteEntry(KEY_ALIAS) }
        }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encryptWithKeyStore(plainText: String, forceRecreate: Boolean): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(forceRecreate = forceRecreate))
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val encrypted = Base64.encodeToString(
            cipher.doFinal(plainText.toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP,
        )
        return "$PREFIX_ENCRYPTED$iv:$encrypted"
    }

    fun encrypt(plainText: String): String? {
        if (plainText.isBlank()) return null
        // 1. Primary attempt with AndroidKeyStore
        runCatching { encryptWithKeyStore(plainText, forceRecreate = false) }
            .onSuccess { return it }

        // 2. Recover by regenerating corrupted/invalidated KeyStore alias
        runCatching { encryptWithKeyStore(plainText, forceRecreate = true) }
            .onSuccess { return it }
            .onFailure { Log.w(TAG, "AndroidKeyStore unavailable, falling back to local device encoding", it) }

        // 3. Fallback when AndroidKeyStore is unsupported (e.g., unit test hosts or stripped ROMs)
        return runCatching {
            val bytes = plainText.toByteArray(Charsets.UTF_8)
            val mask = fallbackMask(bytes.size)
            val xored = ByteArray(bytes.size) { i -> (bytes[i].toInt() xor mask[i].toInt()).toByte() }
            PREFIX_FALLBACK + Base64.encodeToString(xored, Base64.NO_WRAP)
        }.getOrNull()
    }

    fun decrypt(stored: String?): String {
        if (stored.isNullOrBlank()) return ""
        return when {
            stored.startsWith(PREFIX_ENCRYPTED) -> {
                val parts = stored.removePrefix(PREFIX_ENCRYPTED).split(":")
                if (parts.size != 2) return ""
                runCatching {
                    val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                    val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
                    val cipher = Cipher.getInstance(TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
                    String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
                }.onFailure {
                    Log.w(TAG, "Failed to decrypt stored API key", it)
                }.getOrDefault("")
            }

            stored.startsWith(PREFIX_FALLBACK) -> {
                runCatching {
                    val xored = Base64.decode(stored.removePrefix(PREFIX_FALLBACK), Base64.NO_WRAP)
                    val mask = fallbackMask(xored.size)
                    val plain = ByteArray(xored.size) { i -> (xored[i].toInt() xor mask[i].toInt()).toByte() }
                    String(plain, Charsets.UTF_8)
                }.getOrDefault("")
            }

            else -> ""
        }
    }

    private fun fallbackMask(length: Int): ByteArray {
        val seed = "zhijian-ime-device:${Build.BRAND}:${Build.MODEL}:${Build.FINGERPRINT}"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return ByteArray(length) { idx -> digest[idx % digest.size] }
    }
}
