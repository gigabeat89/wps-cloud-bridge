package th.gigabeat.wpscloudbridge.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Test
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.CloudItem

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
        val alphabetical = recent.copy(sortField = FileSortField.NAME, sortAscending = true)
        assertEquals("accountA_1", alphabetical.browserEntries().first().key)
    }

    @Test fun pinnedAndPendingActionsTargetOriginalTrackedFiles() {
        assertEquals(pinned, state.copy(sidebarFilter = SidebarFilter.PINNED_OFFLINE).browserEntries().single().tracked)
        assertEquals(conflict, state.copy(sidebarFilter = SidebarFilter.PENDING_SYNC).browserEntries().single().tracked)
    }
}
