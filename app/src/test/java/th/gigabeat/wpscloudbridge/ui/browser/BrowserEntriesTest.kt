package th.gigabeat.wpscloudbridge.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import th.gigabeat.wpscloudbridge.data.local.decodePinnedFolders
import th.gigabeat.wpscloudbridge.data.local.encodePinnedFolders
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.Breadcrumb
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.FileOrder
import th.gigabeat.wpscloudbridge.domain.model.FileSortField
import th.gigabeat.wpscloudbridge.domain.model.PinnedFolder

class BrowserEntriesTest {
    private val pinned = TrackedFileEntity(
        localKey = "accountA_1", accountId = "accountA", provider = CloudProviderType.ONEDRIVE,
        remoteFileId = "1", fileName = "Budget.xlsx", localPath = "", mimeType = "",
        lastOpenedAt = 100, isPinned = true
    )
    private val conflict = pinned.copy(
        localKey = "accountB_1", accountId = "accountB", provider = CloudProviderType.GOOGLE_DRIVE,
        fileName = "Notes.docx", lastOpenedAt = 200, isPinned = false, syncStatus = SyncStatus.CONFLICT
    )
    private val state = BrowserUiState(
        items = listOf(
            CloudItem("1", "Budget.xlsx", "", false, modifiedTimeMillis = 30),
            CloudItem("2", "Projects", "", true),
            CloudItem("3", "Minutes", CloudItem.GOOGLE_DOC_MIME, false, modifiedTimeMillis = 40)
        ),
        trackedFiles = listOf(pinned, conflict),
        trackedByRemoteId = mapOf("1" to pinned)
    )

    @Test fun searchFolderUsesRealParentsAndSearchIsNotAPasteDestination() {
        val root = java.io.File("/storage/emulated/0")
        val result = java.io.File(root, "Download/Client")
        val crumbs = localBreadcrumbs(root, result, Breadcrumb(null, "Home"))
        assertEquals(listOf("Home", "Download", "Client"), crumbs.map { it.name })
        assertEquals(result.parent, crumbs[1].id)
        assertEquals(result.path, crumbs[2].id)
        assertFalse(state.copy(searchResults = true).canWriteInCurrentFolder)
    }

    @Test fun foldersFirstAndNewestFileFirst() {
        val rows = state.browserEntries()
        assertEquals(listOf("2", "3", "1"), rows.map { it.key })
        assertEquals(pinned, rows.last().tracked)
    }

    @Test fun typeFiltersHideFoldersAndRetainGoogleDocuments() {
        val google = state.copy(typeFilter = FileTypeFilter.GOOGLE_DOCS).browserEntries()
        assertEquals("Minutes", google.single().item.name)
        val office = state.copy(typeFilter = FileTypeFilter.EXCEL).browserEntries()
        assertEquals("Budget.xlsx", office.single().item.name)
    }

    @Test fun shortcutsKeepAccountsDistinctEvenWithIdenticalRemoteIds() {
        val recent = state.copy(sidebarFilter = SidebarFilter.RECENT_OPENED)
        assertEquals(listOf("accountB_1", "accountA_1"), recent.browserEntries().map { it.key })
        // Recent files is fixed to active sync state first, then latest activity descending.
        val alphabetical = recent.copy(order = FileOrder(FileSortField.NAME))
        assertEquals(listOf("accountB_1", "accountA_1"), alphabetical.browserEntries().map { it.key })
    }

