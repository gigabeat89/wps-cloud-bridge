package th.gigabeat.wpscloudbridge.data.auth

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal object BuiltInSecretCipher {
    private const val ALGORITHM = "AES"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH_BYTES = 12
    private const val TAG_LENGTH_BITS = 128

    fun decrypt(encDataBase64: String, k1Base64: String, k2Base64: String): String {
        if (encDataBase64.isBlank() || k1Base64.isBlank() || k2Base64.isBlank()) return ""
        return try {
            val decoder = Base64.getDecoder()
            val payload = decoder.decode(encDataBase64)
            val k1 = decoder.decode(k1Base64)
            val k2 = decoder.decode(k2Base64)
            if (payload.size <= IV_LENGTH_BYTES || k1.size != k2.size || k1.size != 32) return ""

            val keyBytes = ByteArray(k1.size) { i -> (k1[i].toInt() xor k2[i].toInt()).toByte() }
            val iv = payload.copyOfRange(0, IV_LENGTH_BYTES)
            val ciphertext = payload.copyOfRange(IV_LENGTH_BYTES, payload.size)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, ALGORITHM), GCMParameterSpec(TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    internal fun encryptForTest(plain: String, k1: ByteArray, k2: ByteArray, iv: ByteArray): Triple<String, String, String> {
        require(k1.size == 32 && k2.size == 32 && iv.size == IV_LENGTH_BYTES)
        val keyBytes = ByteArray(32) { i -> (k1[i].toInt() xor k2[i].toInt()).toByte() }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, ALGORITHM), GCMParameterSpec(TAG_LENGTH_BITS, iv))
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val payload = ByteArray(iv.size + encrypted.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(encrypted, 0, this, iv.size, encrypted.size)
        }
        val encoder = Base64.getEncoder()
        return Triple(
            encoder.encodeToString(payload),
            encoder.encodeToString(k1),
            encoder.encodeToString(k2)
        )
    }
}
