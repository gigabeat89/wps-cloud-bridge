package th.gigabeat.wpscloudbridge.sync
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.util.FileUtils
class ReviewRegressionTest {
    @get:Rule val tmp = TemporaryFolder()
    @Test fun requestedVersionSurvivesPreRestoreBackup() {
        val manager = LocalVersionSnapshotManager(tmp.newFolder("versions"))
        val f = tmp.newFile("example.txt")
        val versions = (1..5).map {
            f.writeText("version $it")
            manager.captureSnapshot("key",f.name,f,SnapshotReason.DOWNLOADED)!!
        }
        f.writeText("current edits")
        assertTrue(manager.restoreFile("key", versions.first().id, f.name, f))
        assertTrue(f.readText() == "version 1")
        val backup = manager.listSnapshots("key").first()
        assertTrue(manager.resolveSnapshotFile("key", backup.id)!!.second.readText() == "current edits")
    }

    @Test fun corruptSnapshotDoesNotReplaceWorkingCopy() {
        val manager = LocalVersionSnapshotManager(tmp.newFolder("versions"))
        val f = tmp.newFile("draft.txt").apply { writeText("old") }
        val entry = manager.captureSnapshot("x", f.name, f, SnapshotReason.DOWNLOADED)!!
        manager.resolveSnapshotFile("x", entry.id)!!.second.writeText("corrupt")
        f.writeText("latest")
        assertTrue(!manager.restoreFile("x", entry.id, f.name, f))
        assertTrue(f.readText() == "latest")
    }

    private fun checkDirty(manual: Boolean) = runTest {
        val dao = FakeTrackedFileDao()
        val cache = CacheManager(dao,tmp.newFolder("cache"))
        val f = cache.localFileFor("acc","id","sample.docx")
        f.parentFile!!.mkdirs()
        f.writeText("old copy")
        dao.upsert(TrackedFileEntity(localKey="acc_id", accountId="acc", provider=CloudProviderType.ONEDRIVE,
            remoteFileId="id", fileName=f.name, mimeType="application/octet-stream",localPath=f.absolutePath,
            lastSyncedSha256=FileUtils.sha256(f),fileSizeBytes=f.length(),syncStatus=SyncStatus.SYNCED,isPinned=false,lastOpenedAt=1L))
        f.writeText("new edit")
        if(manual) cache.clearEvictableCache() else cache.runLruCleanup(7,1024L)
        assertTrue("Dirty edit lost",f.isFile && f.readText()=="new edit")
    }
    @Test fun manualCleanupRetainsUnobservedEdits() = checkDirty(true)
    @Test fun autoCleanupRetainsUnobservedEdits() = checkDirty(false)
}
