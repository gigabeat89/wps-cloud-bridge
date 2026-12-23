package th.gigabeat.wpscloudbridge.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferModelsTest {

    @Test
    fun generateUniqueNameAppendsCounterPreservingExtensionAndCaseInsensitivity() {
        val existing = setOf("report.docx", "report (1).docx", "notes", "folder")

        assertEquals("Report (2).docx", generateUniqueName("Report.docx", false, existing))
        assertEquals("New.docx", generateUniqueName("New.docx", false, existing))
        assertEquals("Notes (1)", generateUniqueName("Notes", false, existing))
        assertEquals("Folder (1)", generateUniqueName("Folder", true, existing))
        // Folder with dot in name should not split extension
        assertEquals("v1.0 (1)", generateUniqueName("v1.0", true, setOf("v1.0")))
    }

    @Test
    fun exportedOfficeNameAvoidsDoubleExtension() {
        assertEquals("Budget.xlsx", exportedOfficeName("Budget", "xlsx"))
        assertEquals("Budget.xlsx", exportedOfficeName("Budget.xlsx", "xlsx"))
        assertEquals("Proposal.DOCX", exportedOfficeName("Proposal.DOCX", "docx"))
    }

    @Test
    fun selfOrDescendantDestinationDetectsCycles() {
        val crumbs = listOf(
            Breadcrumb(null, "OneDrive"),
            Breadcrumb("f1", "Work"),
            Breadcrumb("f2", "2026")
        )
        assertTrue(isSelfOrDescendantDestination("f2", "f2", crumbs))
        assertTrue(isSelfOrDescendantDestination("f1", "f2", crumbs))
        assertFalse(isSelfOrDescendantDestination("f3", "f2", crumbs))
        assertFalse(isSelfOrDescendantDestination("f3", null, listOf(Breadcrumb(null, "OneDrive"))))
        // Local filesystem prefix checks even without matching breadcrumbs
        assertTrue(isSelfOrDescendantDestination("/sdcard/Work", "/sdcard/Work/2026", emptyList()))
        assertFalse(isSelfOrDescendantDestination("/sdcard/Work", "/sdcard/Work2", emptyList()))
    }

    @Test
    fun googleUnsupportedNativeDistinguishesExportableDocsFromForms() {
        val gdoc = CloudItem("1", "Doc", CloudItem.GOOGLE_DOC_MIME, false)
        val gform = CloudItem("2", "Survey", "application/vnd.google-apps.form", false)
        val gfolder = CloudItem("3", "Folder", CloudItem.GOOGLE_FOLDER_MIME, true)
        val docx = CloudItem("4", "File.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", false)

        assertFalse(isGoogleUnsupportedNative(gdoc))
        assertTrue(isGoogleUnsupportedNative(gform))
        assertFalse(isGoogleUnsupportedNative(gfolder))
        assertFalse(isGoogleUnsupportedNative(docx))
    }
}
