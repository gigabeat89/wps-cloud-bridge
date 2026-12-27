package th.gigabeat.wpscloudbridge.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogDao
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.cloud.CloudProvider
import th.gigabeat.wpscloudbridge.domain.model.CloudAccountProfile
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.ConflictResolutionChoice
import th.gigabeat.wpscloudbridge.domain.model.UploadResult
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File

private class FakeSyncLogDao : SyncLogDao {
    val logs = mutableListOf<SyncLogEntity>()
    private val flow = MutableStateFlow<List<SyncLogEntity>>(emptyList())
    override fun observeRecent(limit: Int): Flow<List<SyncLogEntity>> = flow
    override suspend fun insert(log: SyncLogEntity) { logs.add(log); flow.value = logs.toList() }
    override suspend fun pruneOlderThan(olderThan: Long) { logs.removeAll { it.timestamp < olderThan } }
    override suspend fun clearAll() { logs.clear(); flow.value = emptyList() }
}

private class StubConflictProvider : CloudProvider {
    override val type = CloudProviderType.ONEDRIVE
    var uploadedNewName: String? = null
    var lastForceOverwrite: Boolean? = null
    var nextUploadResult: UploadResult? = null

    override suspend fun getAccountProfile(accountId: String) = CloudAccountProfile("a", "e@x", "U")
    override suspend fun listChildren(accountId: String, folderId: String?) = emptyList<CloudItem>()
    override suspend fun searchFiles(accountId: String, query: String, folderId: String?) = emptyList<CloudItem>()
    override suspend fun getMetadata(accountId: String, fileId: String) =
        CloudItem(fileId, "budget.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", false, eTag = "etag-remote-2")
    override suspend fun downloadFile(accountId: String, fileId: String, destFile: File, onProgress: (Long, Long) -> Unit): CloudItem {
        destFile.parentFile?.mkdirs()
        destFile.writeText("REMOTE_CONTENT")
        return getMetadata(accountId, fileId)
    }
    override suspend fun uploadUpdate(accountId: String, item: TrackedFileEntity, sourceFile: File, forceOverwrite: Boolean): UploadResult {
        lastForceOverwrite = forceOverwrite
        return nextUploadResult ?: UploadResult.Success(getMetadata(accountId, item.remoteFileId).copy(eTag = "etag-new"))
    }
    override suspend fun uploadNewFile(
        accountId: String,
        parentFolderId: String?,
        fileName: String,
        mimeType: String,
        sourceFile: File,
        onProgress: (Long, Long) -> Unit
    ): CloudItem {
        uploadedNewName = fileName
        return CloudItem("new-id-99", fileName, mimeType, false, parentId = parentFolderId, eTag = "etag-copy")
    }
    override suspend fun createFolder(accountId: String, parentFolderId: String?, folderName: String) =
        CloudItem("f", folderName, "folder", true)
    override suspend fun renameItem(accountId: String, fileId: String, newName: String) =
        getMetadata(accountId, fileId).copy(name = newName)
    override suspend fun moveToTrash(accountId: String, fileId: String) = Unit
    override suspend fun createShareLink(accountId: String, fileId: String) = "https://example.com/$fileId"
}

class ConflictResolverTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun safeCopyFormatsThaiNameAndResolvesConflict() = runTest {
        val dao = FakeTrackedFileDao()
        val logDao = FakeSyncLogDao()
        val cache = CacheManager(dao, tempFolder.newFolder("cache"))
        val provider = StubConflictProvider()
        val resolver = ConflictResolver(dao, logDao, cache, SyncMessages { _, _ -> "test" }) { provider }

        val local = cache.localFileFor("acc1", "orig1", "งบประมาณ.xlsx")
        local.parentFile?.mkdirs()
        local.writeText("LOCAL_EDITS")
        val entity = TrackedFileEntity(
            localKey = "acc1_orig1",
            accountId = "acc1",
            provider = CloudProviderType.ONEDRIVE,
            remoteFileId = "orig1",
            parentRemoteId = "folder1",
            fileName = "งบประมาณ.xlsx",
            mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            localPath = local.absolutePath,
            syncStatus = SyncStatus.CONFLICT
        )
        dao.upsert(entity)

