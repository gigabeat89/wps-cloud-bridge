package th.gigabeat.wpscloudbridge.util

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory

sealed interface OfficePreviewDocument {
    data class Word(
        val blocks: List<WordBlock>,
        val isTruncated: Boolean
    ) : OfficePreviewDocument

    data class Spreadsheet(
        val sheets: List<SheetData>
    ) : OfficePreviewDocument

    data class Presentation(
        val slides: List<SlideData>,
        val isTruncated: Boolean
    ) : OfficePreviewDocument
}

sealed interface WordBlock {
    data class Paragraph(
        val text: String,
        val headingLevel: Int = 0,
        val isBullet: Boolean = false
    ) : WordBlock

    data class Table(
        val rows: List<List<String>>
    ) : WordBlock
}

data class SheetData(
    val name: String,
    val rows: List<List<String>>,
    val maxColumns: Int,
    val isTruncated: Boolean
)

data class SlideData(
    val number: Int,
    val title: String?,
    val paragraphs: List<String>,
    val tables: List<List<List<String>>> = emptyList()
)

/**
 * Lightweight, zero-dependency pure-Kotlin OOXML parser (.docx, .xlsx, .pptx)
 * using built-in ZipFile + SAXParser for fast offline Quick Look previews.
 */
object OfficeDocumentParser {

    private const val MAX_WORD_BLOCKS = 600
    private const val MAX_SHEET_ROWS = 250
    private const val MAX_SHEET_COLS = 35
    private const val MAX_SHEETS = 20
    private const val MAX_SLIDES = 80

