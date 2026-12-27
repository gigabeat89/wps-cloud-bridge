package th.gigabeat.wpscloudbridge.ui.browser

import android.content.Intent
import java.io.File
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.Breadcrumb
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.FileClipboard
import th.gigabeat.wpscloudbridge.domain.model.FileOrder
import th.gigabeat.wpscloudbridge.domain.model.FolderStats
import th.gigabeat.wpscloudbridge.domain.model.IncomingShareBatch
import th.gigabeat.wpscloudbridge.domain.model.PinnedFolder
import th.gigabeat.wpscloudbridge.domain.model.TransferState
import th.gigabeat.wpscloudbridge.sync.LocalVersionSnapshot
import th.gigabeat.wpscloudbridge.util.PreviewKind

enum class CloudBrowseScope {
    MY_FILES,
    SHARED_WITH_ME,
    TRASH
}

enum class SearchScope {
    CURRENT_FOLDER,
    CURRENT_ACCOUNT,
    ALL_ACCOUNTS
}

internal const val SHARED_ROOT_BREADCRUMB_ID = "__shared_with_me_root__"
internal const val TRASH_ROOT_BREADCRUMB_ID = "__trash_root__"

enum class SidebarFilter {
    CLOUD_FILES,
    RECENT_OPENED,
    PINNED_OFFLINE,
    PENDING_SYNC
}

enum class FileTypeFilter(@get:androidx.annotation.StringRes val label: Int) {
    ALL(R.string.all),
    WORD(R.string.filter_word),
    EXCEL(R.string.filter_excel),
    PPT(R.string.filter_ppt),
    PDF(R.string.filter_pdf),
    GOOGLE_DOCS(R.string.filter_docs)
}

// Ordered from the most compact list to the largest icons. Names are stored in DataStore.
enum class FileViewMode(
    @get:androidx.annotation.StringRes val label: Int,
    val iconScale: Float,
    val folderCellDp: Int,
    val folderWidthDp: Int
) {
    LIST(R.string.list_view, .8f, 136, 76),
    DETAILS(R.string.details, 1f, 156, 94),
    TILES(R.string.tiles, 1.22f, 164, 104),
    GRID(R.string.icons, 1.48f, 178, 112),
    GRID_LARGE(R.string.icons_large, 2.15f, 214, 136),
    GRID_EXTRA_LARGE(R.string.icons_extra_large, 3f, 276, 172);

    val isGrid get() = this == GRID || this == GRID_LARGE || this == GRID_EXTRA_LARGE
}

data class ConflictPrompt(
    val trackedFile: TrackedFileEntity,
    val remoteItem: CloudItem? = null
)

data class ItemPropertiesState(
    val item: CloudItem,
    val provider: CloudProviderType,
    val accountEmail: String,
    val locationDisplay: String,
    val fullPathToCopy: String,
    val tracked: TrackedFileEntity? = null,
    val isPinnedFolder: Boolean = false,
    val isLoadingMetadata: Boolean = false,
    val isLoadingFolderStats: Boolean = false,
    val folderStats: FolderStats? = null,
    val localPermissions: String? = null,
    val localAbsolutePath: String? = null,
    val localCacheExists: Boolean = false,
    val localCacheSizeBytes: Long = 0L,
    val snapshotCount: Int = 0
)

data class QuickPreviewState(
    val item: CloudItem,
    val tracked: TrackedFileEntity? = null,
    val isShortcut: Boolean = false,
    val kind: PreviewKind,
    val isLoading: Boolean = true,
    val downloadProgress: Float? = null,
    val localFile: File? = null,
    val streamUrl: String? = null,
    val streamHeaders: Map<String, String> = emptyMap(),
    val isCloudConvertedPdf: Boolean = false,
    val errorMessage: String? = null,
    val canOpenInWps: Boolean = false
)

data class VersionHistoryState(
    val tracked: TrackedFileEntity,
    val snapshots: List<LocalVersionSnapshot>,
    val isRestoring: Boolean = false
)

internal data class ModalStates(
    val conflictPrompt: ConflictPrompt? = null,
    val propertiesState: ItemPropertiesState? = null,
    val quickPreviewState: QuickPreviewState? = null,
    val versionHistoryState: VersionHistoryState? = null,
    val clearFileCachePrompt: TrackedFileEntity? = null,
    val vaultBlockedPrompt: CloudItem? = null
)

