package th.gigabeat.wpscloudbridge.sync

import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File

internal fun isCleanLinkDestination(file: File, expectedHash: String): Boolean =
    !file.exists() || (expectedHash.isNotBlank() && !CacheManager.isLocalFileOpenInWps(file) &&
        FileUtils.sha256(file) == expectedHash)

internal suspend fun <T> installLinkCopy(upload: File, cache: File, checkDestination: suspend () -> T): T {
    val parent = requireNotNull(cache.parentFile)
    parent.mkdirs()
    val temp = File.createTempFile(".bridge_link_", ".tmp", parent)
    try {
        upload.copyTo(temp, overwrite = true)
        val previous = checkDestination()
        FileUtils.commitReplacement(temp, cache)
        return previous
    } finally {
        temp.delete()
    }
}

internal fun deleteUnchangedOriginal(source: File, cache: File, uploadedHash: String): Boolean =
    try {
        source.canonicalPath != cache.canonicalPath && uploadedHash.isNotBlank() &&
            FileUtils.sha256(source) == uploadedHash && !CacheManager.isLocalFileOpenInWps(source) &&
            source.delete()
    } catch (_: java.io.IOException) {
        false
    } catch (_: SecurityException) {
        false
    }
