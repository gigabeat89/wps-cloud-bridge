package th.gigabeat.wpscloudbridge.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

class BuiltInSecretCipherTest {

    @Test
    fun roundTripEncryptAndDecryptMatchesBuildAlgorithm() {
        val plain = "11111111-2222-3333-4444-555555555555"
        val sha256 = { s: String -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)) }
        val k1 = sha256("k1:onedrive:$plain:wps-cloud-bridge-v1")
        val k2 = sha256("k2:onedrive:$plain:wps-cloud-bridge-v1")
        val iv = sha256("iv:onedrive:$plain:wps-cloud-bridge-v1").copyOf(12)

        val (encData, k1B64, k2B64) = BuiltInSecretCipher.encryptForTest(plain, k1, k2, iv)

        assertNotEquals(plain, encData)
        assertEquals(plain, BuiltInSecretCipher.decrypt(encData, k1B64, k2B64))
    }

    @Test
    fun emptyOrTamperedPayloadReturnsBlank() {
        assertEquals("", BuiltInSecretCipher.decrypt("", "", ""))
        val bad = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
        assertEquals("", BuiltInSecretCipher.decrypt(bad, bad, bad))
    }
}