        val outcome = resolver.resolve(entity, ConflictResolutionChoice.SAFE_COPY, nowMillis = 1766246400000L)
        assertTrue(outcome is ConflictResolver.ResolutionOutcome.ResolvedAsSafeCopy)
        val expectedPattern = Regex("^งบประมาณ \\(MatePad Copy \\d{4}-\\d{2}-\\d{2} \\d{4}\\)\\.xlsx$")
        assertTrue(
            "Unexpected safe copy name: ${provider.uploadedNewName}",
            expectedPattern.matches(provider.uploadedNewName.orEmpty())
        )
        assertEquals(SyncStatus.SYNCED, dao.getByKey("acc1_orig1")?.syncStatus)
        assertEquals(SyncStatus.SYNCED, dao.getByKey("acc1_new-id-99")?.syncStatus)
        assertEquals("LOCAL_EDITS", File((outcome as ConflictResolver.ResolutionOutcome.ResolvedAsSafeCopy).newTrackedFile.localPath).readText())
    }

    @Test
    fun overwriteCloudPassesForceFlagAndDownloadRemoteReplacesLocal() = runTest {
        val dao = FakeTrackedFileDao()
        val logDao = FakeSyncLogDao()
        val cache = CacheManager(dao, tempFolder.newFolder("cache2"))
        val provider = StubConflictProvider()
        val resolver = ConflictResolver(dao, logDao, cache, SyncMessages { _, _ -> "test" }) { provider }

        val local = cache.localFileFor("acc1", "orig2", "report.docx")
        local.parentFile?.mkdirs()
        local.writeText("LOCAL")
        val entity = TrackedFileEntity(
            localKey = "acc1_orig2",
            accountId = "acc1",
            provider = CloudProviderType.ONEDRIVE,
            remoteFileId = "orig2",
            fileName = "report.docx",
            mimeType = FileUtils.mimeTypeForFileName("report.docx"),
            localPath = local.absolutePath,
            syncStatus = SyncStatus.CONFLICT
        )
        dao.upsert(entity)

        val overwrite = resolver.resolve(entity, ConflictResolutionChoice.OVERWRITE_CLOUD)
        assertTrue(overwrite is ConflictResolver.ResolutionOutcome.OverwrittenCloud)
        assertEquals(true, provider.lastForceOverwrite)

        val download = resolver.resolve(entity, ConflictResolutionChoice.DOWNLOAD_REMOTE)
        assertTrue(download is ConflictResolver.ResolutionOutcome.DownloadedRemote)
        assertEquals("REMOTE_CONTENT", local.readText())
    }

    @Test
    fun overwriteCloud_whenLocked_returnsStillConflictingWithLockedMessage() = runTest {
        val dao = FakeTrackedFileDao()
        val logDao = FakeSyncLogDao()
        val cache = CacheManager(dao, tempFolder.newFolder("cache3"))
        val provider = StubConflictProvider()
        val resolver = ConflictResolver(dao, logDao, cache, SyncMessages { id, _ ->
            if (id == th.gigabeat.wpscloudbridge.R.string.remote_locked_overwrite_hint) "LOCKED_HINT" else "OTHER"
        }) { provider }

        val local = cache.localFileFor("acc1", "orig3", "locked.docx")
        local.parentFile?.mkdirs()
        local.writeText("LOCAL")
        val entity = TrackedFileEntity(
            localKey = "acc1_orig3",
            accountId = "acc1",
            provider = CloudProviderType.ONEDRIVE,
            remoteFileId = "orig3",
            fileName = "locked.docx",
            mimeType = FileUtils.mimeTypeForFileName("locked.docx"),
            localPath = local.absolutePath,
            syncStatus = SyncStatus.CONFLICT
        )
        dao.upsert(entity)
        provider.nextUploadResult = UploadResult.Conflict(
            remoteItem = provider.getMetadata("acc1", "orig3"),
            isLocked = true
        )

        val outcome = resolver.resolve(entity, ConflictResolutionChoice.OVERWRITE_CLOUD)
        assertTrue(outcome is ConflictResolver.ResolutionOutcome.StillConflicting)
        assertEquals("LOCKED_HINT", (outcome as ConflictResolver.ResolutionOutcome.StillConflicting).message)
    }
}
