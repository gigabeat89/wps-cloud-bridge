package th.gigabeat.wpscloudbridge.data.auth

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import th.gigabeat.wpscloudbridge.data.cloud.GoogleDriveProvider

class OAuthTokenExpiryTest {

    @Test
    fun `detects google and onedrive expired refresh token errors`() {
        assertTrue(
            OAuthTokenErrorClassifier.isRefreshTokenExpired(
                error = "invalid_grant",
                errorDescription = "Token has been expired or revoked."
            )
        )
        assertTrue(
            OAuthTokenErrorClassifier.isRefreshTokenExpired(
                error = null,
                errorDescription = "Token has been expired or revoked."
            )
        )
        assertTrue(
            OAuthTokenErrorClassifier.isRefreshTokenExpired(
                message = "OAuth error: invalid_grant"
            )
        )
        assertTrue(
            OAuthTokenErrorClassifier.isRefreshTokenExpired(
                errorDescription = "AADSTS70008: The refresh token has expired due to inactivity."
            )
        )
        assertTrue(
            OAuthTokenErrorClassifier.isRefreshTokenExpired(
                errorDescription = "AADSTS70000: The user could not be authenticated as the grant is expired."
            )
        )
        assertTrue(
            OAuthTokenErrorClassifier.isRefreshTokenExpired(
                errorDescription = "AADSTS50173: The provided grant has expired due to it being revoked."
            )
        )
    }

    @Test
    fun `ignores transient network and server errors`() {
        assertFalse(OAuthTokenErrorClassifier.isRefreshTokenExpired())
        assertFalse(OAuthTokenErrorClassifier.isRefreshTokenExpired(error = "", errorDescription = "   "))
        assertFalse(
            OAuthTokenErrorClassifier.isRefreshTokenExpired(
                error = "temporarily_unavailable",
                errorDescription = "The authorization server is currently unable to handle the request."
            )
        )
        assertFalse(
            OAuthTokenErrorClassifier.isRefreshTokenExpired(
                message = "Unable to resolve host oauth2.googleapis.com: No address associated with hostname"
            )
        )
        assertFalse(
            OAuthTokenErrorClassifier.isRefreshTokenExpired(
                message = "timeout"
            )
        )
    }

    @Test
    fun `tracker emits reauth request on expiry and clears after re-sign-in`() = runBlocking {
        val tracker = OAuthTokenExpiryTracker()
        val accountId = "google_drive_user@gmail.com"

        val nextReauth = async(start = CoroutineStart.UNDISPATCHED) { tracker.reauthRequests.first() }
        tracker.markExpired(accountId)

        assertEquals(accountId, withTimeout(2_000) { nextReauth.await() })
        assertTrue(accountId in tracker.expiredAccountIds.value)

        // Simulate successful re-sign-in
        tracker.markValid(accountId)
        assertFalse(accountId in tracker.expiredAccountIds.value)
    }

    @Test
    fun `tracker isolates multiple accounts and handles removal`() {
        val tracker = OAuthTokenExpiryTracker()
        val googleId = "google_drive_a@gmail.com"
        val oneDriveId = "onedrive_b@outlook.com"

        tracker.markExpired(googleId)
        tracker.markExpired(oneDriveId)
        assertEquals(setOf(googleId, oneDriveId), tracker.expiredAccountIds.value)

        tracker.markValid(googleId)
        assertEquals(setOf(oneDriveId), tracker.expiredAccountIds.value)

        tracker.removeAccount(oneDriveId)
        assertTrue(tracker.expiredAccountIds.value.isEmpty())

        tracker.markExpired("   ")
        assertTrue(tracker.expiredAccountIds.value.isEmpty())
    }

    @Test
    fun `simulates expired google drive token during listChildren`() = runBlocking {
        val tracker = OAuthTokenExpiryTracker()
        val accountId = "google_drive_test@gmail.com"
        val provider = GoogleDriveProvider(
            httpClient = OkHttpClient(),
            accessTokenProvider = { id ->
                tracker.markExpired(id)
                throw TokenExpiredException(
                    accountId = id,
                    message = "Could not refresh the token. Token has been expired or revoked."
                )
            }
        )

        val reauthDeferred = async(start = CoroutineStart.UNDISPATCHED) { tracker.reauthRequests.first() }
        try {
            provider.listChildren(accountId, folderId = null)
            fail("Expected TokenExpiredException to be thrown")
        } catch (ex: TokenExpiredException) {
            assertEquals(accountId, ex.accountId)
            assertTrue(ex.message.orEmpty().contains("expired or revoked"))
        }

        assertEquals(accountId, withTimeout(2_000) { reauthDeferred.await() })
        assertTrue(accountId in tracker.expiredAccountIds.value)
    }

