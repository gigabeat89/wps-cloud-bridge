package th.gigabeat.wpscloudbridge.data.local.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountLabelsTest {

    private fun account(
        id: String,
        provider: CloudProviderType,
        customLabel: String = "",
        addedAt: Long = 1L
    ) = AccountEntity(
        id = id,
        provider = provider,
        email = "$id@example.com",
        displayName = id,
        customLabel = customLabel,
        addedAt = addedAt
    )

    @Test
    fun resolveAll_assignsDefaultAndNumberedUniqueNames() {
        val accounts = listOf(
            account("od_1", CloudProviderType.ONEDRIVE, addedAt = 1L),
            account("od_2", CloudProviderType.ONEDRIVE, addedAt = 2L),
            account("od_3", CloudProviderType.ONEDRIVE, addedAt = 3L),
            account("gd_1", CloudProviderType.GOOGLE_DRIVE, addedAt = 4L),
            account("gd_2", CloudProviderType.GOOGLE_DRIVE, addedAt = 5L)
        )

        val resolved = AccountLabels.resolveAll(accounts)
        assertEquals("OneDrive", resolved["od_1"])
        assertEquals("OneDrive (1)", resolved["od_2"])
        assertEquals("OneDrive (2)", resolved["od_3"])
        assertEquals("Google Drive", resolved["gd_1"])
        assertEquals("Google Drive (1)", resolved["gd_2"])
    }

    @Test
    fun resolveAll_respectsCustomLabelsAndAvoidsCollision() {
        val accounts = listOf(
            account("od_1", CloudProviderType.ONEDRIVE, customLabel = "OneDrive Work", addedAt = 1L),
            account("od_2", CloudProviderType.ONEDRIVE, customLabel = "", addedAt = 2L)
        )

        val resolved = AccountLabels.resolveAll(accounts)
        assertEquals("OneDrive Work", resolved["od_1"])
        assertEquals("OneDrive", resolved["od_2"])
    }

    @Test
    fun validateRename_rejectsEmptyAndDuplicateCaseInsensitive() {
        val accounts = listOf(
            account("od_1", CloudProviderType.ONEDRIVE, customLabel = "Work Drive", addedAt = 1L),
            account("od_2", CloudProviderType.ONEDRIVE, customLabel = "", addedAt = 2L)
        )

        assertEquals(
            AccountLabels.RenameValidation.Empty,
            AccountLabels.validateRename("od_2", "   ", accounts)
        )
        assertEquals(
            AccountLabels.RenameValidation.Duplicate,
            AccountLabels.validateRename("od_2", "work drive", accounts)
        )
        // Renaming to its own name (different casing) is allowed
        val selfRename = AccountLabels.validateRename("od_1", "Work drive", accounts)
        assertTrue(selfRename is AccountLabels.RenameValidation.Valid)
        assertEquals("Work drive", (selfRename as AccountLabels.RenameValidation.Valid).normalizedName)
    }
}
