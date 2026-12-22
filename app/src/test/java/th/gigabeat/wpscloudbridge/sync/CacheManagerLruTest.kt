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
}