    @Test
    fun `triggers onUnauthorized when google drive api returns http 401 for revoked access token`() = runBlocking {
        val tracker = OAuthTokenExpiryTracker()
        val accountId = "google_drive_revoked@gmail.com"
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(401)
                    .message("Unauthorized")
                    .body(
                        """{"error":{"code":401,"message":"Invalid Credentials"}}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            }
            .build()

        val provider = GoogleDriveProvider(
            httpClient = fakeClient,
            accessTokenProvider = { "cached-but-revoked-access-token" },
            onUnauthorized = { id ->
                tracker.markExpired(id)
                throw TokenExpiredException(
                    accountId = id,
                    message = "Could not refresh the token. Token has been expired or revoked."
                )
            }
        )

        val reauthDeferred = async(start = CoroutineStart.UNDISPATCHED) { tracker.reauthRequests.first() }
        try {
            provider.listChildren(accountId, folderId = null)
            fail("Expected TokenExpiredException to be thrown on HTTP 401")
        } catch (ex: TokenExpiredException) {
            assertEquals(accountId, ex.accountId)
        }

        assertEquals(accountId, withTimeout(2_000) { reauthDeferred.await() })
        assertTrue(accountId in tracker.expiredAccountIds.value)
    }

    @Test
    fun `validates whether google drive scope was granted on consent screen`() {
        assertTrue(
            OAuthScopeValidator.hasRequiredDriveScope(
                setOf("openid", "email", "profile", "https://www.googleapis.com/auth/drive")
            )
        )
        assertFalse(
            OAuthScopeValidator.hasRequiredDriveScope(
                setOf(
                    "openid",
                    "email",
                    "profile",
                    "https://www.googleapis.com/auth/userinfo.email",
                    "https://www.googleapis.com/auth/userinfo.profile"
                )
            )
        )
        assertFalse(OAuthScopeValidator.hasRequiredDriveScope(emptySet()))
        assertFalse(OAuthScopeValidator.hasRequiredDriveScope(null))
    }

    @Test
    fun `formats google refresh token expiry across days hours minutes and expired`() {
        val now = 1_700_000_000_000L

        // Fresh 7-day Testing token (604799s = 6d 23h 59m 59s) -> 7d
        val fresh7d = TokenExpiryFormatter.compute(now + 604_799_000L, isMarkedExpired = false, nowMillis = now)
        assertEquals(TokenExpirySeverity.NORMAL, fresh7d?.severity)
        assertEquals(TokenExpiryDisplay.CompactUnit.DAYS, fresh7d?.compactUnit)
        assertEquals(7L, fresh7d?.compactValue)

        // 5d 10h -> 5d compact, 5d 10h full
        val mid = TokenExpiryFormatter.compute(
            now + (5L * 86_400L + 10L * 3_600L) * 1000L,
            isMarkedExpired = false,
            nowMillis = now
        )
        assertEquals(TokenExpirySeverity.NORMAL, mid?.severity)
        assertEquals(5L, mid?.compactValue)
        assertEquals(5L, mid?.days)
        assertEquals(10L, mid?.hours)

        // 23h 30m -> 23hr warning
        val hours = TokenExpiryFormatter.compute(
            now + (23L * 3_600L + 30L * 60L) * 1000L,
            isMarkedExpired = false,
            nowMillis = now
        )
        assertEquals(TokenExpirySeverity.WARNING, hours?.severity)
        assertEquals(TokenExpiryDisplay.CompactUnit.HOURS, hours?.compactUnit)
        assertEquals(23L, hours?.compactValue)
        assertEquals(30L, hours?.minutes)

        // 15min -> 15min warning
        val mins15 = TokenExpiryFormatter.compute(now + 15L * 60_000L, isMarkedExpired = false, nowMillis = now)
        assertEquals(TokenExpirySeverity.WARNING, mins15?.severity)
        assertEquals(TokenExpiryDisplay.CompactUnit.MINUTES, mins15?.compactUnit)
        assertEquals(15L, mins15?.compactValue)

        // 30s -> 1min warning
        val min1 = TokenExpiryFormatter.compute(now + 30_000L, isMarkedExpired = false, nowMillis = now)
        assertEquals(TokenExpirySeverity.WARNING, min1?.severity)
        assertEquals(TokenExpiryDisplay.CompactUnit.MINUTES, min1?.compactUnit)
        assertEquals(1L, min1?.compactValue)

        // Past expiry -> expired
        val expired = TokenExpiryFormatter.compute(now - 1_000L, isMarkedExpired = false, nowMillis = now)
        assertEquals(TokenExpirySeverity.EXPIRED, expired?.severity)
        assertEquals(TokenExpiryDisplay.CompactUnit.EXPIRED, expired?.compactUnit)

        // Marked expired without timestamp -> expired
        val revoked = TokenExpiryFormatter.compute(null, isMarkedExpired = true, nowMillis = now)
        assertEquals(TokenExpirySeverity.EXPIRED, revoked?.severity)

        // Production token without expiry -> null (no badge)
        assertEquals(null, TokenExpiryFormatter.compute(null, isMarkedExpired = false, nowMillis = now))
    }

    @Test
    fun `deduplicates duplicate google drive item ids in folder listing`() = runBlocking {
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val body = """
                    {
                      "files": [
                        {"id": "1PD4NfCpTIBoKN_JGTV4doTbHX3WzS9KK", "name": "Doc.docx", "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document"},
                        {"id": "shortcut-1", "name": "Doc shortcut", "mimeType": "application/vnd.google-apps.shortcut", "shortcutDetails": {"targetId": "1PD4NfCpTIBoKN_JGTV4doTbHX3WzS9KK", "targetMimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document"}}
                      ]
                    }
                """.trimIndent()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val provider = GoogleDriveProvider(
            httpClient = fakeClient,
            accessTokenProvider = { "valid-token" }
        )
        val items = provider.listChildren("google_drive_test", folderId = "folder-1")
        assertEquals(1, items.size)
        assertEquals("1PD4NfCpTIBoKN_JGTV4doTbHX3WzS9KK", items.first().id)
    }
}
