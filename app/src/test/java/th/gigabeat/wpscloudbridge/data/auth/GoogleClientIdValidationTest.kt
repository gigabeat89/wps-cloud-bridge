package th.gigabeat.wpscloudbridge.data.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleClientIdValidationTest {

    @Test
    fun `accepts valid google oauth client ids`() {
        assertTrue(
            OAuthConfigRepository.isValidGoogleClientId(
                "123456789012-abcdefghijklmnopqrstuvwxyz123456.apps.googleusercontent.com"
            )
        )
        assertTrue(
            OAuthConfigRepository.isValidGoogleClientId(
                "  987654321-a1b2c3_d4-e5.apps.googleusercontent.com  "
            )
        )
    }

    @Test
    fun `rejects null blank and malformed google client ids`() {
        assertFalse(OAuthConfigRepository.isValidGoogleClientId(null))
        assertFalse(OAuthConfigRepository.isValidGoogleClientId(""))
        assertFalse(OAuthConfigRepository.isValidGoogleClientId("   "))
        assertFalse(OAuthConfigRepository.isValidGoogleClientId("abc123"))
        assertFalse(OAuthConfigRepository.isValidGoogleClientId("123456789.apps.googleusercontent.com"))
        assertFalse(OAuthConfigRepository.isValidGoogleClientId("abc-def.apps.googleusercontent.com"))
        assertFalse(OAuthConfigRepository.isValidGoogleClientId("123456-abc def.apps.googleusercontent.com"))
        assertFalse(OAuthConfigRepository.isValidGoogleClientId("123456-abcdef.googleusercontent.com"))
    }
}
