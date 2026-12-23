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

    /**
     * Runs LRU cleanup removing ONLY files where syncStatus == SYNCED && !isPinned
     * that exceed maxAgeDays or cause total size to exceed maxSizeBytes.
     */
    suspend fun runLruCleanup(
        maxAgeDays: Int,
        maxSizeBytes: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        val maxAgeMillis = maxAgeDays.toLong().coerceAtLeast(1L) * DAY_MILLIS
        val allTracked = trackedFileDao.getAll()
        val deletedKeys = mutableListOf<String>()

        // Step 1: Remove expired synced unpinned files
        val remaining = mutableListOf<TrackedFileEntity>()
        for (entity in allTracked) {
            val f = File(entity.localPath)
            if (!f.exists()) {
                if (entity.syncStatus == SyncStatus.SYNCED) {
                    deletedKeys.add(entity.localKey)
                    continue
                }
                remaining.add(entity)
                continue
            }

            val ageMillis = nowMillis - entity.lastOpenedAt
            val canEvict = entity.syncStatus == SyncStatus.SYNCED && !entity.isPinned
            if (canEvict && ageMillis > maxAgeMillis) {
                deleteFileAndEmptyParents(f)
                deletedKeys.add(entity.localKey)
            } else {
                remaining.add(entity)
            }
        }

        // Step 2: Enforce total size cap by oldest lastOpenedAt first (evictable only)
        var currentTotal = remaining.sumOf { File(it.localPath).takeIf { f -> f.exists() }?.length() ?: 0L }
        if (currentTotal > maxSizeBytes) {
            val candidates = remaining
                .filter { it.syncStatus == SyncStatus.SYNCED && !it.isPinned }
                .sortedBy { it.lastOpenedAt }
            for (entity in candidates) {
                if (currentTotal <= maxSizeBytes) break
                val f = File(entity.localPath)
                val size = if (f.exists()) f.length() else 0L
                deleteFileAndEmptyParents(f)
                deletedKeys.add(entity.localKey)
                currentTotal -= size
            }
        }

        for (key in deletedKeys) {
            trackedFileDao.deleteByKey(key)
        }
        return deletedKeys.size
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
        val exists = f.exists() && f.isFile
        val isEffectivelySynced = entity.syncStatus == SyncStatus.SYNCED && (
            !exists ||
                entity.lastSyncedSha256.isBlank() ||
                FileUtils.sha256(f) == entity.lastSyncedSha256
            )
        if (!force && !isEffectivelySynced) {
            return SingleFileCacheClearResult.NeedsForceConfirmation(entity.fileName)
        }
        val size = if (exists) f.length() else 0L
        deleteFileAndEmptyParents(f)
        trackedFileDao.deleteByKey(entity.localKey)
        return SingleFileCacheClearResult.Cleared(freedBytes = size, localKey = entity.localKey)
    }

    suspend fun clearEvictableCache(): Int {
        val allTracked = trackedFileDao.getAll()
        var removed = 0
        for (entity in allTracked) {
            if (entity.syncStatus == SyncStatus.SYNCED && !entity.isPinned) {
                deleteFileAndEmptyParents(File(entity.localPath))
                trackedFileDao.deleteByKey(entity.localKey)
                removed++
            }
        }
        return removed
    }

    /**
     * Removes ONLY pinned offline files that are safely synced (status == SYNCED and no
     * unuploaded local file modifications). Unsynced offline files and unpinned cache entries
     * are preserved.
     */
    suspend fun clearSyncedOfflineFiles(): OfflineClearResult {
        val pinned = trackedFileDao.getAll().filter { it.isPinned }
        var removed = 0
        var skippedUnsynced = 0
        var freedBytes = 0L
        val removedKeys = mutableListOf<String>()

        for (entity in pinned) {
            val f = File(entity.localPath)
            val exists = f.exists() && f.isFile
            val isEffectivelySynced = entity.syncStatus == SyncStatus.SYNCED && (
                !exists ||
                    entity.lastSyncedSha256.isBlank() ||
                    FileUtils.sha256(f) == entity.lastSyncedSha256
                )
            if (isEffectivelySynced) {
                val size = if (exists) f.length() else 0L
                deleteFileAndEmptyParents(f)
                trackedFileDao.deleteByKey(entity.localKey)
                removed++
                freedBytes += size
                removedKeys.add(entity.localKey)
            } else {
                skippedUnsynced++
            }
        }

        return OfflineClearResult(
            removedCount = removed,
            skippedUnsyncedCount = skippedUnsynced,
            freedBytes = freedBytes,
            removedKeys = removedKeys
        )
    }

    /**
     * Full clear of ALL pinned offline files, including files with unsynced local changes,
     * pending uploads, conflicts, or errors. Unpinned cache entries are preserved.
     */
    suspend fun clearAllOfflineFiles(): OfflineClearResult {
        val pinned = trackedFileDao.getAll().filter { it.isPinned }
        var removed = 0
        var freedBytes = 0L
        val removedKeys = mutableListOf<String>()

        for (entity in pinned) {
            val f = File(entity.localPath)
            val size = if (f.exists() && f.isFile) f.length() else 0L
            deleteFileAndEmptyParents(f)
            trackedFileDao.deleteByKey(entity.localKey)
            removed++
            freedBytes += size
            removedKeys.add(entity.localKey)
        }

        return OfflineClearResult(
            removedCount = removed,
            skippedUnsyncedCount = 0,
            freedBytes = freedBytes,
            removedKeys = removedKeys
        )
    }

    fun deleteFileAndEmptyParents(file: File) {
        if (file.exists()) file.delete()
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
