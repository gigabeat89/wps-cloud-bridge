package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.domain.model.Breadcrumb
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.PinnedFolder

class FileDragDropTest {

    private fun file(id: String, name: String, parentId: String? = "parent-1") = CloudItem(
        id = id,
        name = name,
        mimeType = "application/pdf",
        isFolder = false,
        parentId = parentId
    )

    private fun folder(id: String, name: String, parentId: String? = "parent-1") = CloudItem(
        id = id,
        name = name,
        mimeType = "application/vnd.google-apps.folder",
        isFolder = true,
        parentId = parentId
    )

    @Test
    fun mixedAccountDragChecksCyclesOnlyAgainstTheTargetAccount() {
        val folder = folder("same", "Work")
        val payload = FileDragPayload(
            sourceAccountId = "a",
            sourceProvider = CloudProviderType.GOOGLE_DRIVE,
            sourceFolderId = null,
            sourceIsDirectFolderListing = false,
            items = listOf(file("a1", "a.pdf").copy(accountId = "a"), folder.copy(accountId = "b"))
        )
        val target = FileDropTarget.FolderItem(folder, "b", listOf(Breadcrumb("same", "Work")))
        assertFalse(canDropOnTarget(payload, target))
        assertTrue(canDropOnTarget(payload, target.copy(accountId = "a")))
    }

    @Test
    fun allowsDroppingFileIntoSubfolder() {
        val f = file("f1", "report.docx", parentId = "root-sub")
        val targetFolder = folder("sub-2", "Archive", parentId = "root-sub")
        val payload = FileDragPayload(
            sourceAccountId = "acc-gd",
            sourceProvider = CloudProviderType.GOOGLE_DRIVE,
            sourceFolderId = "root-sub",
            sourceIsDirectFolderListing = true,
            items = listOf(f)
        )
        val target = FileDropTarget.FolderItem(
            folder = targetFolder,
            accountId = "acc-gd",
            breadcrumbs = listOf(
                Breadcrumb(null, "Google Drive"),
                Breadcrumb("root-sub", "Work"),
                Breadcrumb("sub-2", "Archive")
            )
        )
        assertTrue(canDropOnTarget(payload, target))
    }

    @Test
    fun rejectsDroppingFolderIntoItselfOrDescendant() {
        val workFolder = folder("dir-work", "Work", parentId = null)
        val payload = FileDragPayload(
            sourceAccountId = "acc-gd",
            sourceProvider = CloudProviderType.GOOGLE_DRIVE,
            sourceFolderId = null,
            sourceIsDirectFolderListing = true,
            items = listOf(workFolder)
        )
        val selfTarget = FileDropTarget.FolderItem(
            folder = workFolder,
            accountId = "acc-gd",
            breadcrumbs = listOf(Breadcrumb(null, "Google Drive"), Breadcrumb("dir-work", "Work"))
        )
        assertFalse(canDropOnTarget(payload, selfTarget))

        val descendantPinned = FileDropTarget.PinnedDestination(
            PinnedFolder(
                accountId = "acc-gd",
                folderId = "dir-2026",
                name = "2026",
                breadcrumbs = listOf(
                    Breadcrumb(null, "Google Drive"),
                    Breadcrumb("dir-work", "Work"),
                    Breadcrumb("dir-2026", "2026")
                )
            )
        )
        assertFalse(canDropOnTarget(payload, descendantPinned))
    }

    @Test
    fun rejectsDroppingIntoCurrentFolderUnlessFromSearch() {
        val f = file("f1", "budget.xlsx", parentId = "0AA-drive-root")
        val rootAccount = AccountEntity(
            id = "acc-gd",
            provider = CloudProviderType.GOOGLE_DRIVE,
            email = "user@example.com",
            displayName = "User"
        )
        val rootTarget = FileDropTarget.AccountRoot(rootAccount, "Google Drive")

        val directRootPayload = FileDragPayload(
            sourceAccountId = "acc-gd",
            sourceProvider = CloudProviderType.GOOGLE_DRIVE,
            sourceFolderId = null,
            sourceIsDirectFolderListing = true,
            items = listOf(f)
        )
        assertFalse(canDropOnTarget(directRootPayload, rootTarget))

        val searchPayload = directRootPayload.copy(sourceIsDirectFolderListing = false)
        assertTrue(canDropOnTarget(searchPayload, rootTarget))
    }