    @Test fun recentFilesPrioritizeActiveSyncAndLatestSyncedActivity() {
        val openedFirstSavedLatest = pinned.copy(
            localKey = "a_1", fileName = "First.docx",
            lastOpenedAt = 100, lastSyncedAt = 500, syncStatus = SyncStatus.SYNCED
        )
        val openedLatestSyncedEarlier = pinned.copy(
            localKey = "a_2", fileName = "Second.docx",
            lastOpenedAt = 400, lastSyncedAt = 400, syncStatus = SyncStatus.SYNCED
        )
        val uploadingOlder = pinned.copy(
            localKey = "a_3", fileName = "Uploading.xlsx",
            lastOpenedAt = 50, lastSyncedAt = 50, syncStatus = SyncStatus.UPLOADING
        )
        val files = listOf(openedLatestSyncedEarlier, openedFirstSavedLatest, uploadingOlder)
        val expectedOrder = listOf("a_3", "a_1", "a_2")

        val recent = state.copy(sidebarFilter = SidebarFilter.RECENT_OPENED, trackedFiles = files)
        assertEquals(expectedOrder, recent.browserEntries().map { it.key })
        assertEquals(expectedOrder, files.sortedWith(TrackedFileEntity.RECENT_ACTIVITY_COMPARATOR).map { it.localKey })
    }

    @Test fun pinnedAndPendingActionsTargetOriginalTrackedFiles() {
        assertEquals(pinned, state.copy(sidebarFilter = SidebarFilter.PINNED_OFFLINE).browserEntries().single().tracked)
        assertEquals(conflict, state.copy(sidebarFilter = SidebarFilter.PENDING_SYNC).browserEntries().single().tracked)
    }

    private val directory = state.copy(items = listOf(
        CloudItem("A", "apple", "", true, 40, 10),
        CloudItem("D", "Delta.pdf", "", false, 20, 20),
        CloudItem("C", "Charlie", "", true, 10, 30),
        CloudItem("B", "Bravo.xlsx", "", false, 30, 40)
    ))

    private fun BrowserUiState.ids() = browserEntries().joinToString("") { it.key }

    @Test fun folderOrderIsIndependentOfFileOrder() {
        assertEquals("CABD", directory.ids())
        val named = directory.copy(folderOrder = FileOrder(FileSortField.NAME))
        assertEquals("ACBD", named.ids())
        assertEquals("CABD", named.copy(folderOrder = named.folderOrder.select(FileSortField.NAME)).ids())
        assertEquals("ACDB", named.copy(order = FileOrder(FileSortField.NAME, false)).ids())
        assertEquals("ACBD", directory.copy(folderOrder = FileOrder(FileSortField.MODIFIED, true)).ids())
        assertEquals("ACBD", directory.copy(folderOrder = FileOrder(FileSortField.SIZE)).ids())
        assertEquals("CABD", directory.copy(folderOrder = FileOrder(FileSortField.SIZE, true)).ids())
    }

    @Test fun mixedModeInterleavesBothKindsInOneOrder() {
        val mixed = directory.copy(groupFolders = false)
        assertEquals("BCDA", mixed.ids())
        assertEquals("ADCB", mixed.copy(order = FileOrder(FileSortField.MODIFIED, true)).ids())
        assertEquals("ABCD", mixed.copy(order = FileOrder(FileSortField.NAME)).ids())
        assertEquals("DCBA", mixed.copy(order = FileOrder(FileSortField.NAME, false)).ids())
        assertEquals("ABDC", mixed.copy(order = FileOrder(FileSortField.SIZE)).ids())
        assertEquals("BDAC", mixed.copy(order = FileOrder(FileSortField.TYPE)).ids())
        assertEquals("D", mixed.copy(typeFilter = FileTypeFilter.PDF).ids())
    }

    @Test fun mixedSortLeavesFolderOrderIntactWhenRegrouped() {
        val mixed = directory.copy(groupFolders = false, folderOrder = FileOrder(FileSortField.NAME))
        val bySize = mixed.copy(order = mixed.order.select(FileSortField.SIZE))
        assertEquals("ABDC", bySize.ids())
        assertEquals("ACBD", bySize.copy(groupFolders = true).ids())
        assertEquals("CDBA", bySize.copy(order = bySize.order.select(FileSortField.SIZE)).ids())
    }

