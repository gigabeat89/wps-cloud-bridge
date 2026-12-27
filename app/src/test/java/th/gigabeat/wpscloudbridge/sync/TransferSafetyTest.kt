package th.gigabeat.wpscloudbridge.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.IncomingShareBatch
import th.gigabeat.wpscloudbridge.util.FileUtils

class TransferSafetyTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun noVersionCannotProveSourceIsSafeToTrash() {
        val file = CloudItem("1", "file", "", false)
        assertFalse(file.sameTransferVersion(file))
        val timed = file.copy(modifiedTimeMillis = 5)
        assertTrue(timed.sameTransferVersion(timed))
        assertFalse(timed.sameTransferVersion(timed.copy(modifiedTimeMillis = 6)))
        val revision = timed.copy(headRevisionId = "a")
        assertFalse(revision.sameTransferVersion(revision.copy(headRevisionId = "b")))
    }

    @Test fun trackedEditsSurviveLocationChangeAndCleanup() = runTest {
        val dao = FakeTrackedFileDao()
        val file = temp.newFile().apply { writeText("original") }
        val tracked = TrackedFileEntity("a_1", "a", CloudProviderType.GOOGLE_DRIVE, "1",
            fileName = "a", mimeType = "", localPath = file.path, lastSyncedSha256 = FileUtils.sha256(file))
        assertFalse(tracked.hasLocalEdits())
        file.writeText("edited")
        assertTrue(tracked.hasLocalEdits())
        dao.upsert(tracked)
        for (status in SyncStatus.entries.filterNot { it == SyncStatus.SYNCED }) {
            dao.updateStatus(tracked.localKey, status, null)
            dao.updateLocation(tracked.localKey, "b", "dir", "/dir/b")
            dao.deleteIfSynced(tracked.localKey, tracked.lastSyncedSha256)
            val saved = checkNotNull(dao.getByKey(tracked.localKey))
            assertEquals(status, saved.syncStatus)
            assertTrue(saved.hasLocalEdits())
        }
    }

    @Test fun duplicateStartsRejectedBeforeWorkerRunsAndDuringCancellation() = runTest {
        val slot = TransferSlot(this)
        val wait = CompletableDeferred<Unit>()
        assertTrue(slot.start { wait.await() })
        assertFalse(slot.start { fail() })
        yield()
        slot.cancel()
        yield()
        assertTrue(slot.start { })
    }

    @Test fun queuedSharesSurviveCancelAndOnlyMatchingSessionCanAdvanceQueue() = runTest {
        val slot = TransferSlot(this)
        val a = IncomingShareBatch("a", temp.newFolder(), emptyList())
        val b = IncomingShareBatch("b", temp.newFolder(), emptyList())
        slot.enqueue(a)
        val wait = CompletableDeferred<Unit>()
        assertTrue(slot.start(a) { wait.await() })
        slot.enqueue(b)
        assertNull(slot.dismiss("a"))
        assertNull(slot.dismiss("b"))
        slot.cancel()
        yield()
        assertSame(a, slot.incomingShare.value)
        assertTrue(slot.start(a) { slot.completeUpload("a") })
        yield()
        assertSame(b, slot.incomingShare.value)
        assertFalse(slot.start(a) { fail() })
        assertNull(slot.dismiss("a"))
        assertSame(b, slot.dismiss("b"))
        assertNull(slot.incomingShare.value)
    }
}
