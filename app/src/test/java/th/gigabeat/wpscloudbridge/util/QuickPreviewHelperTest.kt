package th.gigabeat.wpscloudbridge.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import th.gigabeat.wpscloudbridge.domain.model.CloudItem

class QuickPreviewHelperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detectsPreviewKindsAccurately() {
        assertEquals(PreviewKind.PDF, QuickPreviewHelper.detectKind("Contract.PDF"))
        assertEquals(PreviewKind.IMAGE, QuickPreviewHelper.detectKind("photo.jpg"))
        assertEquals(PreviewKind.IMAGE, QuickPreviewHelper.detectKind("diagram.webp"))
        assertEquals(PreviewKind.TEXT, QuickPreviewHelper.detectKind("notes.md"))
        assertEquals(PreviewKind.TEXT, QuickPreviewHelper.detectKind("data.csv"))
        assertEquals(PreviewKind.TEXT, QuickPreviewHelper.detectKind("config.json"))
        assertNull(QuickPreviewHelper.detectKind("Report.docx"))
        assertNull(QuickPreviewHelper.detectKind("Sheet.xlsx"))
        assertNull(QuickPreviewHelper.detectKind("vector.svg", "image/svg+xml"))
        assertNull(QuickPreviewHelper.detectKind("doc.rtf", "text/rtf"))

        val folder = CloudItem(id = "f", name = "PDFs.pdf", mimeType = "inode/directory", isFolder = true)
        assertNull(QuickPreviewHelper.detectKind(folder))

        val gdoc = CloudItem(id = "g", name = "Doc", mimeType = CloudItem.GOOGLE_DOC_MIME, isFolder = false)
        assertNull(QuickPreviewHelper.detectKind(gdoc))
    }

    @Test
    fun routesDefaultOpenBehaviorByFileType() {
        // Word, Excel, PowerPoint, PDF -> WPS PC
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("report.docx"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("legacy.doc"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("memo.rtf", "text/rtf"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("budget.xlsx"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("sheet.xls"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("slides.pptx"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("deck.ppt"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("contract.pdf"))

        // Images, text, csv, code -> Quick Preview directly
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("photo.jpg"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("screenshot.png"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("notes.txt", "text/plain"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("readme.md"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("export.csv", "text/csv"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("config.json"))

        // Google native docs -> Google Docs
        assertEquals(
            DefaultOpenBehavior.GOOGLE_DOCS,
            QuickPreviewHelper.defaultOpenBehavior("Meeting Notes", CloudItem.GOOGLE_DOC_MIME)
        )

        // All other file types -> System app by file type
        assertEquals(DefaultOpenBehavior.SYSTEM_APP, QuickPreviewHelper.defaultOpenBehavior("clip.mp4", "video/mp4"))
        assertEquals(DefaultOpenBehavior.SYSTEM_APP, QuickPreviewHelper.defaultOpenBehavior("track.mp3", "audio/mpeg"))
        assertEquals(DefaultOpenBehavior.SYSTEM_APP, QuickPreviewHelper.defaultOpenBehavior("backup.zip", "application/zip"))
        assertEquals(DefaultOpenBehavior.SYSTEM_APP, QuickPreviewHelper.defaultOpenBehavior("app.apk"))
        assertEquals(DefaultOpenBehavior.SYSTEM_APP, QuickPreviewHelper.defaultOpenBehavior("logo.svg", "image/svg+xml"))
    }

    @Test
    fun loadTextPreviewHandlesSmallAndTruncatedFiles() {
        val small = tempFolder.newFile("note.txt").apply { writeText("line1\nline2\nline3") }
        val smallPreview = QuickPreviewHelper.loadTextPreview(small, maxBytes = 1024)
        assertEquals("line1\nline2\nline3", smallPreview.text)
        assertEquals(3, smallPreview.lineCount)
        assertFalse(smallPreview.isTruncated)

        val large = tempFolder.newFile("big.log").apply { writeText("a".repeat(200)) }
        val largePreview = QuickPreviewHelper.loadTextPreview(large, maxBytes = 64)
        assertEquals(64, largePreview.text.length)
        assertTrue(largePreview.isTruncated)
        assertEquals(200L, largePreview.totalBytes)
    }
}
