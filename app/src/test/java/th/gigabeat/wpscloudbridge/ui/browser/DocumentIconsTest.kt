package th.gigabeat.wpscloudbridge.ui.browser

import org.junit.Assert.*
import org.junit.Test
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.util.DefaultOpenBehavior
import th.gigabeat.wpscloudbridge.util.QuickPreviewHelper

class DocumentIconsTest {
    @Test fun officeNamesUseTheSameIconEvenWhenDriveReportsANativeFile() {
        val cases = listOf(
            Triple("Budget.XLSX", CloudItem.GOOGLE_SHEET_MIME, DocumentIcon.EXCEL),
            Triple("Brief.docx", CloudItem.GOOGLE_DOC_MIME, DocumentIcon.WORD),
            Triple("Slides.pptx", CloudItem.GOOGLE_SLIDE_MIME, DocumentIcon.POWERPOINT)
        )
        for ((name, mime, expected) in cases) {
            val item = CloudItem("id", name, mime, false)
            assertEquals(expected, officeIcon(item.extension))
            assertEquals(expected, officeIcon(item.copy(mimeType = "").extension))
            assertTrue(resolveFileTypeLabel(item.extension, mime, false).startsWith("Google "))
            assertTrue(FileTypeFilter.GOOGLE_DOCS.matches(item))
            assertTrue(expected.filter.matches(item))
            assertEquals(DefaultOpenBehavior.GOOGLE_DOCS, QuickPreviewHelper.defaultOpenBehavior(item))
            assertEquals(item.extension, item.exportTarget?.extension)
        }
    }

    @Test fun olderOfficeFormatsAndTemplatesShareTheirFamilyIcon() {
        for (ext in listOf("xls", "XLSM", "xltx")) assertEquals(DocumentIcon.EXCEL, officeIcon(ext))
        for (ext in listOf("doc", "DOCM", "dotx")) assertEquals(DocumentIcon.WORD, officeIcon(ext))
        for (ext in listOf("ppt", "PPTM", "ppsx")) assertEquals(DocumentIcon.POWERPOINT, officeIcon(ext))
    }

    @Test fun nonOfficeFilesKeepTheirOwnArtwork() {
        for (ext in listOf("", "csv", "pdf", "wps", "dps", "et", "txt")) assertNull(officeIcon(ext))
        assertEquals("Google Sheets", resolveFileTypeLabel("", CloudItem.GOOGLE_SHEET_MIME, false))
        assertEquals("Excel", resolveFileTypeLabel("xlsx", "application/octet-stream", false))
        assertFalse(FileTypeFilter.EXCEL.matches(CloudItem("id", "folder.xlsx", "", true)))
    }
}
