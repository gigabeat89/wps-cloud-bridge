package th.gigabeat.wpscloudbridge.util

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FileUtils {
    private val ILLEGAL_CHARS_REGEX = Regex("[\\x00/\\\\:*?\"<>|]")

    /** The staging file must live alongside the destination. On failure leave the original alone. */
    fun commitReplacement(staged: File, destination: File) {
        java.nio.file.Files.move(staged.toPath(), destination.toPath(),
            java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }

    fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(ILLEGAL_CHARS_REGEX, "_").trim()
        return cleaned.ifEmpty { "untitled" }
    }

    fun sha256(file: File): String {
        if (!file.exists() || !file.isFile) return ""
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun mimeTypeForFileName(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "doc" -> "application/msword"
            "dotx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.template"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "xls" -> "application/vnd.ms-excel"
            "xltx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.template"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "ppt" -> "application/vnd.ms-powerpoint"
            "potx" -> "application/vnd.openxmlformats-officedocument.presentationml.template"
            "ppsx" -> "application/vnd.openxmlformats-officedocument.presentationml.slideshow"
            "pdf" -> "application/pdf"
            "wps" -> "application/wps"
            "et" -> "application/et"
            "dps" -> "application/dps"
            "csv" -> "text/csv"
            "txt" -> "text/plain"
            "rtf" -> "application/rtf"
            "md" -> "text/markdown"
            "json" -> "application/json"
            "xml" -> "application/xml"
            "html", "htm" -> "text/html"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "m4a" -> "audio/mp4"
            "zip" -> "application/zip"
            "rar" -> "application/vnd.rar"
            "7z" -> "application/x-7z-compressed"
            "apk" -> "application/vnd.android.package-archive"
            else -> "application/octet-stream"
        }
    }

    fun buildSafeCopyName(originalName: String, nowMillis: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(Date(nowMillis))
        val dotIndex = originalName.lastIndexOf('.')
        return if (dotIndex > 0 && dotIndex < originalName.length - 1) {
            val base = originalName.substring(0, dotIndex)
            val ext = originalName.substring(dotIndex + 1)
            "$base (MatePad Copy $stamp).$ext"
        } else {
            "$originalName (MatePad Copy $stamp)"
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun isWpsTempOrLockFile(fileName: String): Boolean {
        if (fileName.isEmpty()) return true
        val lower = fileName.lowercase(Locale.ROOT)
        if (lower.startsWith(".")) return true // covers .~lock files observed on MatePad & hidden dotfiles
        if (lower.startsWith("~")) return true
        if (lower.endsWith(".tmp")) return true
        if (lower.endsWith(".bak")) return true
        if (lower.endsWith(".part")) return true
        if (lower.startsWith(".wps")) return true
        if (lower.endsWith(".swp")) return true
        return false
    }
}
