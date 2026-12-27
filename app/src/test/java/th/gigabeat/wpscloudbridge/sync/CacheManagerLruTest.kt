package th.gigabeat.wpscloudbridge.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileDao
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File

class FakeTrackedFileDao : TrackedFileDao {
    private val map = linkedMapOf<String, TrackedFileEntity>()
    private val state = MutableStateFlow<List<TrackedFileEntity>>(emptyList())

    private fun emit() {
        state.value = map.values.sortedByDescending { it.lastOpenedAt }
    }

    override fun observeAll(): Flow<List<TrackedFileEntity>> = state
    override suspend fun getAll(): List<TrackedFileEntity> = map.values.toList()
    override fun observePinned(): Flow<List<TrackedFileEntity>> = state.map { it.filter { e -> e.isPinned } }
    override fun observeAttentionNeeded(): Flow<List<TrackedFileEntity>> = state.map {
        it.filter { e -> e.syncStatus != SyncStatus.SYNCED }
    }
    override suspend fun getByKey(localKey: String): TrackedFileEntity? = map[localKey]
    override suspend fun getByLocalPath(localPath: String): TrackedFileEntity? = map.values.firstOrNull { it.localPath == localPath }
    override suspend fun getByAccount(accountId: String): List<TrackedFileEntity> = map.values.filter { it.accountId == accountId }
    override suspend fun upsert(entity: TrackedFileEntity) { map[entity.localKey] = entity; emit() }
    override suspend fun update(entity: TrackedFileEntity) { map[entity.localKey] = entity; emit() }
    override suspend fun updateStatus(localKey: String, status: SyncStatus, error: String?) {
        map[localKey]?.let { map[localKey] = it.copy(syncStatus = status, lastError = error) }; emit()
    }
    override suspend fun setPinned(localKey: String, pinned: Boolean) {
        map[localKey]?.let { map[localKey] = it.copy(isPinned = pinned) }; emit()
    }
    override suspend fun touchOpened(localKey: String, timestamp: Long) {
        map[localKey]?.let { map[localKey] = it.copy(lastOpenedAt = timestamp) }; emit()
    }
    override suspend fun deleteByKey(localKey: String) { map.remove(localKey); emit() }
    override suspend fun deleteIfSynced(key: String, hash: String) {
        if (map[key]?.let { !it.isActiveSyncState && it.lastSyncedSha256 == hash } == true) deleteByKey(key)
    }
    override suspend fun updateLocation(key: String, name: String, parent: String?, path: String) {
        map[key]?.let { update(it.copy(fileName = name, parentRemoteId = parent, remotePathDisplay = path)) }
    }
    override suspend fun deleteByAccount(accountId: String) {
        map.entries.removeAll { it.value.accountId == accountId }; emit()
    }
}

class CacheManagerLruTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun evictsExpiredAndOverSizeOnlyWhenSyncedAndUnpinned() = runTest {
        val dao = FakeTrackedFileDao()
        val root = tempFolder.newFolder("cache")
        val cache = CacheManager(dao, root)
        val day = 24L * 60L * 60L * 1000L
        val now = 100L * day

        fun seed(id: String, sizeBytes: Int, ageDays: Long, status: SyncStatus, pinned: Boolean): File {
            val f = cache.localFileFor("acc1", id, "$id.docx")
            f.parentFile?.mkdirs()
            f.writeBytes(ByteArray(sizeBytes) { 1 })
            return f.also {
                val e = TrackedFileEntity(
                    localKey = TrackedFileEntity.keyOf("acc1", id),
                    accountId = "acc1",
                    provider = CloudProviderType.GOOGLE_DRIVE,
                    remoteFileId = id,
                    fileName = "$id.docx",
                    mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    localPath = it.absolutePath,
                    lastSyncedSha256 = FileUtils.sha256(it),
                    fileSizeBytes = sizeBytes.toLong(),
                    syncStatus = status,
                    isPinned = pinned,
                    lastOpenedAt = now - ageDays * day
                )
                kotlinx.coroutines.runBlocking { dao.upsert(e) }
            }
        }

        val expired = seed("old_synced", 100, ageDays = 10, status = SyncStatus.SYNCED, pinned = false)
        val oldPinned = seed("old_pinned", 100, ageDays = 30, status = SyncStatus.SYNCED, pinned = true)
        val oldDirty = seed("old_dirty", 100, ageDays = 30, status = SyncStatus.PENDING_UPLOAD, pinned = false)
        val midSynced = seed("mid_synced", 200, ageDays = 3, status = SyncStatus.SYNCED, pinned = false)
        val newSynced = seed("new_synced", 200, ageDays = 1, status = SyncStatus.SYNCED, pinned = false)

