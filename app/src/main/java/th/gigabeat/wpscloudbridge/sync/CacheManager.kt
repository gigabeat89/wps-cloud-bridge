package th.gigabeat.wpscloudbridge.sync

import android.os.Environment
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileDao
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File

class CacheManager(
    private val trackedFileDao: TrackedFileDao,
    val cacheRootDir: File = defaultCacheRootDir()
) {
    /**
     * Resolves the local cache path:
     * /sdcard/PCEngine/Documents/.cloud_work/<accountId>/<remoteFileId>/<sanitizedFileName>
     * NOTE: Intentionally NO .nomedia file here because Phase 0 spike confirmed MediaStore URI
     * is required for Read-Write opening in WPS Office PC (com.huawei.hsl).
     */
    fun localFileFor(accountId: String, remoteFileId: String, fileName: String): File {
        val safeAccount = FileUtils.sanitizeFileName(accountId)
        val safeRemoteId = FileUtils.sanitizeFileName(remoteFileId)
        val safeName = FileUtils.sanitizeFileName(fileName)
        return File(File(File(cacheRootDir, safeAccount), safeRemoteId), safeName)
    }

    fun ensureCacheRootExists(): File {
        if (!cacheRootDir.exists()) {
            cacheRootDir.mkdirs()
        }
        return cacheRootDir
    }

    fun calculateCacheSizeBytes(): Long {
        if (!cacheRootDir.exists()) return 0L
        return cacheRootDir.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }

    // WPS can save a new revision before the debounced watcher updates the database.
    // Fail closed on missing hashes, unreadable storage or a concurrent save.
    private suspend fun removeIfSafe(entity: TrackedFileEntity, force: Boolean = false): Boolean {
        val file = File(entity.localPath)
        if (!force && entity.syncStatus != SyncStatus.SYNCED) return false
        if (trackedFileDao.getByKey(entity.localKey) != entity) return false
        val safe = runCatching {
            if (!file.canonicalFile.toPath().startsWith(cacheRootDir.canonicalFile.toPath())) return false
            if (!file.isFile) return false
            if (!force) {
                val stamp = file.lastModified()
                val size = file.length()
                if (entity.lastSyncedSha256.isBlank() || FileUtils.sha256(file) != entity.lastSyncedSha256 ||
                    stamp != file.lastModified() || size != file.length()) return false
            }
            file.delete()
        }.getOrDefault(false)
        if (!safe) return false
        trackedFileDao.deleteByKey(entity.localKey)
        removeEmptyParents(file)
        return true
    }

    suspend fun runLruCleanup(
        maxAgeDays: Int,
        maxSizeBytes: Long,
        nowMillis: Long = System.currentTimeMillis(),
        activeKey: String? = null
    ): Int {
        val maxAge = maxAgeDays.coerceAtLeast(1) * DAY_MILLIS
        val tracked = trackedFileDao.getAll()
        var total = tracked.sumOf { File(it.localPath).length() }
        var removed = 0
        val candidates = tracked.filter { !it.isPinned && it.syncStatus == SyncStatus.SYNCED && it.localKey != activeKey }
        for (entry in candidates.sortedBy { it.lastOpenedAt }) {
            if (nowMillis - entry.lastOpenedAt <= maxAge && total <= maxSizeBytes) break
            val size = File(entry.localPath).length()
            if (removeIfSafe(entry)) {
                total -= size
                removed++
            }
        }
        return removed
    }

    data class OfflineClearResult(
        val removedCount: Int,
        val skippedUnsyncedCount: Int,
        val freedBytes: Long,
        val removedKeys: List<String> = emptyList()
    )

    sealed class SingleFileCacheClearResult {
        data class Cleared(val freedBytes: Long, val localKey: String) : SingleFileCacheClearResult()
        data class NeedsForceConfirmation(val fileName: String) : SingleFileCacheClearResult()
        data object NotCached : SingleFileCacheClearResult()
    }

    suspend fun clearFileCache(localKey: String, force: Boolean = false): SingleFileCacheClearResult {
        val entity = trackedFileDao.getByKey(localKey) ?: return SingleFileCacheClearResult.NotCached
        val f = File(entity.localPath)
        val size = f.length()
        return when {
            removeIfSafe(entity, force) -> SingleFileCacheClearResult.Cleared(size, localKey)
            !f.isFile -> SingleFileCacheClearResult.NotCached
            force -> throw java.io.IOException("Cannot clear cache: ${entity.fileName}")
            else -> SingleFileCacheClearResult.NeedsForceConfirmation(entity.fileName)
        }
    }

    suspend fun clearEvictableCache(activeKey: String? = null): Int =
        trackedFileDao.getAll().count { !it.isPinned && it.localKey != activeKey && removeIfSafe(it) }

    suspend fun clearSyncedOfflineFiles(activeKey: String? = null): OfflineClearResult =
        clearPinned(force = false, activeKey = activeKey)

    /**
     * Full clear of ALL pinned offline files, including files with unsynced local changes,
     * pending uploads, conflicts, or errors. Unpinned cache entries are preserved.
     */
    suspend fun clearAllOfflineFiles(): OfflineClearResult = clearPinned(force = true)

    private suspend fun clearPinned(force: Boolean, activeKey: String? = null): OfflineClearResult {
        val pinned = trackedFileDao.getAll().filter { it.isPinned }
        var removed = 0
        var freedBytes = 0L
        val removedKeys = mutableListOf<String>()

        for (entity in pinned) {
            val f = File(entity.localPath)
            val size = if (f.exists() && f.isFile) f.length() else 0L
            if (entity.localKey == activeKey || !removeIfSafe(entity, force)) continue
            removed++
            freedBytes += size
            removedKeys.add(entity.localKey)
        }

        return OfflineClearResult(
            removedCount = removed,
            skippedUnsyncedCount = pinned.size - removed,
            freedBytes = freedBytes,
            removedKeys = removedKeys
        )
    }

    fun deleteFileAndEmptyParents(file: File) {
        if (file.exists() && !file.delete()) return
        removeEmptyParents(file)
    }

    private fun removeEmptyParents(file: File) {
        var parent = file.parentFile
        while (parent != null && parent != cacheRootDir && parent.exists()) {
            val children = parent.listFiles()
            if (children == null || children.isNotEmpty()) break
            parent.delete()
            parent = parent.parentFile
        }
    }

    companion object {
        private const val DAY_MILLIS = 24L * 60L * 60L * 1000L

        fun defaultCacheRootDir(): File {
            val ext = Environment.getExternalStorageDirectory()
            return File(ext, "PCEngine/Documents/.cloud_work")
        }

        fun pcEngineDocumentsDir(): File {
            val ext = Environment.getExternalStorageDirectory()
            return File(ext, "PCEngine/Documents")
        }
    }
}