    @Test fun missingMetadataFallsBackToNameAndShortcutsIgnoreGrouping() {
        val folders = directory.items.filter { it.isFolder }.map { it.copy(sizeBytes = 0, modifiedTimeMillis = 0) }
        assertEquals("CA", directory.copy(items = folders).ids())
        assertEquals("AC", directory.copy(items = folders, folderOrder = FileOrder(FileSortField.SIZE, true)).ids())
        val recent = state.copy(sidebarFilter = SidebarFilter.RECENT_OPENED)
        assertEquals(recent.browserEntries(), recent.copy(groupFolders = false).browserEntries())
    }

    @Test fun pinnedFoldersFloatToTopInGroupedAndMixedModesPerAccount() {
        val accA = AccountEntity("accountA", CloudProviderType.ONEDRIVE, "a@example.com", "A")
        val accB = AccountEntity("accountB", CloudProviderType.GOOGLE_DRIVE, "b@example.com", "B")
        val pinA = PinnedFolder(
            accountId = "accountA",
            folderId = "A",
            name = "apple",
            breadcrumbs = listOf(Breadcrumb(null, "OneDrive"), Breadcrumb("A", "apple"))
        )
        val base = directory.copy(
            accounts = listOf(accA, accB),
            selectedAccountId = "accountA",
            pinnedFolders = listOf(pinA)
        )
        // Grouped: folder A (older) floats ahead of folder C (newer), files stay after folders
        assertEquals("ACBD", base.ids())
        assertTrue(base.browserEntries().first().pinned)
        assertFalse(base.browserEntries()[1].pinned)

        // Mixed: pinned folder A floats ahead of newest file B and unpinned folder C
        val mixed = base.copy(groupFolders = false)
        assertEquals("ABCD", mixed.ids())

        // Account scoping: switching to accountB does not pin folder A
        val otherAccount = base.copy(selectedAccountId = "accountB")
        assertEquals("CABD", otherAccount.ids())
        assertFalse(otherAccount.browserEntries().any { it.pinned })
    }

    @Test fun pinnedFoldersEncodeAndDecodeSafely() {
        val sample = listOf(
            PinnedFolder(
                accountId = "onedrive_1",
                folderId = "f1",
                name = "Work",
                breadcrumbs = listOf(Breadcrumb(null, "OneDrive"), Breadcrumb("f1", "Work")),
                pinnedAt = 1234L
            ),
            PinnedFolder(
                accountId = "onedrive_1",
                folderId = "f1",
                name = "Duplicate",
                pinnedAt = 5678L
            )
        )
        val encoded = encodePinnedFolders(sample)
        val decoded = decodePinnedFolders(encoded)
        assertEquals(1, decoded.size)
        assertEquals("Work", decoded.single().name)
        assertEquals(listOf(Breadcrumb(null, "OneDrive"), Breadcrumb("f1", "Work")), decoded.single().breadcrumbs)
        assertEquals(emptyList<PinnedFolder>(), decodePinnedFolders(""))
        assertEquals(emptyList<PinnedFolder>(), decodePinnedFolders("{not valid json"))
    }

    @Test fun sameIdAcrossAccountsOnlySelectsTheIntendedOwner() {
        val first = AccountEntity("a", CloudProviderType.ONEDRIVE, "a@example.com", "A")
        val second = AccountEntity("b", CloudProviderType.GOOGLE_DRIVE, "b@example.com", "B")
        val one = state.items.first().copy(accountId = first.id)
        val two = one.copy(accountId = second.id)
        val results = state.copy(
            accounts = listOf(first, second),
            selectedAccountId = first.id,
            items = listOf(one, two),
            selectedItemIds = setOf(two.selectionKey)
        )
        assertEquals(listOf(two), results.selectedItems)
        assertEquals(second, results.ownerOf(two))
        assertEquals(null, results.copy(accounts = listOf(first)).ownerOf(two))
        assertEquals(first, results.ownerOf(state.items.first()))
    }
}
