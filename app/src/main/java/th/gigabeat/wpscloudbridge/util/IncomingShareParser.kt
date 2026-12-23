package th.gigabeat.wpscloudbridge.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.domain.model.IncomingShareBatch
import th.gigabeat.wpscloudbridge.domain.model.StagedShareFile
import th.gigabeat.wpscloudbridge.domain.model.generateUniqueName
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

object IncomingShareParser {

    fun isShareIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return false
        return intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE
    }

    fun extractSharedUris(intent: Intent): List<Uri> {
        val uris = LinkedHashSet<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val extraUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (extraUri != null) uris += extraUri
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                list?.forEach { uri -> if (uri != null) uris += uri }
            }
        }
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris += it }
            }
        }
        return uris.toList()
    }

    suspend fun stageSharedIntent(context: Context, intent: Intent): IncomingShareBatch? =
        withContext(Dispatchers.IO) {
            val uris = extractSharedUris(intent)
            if (uris.isEmpty()) return@withContext null

            val sessionId = UUID.randomUUID().toString()
            val sessionDir = File(context.cacheDir, "incoming_shares/$sessionId").apply { mkdirs() }
            val resolver = context.contentResolver
            val staged = mutableListOf<StagedShareFile>()
            val usedNames = mutableSetOf<String>()

            for ((index, uri) in uris.withIndex()) {
                try {
                    val mimeFromResolver = resolver.getType(uri)
                        ?.takeIf { it.isNotBlank() && it != "*/*" }
                        ?: intent.type?.takeIf { it.isNotBlank() && it != "*/*" }
                    val rawName = resolveDisplayName(context, uri, mimeFromResolver, index + 1)
                    val safeBaseName = FileUtils.sanitizeFileName(rawName)
                    val uniqueDisplayName = generateUniqueName(safeBaseName, isFolder = false, existingLowerNames = usedNames)
                    usedNames += uniqueDisplayName.lowercase(Locale.ROOT)

                    val resolvedMime = mimeFromResolver ?: FileUtils.mimeTypeForFileName(uniqueDisplayName)
                    val destFile = File(sessionDir, "${index}_$uniqueDisplayName")
                    resolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output, bufferSize = 16 * 1024)
                            output.flush()
                        }
                    } ?: continue

                    staged += StagedShareFile(
                        file = destFile,
                        displayName = uniqueDisplayName,
                        mimeType = resolvedMime,
                        sizeBytes = destFile.length()
                    )
                } catch (_: Exception) {
                    // Skip unreadable URI and continue staging any remaining shared files
                }
            }

            if (staged.isEmpty()) {
                sessionDir.deleteRecursively()
                return@withContext null
            }
            IncomingShareBatch(sessionId = sessionId, sessionDir = sessionDir, files = staged)
        }

    internal fun resolveFallbackName(rawPathSegment: String?, mimeType: String?, index: Int): String {
        val candidate = rawPathSegment
            ?.substringAfterLast('/')
            ?.substringAfterLast(':')
            ?.takeIf { it.isNotBlank() }
        if (candidate != null) {
            if (candidate.contains('.')) return candidate
            val ext = extensionForMime(mimeType)
            return if (ext != null) "$candidate.$ext" else candidate
        }
        val ext = extensionForMime(mimeType)
        return if (ext != null) "shared_file_$index.$ext" else "shared_file_$index"
    }

    private fun resolveDisplayName(context: Context, uri: Uri, mimeType: String?, index: Int): String {
        var queried: String? = null
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (col >= 0) {
                        queried = cursor.getString(col)?.takeIf { it.isNotBlank() }
                    }
                }
            }
        } catch (_: Exception) {
            // Fall back to URI last path segment
        }
        if (!queried.isNullOrBlank()) {
            val name = queried!!
            if (name.contains('.')) return name
            val ext = extensionForMime(mimeType)
            return if (ext != null) "$name.$ext" else name
        }
        return resolveFallbackName(uri.lastPathSegment, mimeType, index)
    }

    private fun extensionForMime(mimeType: String?): String? {
        if (mimeType.isNullOrBlank() || mimeType == "*/*" || mimeType == "application/octet-stream") return null
        return when (mimeType.lowercase(Locale.ROOT)) {
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
            "application/msword" -> "doc"
            "application/vnd.ms-excel" -> "xls"
            "application/vnd.ms-powerpoint" -> "ppt"
            "application/pdf" -> "pdf"
            "text/plain" -> "txt"
            "text/csv" -> "csv"
            else -> runCatching { MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) }.getOrNull()
                ?.takeIf { it.isNotBlank() }
        }
    }
}
