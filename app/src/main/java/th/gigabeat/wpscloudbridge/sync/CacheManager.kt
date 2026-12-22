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
