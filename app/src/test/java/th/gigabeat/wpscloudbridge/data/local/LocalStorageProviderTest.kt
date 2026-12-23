package th.gigabeat.wpscloudbridge.data.local

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import th.gigabeat.wpscloudbridge.domain.model.Breadcrumb
import th.gigabeat.wpscloudbridge.domain.model.PinnedFolder
import java.io.File

class LocalStorageProviderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createProvider(): Pair<LocalStorageProvider, File> {
        val root = tempFolder.newFolder("sdcard")
        return LocalStorageProvider(rootDir = root) to root
    }

    @Test
    fun mergePreservesHiddenAndLateFiles() {
        val (provider, root) = createProvider()
        val folder = File(root, "Client").apply { mkdir() }
        val hidden = File(folder, ".private").apply { writeText("data") }
        assertEquals(".private", provider.transferChildren(folder.path).single().name)
        hidden.renameTo(File(root, ".private"))
        val late = File(folder, "late.txt").apply { writeText("new") }
        assertTrue(runCatching { provider.removeEmptySource(folder.path) }.isFailure)
        assertEquals("new", late.readText())
        late.renameTo(File(root, "late.txt"))
        provider.removeEmptySource(folder.path)
        assertFalse(folder.exists())
    }

    @Test
    fun failedOverwritePreservesDestination() = runBlocking {
        val (provider, root) = createProvider()
        val old = File(root, "old.txt").apply { writeText("keep me") }
        val source = File(root, "source.txt")
        for (move in listOf(true, false)) {
            assertTrue(runCatching { provider.overwriteLocal(source.path, old.path, move) }.isFailure)
            assertEquals("keep me", old.readText())
        }
        source.writeText("replacement")
        assertTrue(runCatching {
            provider.replaceFileContent("local", old.path, "text/plain", source) { _, _ ->
                throw kotlinx.coroutines.CancellationException()
            }
        }.isFailure)
        assertEquals("keep me", old.readText())
        provider.overwriteLocal(source.path, old.path, false)
        assertEquals("replacement", old.readText())
        source.writeText("next")
        provider.overwriteLocal(source.path, old.path, true)
        assertEquals("next", old.readText())
        assertFalse(source.exists())
    }

    @Test
    fun listChildrenHidesDotfilesAndWpsTempFilesAndSetsRootParentIdNull() = runBlocking {
        val (provider, root) = createProvider()
        File(root, "Documents").mkdir()
        File(root, "Notes.docx").writeText("hello")
        File(root, ".cloud_work").mkdir()
        File(root, ".~lock.Notes.docx#").writeText("lock")
        File(root, "~temp.docx").writeText("tmp")
        File(root, "draft.tmp").writeText("tmp")

        val items = provider.listChildren(LocalStorageProvider.LOCAL_ACCOUNT_ID, null)
        assertEquals(setOf("Documents", "Notes.docx"), items.map { it.name }.toSet())
        assertTrue(items.all { it.parentId == null })

        val nested = File(root, "Documents/Budget.xlsx").apply { writeText("123") }
        val nestedItems = provider.listChildren(LocalStorageProvider.LOCAL_ACCOUNT_ID, File(root, "Documents").absolutePath)
        assertEquals(1, nestedItems.size)
        assertEquals(nested.absolutePath, nestedItems.single().id)
        assertEquals(File(root, "Documents").absolutePath, nestedItems.single().parentId)
    }

    @Test
    fun createRenameMoveCopyAndDeleteOperateSafelyWithinRoot() = runBlocking {
        val (provider, root) = createProvider()
        val folderA = provider.createFolder(LocalStorageProvider.LOCAL_ACCOUNT_ID, null, "FolderA")
        val folderB = provider.createFolder(LocalStorageProvider.LOCAL_ACCOUNT_ID, null, "FolderB")

        val src = tempFolder.newFile("seed.docx").apply { writeText("docx-content") }
        val uploaded = provider.uploadNewFile(
            accountId = LocalStorageProvider.LOCAL_ACCOUNT_ID,
            parentFolderId = folderA.id,
            fileName = "Report.docx",
            mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            sourceFile = src
        )
        assertTrue(File(uploaded.id).exists())
        assertEquals("docx-content", File(uploaded.id).readText())

        // Copy into FolderB
        val copied = provider.copyFile(LocalStorageProvider.LOCAL_ACCOUNT_ID, uploaded.id, folderB.id, "Report Copy.docx")
        assertTrue(File(copied.id).exists())
        assertEquals("docx-content", File(copied.id).readText())

        // Rename copied file
        val renamed = provider.renameItem(LocalStorageProvider.LOCAL_ACCOUNT_ID, copied.id, "Final.docx")
        assertFalse(File(copied.id).exists())
        assertTrue(File(renamed.id).exists())
        assertEquals("Final.docx", renamed.name)

        // Replace content
        val replacement = tempFolder.newFile("v2.docx").apply { writeText("updated-v2") }
        val replaced = provider.replaceFileContent(LocalStorageProvider.LOCAL_ACCOUNT_ID, renamed.id, renamed.mimeType, replacement)
        assertEquals("updated-v2", File(replaced.id).readText())

        // Move folderA into folderB
        val movedFolder = provider.moveItem(LocalStorageProvider.LOCAL_ACCOUNT_ID, folderA.id, folderB.id, null, null)
        assertFalse(File(folderA.id).exists())
        assertTrue(File(movedFolder.id, "Report.docx").exists())

        // Search finds files recursively while skipping hidden dirs
        File(root, ".hidden").mkdir()
        File(root, ".hidden/Final.docx").writeText("hidden")
        val searchResults = provider.searchFiles(LocalStorageProvider.LOCAL_ACCOUNT_ID, "final")
        assertEquals(listOf("Final.docx"), searchResults.map { it.name })

        // Download copies file out with progress
        val out = File(tempFolder.root, "downloaded.docx")
        var lastBytes = 0L
        provider.downloadFile(LocalStorageProvider.LOCAL_ACCOUNT_ID, replaced.id, out) { read, _ -> lastBytes = read }
        assertEquals("updated-v2", out.readText())
        assertEquals(out.length(), lastBytes)

        // Delete removes recursively
        provider.moveToTrash(LocalStorageProvider.LOCAL_ACCOUNT_ID, folderB.id)
        assertFalse(File(folderB.id).exists())
    }

    @Test(expected = SecurityException::class)
    fun pathTraversalOutsideRootIsRejected(): Unit = runBlocking {
        val (provider, _) = createProvider()
        val outside = tempFolder.newFile("outside.txt").apply { writeText("secret") }
        provider.getMetadata(LocalStorageProvider.LOCAL_ACCOUNT_ID, outside.absolutePath)
    }

    @Test
    fun pinnedLocalFolderRewriteUpdatesRenamedAndMovedPathsAndDescendants() {
        val acc = LocalStorageProvider.LOCAL_ACCOUNT_ID
        val rootCrumb = Breadcrumb(null, "Local Storage")
        val workPin = PinnedFolder(
            accountId = acc,
            folderId = "/sdcard/Work",
            name = "Work",
            breadcrumbs = listOf(rootCrumb, Breadcrumb("/sdcard/Work", "Work"))
        )
        val subPin = PinnedFolder(
            accountId = acc,
            folderId = "/sdcard/Work/2026",
            name = "2026",
            breadcrumbs = listOf(rootCrumb, Breadcrumb("/sdcard/Work", "Work"), Breadcrumb("/sdcard/Work/2026", "2026"))
        )

        val renamed = rewritePinnedFoldersForRename(
            current = listOf(workPin, subPin),
            accountId = acc,
            oldFolderId = "/sdcard/Work",
            newFolderId = "/sdcard/Projects",
            newName = "Projects"
        )
        assertEquals("/sdcard/Projects", renamed[0].folderId)
        assertEquals("Projects", renamed[0].name)
        assertEquals("/sdcard/Projects/2026", renamed[1].folderId)
        assertEquals(listOf(null, "/sdcard/Projects", "/sdcard/Projects/2026"), renamed[1].breadcrumbs.map { it.id })

        val moved = rewritePinnedFoldersForMove(
            current = renamed,
            accountId = acc,
            oldFolderId = "/sdcard/Projects",
            newFolderId = "/sdcard/Archive/Projects",
            newName = "Projects",
            newParentBreadcrumbs = listOf(rootCrumb, Breadcrumb("/sdcard/Archive", "Archive"))
        )
        assertEquals("/sdcard/Archive/Projects", moved[0].folderId)
        assertEquals("/sdcard/Archive/Projects/2026", moved[1].folderId)
        assertEquals(
            listOf(null, "/sdcard/Archive", "/sdcard/Archive/Projects", "/sdcard/Archive/Projects/2026"),
            moved[1].breadcrumbs.map { it.id }
        )
        assertNull(moved[0].breadcrumbs.first().id)
    }

    @Test
    fun getMetadataAndComputeFolderStatsReportDetailsAndPermissions() = runBlocking {
        val (provider, root) = createProvider()
        val docs = File(root, "Docs").apply { mkdir() }
        val sub = File(docs, "Sub").apply { mkdir() }
        val f1 = File(docs, "a.docx").apply { writeBytes(ByteArray(120)) }
        File(sub, "b.xlsx").apply { writeBytes(ByteArray(380)) }
        File(docs, ".hidden.txt").apply { writeBytes(ByteArray(999)) }
        File(docs, ".~lock.a.docx#").apply { writeBytes(ByteArray(50)) }

        val dirMeta = provider.getMetadata(LocalStorageProvider.LOCAL_ACCOUNT_ID, docs.absolutePath)
        assertTrue(dirMeta.isFolder)
        assertEquals(2, dirMeta.childCount) // Sub + a.docx
        assertTrue(dirMeta.createdTimeMillis > 0L)

        val stats = provider.computeFolderStats(LocalStorageProvider.LOCAL_ACCOUNT_ID, docs.absolutePath)
        assertEquals(2, stats.fileCount)
        assertEquals(1, stats.folderCount)
        assertEquals(500L, stats.totalBytes)
        assertFalse(stats.isPartial)

        val perms = provider.queryLocalPermissions(f1.absolutePath)
        assertTrue(perms != null && perms.startsWith("rw"))
    }
}
