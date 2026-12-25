package th.gigabeat.wpscloudbridge.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LocalScanPathTest {
    private val fakeRoot = File("/storage/emulated/0")

    @Test
    fun resolveLocalScanDir_blankUsesDefault() {
        val dir = CacheManager.resolveLocalScanDir("", fakeRoot)
        assertEquals(File(fakeRoot, "PCEngine/Documents").path, dir.path)
    }

    @Test
    fun resolveLocalScanDir_relativeAndAbsolute() {
        assertEquals(
            File(fakeRoot, "Download/Docs").path,
            CacheManager.resolveLocalScanDir("Download/Docs", fakeRoot).path
        )
        assertEquals(
            File("/storage/emulated/0/Documents/Work").path,
            CacheManager.resolveLocalScanDir("/storage/emulated/0/Documents/Work", fakeRoot).path
        )
    }

    @Test
    fun formatLocalScanPathDisplay_stripsRootPrefix() {
        assertEquals(
            "PCEngine/Documents/",
            CacheManager.formatLocalScanPathDisplay(File(fakeRoot, "PCEngine/Documents"), fakeRoot)
        )
        assertEquals(
            "Download/Docs/",
            CacheManager.formatLocalScanPathDisplay(File(fakeRoot, "Download/Docs"), fakeRoot)
        )
        assertEquals(
            "/",
            CacheManager.formatLocalScanPathDisplay(fakeRoot, fakeRoot)
        )
    }

    @Test
    fun parseTreeDocumentIdToPath_primaryOnly() {
        assertEquals(
            "/storage/emulated/0/Download/Docs",
            CacheManager.parseTreeDocumentIdToPath("primary:Download/Docs", fakeRoot)
        )
        assertEquals(
            "/storage/emulated/0",
            CacheManager.parseTreeDocumentIdToPath("primary:", fakeRoot)
        )
        assertNull(CacheManager.parseTreeDocumentIdToPath("1234-5678:Docs", fakeRoot))
        assertNull(CacheManager.parseTreeDocumentIdToPath(null, fakeRoot))
    }

    @Test
    fun isLocalFileOpenInWps_detectsWpsAndOfficeLockFiles() {
        val tempDir = Files.createTempDirectory("wps_lock_test").toFile()
        try {
            val doc = File(tempDir, "ค่าใช้จ่ายรายเดือน.xlsx").apply { writeText("data") }
            assertFalse(CacheManager.isLocalFileOpenInWps(doc))

            val wpsLock = File(tempDir, ".~ค่าใช้จ่ายรายเดือน.xlsx").apply { writeText("lock") }
            assertTrue(CacheManager.isLocalFileOpenInWps(doc))
            wpsLock.delete()
            assertFalse(CacheManager.isLocalFileOpenInWps(doc))

            val officeLock = File(tempDir, "~\$ค่าใช้จ่ายรายเดือน.xlsx").apply { writeText("lock") }
            assertTrue(CacheManager.isLocalFileOpenInWps(doc))
            officeLock.delete()
            assertFalse(CacheManager.isLocalFileOpenInWps(doc))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun isBlockedCacheScanPath_blocksCacheRootAndSubpaths() {
        assertFalse(
            CacheManager.isBlockedCacheScanPath(
                CacheManager.resolveLocalScanDir("PCEngine/Documents", fakeRoot),
                fakeRoot
            )
        )
        assertFalse(
            CacheManager.isBlockedCacheScanPath(
                CacheManager.resolveLocalScanDir("Documents", fakeRoot),
                fakeRoot
            )
        )
        assertTrue(
            CacheManager.isBlockedCacheScanPath(
                CacheManager.resolveLocalScanDir("PCEngine/Documents/.cloud_work", fakeRoot),
                fakeRoot
            )
        )
        assertTrue(
            CacheManager.isBlockedCacheScanPath(
                CacheManager.resolveLocalScanDir("PCEngine/Documents/.cloud_work/onedrive_1/sub", fakeRoot),
                fakeRoot
            )
        )
        assertTrue(
            CacheManager.isBlockedCacheScanPath(
                CacheManager.resolveLocalScanDir("/sdcard/PCEngine/Documents/.cloud_work/sub", fakeRoot),
                fakeRoot
            )
        )
        assertTrue(
            CacheManager.isBlockedCacheScanPath(
                CacheManager.resolveLocalScanDir("PCEngine/Documents/foo/../.cloud_work", fakeRoot),
                fakeRoot
            )
        )
        assertTrue(
            CacheManager.isBlockedCacheScanPath(
                CacheManager.resolveLocalScanDir("Android/data/th.gigabeat.wpscloudbridge/cache", fakeRoot),
                fakeRoot
            )
        )
    }
}
