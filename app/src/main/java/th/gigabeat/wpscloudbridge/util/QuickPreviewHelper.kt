package th.gigabeat.wpscloudbridge.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.zip.ZipFile

enum class PreviewKind {
    PDF,
    OFFICE,
    IMAGE,
    SVG,
    TEXT,
    VIDEO,
    AUDIO,
    ARCHIVE,
    INFO_CARD
}

enum class DefaultOpenBehavior {
    WPS_PC,
    QUICK_PREVIEW,
    GOOGLE_DOCS,
    SYSTEM_APP
}

data class TextPreviewContent(
    val text: String,
    val lineCount: Int,
    val isTruncated: Boolean,
    val totalBytes: Long
)

data class CsvPreviewData(
    val rows: List<List<String>>,
    val maxColumns: Int,
    val isTruncated: Boolean
)

data class ArchiveEntryInfo(
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val compressedBytes: Long
)

data class ArchivePreviewData(
    val entries: List<ArchiveEntryInfo>,
    val totalEntries: Int,
    val totalUncompressedBytes: Long,
    val isTruncated: Boolean
)

object QuickPreviewHelper {

    const val MAX_TEXT_PREVIEW_BYTES = 256 * 1024 // 256 KiB
    const val MAX_CSV_ROWS = 300
    const val MAX_CSV_COLS = 40
    const val MAX_ARCHIVE_ENTRIES = 500

