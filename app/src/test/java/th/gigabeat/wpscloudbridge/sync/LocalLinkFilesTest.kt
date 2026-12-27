package th.gigabeat.wpscloudbridge.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import th.gigabeat.wpscloudbridge.util.FileUtils

class LocalLinkFilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun editDuringUploadKeepsOriginalAndCacheMatchesUpload() = runTest {
        val source = folder.newFile("report.docx").apply { writeText("before") }
        val upload = source.copyTo(folder.root.resolve("upload"))
        val hash = FileUtils.sha256(upload)
        source.writeText("after")
        val cache = folder.root.resolve("cache/report.docx")
        installLinkCopy(upload, cache) {}
        assertFalse(deleteUnchangedOriginal(source, cache, hash))
        assertEquals("after", source.readText())
        assertEquals("before", cache.readText())
        assertTrue(isCleanLinkDestination(cache, hash))
        assertFalse(isCleanLinkDestination(source, hash))
    }

    @Test fun lockedOrIdenticalFileIsKept() {
        val source = folder.newFile("report.docx")
        val cache = folder.newFile("cache")
        val hash = FileUtils.sha256(source)
        assertFalse(deleteUnchangedOriginal(source, source, hash))
        val lock = folder.newFile(".~report.docx")
        assertFalse(deleteUnchangedOriginal(source, cache, hash))
        assertFalse(isCleanLinkDestination(source, hash))
        lock.delete()
        assertTrue(deleteUnchangedOriginal(source, cache, hash))
        assertFalse(source.exists())
    }

    @Test fun lateCacheEditAbortsReplacementAndCleansTemporaryCopy() = runTest {
        val cache = folder.newFile("destination").apply { writeText("local edits") }
        val upload = folder.newFile("upload")
        val result = runCatching { installLinkCopy(upload, cache) { error("busy") } }
        assertTrue(result.isFailure)
        assertEquals("local edits", cache.readText())
        assertEquals(2, folder.root.listFiles()!!.size)
    }
}