    fun parse(file: File, fileName: String = file.name): OfficePreviewDocument? {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "docx" -> parseDocx(file)
            "xlsx" -> parseXlsx(file)
            "pptx" -> parsePptx(file)
            else -> null
        }
    }

    fun columnLabel(zeroBasedIndex: Int): String {
        var n = zeroBasedIndex + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    internal fun cellRefToColumnIndex(ref: String?): Int {
        if (ref.isNullOrBlank()) return -1
        var col = 0
        var hasLetter = false
        for (ch in ref) {
            val upper = ch.uppercaseChar()
            if (upper in 'A'..'Z') {
                hasLetter = true
                col = col * 26 + (upper - 'A' + 1)
            } else {
                break
            }
        }
        return if (hasLetter) col - 1 else -1
    }

    private fun parseXml(stream: InputStream, handler: DefaultHandler) {
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        factory.newSAXParser().parse(stream, handler)
    }

    private fun tagLocalName(localName: String?, qName: String?): String =
        if (!localName.isNullOrEmpty()) localName else qName.orEmpty().substringAfter(':')

    private fun Attributes.attrValue(name: String): String? {
        for (i in 0 until length) {
            val local = getLocalName(i)
            val q = getQName(i)
            if (local == name || q == name || q.substringAfter(':') == name) {
                return getValue(i)
            }
        }
        return null
    }

    private fun parseDocx(file: File): OfficePreviewDocument.Word {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry("word/document.xml")
                ?: return OfficePreviewDocument.Word(emptyList(), false)
            val blocks = ArrayList<WordBlock>()
            var truncated = false

            zip.getInputStream(entry).use { stream ->
                parseXml(stream, object : DefaultHandler() {
                    var inBody = false
                    var inTable = false
                    var inCell = false
                    var inParagraph = false
                    var inText = false
                    var currentHeading = 0
                    var currentBullet = false
                    val paragraphText = StringBuilder()
                    val currentTableRows = ArrayList<List<String>>()
                    val currentRowCells = ArrayList<String>()
                    val currentCellText = StringBuilder()

                    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                        if (truncated) return
                        when (tagLocalName(localName, qName)) {
                            "body" -> inBody = true
                            "tbl" -> if (inBody) {
                                inTable = true
                                currentTableRows.clear()
                            }
                            "tr" -> if (inTable) currentRowCells.clear()
                            "tc" -> if (inTable) {
                                inCell = true
                                currentCellText.setLength(0)
                            }
                            "p" -> if (inBody) {
                                inParagraph = true
                                currentHeading = 0
                                currentBullet = false
                                paragraphText.setLength(0)
                            }
                            "pStyle" -> if (inParagraph) {
                                val styleVal = attributes.attrValue("val").orEmpty()
                                currentHeading = parseHeadingLevel(styleVal)
                                if (styleVal.contains("List", ignoreCase = true)) currentBullet = true
                            }
                            "numPr" -> if (inParagraph) currentBullet = true
                            "t" -> if (inParagraph) inText = true
                            "tab" -> if (inParagraph) paragraphText.append("    ")
                            "br", "cr" -> if (inParagraph) paragraphText.append('\n')
                        }
                    }

                    override fun characters(ch: CharArray, start: Int, length: Int) {
                        if (!truncated && inText) {
                            paragraphText.append(ch, start, length)
                        }
                    }

                    override fun endElement(uri: String?, localName: String?, qName: String?) {
                        if (truncated) return
                        when (tagLocalName(localName, qName)) {
                            "t" -> inText = false
                            "p" -> if (inParagraph) {
                                inParagraph = false
                                val text = paragraphText.toString().trim()
                                if (inCell) {
                                    if (text.isNotEmpty()) {
                                        if (currentCellText.isNotEmpty()) currentCellText.append('\n')
                                        currentCellText.append(text)
                                    }
                                } else if (text.isNotEmpty()) {
                                    if (blocks.size < MAX_WORD_BLOCKS) {
                                        blocks.add(
                                            WordBlock.Paragraph(
                                                text = text,
                                                headingLevel = currentHeading,
                                                isBullet = currentBullet && currentHeading == 0
                                            )
                                        )
                                    } else {
                                        truncated = true
                                    }
                                }
                            }
                            "tc" -> if (inCell) {
                                inCell = false
                                currentRowCells.add(currentCellText.toString().trim())
                            }
                            "tr" -> if (inTable && currentRowCells.isNotEmpty()) {
                                currentTableRows.add(currentRowCells.toList())
                            }
                            "tbl" -> if (inTable) {
                                inTable = false
                                if (currentTableRows.isNotEmpty()) {
                                    if (blocks.size < MAX_WORD_BLOCKS) {
                                        blocks.add(WordBlock.Table(currentTableRows.toList()))
                                    } else {
                                        truncated = true
                                    }
                                }
                            }
                            "body" -> inBody = false
                        }
                    }
                })
            }
            return OfficePreviewDocument.Word(blocks = blocks, isTruncated = truncated)
        }
    }

    private fun parseHeadingLevel(styleVal: String): Int {
        val lower = styleVal.lowercase(Locale.ROOT)
        return when {
            lower == "title" -> 1
            lower.startsWith("heading") -> lower.removePrefix("heading").trim().toIntOrNull()?.coerceIn(1, 3) ?: 2
            lower == "subtitle" -> 2
            else -> 0
        }
    }

    private fun parseXlsx(file: File): OfficePreviewDocument.Spreadsheet {
        ZipFile(file).use { zip ->
            val sharedStrings = readSharedStrings(zip)
            val sheetTargets = resolveSheetTargets(zip).take(MAX_SHEETS)
            val sheets = sheetTargets.mapNotNull { (name, path) ->
                val entry = zip.getEntry(path) ?: return@mapNotNull null
                readWorksheet(zip, entry, name, sharedStrings)
            }
            return OfficePreviewDocument.Spreadsheet(sheets)
        }
    }

    private fun readSharedStrings(zip: ZipFile): List<String> {
        val entry = zip.getEntry("xl/sharedStrings.xml") ?: return emptyList()
        val list = ArrayList<String>()
        zip.getInputStream(entry).use { stream ->
            parseXml(stream, object : DefaultHandler() {
                var inSi = false
                var inT = false
                val current = StringBuilder()

                override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                    when (tagLocalName(localName, qName)) {
                        "si" -> {
                            inSi = true
                            current.setLength(0)
                        }
                        "t" -> if (inSi) inT = true
                    }
                }

                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (inT) current.append(ch, start, length)
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    when (tagLocalName(localName, qName)) {
                        "t" -> inT = false
                        "si" -> if (inSi) {
                            inSi = false
                            list.add(current.toString())
                        }
                    }
                }
            })
        }
        return list
    }

    private fun resolveSheetTargets(zip: ZipFile): List<Pair<String, String>> {
        val relsMap = HashMap<String, String>()
        zip.getEntry("xl/_rels/workbook.xml.rels")?.let { relsEntry ->
            zip.getInputStream(relsEntry).use { stream ->
                parseXml(stream, object : DefaultHandler() {
                    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                        if (tagLocalName(localName, qName) == "Relationship") {
                            val id = attributes.attrValue("Id")
                            val target = attributes.attrValue("Target")
                            if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                                val normalized = when {
                                    target.startsWith("/") -> target.removePrefix("/")
                                    target.startsWith("xl/") -> target
                                    else -> "xl/$target"
                                }
                                relsMap[id] = normalized
                            }
                        }
                    }
                })
            }
        }

        val ordered = ArrayList<Pair<String, String>>()
        zip.getEntry("xl/workbook.xml")?.let { wbEntry ->
            zip.getInputStream(wbEntry).use { stream ->
                parseXml(stream, object : DefaultHandler() {
                    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                        if (tagLocalName(localName, qName) == "sheet") {
                            val name = attributes.attrValue("name").orEmpty().ifBlank { "Sheet ${ordered.size + 1}" }
                            val relId = attributes.attrValue("id")
                            val path = relId?.let { relsMap[it] } ?: "xl/worksheets/sheet${ordered.size + 1}.xml"
                            ordered.add(name to path)
                        }
                    }
                })
            }
        }
        if (ordered.isNotEmpty()) return ordered

        val fallback = ArrayList<Pair<String, String>>()
        val enum = zip.entries()
        while (enum.hasMoreElements()) {
            val e = enum.nextElement()
            if (!e.isDirectory && e.name.startsWith("xl/worksheets/sheet") && e.name.endsWith(".xml")) {
                val num = e.name.removePrefix("xl/worksheets/sheet").removeSuffix(".xml").toIntOrNull() ?: 999
                fallback.add("Sheet $num" to e.name)
            }
        }
        return fallback.sortedBy { it.second }
    }

    private fun readWorksheet(
        zip: ZipFile,
        entry: ZipEntry,
        sheetName: String,
        sharedStrings: List<String>
    ): SheetData {
        val rows = ArrayList<List<String>>()
        var maxCols = 0
        var truncated = false
        zip.getInputStream(entry).use { stream ->
            parseXml(stream, object : DefaultHandler() {
                var inRow = false
                val rowCells = HashMap<Int, String>()
                var lastCol = -1
                var currentCellType: String? = null
                var currentCellCol = -1
                var inValue = false
                var inInlineStr = false
                var inInlineT = false
                val valueBuf = StringBuilder()
                val inlineBuf = StringBuilder()

                override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                    if (truncated) return
                    when (tagLocalName(localName, qName)) {
                        "row" -> {
                            inRow = true
                            rowCells.clear()
                            lastCol = -1
                        }
                        "c" -> if (inRow) {
                            currentCellType = attributes.attrValue("t")
                            val refCol = cellRefToColumnIndex(attributes.attrValue("r"))
                            currentCellCol = if (refCol >= 0) refCol else (lastCol + 1)
                            lastCol = currentCellCol
                        }
                        "v" -> if (inRow) {
                            inValue = true
                            valueBuf.setLength(0)
                        }
                        "is" -> if (inRow) {
                            inInlineStr = true
                            inlineBuf.setLength(0)
                        }
                        "t" -> if (inInlineStr) inInlineT = true
                    }
                }

                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (truncated) return
                    if (inValue) valueBuf.append(ch, start, length)
                    if (inInlineT) inlineBuf.append(ch, start, length)
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    if (truncated) return
                    when (tagLocalName(localName, qName)) {
                        "v" -> if (inValue) {
                            inValue = false
                            if (currentCellCol in 0 until MAX_SHEET_COLS) {
                                val raw = valueBuf.toString()
                                val value = when (currentCellType) {
                                    "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) }.orEmpty()
                                    "b" -> if (raw == "1") "TRUE" else "FALSE"
                                    else -> raw
                                }
                                if (value.isNotEmpty()) rowCells[currentCellCol] = value
                            }
                        }
                        "t" -> inInlineT = false
                        "is" -> if (inInlineStr) {
                            inInlineStr = false
                            if (currentCellCol in 0 until MAX_SHEET_COLS && inlineBuf.isNotEmpty()) {
                                rowCells[currentCellCol] = inlineBuf.toString()
                            }
                        }
                        "row" -> if (inRow) {
                            inRow = false
                            if (rowCells.isNotEmpty()) {
                                val rowMaxCol = (rowCells.keys.maxOrNull() ?: 0) + 1
                                if (rowMaxCol > maxCols) maxCols = rowMaxCol
                                if (rows.size < MAX_SHEET_ROWS) {
                                    rows.add(List(rowMaxCol) { idx -> rowCells[idx].orEmpty() })
                                } else {
                                    truncated = true
                                }
                            }
                        }
                    }
                }
            })
        }
        return SheetData(
            name = sheetName,
            rows = rows,
            maxColumns = maxCols,
            isTruncated = truncated
        )
    }

    private fun parsePptx(file: File): OfficePreviewDocument.Presentation {
        ZipFile(file).use { zip ->
            val slideEntries = ArrayList<Pair<Int, ZipEntry>>()
            val enum = zip.entries()
            while (enum.hasMoreElements()) {
                val e = enum.nextElement()
                if (!e.isDirectory && e.name.startsWith("ppt/slides/slide") && e.name.endsWith(".xml")) {
                    val num = e.name.removePrefix("ppt/slides/slide").removeSuffix(".xml").toIntOrNull()
                    if (num != null) slideEntries.add(num to e)
                }
            }
            slideEntries.sortBy { it.first }
            val truncated = slideEntries.size > MAX_SLIDES
            val slides = slideEntries.take(MAX_SLIDES).map { (num, entry) ->
                readSlide(zip, entry, num)
            }
            return OfficePreviewDocument.Presentation(slides = slides, isTruncated = truncated)
        }
    }

    private fun readSlide(zip: ZipFile, entry: ZipEntry, number: Int): SlideData {
        var title: String? = null
        val paragraphs = ArrayList<String>()
        val tables = ArrayList<List<List<String>>>()

        zip.getInputStream(entry).use { stream ->
            parseXml(stream, object : DefaultHandler() {
                var inShape = false
                var isTitleShape = false
                var inTable = false
                var inCell = false
                var inParagraph = false
                var inText = false
                val paragraphBuf = StringBuilder()
                val currentTableRows = ArrayList<List<String>>()
                val currentRowCells = ArrayList<String>()
                val currentCellBuf = StringBuilder()

                override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                    when (tagLocalName(localName, qName)) {
                        "sp" -> {
                            inShape = true
                            isTitleShape = false
                        }
                        "ph" -> if (inShape) {
                            val phType = attributes.attrValue("type").orEmpty()
                            if (phType == "title" || phType == "ctrTitle") isTitleShape = true
                        }
                        "tbl" -> {
                            inTable = true
                            currentTableRows.clear()
                        }
                        "tr" -> if (inTable) currentRowCells.clear()
                        "tc" -> if (inTable) {
                            inCell = true
                            currentCellBuf.setLength(0)
                        }
                        "p" -> {
                            inParagraph = true
                            paragraphBuf.setLength(0)
                        }
                        "t" -> if (inParagraph) inText = true
                        "br" -> if (inParagraph) paragraphBuf.append('\n')
                    }
                }

                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (inText) paragraphBuf.append(ch, start, length)
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    when (tagLocalName(localName, qName)) {
                        "t" -> inText = false
                        "p" -> if (inParagraph) {
                            inParagraph = false
                            val txt = paragraphBuf.toString().trim()
                            if (txt.isNotEmpty()) {
                                when {
                                    inCell -> {
                                        if (currentCellBuf.isNotEmpty()) currentCellBuf.append('\n')
                                        currentCellBuf.append(txt)
                                    }
                                    isTitleShape && title == null -> title = txt
                                    else -> paragraphs.add(txt)
                                }
                            }
                        }
                        "tc" -> if (inCell) {
                            inCell = false
                            currentRowCells.add(currentCellBuf.toString().trim())
                        }
                        "tr" -> if (inTable && currentRowCells.isNotEmpty()) {
                            currentTableRows.add(currentRowCells.toList())
                        }
                        "tbl" -> if (inTable) {
                            inTable = false
                            if (currentTableRows.isNotEmpty()) tables.add(currentTableRows.toList())
                        }
                        "sp" -> {
                            inShape = false
                            isTitleShape = false
                        }
                    }
                }
            })
        }
        return SlideData(number = number, title = title, paragraphs = paragraphs, tables = tables)
    }
}
