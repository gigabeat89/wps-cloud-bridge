package th.gigabeat.wpscloudbridge.data.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed AES-256-GCM token store using Android Keystore directly
 * (avoids deprecated EncryptedSharedPreferences while keeping per-account isolation).
 */
class EncryptedTokenStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveAuthStateJson(accountId: String, json: String) {
        val encrypted = encrypt(json.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(keyFor(accountId), encrypted).apply()
    }

    fun readAuthStateJson(accountId: String): String? {
        val encoded = prefs.getString(keyFor(accountId), null) ?: return null
        return try {
            String(decrypt(encoded), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun deleteAuthState(accountId: String) {
        prefs.edit()
            .remove(keyFor(accountId))
            .remove(expiryKeyFor(accountId))
            .apply()
    }

    fun saveRefreshTokenExpiry(accountId: String, expiresAtMillis: Long?) {
        val editor = prefs.edit()
        if (expiresAtMillis != null && expiresAtMillis > 0L) {
            editor.putLong(expiryKeyFor(accountId), expiresAtMillis)
        } else {
            editor.remove(expiryKeyFor(accountId))
        }
        editor.apply()
    }

    fun readRefreshTokenExpiry(accountId: String): Long? {
        val key = expiryKeyFor(accountId)
        if (!prefs.contains(key)) return null
        return prefs.getLong(key, 0L).takeIf { it > 0L }
    }

    fun readAllRefreshTokenExpiries(): Map<String, Long> {
        val result = mutableMapOf<String, Long>()
        for ((key, value) in prefs.all) {
            if (key.startsWith(EXPIRY_KEY_PREFIX) && value is Long && value > 0L) {
                val accountId = key.removePrefix(EXPIRY_KEY_PREFIX)
                if (accountId.isNotBlank() && !accountId.startsWith("pending_")) {
                    result[accountId] = value
                }
            }
        }
        return result
    }

    private fun keyFor(accountId: String): String = "auth_state_$accountId"
    private fun expiryKeyFor(accountId: String): String = "$EXPIRY_KEY_PREFIX$accountId"

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plainBytes: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plainBytes)
        val combined = ByteArray(1 + iv.size + cipherText.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(cipherText, 0, combined, 1 + iv.size, cipherText.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): ByteArray {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val ivLen = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val cipherText = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(cipherText)
    }

    companion object {
        private const val PREFS_NAME = "wps_cloud_bridge_secure_tokens"
        private const val EXPIRY_KEY_PREFIX = "refresh_token_expires_at_"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "wps_cloud_bridge_token_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