    private val IMAGE_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif"
    )

    private val VIDEO_EXTENSIONS = setOf(
        "mp4", "mkv", "mov", "webm", "3gp", "m4v", "avi"
    )

    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "m4a", "wav", "flac", "ogg", "aac", "opus", "amr"
    )

    private val ARCHIVE_EXTENSIONS = setOf(
        "zip", "jar", "apk", "epub"
    )

    private val OOXML_EXTENSIONS = setOf(
        "docx", "xlsx", "pptx"
    )

    private val OFFICE_EXTENSIONS = setOf(
        "docx", "doc", "rtf", "wps",
        "xlsx", "xls", "et",
        "pptx", "ppt", "dps"
    )

    private val TEXT_EXTENSIONS = setOf(
        "txt", "md", "markdown", "csv", "tsv", "json", "xml", "yaml", "yml",
        "log", "ini", "conf", "cfg", "properties", "html", "htm", "css",
        "js", "mjs", "ts", "tsx", "jsx", "kt", "kts", "java", "py", "sh",
        "bash", "zsh", "sql", "c", "cpp", "cc", "h", "hpp", "gradle", "toml",
        "gitignore", "env"
    )

    fun isOoxmlFile(fileName: String): Boolean =
        fileName.substringAfterLast('.', "").lowercase(Locale.ROOT) in OOXML_EXTENSIONS

    fun isAnimatedImage(fileName: String, mimeType: String = ""): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime = mimeType.lowercase(Locale.ROOT)
        return ext == "gif" || mime == "image/gif"
    }

    fun isCsvOrTsv(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext == "csv" || ext == "tsv"
    }

    fun isMarkdown(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext == "md" || ext == "markdown"
    }

    fun isJson(fileName: String, mimeType: String = ""): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext == "json" || mimeType.equals("application/json", ignoreCase = true)
    }

    fun detectKind(item: CloudItem): PreviewKind {
        if (item.isFolder) return PreviewKind.INFO_CARD
        if (item.isGoogleNativeDoc) return PreviewKind.OFFICE
        return detectKind(item.name, item.mimeType)
    }

    fun detectKind(fileName: String, mimeType: String = ""): PreviewKind {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime = mimeType.lowercase(Locale.ROOT)
        return when {
            mime == CloudItem.GOOGLE_DOC_MIME ||
                mime == CloudItem.GOOGLE_SHEET_MIME ||
                mime == CloudItem.GOOGLE_SLIDE_MIME -> PreviewKind.OFFICE
            ext == "pdf" || mime == "application/pdf" -> PreviewKind.PDF
            ext in OFFICE_EXTENSIONS || mime == "text/rtf" ||
                mime.startsWith("application/vnd.openxmlformats-officedocument.") ||
                mime == "application/msword" ||
                mime == "application/vnd.ms-excel" ||
                mime == "application/vnd.ms-powerpoint" -> PreviewKind.OFFICE
            ext == "svg" || mime == "image/svg+xml" -> PreviewKind.SVG
            ext in IMAGE_EXTENSIONS || mime.startsWith("image/") -> PreviewKind.IMAGE
            ext in VIDEO_EXTENSIONS || mime.startsWith("video/") -> PreviewKind.VIDEO
            ext in AUDIO_EXTENSIONS || mime.startsWith("audio/") -> PreviewKind.AUDIO
            ext in ARCHIVE_EXTENSIONS || mime == "application/zip" ||
                mime == "application/x-zip-compressed" ||
                mime == "application/vnd.android.package-archive" -> PreviewKind.ARCHIVE
            ext in TEXT_EXTENSIONS ||
                (mime.startsWith("text/") && mime != "text/rtf") ||
                mime == "application/json" ||
                mime == "application/xml" ||
                mime == "application/javascript" -> PreviewKind.TEXT
            else -> PreviewKind.INFO_CARD
        }
    }

    fun defaultOpenBehavior(item: CloudItem): DefaultOpenBehavior {
        if (item.isGoogleNativeDoc) return DefaultOpenBehavior.GOOGLE_DOCS
        return defaultOpenBehavior(item.name, item.mimeType)
    }

    fun defaultOpenBehavior(fileName: String, mimeType: String = ""): DefaultOpenBehavior {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime = mimeType.lowercase(Locale.ROOT)
        if (mime == CloudItem.GOOGLE_DOC_MIME ||
            mime == CloudItem.GOOGLE_SHEET_MIME ||
            mime == CloudItem.GOOGLE_SLIDE_MIME
        ) {
            return DefaultOpenBehavior.GOOGLE_DOCS
        }
        if (CloudItem.isWpsDocument(fileName, mimeType)) {
            return DefaultOpenBehavior.WPS_PC
        }
        if (ext == "apk" || mime == "application/vnd.android.package-archive") {
            return DefaultOpenBehavior.SYSTEM_APP
        }
        return when (detectKind(fileName, mimeType)) {
            PreviewKind.IMAGE,
            PreviewKind.SVG,
            PreviewKind.TEXT,
            PreviewKind.VIDEO,
            PreviewKind.AUDIO,
            PreviewKind.ARCHIVE -> DefaultOpenBehavior.QUICK_PREVIEW
            PreviewKind.PDF,
            PreviewKind.OFFICE -> DefaultOpenBehavior.WPS_PC
            PreviewKind.INFO_CARD -> DefaultOpenBehavior.SYSTEM_APP
        }
    }

    fun loadTextPreview(file: File, maxBytes: Int = MAX_TEXT_PREVIEW_BYTES): TextPreviewContent {
        val totalBytes = file.length().coerceAtLeast(0L)
        val toRead = minOf(totalBytes, maxBytes.toLong()).toInt()
        val buffer = ByteArray(toRead)
        var offset = 0
        FileInputStream(file).use { input ->
            while (offset < toRead) {
                val read = input.read(buffer, offset, toRead - offset)
                if (read <= 0) break
                offset += read
            }
        }
        val decoded = String(buffer, 0, offset, Charsets.UTF_8)
        val lines = if (decoded.isEmpty()) 0 else decoded.count { it == '\n' } + 1
        return TextPreviewContent(
            text = decoded,
            lineCount = lines,
            isTruncated = totalBytes > maxBytes,
            totalBytes = totalBytes
        )
    }

    fun parseCsvPreview(
        text: String,
        delimiter: Char = ',',
        maxRows: Int = MAX_CSV_ROWS,
        maxCols: Int = MAX_CSV_COLS
    ): CsvPreviewData {
        val rows = ArrayList<List<String>>()
        val currentRow = ArrayList<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var truncated = false
        var i = 0
        val n = text.length

        fun finishRow() {
            if (currentRow.size < maxCols) {
                currentRow.add(cell.toString())
            }
            cell.setLength(0)
            if (currentRow.any { it.isNotEmpty() } || rows.isNotEmpty()) {
                if (rows.size < maxRows) {
                    rows.add(currentRow.toList())
                } else {
                    truncated = true
                }
            }
            currentRow.clear()
        }

        while (i < n && !truncated) {
            val ch = text[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < n && text[i + 1] == '"') {
                            cell.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        cell.append(ch)
                    }
                }
                ch == '"' && cell.isEmpty() -> {
                    inQuotes = true
                }
                ch == delimiter -> {
                    if (currentRow.size < maxCols) {
                        currentRow.add(cell.toString())
                    }
                    cell.setLength(0)
                }
                ch == '\r' -> {
                    if (i + 1 < n && text[i + 1] == '\n') i++
                    finishRow()
                }
                ch == '\n' -> {
                    finishRow()
                }
                else -> cell.append(ch)
            }
            i++
        }
        if (!truncated && (cell.isNotEmpty() || currentRow.isNotEmpty())) {
            finishRow()
        }
        val maxObservedCols = rows.maxOfOrNull { it.size } ?: 0
        return CsvPreviewData(
            rows = rows,
            maxColumns = maxObservedCols,
            isTruncated = truncated
        )
    }

    fun loadArchivePreview(file: File, maxEntries: Int = MAX_ARCHIVE_ENTRIES): ArchivePreviewData {
        ZipFile(file).use { zip ->
            val all = ArrayList<ArchiveEntryInfo>()
            var totalCount = 0
            var totalUncompressed = 0L
            val enum = zip.entries()
            while (enum.hasMoreElements()) {
                val e = enum.nextElement()
                totalCount++
                val size = e.size.coerceAtLeast(0L)
                totalUncompressed += size
                if (all.size < maxEntries) {
                    all.add(
                        ArchiveEntryInfo(
                            path = e.name,
                            isDirectory = e.isDirectory,
                            sizeBytes = size,
                            compressedBytes = e.compressedSize.coerceAtLeast(0L)
                        )
                    )
                }
            }
            all.sortWith(compareByDescending<ArchiveEntryInfo> { it.isDirectory }.thenBy { it.path.lowercase(Locale.ROOT) })
            return ArchivePreviewData(
                entries = all,
                totalEntries = totalCount,
                totalUncompressedBytes = totalUncompressed,
                isTruncated = totalCount > maxEntries
            )
        }
    }

    fun formatDurationMs(durationMs: Long): String {
        val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun isPdfFile(file: File): Boolean {
        if (!file.isFile || file.length() < 5L) return false
        val header = ByteArray(5)
        return runCatching {
            FileInputStream(file).use { it.read(header) == 5 } &&
                header[0] == '%'.code.toByte() &&
                header[1] == 'P'.code.toByte() &&
                header[2] == 'D'.code.toByte() &&
                header[3] == 'F'.code.toByte() &&
                header[4] == '-'.code.toByte()
        }.getOrDefault(false)
    }

    fun decodeSampledBitmap(file: File, maxDimensionPx: Int = 2048): Pair<Bitmap?, Pair<Int, Int>> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val origW = bounds.outWidth
        val origH = bounds.outHeight
        if (origW <= 0 || origH <= 0) return null to (0 to 0)

        var sampleSize = 1
        val maxSide = maxOf(origW, origH)
        while (maxSide / sampleSize > maxDimensionPx) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, opts)
        return bitmap to (origW to origH)
    }
}
