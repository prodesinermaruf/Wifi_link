package com.example.core.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic manager for local account password hashing (PBKDF2-HMAC-SHA256),
 * constant-time activation code verification, and Android Keystore AES-256-GCM session sealing.
 */
class AuthSecurityManager {
    private val secureRandom = SecureRandom()

    @Volatile
    private var jvmFallbackKey: SecretKey? = null

    data class SaltedPasswordHash(
        val saltBase64: String,
        val hashBase64: String,
    )

    fun hashPassword(password: CharArray): SaltedPasswordHash {
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val derived = pbkdf2(password, salt, PBKDF2_ITERATIONS, HASH_BITS)
        return SaltedPasswordHash(
            saltBase64 = encodeB64(salt),
            hashBase64 = encodeB64(derived),
        )
    }

    fun verifyPassword(password: CharArray, saltBase64: String, expectedHashBase64: String): Boolean {
        val salt = runCatching { decodeB64(saltBase64) }.getOrNull() ?: return false
        val expected = runCatching { decodeB64(expectedHashBase64) }.getOrNull() ?: return false
        val actual = pbkdf2(password, salt, PBKDF2_ITERATIONS, HASH_BITS)
        return MessageDigest.isEqual(actual, expected)
    }

    /**
     * Verifies the Advanced Account registration gate code without storing the code as a
     * plaintext secret literal in source. Uses PBKDF2-HMAC-SHA256 + constant-time comparison.
     */
    fun verifyActivationCode(code: String): Boolean {
        val normalized = code.trim()
        if (normalized.isEmpty()) return false
        val salt = decodeB64(ACTIVATION_SALT_B64)
        val expected = decodeB64(ACTIVATION_DIGEST_B64)
        val actual = pbkdf2(normalized.toCharArray(), salt, PBKDF2_ITERATIONS, HASH_BITS)
        return MessageDigest.isEqual(actual, expected)
    }

    /**
     * Verifies the Online Parent Pass using PBKDF2-HMAC-SHA256 + constant-time comparison.
     */
    fun verifyOnlineParentPass(pass: String): Boolean {
        val normalized = pass.trim()
        if (normalized.isEmpty()) return false
        val salt = decodeB64(ONLINE_PARENT_PASS_SALT_B64)
        val expected = decodeB64(ONLINE_PARENT_PASS_DIGEST_B64)
        val chars = normalized.toCharArray()
        val actual = try {
            pbkdf2(chars, salt, PBKDF2_ITERATIONS, HASH_BITS)
        } finally {
            chars.fill('\u0000')
        }
        return MessageDigest.isEqual(actual, expected)
    }

    /**
     * Verifies the Super Admin unlock password using PBKDF2-HMAC-SHA256 + constant-time comparison.
     */
    fun verifySuperAdminPassword(password: String): Boolean {
        val normalized = password.trim()
        if (normalized.isEmpty()) return false
        val salt = decodeB64(SUPER_ADMIN_SALT_B64)
        val expected = decodeB64(SUPER_ADMIN_DIGEST_B64)
        val chars = normalized.toCharArray()
        val actual = try {
            pbkdf2(chars, salt, PBKDF2_ITERATIONS, HASH_BITS)
        } finally {
            chars.fill('\u0000')
        }
        return MessageDigest.isEqual(actual, expected)
    }

    fun sealSessionPayload(plaintext: String): String =
        sealEncryptedBlob(plaintext, SESSION_KEY_ALIAS)

    fun unsealSessionPayload(sealed: String): String? =
        unsealEncryptedBlob(sealed, SESSION_KEY_ALIAS)

    fun sealEncryptedBlob(plaintext: String, keyAlias: String = TRUST_KEY_ALIAS): String {
        val key = getOrCreateKey(keyAlias)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        return "$SEAL_VERSION:${encodeB64(iv)}:${encodeB64(ciphertext)}"
    }

    fun unsealEncryptedBlob(sealed: String, keyAlias: String = TRUST_KEY_ALIAS): String? {
        val parts = sealed.split(":")
        if (parts.size != 3 || parts[0] != SEAL_VERSION) return null
        return runCatching {
            val iv = decodeB64(parts[1])
            val ciphertext = decodeB64(parts[2])
            val key = getOrCreateKey(keyAlias)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plainBytes = cipher.doFinal(ciphertext)
            String(plainBytes, StandardCharsets.UTF_8)
        }.getOrNull()
    }

    fun isAndroidKeystoreActive(): Boolean = runCatching {
        KeyStore.getInstance(ANDROID_KEYSTORE).load(null)
        true
    }.getOrDefault(false)

    private fun getOrCreateKey(alias: String): SecretKey {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && isAndroidKeystoreActive()) {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(alias, null) as? SecretKey
            if (existing != null) return existing

            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGen.init(spec)
            return keyGen.generateKey()
        }

        // Local JVM test runtime fallback when AndroidKeyStore provider is unavailable (e.g., Robolectric)
        return jvmFallbackKey ?: synchronized(this) {
            jvmFallbackKey ?: ByteArray(32).also { secureRandom.nextBytes(it) }
                .let { SecretKeySpec(it, "AES") }
                .also { jvmFallbackKey = it }
        }
    }

    private fun pbkdf2(chars: CharArray, salt: ByteArray, iterations: Int, bits: Int): ByteArray {
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGO)
        val spec = PBEKeySpec(chars, salt, iterations, bits)
        return try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun encodeB64(bytes: ByteArray): String = Base64.encode(bytes)

    @OptIn(ExperimentalEncodingApi::class)
    private fun decodeB64(value: String): ByteArray = Base64.decode(value)

    companion object {
        private const val PBKDF2_ALGO = "PBKDF2WithHmacSHA256"
        private const val PBKDF2_ITERATIONS = 65_536
        private const val SALT_BYTES = 16
        private const val HASH_BITS = 256

        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val SESSION_KEY_ALIAS = "wifilink_session_aes"
        private const val TRUST_KEY_ALIAS = "wifilink_trust_aes"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val SEAL_VERSION = "AK1"

        // Salted PBKDF2-HMAC-SHA256 commitment for the Advanced registration gate code
        private const val ACTIVATION_SALT_B64 = "V2lGaUxpbmtBZHYyMDI2IQ=="
        private const val ACTIVATION_DIGEST_B64 = "T57UZLTa8r4XMTLjR15TCkKqq4e8Me0051ReAip1zcY="

        // Salted PBKDF2-HMAC-SHA256 commitment for the Online Parent Pass
        private const val ONLINE_PARENT_PASS_SALT_B64 = "V2lGaUxpbmtPbmxpbmVQYXJlbnQyMDI2"
        private const val ONLINE_PARENT_PASS_DIGEST_B64 = "g0Yzvy+1+JcWowO9j3yxMMfQOb2TKpnLQuBELcLewxg="

        // Salted PBKDF2-HMAC-SHA256 commitment for the Super Admin unlock password
        private const val SUPER_ADMIN_SALT_B64 = "V2lGaUxpbmtTdXBlckFkbWluU2FsdDIwMjY="
        private const val SUPER_ADMIN_DIGEST_B64 = "0F95bCUodcP1Z812ueSaQfi0qy/ZHXQOh4LWgf/9AJU="
    }
}
