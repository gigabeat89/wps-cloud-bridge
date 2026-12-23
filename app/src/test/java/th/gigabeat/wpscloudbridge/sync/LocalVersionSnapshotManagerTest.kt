package th.gigabeat.wpscloudbridge.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalVersionSnapshotManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun capturesDeduplicatesPrunesToMaxAndDeletesSnapshots() {
        val root = tempFolder.newFolder("snapshots")
        val manager = LocalVersionSnapshotManager(rootDir = root, defaultMaxSnapshots = 3)
        val working = tempFolder.newFile("Budget.xlsx")
        val key = "od_acc1_item1"

        working.writeText("v1")
        val s1 = manager.captureSnapshot(key, "Budget.xlsx", working, SnapshotReason.DOWNLOADED, nowMillis = 1000L)
        assertNotNull(s1)

        // Identical consecutive content should not create a duplicate snapshot
        val s1Dup = manager.captureSnapshot(key, "Budget.xlsx", working, SnapshotReason.BEFORE_UPLOAD, nowMillis = 1500L)
        assertEquals(s1!!.id, s1Dup!!.id)
        assertEquals(1, manager.listSnapshots(key).size)

        working.writeText("v2")
        val s2 = manager.captureSnapshot(key, "Budget.xlsx", working, SnapshotReason.BEFORE_UPLOAD, nowMillis = 2000L)!!
        working.writeText("v3")
        val s3 = manager.captureSnapshot(key, "Budget.xlsx", working, SnapshotReason.BEFORE_UPLOAD, nowMillis = 3000L)!!
        working.writeText("v4")
        val s4 = manager.captureSnapshot(key, "Budget.xlsx", working, SnapshotReason.BEFORE_UPLOAD, nowMillis = 4000L)!!

        // Pruned to newest 3: s4, s3, s2 (s1 evicted)
        val list = manager.listSnapshots(key)
        assertEquals(listOf(s4.id, s3.id, s2.id), list.map { it.id })
        assertNull(manager.resolveSnapshotFile(key, s1.id))

        val resolved = manager.resolveSnapshotFile(key, s2.id)
        assertNotNull(resolved)
        assertEquals("v2", resolved!!.second.readText())

        assertTrue(manager.deleteSnapshot(key, s3.id))
        assertEquals(listOf(s4.id, s2.id), manager.listSnapshots(key).map { it.id })

        manager.deleteAllForKey(key)
        assertTrue(manager.listSnapshots(key).isEmpty())
    }
}
