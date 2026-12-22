package th.gigabeat.wpscloudbridge.sync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class RecursiveFileObserverDebounceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun ignoresWpsLockAndTempFiles() = runTest {
        val emitted = mutableListOf<String>()
        val processor = DebouncedFileEventProcessor(
            scope = this,
            debounceMillisProvider = { 1000L },
            onFileStable = { emitted.add(it.name) }
        )

        val lockFile = tempFolder.newFile(".~ike_dot_rw.docx").apply { writeText("lock") }
        val tildeFile = tempFolder.newFile("~doc.docx").apply { writeText("lock") }
        val tmpFile = tempFolder.newFile("report.tmp").apply { writeText("tmp") }
        val bakFile = tempFolder.newFile("report.bak").apply { writeText("bak") }

        processor.onRawEvent(lockFile)
        processor.onRawEvent(tildeFile)
        processor.onRawEvent(tmpFile)
        processor.onRawEvent(bakFile)
        advanceTimeBy(2000L)
        runCurrent()

        assertTrue(emitted.isEmpty())
        assertTrue(FileUtils.isWpsTempOrLockFile(".~รายงาน.docx"))
    }

    @Test
    fun coalescesRapidWritesWithinDebounceWindow() = runTest {
        val emitted = mutableListOf<File>()
        val processor = DebouncedFileEventProcessor(
            scope = this,
            debounceMillisProvider = { 2500L },
            onFileStable = { emitted.add(it) }
        )

        val doc = tempFolder.newFile("รายงานสรุป.docx").apply { writeText("v1") }
        processor.onRawEvent(doc)
        advanceTimeBy(1500L)
        doc.writeText("v2")
        processor.onRawEvent(doc)
        advanceTimeBy(1500L)
        runCurrent()
        assertEquals(0, emitted.size)

        advanceTimeBy(1100L)
        runCurrent()
        assertEquals(1, emitted.size)
        assertEquals("v2", emitted.first().readText())
    }
}
