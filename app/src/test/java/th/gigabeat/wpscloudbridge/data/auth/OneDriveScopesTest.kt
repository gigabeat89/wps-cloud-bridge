package th.gigabeat.wpscloudbridge.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneDriveScopesTest {
    private val current = setOf("openid", "email", "profile", "offline_access", "Files.ReadWrite", "User.Read")
    private val previous = current + "Files.ReadWrite.All"

    @Test fun signInRequestsOnlyPersonalScopes() {
        assertEquals(current, OneDriveScopes.requested)
    }

    @Test fun existingAccountRefreshesOnceEvenBeforeExpiry() {
        assertTrue(OneDriveScopes.needsRefresh(false, previous, null))
        assertTrue(OneDriveScopes.needsRefresh(false, previous, previous))
        assertFalse(OneDriveScopes.needsRefresh(false, previous, current))
        assertTrue(OneDriveScopes.needsRefresh(true, previous, current))
    }

    @Test fun newAccountUsesLoginScopesUntilRefresh() {
        assertFalse(OneDriveScopes.needsRefresh(false, current, null))
        assertTrue(OneDriveScopes.needsRefresh(true, current, null))
    }
}