        // Cap at 450 bytes -> should evict expired (100) + mid_synced (200), keeping oldPinned + oldDirty + newSynced (400)
        val removed = cache.runLruCleanup(maxAgeDays = 7, maxSizeBytes = 450L, nowMillis = now)

        assertEquals(2, removed)
        assertFalse(expired.exists())
        assertFalse(midSynced.exists())
        assertTrue(oldPinned.exists())
        assertTrue(oldDirty.exists())
        assertTrue(newSynced.exists())
    }

    @Test
    fun clearSyncedOfflineFiles_removesOnlySyncedPinnedAndPreservesUnsyncedAndUnpinned() = runTest {
        val dao = FakeTrackedFileDao()
        val root = tempFolder.newFolder("cache_synced_offline")
        val cache = CacheManager(dao, root)

        suspend fun seed(
            id: String,
            content: ByteArray,
            status: SyncStatus,
            pinned: Boolean,
            mutateAfterHash: Boolean = false
        ): File {
            val f = cache.localFileFor("acc1", id, "$id.docx")
            f.parentFile?.mkdirs()
            f.writeBytes(content)
            val syncedHash = FileUtils.sha256(f)
            if (mutateAfterHash) {
                f.writeBytes(content + byteArrayOf(9, 9))
            }
            dao.upsert(
                TrackedFileEntity(
                    localKey = TrackedFileEntity.keyOf("acc1", id),
                    accountId = "acc1",
                    provider = CloudProviderType.GOOGLE_DRIVE,
                    remoteFileId = id,
                    fileName = "$id.docx",
                    mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    localPath = f.absolutePath,
                    lastSyncedSha256 = syncedHash,
                    fileSizeBytes = f.length(),
                    syncStatus = status,
                    isPinned = pinned
                )
            )
            return f
        }

        val syncedPinned = seed("synced_pinned", ByteArray(120) { 1 }, SyncStatus.SYNCED, pinned = true)
        val dirtyHashPinned = seed("dirty_hash_pinned", ByteArray(80) { 2 }, SyncStatus.SYNCED, pinned = true, mutateAfterHash = true)
        val pendingPinned = seed("pending_pinned", ByteArray(90) { 3 }, SyncStatus.PENDING_UPLOAD, pinned = true)
        val uploadingPinned = seed("uploading_pinned", ByteArray(95) { 4 }, SyncStatus.UPLOADING, pinned = true)
        val conflictPinned = seed("conflict_pinned", ByteArray(100) { 5 }, SyncStatus.CONFLICT, pinned = true)
        val errorPinned = seed("error_pinned", ByteArray(110) { 6 }, SyncStatus.ERROR, pinned = true)
        val syncedUnpinned = seed("synced_unpinned", ByteArray(150) { 7 }, SyncStatus.SYNCED, pinned = false)

        val result = cache.clearSyncedOfflineFiles()

        assertEquals(1, result.removedCount)
        assertEquals(5, result.skippedUnsyncedCount)
        assertEquals(120L, result.freedBytes)
        assertEquals(listOf(TrackedFileEntity.keyOf("acc1", "synced_pinned")), result.removedKeys)

        assertFalse(syncedPinned.exists())
        assertEquals(null, dao.getByKey(TrackedFileEntity.keyOf("acc1", "synced_pinned")))

        assertTrue(dirtyHashPinned.exists())
        assertTrue(pendingPinned.exists())
        assertTrue(uploadingPinned.exists())
        assertTrue(conflictPinned.exists())
        assertTrue(errorPinned.exists())
        assertTrue(syncedUnpinned.exists())
        assertEquals(6, dao.getAll().size)
    }

    @Test
    fun clearAllOfflineFiles_removesAllPinnedIncludingUnsyncedAndPreservesUnpinned() = runTest {
        val dao = FakeTrackedFileDao()
        val root = tempFolder.newFolder("cache_full_offline")
        val cache = CacheManager(dao, root)

        suspend fun seed(id: String, sizeBytes: Int, status: SyncStatus, pinned: Boolean): File {
            val f = cache.localFileFor("acc1", id, "$id.docx")
            f.parentFile?.mkdirs()
            f.writeBytes(ByteArray(sizeBytes) { 1 })
            dao.upsert(
                TrackedFileEntity(
                    localKey = TrackedFileEntity.keyOf("acc1", id),
                    accountId = "acc1",
                    provider = CloudProviderType.ONEDRIVE,
                    remoteFileId = id,
                    fileName = "$id.docx",
                    mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    localPath = f.absolutePath,
                    lastSyncedSha256 = FileUtils.sha256(f),
                    fileSizeBytes = sizeBytes.toLong(),
                    syncStatus = status,
                    isPinned = pinned
                )
            )
            return f
        }

        val syncedPinned = seed("synced_pinned", 100, SyncStatus.SYNCED, pinned = true)
        val pendingPinned = seed("pending_pinned", 200, SyncStatus.PENDING_UPLOAD, pinned = true)
        val conflictPinned = seed("conflict_pinned", 300, SyncStatus.CONFLICT, pinned = true)
        val errorPinned = seed("error_pinned", 400, SyncStatus.ERROR, pinned = true)
        val unpinnedSynced = seed("unpinned_synced", 150, SyncStatus.SYNCED, pinned = false)
        val unpinnedPending = seed("unpinned_pending", 250, SyncStatus.PENDING_UPLOAD, pinned = false)

        val result = cache.clearAllOfflineFiles()

        assertEquals(4, result.removedCount)
        assertEquals(0, result.skippedUnsyncedCount)
        assertEquals(1000L, result.freedBytes)
        assertFalse(syncedPinned.exists())
        assertFalse(pendingPinned.exists())
        assertFalse(conflictPinned.exists())
        assertFalse(errorPinned.exists())
        assertTrue(unpinnedSynced.exists())
        assertTrue(unpinnedPending.exists())
        assertEquals(2, dao.getAll().size)
    }

    @Test
    fun clearFileCache_clearsSyncedFileAndProtectsUnsyncedUnlessForced() = runTest {
        val dao = FakeTrackedFileDao()
        val root = tempFolder.newFolder("cache_single_file")
        val cache = CacheManager(dao, root)

        val syncedFile = cache.localFileFor("acc1", "f1", "report.docx").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(256) { 5 })
        }
        val syncedKey = TrackedFileEntity.keyOf("acc1", "f1")
        dao.upsert(
            TrackedFileEntity(
                localKey = syncedKey,
                accountId = "acc1",
                provider = CloudProviderType.ONEDRIVE,
                remoteFileId = "f1",
                fileName = "report.docx",
                mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                localPath = syncedFile.absolutePath,
                lastSyncedSha256 = FileUtils.sha256(syncedFile),
                fileSizeBytes = 256L,
                syncStatus = SyncStatus.SYNCED,
                isPinned = true
            )
        )

        val dirtyFile = cache.localFileFor("acc1", "f2", "draft.xlsx").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(512) { 7 })
        }
        val dirtyHash = FileUtils.sha256(dirtyFile)
        dirtyFile.writeBytes(ByteArray(600) { 8 })
        val dirtyKey = TrackedFileEntity.keyOf("acc1", "f2")
        dao.upsert(
            TrackedFileEntity(
                localKey = dirtyKey,
                accountId = "acc1",
                provider = CloudProviderType.GOOGLE_DRIVE,
                remoteFileId = "f2",
                fileName = "draft.xlsx",
                mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                localPath = dirtyFile.absolutePath,
                lastSyncedSha256 = dirtyHash,
                fileSizeBytes = 600L,
                syncStatus = SyncStatus.SYNCED,
                isPinned = false
            )
        )

        val cleared = cache.clearFileCache(syncedKey)
        assertEquals(CacheManager.SingleFileCacheClearResult.Cleared(256L, syncedKey), cleared)
        assertFalse(syncedFile.exists())
        assertEquals(null, dao.getByKey(syncedKey))

        val needsConfirm = cache.clearFileCache(dirtyKey)
        assertEquals(CacheManager.SingleFileCacheClearResult.NeedsForceConfirmation("draft.xlsx"), needsConfirm)
        assertTrue(dirtyFile.exists())

        val forced = cache.clearFileCache(dirtyKey, force = true)
        assertEquals(CacheManager.SingleFileCacheClearResult.Cleared(600L, dirtyKey), forced)
        assertFalse(dirtyFile.exists())
        assertEquals(null, dao.getByKey(dirtyKey))

        assertEquals(CacheManager.SingleFileCacheClearResult.NotCached, cache.clearFileCache("missing"))
    }
}
