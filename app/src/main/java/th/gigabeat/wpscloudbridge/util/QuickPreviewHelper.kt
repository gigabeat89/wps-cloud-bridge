package th.gigabeat.wpscloudbridge.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import java.io.File
import java.io.FileInputStream
import java.util.Locale

enum class PreviewKind {
    PDF,
    IMAGE,
    TEXT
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

object QuickPreviewHelper {

    const val MAX_TEXT_PREVIEW_BYTES = 256 * 1024 // 256 KiB

    private val IMAGE_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif"
    )

    private val TEXT_EXTENSIONS = setOf(
        "txt", "md", "markdown", "csv", "tsv", "json", "xml", "yaml", "yml",
        "log", "ini", "conf", "cfg", "properties", "html", "htm", "css",
        "js", "mjs", "ts", "tsx", "jsx", "kt", "kts", "java", "py", "sh",
        "bash", "zsh", "sql", "c", "cpp", "cc", "h", "hpp", "gradle", "toml",
        "gitignore", "env"
    )

    fun detectKind(item: CloudItem): PreviewKind? {
        if (item.isFolder || item.isGoogleNativeDoc) return null
        return detectKind(item.name, item.mimeType)
    }

    fun detectKind(fileName: String, mimeType: String = ""): PreviewKind? {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime = mimeType.lowercase(Locale.ROOT)
        return when {
            ext == "pdf" || mime == "application/pdf" -> PreviewKind.PDF
            ext != "svg" && mime != "image/svg+xml" &&
                (ext in IMAGE_EXTENSIONS || mime.startsWith("image/")) -> PreviewKind.IMAGE
            ext in TEXT_EXTENSIONS ||
                (mime.startsWith("text/") && mime != "text/rtf") ||
                mime == "application/json" ||
                mime == "application/xml" ||
                mime == "application/javascript" -> PreviewKind.TEXT
            else -> null
        }
    }

    fun defaultOpenBehavior(item: CloudItem): DefaultOpenBehavior {
        if (item.isGoogleNativeDoc) return DefaultOpenBehavior.GOOGLE_DOCS
        return defaultOpenBehavior(item.name, item.mimeType)
    }

    fun defaultOpenBehavior(fileName: String, mimeType: String = ""): DefaultOpenBehavior {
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
        if (detectKind(fileName, mimeType) != null) {
            return DefaultOpenBehavior.QUICK_PREVIEW
        }
        return DefaultOpenBehavior.SYSTEM_APP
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
