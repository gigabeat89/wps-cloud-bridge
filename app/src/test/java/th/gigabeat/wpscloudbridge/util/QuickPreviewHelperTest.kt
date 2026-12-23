package th.gigabeat.wpscloudbridge.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class QuickPreviewHelperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detectsPreviewKindsAccurately() {
        assertEquals(PreviewKind.PDF, QuickPreviewHelper.detectKind("Contract.PDF"))
        assertEquals(PreviewKind.IMAGE, QuickPreviewHelper.detectKind("photo.jpg"))
        assertEquals(PreviewKind.IMAGE, QuickPreviewHelper.detectKind("diagram.webp"))
        assertEquals(PreviewKind.IMAGE, QuickPreviewHelper.detectKind("anim.gif"))
        assertEquals(PreviewKind.SVG, QuickPreviewHelper.detectKind("vector.svg", "image/svg+xml"))
        assertEquals(PreviewKind.TEXT, QuickPreviewHelper.detectKind("notes.md"))
        assertEquals(PreviewKind.TEXT, QuickPreviewHelper.detectKind("data.csv"))
        assertEquals(PreviewKind.TEXT, QuickPreviewHelper.detectKind("config.json"))
        assertEquals(PreviewKind.OFFICE, QuickPreviewHelper.detectKind("Report.docx"))
        assertEquals(PreviewKind.OFFICE, QuickPreviewHelper.detectKind("Sheet.xlsx"))
        assertEquals(PreviewKind.OFFICE, QuickPreviewHelper.detectKind("Slides.pptx"))
        assertEquals(PreviewKind.OFFICE, QuickPreviewHelper.detectKind("doc.rtf", "text/rtf"))
        assertEquals(PreviewKind.VIDEO, QuickPreviewHelper.detectKind("clip.mp4", "video/mp4"))
        assertEquals(PreviewKind.AUDIO, QuickPreviewHelper.detectKind("track.mp3", "audio/mpeg"))
        assertEquals(PreviewKind.ARCHIVE, QuickPreviewHelper.detectKind("backup.zip", "application/zip"))
        assertEquals(PreviewKind.ARCHIVE, QuickPreviewHelper.detectKind("app.apk"))
        assertEquals(PreviewKind.INFO_CARD, QuickPreviewHelper.detectKind("archive.bin"))

        val folder = CloudItem(id = "f1", name = "Docs", mimeType = "", isFolder = true)
        assertEquals(PreviewKind.INFO_CARD, QuickPreviewHelper.detectKind(folder))

        val gdoc = CloudItem(id = "g1", name = "Spec", mimeType = CloudItem.GOOGLE_DOC_MIME, isFolder = false)
        assertEquals(PreviewKind.OFFICE, QuickPreviewHelper.detectKind(gdoc))
    }

    @Test
    fun defaultOpenBehaviorRoutesWpsQuickPreviewGoogleDocsAndSystemApps() {
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("report.docx"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("legacy.doc"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("memo.rtf", "text/rtf"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("budget.xlsx"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("sheet.xls"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("slides.pptx"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("deck.ppt"))
        assertEquals(DefaultOpenBehavior.WPS_PC, QuickPreviewHelper.defaultOpenBehavior("contract.pdf"))

        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("photo.jpg"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("screenshot.png"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("notes.txt", "text/plain"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("readme.md"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("export.csv", "text/csv"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("config.json"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("clip.mp4", "video/mp4"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("track.mp3", "audio/mpeg"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("backup.zip", "application/zip"))
        assertEquals(DefaultOpenBehavior.QUICK_PREVIEW, QuickPreviewHelper.defaultOpenBehavior("logo.svg", "image/svg+xml"))

        assertEquals(
            DefaultOpenBehavior.GOOGLE_DOCS,
            QuickPreviewHelper.defaultOpenBehavior("Meeting Notes", CloudItem.GOOGLE_DOC_MIME)
        )

        assertEquals(DefaultOpenBehavior.SYSTEM_APP, QuickPreviewHelper.defaultOpenBehavior("app.apk"))
        assertEquals(DefaultOpenBehavior.SYSTEM_APP, QuickPreviewHelper.defaultOpenBehavior("unknown.bin"))
    }

    @Test
    fun loadsTextPreviewAndReportsTruncation() {
        val small = tempFolder.newFile("notes.txt").apply {
            writeText("Line 1\nLine 2\nLine 3")
        }
        val smallPreview = QuickPreviewHelper.loadTextPreview(small, maxBytes = 1024)
        assertEquals("Line 1\nLine 2\nLine 3", smallPreview.text)
        assertEquals(3, smallPreview.lineCount)
        assertFalse(smallPreview.isTruncated)

        val large = tempFolder.newFile("big.log").apply {
            writeText("a".repeat(256))
        }
        val largePreview = QuickPreviewHelper.loadTextPreview(large, maxBytes = 64)
        assertEquals(64, largePreview.text.length)
        assertTrue(largePreview.isTruncated)
    }

    @Test
    fun parsesCsvWithQuotesAndEscapedQuotes() {
        val csv = "Name,Note,Amount\n\"Smith, John\",\"Said \"\"Hi\"\"\",1200\nAlice,OK,45"
        val parsed = QuickPreviewHelper.parseCsvPreview(csv)
        assertEquals(3, parsed.rows.size)
        assertEquals(3, parsed.maxColumns)
        assertEquals(listOf("Smith, John", "Said \"Hi\"", "1200"), parsed.rows[1])
        assertFalse(parsed.isTruncated)
    }

    @Test
    fun parsesZipArchivePreview() {
        val zipFile = tempFolder.newFile("sample.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("docs/"))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("docs/readme.txt"))
            zos.write("hello world".toByteArray())
            zos.closeEntry()
        }
        val archive = QuickPreviewHelper.loadArchivePreview(zipFile)
        assertEquals(2, archive.totalEntries)
        assertTrue(archive.entries.first().isDirectory)
        assertEquals("docs/readme.txt", archive.entries[1].path)
        assertEquals(11L, archive.totalUncompressedBytes)
    }

    @Test
    fun parsesOfflineDocxXlsxAndPptx() {
        val docx = createZip(
            "sample.docx",
            mapOf(
                "word/document.xml" to """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Project Plan</w:t></w:r></w:p>
                        <w:p><w:r><w:t>Summary paragraph</w:t></w:r></w:p>
                        <w:tbl><w:tr><w:tc><w:p><w:r><w:t>Col A</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Col B</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                      </w:body>
                    </w:document>
                """.trimIndent()
            )
        )
        val word = OfficeDocumentParser.parse(docx) as OfficePreviewDocument.Word
        assertEquals(3, word.blocks.size)
        assertEquals(WordBlock.Paragraph("Project Plan", headingLevel = 1), word.blocks[0])
        assertEquals(WordBlock.Paragraph("Summary paragraph", headingLevel = 0), word.blocks[1])
        assertEquals(WordBlock.Table(listOf(listOf("Col A", "Col B"))), word.blocks[2])

        val xlsx = createZip(
            "budget.xlsx",
            mapOf(
                "xl/workbook.xml" to """
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <sheets><sheet name="Q1" sheetId="1" r:id="rId1"/></sheets>
                    </workbook>
                """.trimIndent(),
                "xl/_rels/workbook.xml.rels" to """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Target="worksheets/sheet1.xml"/>
                    </Relationships>
                """.trimIndent(),
                "xl/sharedStrings.xml" to """
                    <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <si><t>Item</t></si>
                      <si><t>Laptop</t></si>
                    </sst>
                """.trimIndent(),
                "xl/worksheets/sheet1.xml" to """
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <sheetData>
                        <row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="inlineStr"><is><t>Price</t></is></c></row>
                        <row r="2"><c r="A2" t="s"><v>1</v></c><c r="C2"><v>42000</v></c></row>
                      </sheetData>
                    </worksheet>
                """.trimIndent()
            )
        )
        val sheetDoc = OfficeDocumentParser.parse(xlsx) as OfficePreviewDocument.Spreadsheet
        assertEquals(1, sheetDoc.sheets.size)
        assertEquals("Q1", sheetDoc.sheets[0].name)
        assertEquals(3, sheetDoc.sheets[0].maxColumns)
        assertEquals(listOf("Item", "", "Price"), sheetDoc.sheets[0].rows[0])
        assertEquals(listOf("Laptop", "", "42000"), sheetDoc.sheets[0].rows[1])

        val pptx = createZip(
            "deck.pptx",
            mapOf(
                "ppt/slides/slide1.xml" to """
                    <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <p:cSld><p:spTree>
                        <p:sp><p:nvSpPr><p:nvPr><p:ph type="ctrTitle"/></p:nvPr></p:nvSpPr><p:txBody><a:p><a:r><a:t>Kickoff</a:t></a:r></a:p></p:txBody></p:sp>
                        <p:sp><p:nvSpPr><p:nvPr/></p:nvSpPr><p:txBody><a:p><a:r><a:t>Agenda item 1</a:t></a:r></a:p></p:txBody></p:sp>
                      </p:spTree></p:cSld>
                    </p:sld>
                """.trimIndent()
            )
        )
        val pres = OfficeDocumentParser.parse(pptx) as OfficePreviewDocument.Presentation
        assertEquals(1, pres.slides.size)
        assertEquals("Kickoff", pres.slides[0].title)
        assertEquals(listOf("Agenda item 1"), pres.slides[0].paragraphs)
    }

    private fun createZip(name: String, files: Map<String, String>): File {
        val out = tempFolder.newFile(name)
        ZipOutputStream(FileOutputStream(out)).use { zos ->
            files.forEach { (path, content) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return out
    }
}