data class BrowserUiState(
    val accounts: List<AccountEntity> = emptyList(),
    val refreshTokenExpiresAt: Map<String, Long> = emptyMap(),
    val expiredAccountIds: Set<String> = emptySet(),
    val selectedAccountId: String? = null,
    val sidebarFilter: SidebarFilter = SidebarFilter.CLOUD_FILES,
    val browseScope: CloudBrowseScope = CloudBrowseScope.MY_FILES,
    val breadcrumbs: List<Breadcrumb> = listOf(Breadcrumb(null, "")),
    val items: List<CloudItem> = emptyList(),
    val trackedFiles: List<TrackedFileEntity> = emptyList(),
    val trackedByRemoteId: Map<String, TrackedFileEntity> = emptyMap(),
    val searchQuery: String = "",
    val searchScope: SearchScope = SearchScope.CURRENT_ACCOUNT,
    val resultsScope: SearchScope = SearchScope.CURRENT_ACCOUNT,
    val searchResults: Boolean = false,
    val canReturnToResults: Boolean = false,
    val transferNotice: String? = null,
    val retryCopy: Boolean = false,
    val typeFilter: FileTypeFilter = FileTypeFilter.ALL,
    val viewMode: FileViewMode = FileViewMode.DETAILS,
    val groupFolders: Boolean = true,
    val order: FileOrder = FileOrder(),
    val folderOrder: FileOrder = FileOrder(),
    val pinnedFolders: List<PinnedFolder> = emptyList(),
    val shortcutsExpanded: Boolean = true,
    val pinnedFoldersExpanded: Boolean = true,
    val isLoading: Boolean = false,
    val isWorking: Boolean = false,
    val workingMessage: String? = null,
    val errorMessage: String? = null,
    val conflictPrompt: ConflictPrompt? = null,
    val propertiesState: ItemPropertiesState? = null,
    val quickPreviewState: QuickPreviewState? = null,
    val versionHistoryState: VersionHistoryState? = null,
    val clearFileCachePrompt: TrackedFileEntity? = null,
    val vaultBlockedPrompt: CloudItem? = null,
    val attentionCount: Int = 0,
    val selectedItemIds: Set<String> = emptySet(),
    val clipboard: FileClipboard? = null,
    val incomingShare: IncomingShareBatch? = null,
    val transferState: TransferState = TransferState(),
    private val precomputedFilteredItems: List<CloudItem>? = null
) {
    val selectedAccount: AccountEntity?
        get() = accounts.firstOrNull { it.id == selectedAccountId } ?: accounts.firstOrNull()

    val isLocalStorage: Boolean
        get() = selectedAccount?.provider == CloudProviderType.LOCAL_STORAGE

    val hasCloudAccount: Boolean
        get() = accounts.any { it.provider.isCloud }

    val isSharedWithMeScope: Boolean
        get() = sidebarFilter == SidebarFilter.CLOUD_FILES && !isLocalStorage && browseScope == CloudBrowseScope.SHARED_WITH_ME

    val isTrashScope: Boolean
        get() = sidebarFilter == SidebarFilter.CLOUD_FILES && !isLocalStorage && browseScope == CloudBrowseScope.TRASH

    val isAtSharedRoot: Boolean
        get() = isSharedWithMeScope && breadcrumbs.size <= 1

    val canWriteInCurrentFolder: Boolean
        get() = sidebarFilter == SidebarFilter.CLOUD_FILES && selectedAccount != null && !isAtSharedRoot && !isTrashScope && !searchResults

    val isSelectionMode: Boolean
        get() = sidebarFilter == SidebarFilter.CLOUD_FILES && selectedItemIds.isNotEmpty()

    fun ownerOf(item: CloudItem): AccountEntity? =
        if (item.accountId == null) selectedAccount else accounts.firstOrNull { it.id == item.accountId }

    val selectedItems: List<CloudItem>
        get() = filteredItems.filter { it.selectionKey in selectedItemIds }

    val currentFolderId: String?
        get() = breadcrumbs.lastOrNull()?.id?.takeUnless { it == SHARED_ROOT_BREADCRUMB_ID || it == TRASH_ROOT_BREADCRUMB_ID }

    val offlineFiles: List<TrackedFileEntity>
        get() = trackedFiles.filter { it.isPinned }

    val syncedOfflineFiles: List<TrackedFileEntity>
        get() = offlineFiles.filter { it.syncStatus == SyncStatus.SYNCED }

    val unsyncedOfflineCount: Int
        get() = offlineFiles.size - syncedOfflineFiles.size

    val syncedOfflineBytes: Long
        get() = syncedOfflineFiles.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }

    val offlineTotalBytes: Long
        get() = offlineFiles.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }

    val providerAccountCounts: Map<CloudProviderType, Int>
        get() = accounts.groupingBy { it.provider }.eachCount()

    val pinnedFolderIdsForAccount: Set<String>
        get() {
            val accountId = selectedAccount?.id ?: selectedAccountId ?: return emptySet()
            return pinnedFolders.asSequence()
                .filter { it.accountId == accountId }
                .map { it.folderId }
                .toSet()
        }

    val isCurrentFolderPinned: Boolean
        get() {
            val folderId = currentFolderId ?: return false
            return folderId in pinnedFolderIdsForAccount
        }

    val filteredItems: List<CloudItem>
        get() = precomputedFilteredItems ?: computeFilteredItems(
            items = items,
            typeFilter = typeFilter,
            groupFolders = groupFolders,
            order = order,
            folderOrder = folderOrder,
            pinnedIds = pinnedFolderIdsForAccount + pinnedFolders.map { "${it.accountId}|${it.folderId}" }
        )
}

sealed class BrowserEvent {
    data class Toast(val message: String) : BrowserEvent()
    data class CopyShareLink(val url: String) : BrowserEvent()
    data class ShareLocalFile(val filePath: String, val mimeType: String) : BrowserEvent()
    data class LaunchAuthIntent(
        val intent: Intent,
        val stayOnCurrentScreen: Boolean = false
    ) : BrowserEvent()
    data class InvalidClientId(val provider: CloudProviderType, val message: String) : BrowserEvent()
    data class SessionExpired(
        val accountId: String,
        val provider: CloudProviderType,
        val accountLabel: String,
        val email: String
    ) : BrowserEvent()
    data class MissingScope(
        val provider: CloudProviderType,
        val message: String
    ) : BrowserEvent()
    data class OpenExternalUrl(val url: String) : BrowserEvent()
}
