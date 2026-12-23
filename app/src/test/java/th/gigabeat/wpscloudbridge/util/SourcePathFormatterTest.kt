package th.gigabeat.wpscloudbridge.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import th.gigabeat.wpscloudbridge.domain.model.Breadcrumb
import th.gigabeat.wpscloudbridge.ui.browser.SHARED_ROOT_BREADCRUMB_ID

class SourcePathFormatterTest {

    @Test
    fun fromBreadcrumbs_dropsAccountRootForMyFiles() {
        val crumbs = listOf(
            Breadcrumb(null, "Google Drive"),
            Breadcrumb("f1", "Work"),
            Breadcrumb("f2", "Reports 2026")
        )
        assertEquals("Work / Reports 2026", SourcePathFormatter.fromBreadcrumbs(crumbs, SHARED_ROOT_BREADCRUMB_ID))
    }

    @Test
    fun fromBreadcrumbs_returnsEmptyForRootOnly() {
        val crumbs = listOf(Breadcrumb(null, "OneDrive"))
        assertEquals("", SourcePathFormatter.fromBreadcrumbs(crumbs, SHARED_ROOT_BREADCRUMB_ID))
    }

    @Test
    fun fromBreadcrumbs_keepsSharedRootLabel() {
        val crumbs = listOf(
            Breadcrumb(SHARED_ROOT_BREADCRUMB_ID, "Shared with me"),
            Breadcrumb("f1", "Finance")
        )
        assertEquals("Shared with me / Finance", SourcePathFormatter.fromBreadcrumbs(crumbs, SHARED_ROOT_BREADCRUMB_ID))
    }

    @Test
    fun normalizeFolderPath_stripsDriveRootPrefixAndTrailingFileName() {
        assertEquals(
            "Work / Q4",
            SourcePathFormatter.normalizeFolderPath("/drive/root:/Work/Q4/Budget.xlsx", "Budget.xlsx")
        )
        assertEquals(
            "Work / Q4",
            SourcePathFormatter.normalizeFolderPath("/Work/Q4/Budget.xlsx", "Budget.xlsx")
        )
        assertEquals(
            "",
            SourcePathFormatter.normalizeFolderPath("/Budget.xlsx", "Budget.xlsx")
        )
        assertEquals(
            "Work / Q4",
            SourcePathFormatter.normalizeFolderPath("Work / Q4", "Budget.xlsx")
        )
    }

    @Test
    fun formatSourceLocation_usesRootLabelWhenEmptyAndOptionalEmail() {
        assertEquals(
            "Google Drive · My files",
            SourcePathFormatter.formatSourceLocation(
                providerLabel = "Google Drive",
                accountEmail = "user@gmail.com",
                includeAccountEmail = false,
                rawPathDisplay = "",
                fileName = "Report.docx",
                rootLabel = "My files"
            )
        )
        assertEquals(
            "OneDrive (work@corp.com) · Projects / Alpha",
            SourcePathFormatter.formatSourceLocation(
                providerLabel = "OneDrive",
                accountEmail = "work@corp.com",
                includeAccountEmail = true,
                rawPathDisplay = "/Projects/Alpha/Plan.pptx",
                fileName = "Plan.pptx",
                rootLabel = "My files"
            )
        )
    }

    @Test
    fun leafFolderName_extractsLastFolderOrNull() {
        assertEquals("Alpha", SourcePathFormatter.leafFolderName("Projects / Alpha", "Plan.pptx"))
        assertEquals("Alpha", SourcePathFormatter.leafFolderName("/Projects/Alpha/Plan.pptx", "Plan.pptx"))
        assertNull(SourcePathFormatter.leafFolderName("", "Plan.pptx"))
        assertNull(SourcePathFormatter.leafFolderName("/Plan.pptx", "Plan.pptx"))
    }
}