    @Test
    fun allowsCrossAccountDropEvenWhenFolderIdMatchesNullRoot() {
        val f = file("f1", "slides.pptx", parentId = null)
        val payload = FileDragPayload(
            sourceAccountId = "acc-gd",
            sourceProvider = CloudProviderType.GOOGLE_DRIVE,
            sourceFolderId = null,
            sourceIsDirectFolderListing = true,
            items = listOf(f)
        )
        val odAccount = AccountEntity(
            id = "acc-od",
            provider = CloudProviderType.ONEDRIVE,
            email = "user@outlook.com",
            displayName = "User"
        )
        val target = FileDropTarget.AccountRoot(odAccount, "OneDrive")
        assertTrue(canDropOnTarget(payload, target))
    }

    @Test
    fun rejectsVirtualSharedAndTrashBreadcrumbs() {
        val f = file("f1", "note.txt", parentId = "shared-child")
        val payload = FileDragPayload(
            sourceAccountId = "acc-gd",
            sourceProvider = CloudProviderType.GOOGLE_DRIVE,
            sourceFolderId = "shared-child",
            sourceIsDirectFolderListing = true,
            items = listOf(f)
        )
        val sharedCrumb = FileDropTarget.BreadcrumbFolder(
            index = 0,
            crumb = Breadcrumb(SHARED_ROOT_BREADCRUMB_ID, "Shared with me"),
            accountId = "acc-gd",
            breadcrumbs = listOf(Breadcrumb(SHARED_ROOT_BREADCRUMB_ID, "Shared with me"))
        )
        val trashCrumb = FileDropTarget.BreadcrumbFolder(
            index = 0,
            crumb = Breadcrumb(TRASH_ROOT_BREADCRUMB_ID, "Trash"),
            accountId = "acc-gd",
            breadcrumbs = listOf(Breadcrumb(TRASH_ROOT_BREADCRUMB_ID, "Trash"))
        )
        assertFalse(canDropOnTarget(payload, sharedCrumb))
        assertFalse(canDropOnTarget(payload, trashCrumb))
    }

    @Test
    fun resolveDropTargetRespectsPriorityAndViewportClipping() {
        val f = file("f1", "doc.docx", parentId = "cur")
        val payload = FileDragPayload(
            sourceAccountId = "acc-gd",
            sourceProvider = CloudProviderType.GOOGLE_DRIVE,
            sourceFolderId = "cur",
            sourceIsDirectFolderListing = true,
            items = listOf(f)
        )
        val folderTarget = FileDropTarget.FolderItem(
            folder = folder("sub", "Sub", parentId = "cur"),
            accountId = "acc-gd",
            breadcrumbs = listOf(Breadcrumb(null, "GD"), Breadcrumb("cur", "Cur"), Breadcrumb("sub", "Sub"))
        )
        val crumbTarget = FileDropTarget.BreadcrumbFolder(
            index = 0,
            crumb = Breadcrumb(null, "GD"),
            accountId = "acc-gd",
            breadcrumbs = listOf(Breadcrumb(null, "GD"))
        )

        val viewport = Rect(0f, 150f, 1000f, 800f)
        val targets = listOf(
            // Folder partially scrolled above viewport top (100..200)
            RegisteredDropTarget(folderTarget, Rect(50f, 100f, 250f, 200f), DROP_PRIORITY_FOLDER_ITEM, clipToListViewport = true),
            // Breadcrumb sits in header area (80..140)
            RegisteredDropTarget(crumbTarget, Rect(50f, 80f, 250f, 140f), DROP_PRIORITY_NAVIGATION, clipToListViewport = false)
        )

        // Point at y=120 is inside breadcrumb and inside unclipped folder, but folder is clipped to viewport (>=150)
        assertEquals(crumbTarget, resolveDropTarget(Offset(100f, 120f), payload, targets, viewport))
        // Point at y=145 is outside breadcrumb and above list viewport -> no hit
        assertNull(resolveDropTarget(Offset(100f, 145f), payload, targets, viewport))
        // Point at y=175 is inside clipped visible folder -> hits folder
        assertEquals(folderTarget, resolveDropTarget(Offset(100f, 175f), payload, targets, viewport))
    }
}
