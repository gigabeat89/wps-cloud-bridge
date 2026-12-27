package th.gigabeat.wpscloudbridge.ui.browser

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.AppContainer
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.LocalStorageProvider
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.Breadcrumb
import th.gigabeat.wpscloudbridge.domain.model.ClipboardItem
import th.gigabeat.wpscloudbridge.domain.model.ClipboardMode
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.ConflictResolutionChoice
import th.gigabeat.wpscloudbridge.domain.model.DuplicateResolution
import th.gigabeat.wpscloudbridge.domain.model.FileClipboard
import th.gigabeat.wpscloudbridge.domain.model.FileOrder
import th.gigabeat.wpscloudbridge.domain.model.FileSortField
import th.gigabeat.wpscloudbridge.domain.model.FolderStats
import th.gigabeat.wpscloudbridge.domain.model.GoogleNativeCrossCloudChoice
import th.gigabeat.wpscloudbridge.domain.model.IncomingShareBatch
import th.gigabeat.wpscloudbridge.domain.model.NewDocumentType
import th.gigabeat.wpscloudbridge.domain.model.PinnedFolder
import th.gigabeat.wpscloudbridge.domain.model.SortRule
import th.gigabeat.wpscloudbridge.domain.model.TransferOperation
import th.gigabeat.wpscloudbridge.domain.model.TransferState
import th.gigabeat.wpscloudbridge.domain.model.TransferSummary
import th.gigabeat.wpscloudbridge.domain.model.isSelfOrDescendantDestination
import th.gigabeat.wpscloudbridge.sync.LocalVersionSnapshot
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator
import th.gigabeat.wpscloudbridge.util.DefaultOpenBehavior
import th.gigabeat.wpscloudbridge.util.FileUtils
import th.gigabeat.wpscloudbridge.util.IncomingShareParser
import th.gigabeat.wpscloudbridge.util.PreviewKind
import th.gigabeat.wpscloudbridge.util.QuickPreviewHelper
import th.gigabeat.wpscloudbridge.util.SourcePathFormatter
import java.io.File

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

private data class ModalStates(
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

    val selectedItems: List<CloudItem>
        get() = items.filter { it.id in selectedItemIds }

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
            pinnedIds = pinnedFolderIdsForAccount
        )
}

internal fun computeFilteredItems(
    items: List<CloudItem>,
    typeFilter: FileTypeFilter,
    groupFolders: Boolean,
    order: FileOrder,
    folderOrder: FileOrder,
    pinnedIds: Set<String>
): List<CloudItem> {
    val filtered = items.filter { typeFilter.matches(it) }
    val main = order.comparator()
    if (!groupFolders) {
        return filtered.sortedWith { a, b ->
            val aPinned = a.isFolder && a.id in pinnedIds
            val bPinned = b.isFolder && b.id in pinnedIds
            if (aPinned != bPinned) if (aPinned) -1 else 1 else main.compare(a, b)
        }
    }
    val folders = folderOrder.comparator()
    return filtered.sortedWith { a, b ->
        when {
            a.isFolder != b.isFolder -> if (a.isFolder) -1 else 1
            a.isFolder -> {
                val aPinned = a.id in pinnedIds
                val bPinned = b.id in pinnedIds
                if (aPinned != bPinned) if (aPinned) -1 else 1 else folders.compare(a, b)
            }
            else -> main.compare(a, b)
        }
    }
}

internal fun FileOrder.comparator(): Comparator<CloudItem> {
    val order = rules.map { it.comparator() }.reduce { first, next -> first.then(next) }
    // Break ties by name only after all explicitly selected levels have run.
    if (rules.any { it.field == FileSortField.NAME }) return order
    return order.then(SortRule(FileSortField.NAME, rules.last().ascending).comparator())
}

private fun SortRule.comparator(): Comparator<CloudItem> {
    val primary: Comparator<CloudItem> = when (field) {
        FileSortField.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        FileSortField.MODIFIED -> compareBy { it.modifiedTimeMillis }
        FileSortField.SIZE -> compareBy { it.sizeBytes }
        FileSortField.TYPE -> compareBy<CloudItem> { it.isFolder }.thenBy(String.CASE_INSENSITIVE_ORDER) {
            resolveFileTypeLabel(it.extension, it.mimeType, it.isFolder)
        }
    }
    return if (ascending) primary else primary.reversed()
}

internal fun localBreadcrumbs(root: File, folder: File, home: Breadcrumb): List<Breadcrumb> {
    val ancestors = generateSequence(folder) { it.parentFile }.takeWhile { it != root }.toList()
    return listOf(home) + ancestors.asReversed().map { Breadcrumb(it.absolutePath, it.name) }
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

class CloudBrowserViewModel(private val container: AppContainer) : ViewModel() {

    private val _localAccount = MutableStateFlow(buildLocalAccount())
    private val _selectedAccountId = MutableStateFlow<String?>(null)
    private val _sidebarFilter = MutableStateFlow(SidebarFilter.CLOUD_FILES)
    private val _browseScope = MutableStateFlow(CloudBrowseScope.MY_FILES)
    private val _breadcrumbs = MutableStateFlow(listOf(Breadcrumb(null, "")))
    private var listing: Job? = null
    private val _items = MutableStateFlow<List<CloudItem>>(emptyList())
    private data class SearchOrigin(val query: String, val crumbs: List<Breadcrumb>, val openedId: String)
    private val _origin = MutableStateFlow<SearchOrigin?>(null)
    private val _resultsQuery = MutableStateFlow("")
    private data class Notice(val text: String, val retry: FileClipboard?, val account: String?, val folder: String?)
    private val _notice = MutableStateFlow<Notice?>(null)
    fun dismissTransferNotice() { _notice.value = null }

    private val _searchQuery = MutableStateFlow("")
    val searchText: StateFlow<String> = _searchQuery
    private val _searchScope = MutableStateFlow(SearchScope.CURRENT_ACCOUNT)
    private val _resultsScope = MutableStateFlow(SearchScope.CURRENT_ACCOUNT)
    private val _typeFilter = MutableStateFlow(FileTypeFilter.ALL)
    private val _isLoading = MutableStateFlow(false)
    private val _isWorking = MutableStateFlow(false)
    private val _workingMessage = MutableStateFlow<String?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _modalStates = MutableStateFlow(ModalStates())
    private var propertiesJob: Job? = null
    private var previewJob: Job? = null
    private val _selectedItemIds = MutableStateFlow<Set<String>>(emptySet())
    private var selectionAnchor: SelectionAnchor? = null
    private val _clipboard = MutableStateFlow<FileClipboard?>(null)
    private val _incomingShare = MutableStateFlow<IncomingShareBatch?>(null)

    private val _events = MutableSharedFlow<BrowserEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private val allAccountsFlow = combine(
        container.database.accountDao().observeAll(),
        _localAccount
    ) { cloudAccounts, localAccount ->
        cloudAccounts + localAccount
    }

    private val baseFlow = combine(
        allAccountsFlow,
        container.database.trackedFileDao().observeAll(),
        _selectedAccountId,
        _sidebarFilter,
        _breadcrumbs
    ) { accounts, tracked, selectedId, filter, crumbs ->
        Quint(accounts, tracked, selectedId, filter, crumbs)
    }

    private val filterFlow = combine(
        _items,
        _typeFilter,
        _isLoading,
        _errorMessage
    ) { items, type, loading, error ->
        Quad(items, type, loading, error)
    }

    private val workFlow = combine(
        _isWorking,
        _workingMessage,
        _browseScope,
        _modalStates
    ) { working, msg, browseScope, modals ->
        Quad(working, msg, browseScope, modals)
    }

    private val transferFlow = combine(
        _selectedItemIds,
        _clipboard,
        _incomingShare,
        container.transferManager.state
    ) { selectedIds, clipboard, incomingShare, transferState ->
        Quad(selectedIds, clipboard, incomingShare, transferState)
    }

    private data class ContentSnapshot(
        val baseState: BrowserUiState,
        val validAccountIds: Set<String>,
        val itemIdsInFolder: Set<String>
    )

    // Heavy data & sorting live here so rapid selection toggles never re-sort items or rebuild maps.
    private val contentFlow = combine(
        baseFlow, filterFlow, container.settingsRepository.settingsFlow, workFlow
    ) { base, filt, settings, work ->
        val (accounts, tracked, selectedId, sidebar, crumbs) = base
        val (items, type, loading, error) = filt
        val (working, msg, browseScope, modals) = work
        val effectiveAccountId = selectedId?.takeIf { id -> accounts.any { it.id == id } }
            ?: accounts.firstOrNull()?.id
        val effectiveAccount = accounts.firstOrNull { it.id == effectiveAccountId }
        val effectiveScope = if (effectiveAccount?.provider?.isCloud == true) browseScope else CloudBrowseScope.MY_FILES
        val trackedMap = tracked
            .filter { it.accountId == effectiveAccountId }
            .associateBy { it.remoteFileId }
        val attentionCount = tracked.count { it.syncStatus.name != "SYNCED" }
        val validAccountIds = accounts.mapTo(mutableSetOf()) { it.id }
        val activePinnedFolders = settings.pinnedFolders.filter { it.accountId in validAccountIds }
        val pinnedIdsForAccount = activePinnedFolders.asSequence()
            .filter { it.accountId == effectiveAccountId }
            .map { it.folderId }
            .toSet()
        val resolvedItems = if (settings.knownVaultItemIds.isEmpty()) {
            items
        } else {
            items.map { item ->
                if (!item.isVault && item.id in settings.knownVaultItemIds) item.copy(isVault = true) else item
            }
        }
        val precomputedFiltered = computeFilteredItems(
            items = resolvedItems,
            typeFilter = type,
            groupFolders = settings.groupFolders,
            order = settings.order,
            folderOrder = settings.folderOrder,
            pinnedIds = pinnedIdsForAccount
        )
        val itemIdsInFolder = resolvedItems.mapTo(mutableSetOf()) { it.id }

        ContentSnapshot(
            baseState = BrowserUiState(
                accounts = accounts,
                selectedAccountId = effectiveAccountId,
                sidebarFilter = sidebar,
                browseScope = effectiveScope,
                breadcrumbs = crumbs,
                items = resolvedItems,
                trackedFiles = tracked,
                trackedByRemoteId = trackedMap,
                typeFilter = type,
                viewMode = FileViewMode.entries.firstOrNull { it.name == settings.fileViewMode } ?: FileViewMode.DETAILS,
                groupFolders = settings.groupFolders,
                order = settings.order,
                folderOrder = settings.folderOrder,
                pinnedFolders = activePinnedFolders,
                shortcutsExpanded = settings.shortcutsExpanded,
                pinnedFoldersExpanded = settings.pinnedFoldersExpanded,
                isLoading = loading,
                isWorking = working,
                workingMessage = msg,
                errorMessage = error,
                conflictPrompt = modals.conflictPrompt,
                propertiesState = modals.propertiesState,
                quickPreviewState = modals.quickPreviewState,
                versionHistoryState = modals.versionHistoryState,
                clearFileCachePrompt = modals.clearFileCachePrompt,
                vaultBlockedPrompt = modals.vaultBlockedPrompt,
                attentionCount = attentionCount,
                precomputedFilteredItems = precomputedFiltered
            ),
            validAccountIds = validAccountIds,
            itemIdsInFolder = itemIdsInFolder
        )
    }

    val uiState: StateFlow<BrowserUiState> = combine(
        contentFlow.flowOn(Dispatchers.Default), transferFlow, _origin, _resultsQuery, _notice
    ) { content, transfer, origin, query, notice ->
        val (rawSelectedIds, clipboard, incomingShare, transferState) = transfer
        val validSelectedIds = if (content.baseState.sidebarFilter == SidebarFilter.CLOUD_FILES) {
            if (rawSelectedIds.isEmpty()) emptySet()
            else rawSelectedIds.filterTo(mutableSetOf()) { it in content.itemIdsInFolder }
        } else emptySet()
        val activeClipboard = clipboard?.takeIf { it.sourceAccountId in content.validAccountIds }

        content.baseState.copy(
            selectedItemIds = validSelectedIds,
            searchResults = query.isNotEmpty() && content.baseState.sidebarFilter == SidebarFilter.CLOUD_FILES,
            canReturnToResults = origin != null && origin.openedId == content.baseState.currentFolderId,
            transferNotice = notice?.text,
            retryCopy = notice?.retry != null && notice.retry == activeClipboard &&
                notice.account == content.baseState.selectedAccountId && notice.folder == content.baseState.currentFolderId &&
                content.baseState.canWriteInCurrentFolder && !transferState.isRunning,
            clipboard = activeClipboard,
            incomingShare = incomingShare,
            transferState = transferState
        )
    }.combine(_searchQuery) { state, query -> state.copy(searchQuery = query) }
        .combine(_searchScope) { state, scope ->
            state.copy(searchScope = scope)
        }
        .combine(_resultsScope) { state, scope ->
            state.copy(resultsScope = scope)
        }
        .combine(container.oauthManager.refreshTokenExpiresAt) { state, expiries ->
            state.copy(refreshTokenExpiresAt = expiries)
        }
        .combine(container.oauthManager.expiredAccountIds) { state, expired ->
            state.copy(expiredAccountIds = expired)
        }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BrowserUiState()
    )

    init {
        viewModelScope.launch {
            container.database.accountDao().observeAll().collect { cloudAccounts ->
                val allAccounts = cloudAccounts + _localAccount.value
                if (_selectedAccountId.value == null || allAccounts.none { it.id == _selectedAccountId.value }) {
                    val initial = cloudAccounts.firstOrNull() ?: _localAccount.value
                    _selectedAccountId.value = initial.id
                    loadFolder(initial, null, resetCrumbs = true)
                }
            }
        }
        viewModelScope.launch {
            container.oauthManager.reauthRequests.collect { accountId ->
                val accounts = container.database.accountDao().getAll()
                val account = accounts.firstOrNull { it.id == accountId } ?: return@collect
                if (!account.provider.isCloud) return@collect
                val label = th.gigabeat.wpscloudbridge.data.local.db.AccountLabels
                    .resolveAll(accounts)[account.id]
                    ?: account.provider.displayName
                _events.emit(
                    BrowserEvent.SessionExpired(
                        accountId = account.id,
                        provider = account.provider,
                        accountLabel = label,
                        email = account.email
                    )
                )
            }
        }
        viewModelScope.launch {
            container.transferManager.events.collect { summary ->
                if (summary.clearClipboard) {
                    _clipboard.value = null
                }
                if (summary.clearIncomingShare) {
                    _incomingShare.value = null
                }
                if (_sidebarFilter.value == SidebarFilter.CLOUD_FILES) {
                    refresh()
                }
                val message = formatTransferSummary(summary)
                if (summary.failed > 0 && !summary.cancelled) {
                    val retry = _clipboard.value?.takeIf {
                        summary.operation == TransferOperation.COPY && summary.succeeded == 0 && !it.sourceProvider.isCloud &&
                            it.mode == ClipboardMode.COPY && it.items.singleOrNull()?.item?.isFolder == false
                    }
                    _notice.value = Notice(message, retry, summary.destAccountId, summary.destFolderId)
                } else {
                    _notice.value = null
                    _events.emit(BrowserEvent.Toast(message))
                }
                if (summary.openAfterUpload && !summary.cancelled && summary.uploadedItems.size == 1) {
                    val uploaded = summary.uploadedItems.first()
                    val destAccountId = summary.destAccountId
                    if (destAccountId != null) {
                        openUploadedItem(destAccountId, uploaded)
                    }
                }
            }
        }
    }

    fun selectAccount(account: AccountEntity) {
        clearSelectionInternal()
        _selectedAccountId.value = account.id
        _sidebarFilter.value = SidebarFilter.CLOUD_FILES
        _browseScope.value = CloudBrowseScope.MY_FILES
        _searchQuery.value = ""
        _typeFilter.value = FileTypeFilter.ALL
        loadFolder(account, null, resetCrumbs = true)
    }

    fun selectBrowseScope(scope: CloudBrowseScope) {
        val state = uiState.value
        val targetAccount = when {
            scope == CloudBrowseScope.MY_FILES -> state.selectedAccount ?: return
            state.selectedAccount?.provider?.isCloud == true -> state.selectedAccount!!
            else -> state.accounts.firstOrNull { it.provider.isCloud }
        }
        if (targetAccount == null) {
            viewModelScope.launch {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.shared_needs_cloud_account)))
            }
            return
        }
        clearSelectionInternal()
        _selectedAccountId.value = targetAccount.id
        _sidebarFilter.value = SidebarFilter.CLOUD_FILES
        _browseScope.value = scope
        _searchQuery.value = ""
        _typeFilter.value = FileTypeFilter.ALL
        loadFolder(targetAccount, null, resetCrumbs = true, scope = scope)
    }

    fun openExternalUrl(url: String) {
        viewModelScope.launch {
            _events.emit(BrowserEvent.OpenExternalUrl(url))
        }
    }

    fun selectSidebarFilter(filter: SidebarFilter) {
        clearSelectionInternal()
        if (_sidebarFilter.value != filter) {
            _origin.value = null
            _resultsQuery.value = ""
            _searchQuery.value = ""
            _typeFilter.value = FileTypeFilter.ALL
        }
        _sidebarFilter.value = filter
        if (filter == SidebarFilter.CLOUD_FILES) {
            refresh()
        }
    }

    fun setTypeFilter(filter: FileTypeFilter) {
        _typeFilter.value = filter
    }

    fun setViewMode(mode: FileViewMode) {
        viewModelScope.launch {
            container.settingsRepository.setFileViewMode(mode.name)
        }
    }

    fun setGroupFolders(grouped: Boolean) {
        viewModelScope.launch { container.settingsRepository.setGroupFolders(grouped) }
    }

    fun setOrder(order: FileOrder) {
        viewModelScope.launch { container.settingsRepository.setOrder(order, folders = false) }
    }

    fun setFolderOrder(order: FileOrder) {
        viewModelScope.launch { container.settingsRepository.setOrder(order, folders = true) }
    }

    private fun defaultSearchScopeForCurrentLocation(): SearchScope =
        if (uiState.value.currentFolderId != null) SearchScope.CURRENT_FOLDER else SearchScope.CURRENT_ACCOUNT

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun resetSearchScope() {
        _searchScope.value = defaultSearchScopeForCurrentLocation()
    }

    fun advanceSearchScope() {
        val next = when (_searchScope.value) {
            SearchScope.CURRENT_FOLDER -> SearchScope.CURRENT_ACCOUNT
            SearchScope.CURRENT_ACCOUNT -> SearchScope.ALL_ACCOUNTS
            SearchScope.ALL_ACCOUNTS -> return
        }
        _searchScope.value = next
    }

    private fun resolveAccountForItem(item: CloudItem): AccountEntity? =
        item.accountId?.let { id -> uiState.value.accounts.firstOrNull { it.id == id } }
            ?: uiState.value.selectedAccount

    fun dismissVaultBlockedPrompt() {
        _modalStates.value = _modalStates.value.copy(vaultBlockedPrompt = null)
    }

    fun buildCopyPath(
        item: CloudItem,
        tracked: TrackedFileEntity? = null,
        isShortcut: Boolean = false
    ): String {
        val state = uiState.value
        val account = if (isShortcut && tracked != null) {
            state.accounts.firstOrNull { it.id == tracked.accountId }
        } else {
            resolveAccountForItem(item)
        }
        val provider = account?.provider ?: tracked?.provider
        if (provider == CloudProviderType.LOCAL_STORAGE) {
            return item.id
        }
        val rootLabel = account?.email?.takeIf { it.isNotBlank() }
            ?: provider?.displayName
            ?: ""
        val folderSegments = when {
            isShortcut && tracked != null -> {
                SourcePathFormatter.normalizeFolderPath(tracked.remotePathDisplay, tracked.fileName)
                    .split('/')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }
            !state.searchResults && !state.isSharedWithMeScope && !state.isTrashScope && state.breadcrumbs.size > 1 -> {
                state.breadcrumbs.drop(1)
                    .map { it.name.trim() }
                    .filter { it.isNotEmpty() }
            }
            else -> {
                SourcePathFormatter.normalizeFolderPath(item.pathDisplay, item.name)
                    .split('/')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }
        }
        val parts = buildList {
            if (rootLabel.isNotBlank()) add(rootLabel)
            addAll(folderSegments)
            add(item.name)
        }
        return parts.joinToString("/")
    }

    fun navigateUp() {
        val origin = _origin.value
        if (origin != null && _breadcrumbs.value.lastOrNull()?.id == origin.openedId) {
            _breadcrumbs.value = origin.crumbs
            _searchQuery.value = origin.query
            submitSearch()
        } else {
            navigateToBreadcrumb(_breadcrumbs.value.lastIndex - 1)
        }
    }

    fun submitSearch() {
        if (_sidebarFilter.value != SidebarFilter.CLOUD_FILES) return
        val account = uiState.value.selectedAccount ?: return
        clearSelectionInternal()
        val q = _searchQuery.value.trim()
        _origin.value = null
        _resultsQuery.value = q
        if (q.isBlank()) {
            _searchScope.value = defaultSearchScopeForCurrentLocation()
            loadFolder(account, uiState.value.currentFolderId, resetCrumbs = false)
            return
        }
        val effectiveScope = when (val scope = _searchScope.value) {
            SearchScope.CURRENT_FOLDER -> if (uiState.value.currentFolderId != null) SearchScope.CURRENT_FOLDER else SearchScope.CURRENT_ACCOUNT
            SearchScope.CURRENT_ACCOUNT, SearchScope.ALL_ACCOUNTS -> scope
        }
        _resultsScope.value = effectiveScope
        val accountsSnapshot = uiState.value.accounts
        val currentFolderId = uiState.value.currentFolderId
        loadListing(container.appString(R.string.search_error)) {
            when (effectiveScope) {
                SearchScope.ALL_ACCOUNTS -> coroutineScope {
                    accountsSnapshot.map { acct ->
                        async {
                            runCatching { searchSingleAccount(acct, q, folderId = null) }
                                .getOrDefault(emptyList())
                        }
                    }.awaitAll().flatten()
                }
                SearchScope.CURRENT_ACCOUNT -> searchSingleAccount(account, q, folderId = null)
                SearchScope.CURRENT_FOLDER -> searchSingleAccount(account, q, folderId = currentFolderId)
            }
        }
    }

    private suspend fun searchSingleAccount(
        account: AccountEntity,
        query: String,
        folderId: String?
    ): List<CloudItem> {
        val provider = container.providerFor(account.provider)
        val rawResults = provider.searchFiles(account.id, query, folderId = folderId)
            .map { it.copy(accountId = account.id) }
        if (account.provider != CloudProviderType.GOOGLE_DRIVE) return rawResults
        // Resolve full Drive folder paths by walking parent chains (cached & bounded for responsiveness).
        val folderCache = mutableMapOf<String, Pair<String, String?>>()
        suspend fun resolveDriveFolderPath(startParentId: String?): String {
            if (startParentId.isNullOrBlank()) return ""
            val segments = mutableListOf<String>()
            val seen = mutableSetOf<String>()
            var currentId: String? = startParentId
            while (!currentId.isNullOrBlank() && seen.add(currentId) && segments.size < 12) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val cached = folderCache[currentId]
                val info = if (cached != null) {
                    cached
                } else if (folderCache.size < 25) {
                    val meta = runCatching { provider.getMetadata(account.id, currentId) }.getOrNull()
                    if (meta == null) break
                    val pair = meta.name to meta.parentId
                    folderCache[currentId] = pair
                    pair
                } else {
                    break
                }
                if (info.second == null && info.first.equals("My Drive", ignoreCase = true)) break
                segments.add(info.first)
                currentId = info.second
            }
            return segments.asReversed().joinToString("/")
        }
        return rawResults.map { item ->
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (item.pathDisplay.isNotBlank() || item.parentId == null) item
            else {
                val parentPath = resolveDriveFolderPath(item.parentId)
                val full = if (parentPath.isNotEmpty()) "/$parentPath/${item.name}" else "/${item.name}"
                item.copy(pathDisplay = full)
            }
        }
    }

    private val _knownVaultIds = mutableSetOf<String>()

    fun openFolder(folder: CloudItem) {
        if (folder.isVault) {
            _modalStates.value = _modalStates.value.copy(vaultBlockedPrompt = folder)
            return
        }
        if (uiState.value.isTrashScope) {
            viewModelScope.launch {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.trash_restore_to_open)))
            }
            return
        }
        val account = resolveAccountForItem(folder) ?: return
        val switchedAccount = account.id != _selectedAccountId.value
        if (switchedAccount) {
            _selectedAccountId.value = account.id
            _browseScope.value = CloudBrowseScope.MY_FILES
        }
        clearSelectionInternal()
        val query = _resultsQuery.value
        _searchQuery.value = ""
        _resultsQuery.value = ""
        _searchScope.value = SearchScope.CURRENT_FOLDER
        val prevBreadcrumbs = _breadcrumbs.value
        if (query.isNotBlank() || switchedAccount) {
            _origin.value = if (query.isNotBlank()) SearchOrigin(query, prevBreadcrumbs, folder.id) else null
            _breadcrumbs.value = searchCrumbs(account, folder)
        } else {
            _breadcrumbs.value = prevBreadcrumbs + Breadcrumb(folder.id, folder.name)
        }
        loadFolder(
            account = account,
            folderId = folder.id,
            resetCrumbs = false,
            onError = { error ->
                if (account.provider == CloudProviderType.ONEDRIVE && isOneDriveVaultError(error, folder.name)) {
                    _knownVaultIds.add(folder.id)
                    viewModelScope.launch { container.settingsRepository.recordKnownVaultItemId(folder.id) }
                    _breadcrumbs.value = prevBreadcrumbs
                    _modalStates.value = _modalStates.value.copy(vaultBlockedPrompt = folder.copy(isVault = true))
                    loadFolder(account, prevBreadcrumbs.lastOrNull()?.id?.takeUnless { it == SHARED_ROOT_BREADCRUMB_ID || it == TRASH_ROOT_BREADCRUMB_ID }, resetCrumbs = false)
                    true
                } else false
            }
        )
    }

    private fun isOneDriveVaultError(error: Throwable, folderName: String): Boolean {
        val msg = error.message.orEmpty()
        return msg.contains("ObjectHandle is Invalid", ignoreCase = true) ||
            msg.contains("invalidResourceId", ignoreCase = true) ||
            msg.contains("vault", ignoreCase = true) ||
            folderName.contains("vault", ignoreCase = true) ||
            folderName.contains("นิรภัย", ignoreCase = true)
    }

    private fun searchCrumbs(account: AccountEntity, item: CloudItem): List<Breadcrumb> {
        val root = Breadcrumb(null, providerLabel(account.provider))
        if (!account.provider.isCloud) {
            return localBreadcrumbs(container.localStorageProvider.rootDir, File(item.id), root)
        }
        val parentName = item.pathDisplay.substringBeforeLast('/', "").substringAfterLast('/')
        return buildList {
            add(root)
            if (parentName.isNotEmpty() && item.parentId != null) add(Breadcrumb(item.parentId, parentName))
            add(Breadcrumb(item.id, item.name))
        }
    }

    fun navigateToBreadcrumb(index: Int) {
        val account = uiState.value.selectedAccount ?: return
        val current = _breadcrumbs.value
        if (index < 0 || index >= current.size) return
        clearSelectionInternal()
        val sliced = current.take(index + 1)
        _origin.value?.let { origin -> if (sliced.none { it.id == origin.openedId }) _origin.value = null }
        _breadcrumbs.value = sliced
        _searchQuery.value = ""
        val targetId = sliced.last().id?.takeUnless { it == SHARED_ROOT_BREADCRUMB_ID || it == TRASH_ROOT_BREADCRUMB_ID }
        _searchScope.value = if (targetId != null) SearchScope.CURRENT_FOLDER else SearchScope.CURRENT_ACCOUNT
        loadFolder(account, targetId, resetCrumbs = false)
    }

    fun refresh() {
        if (_sidebarFilter.value == SidebarFilter.PINNED_OFFLINE) {
            syncAllOfflineFiles()
            return
        }
        val account = uiState.value.selectedAccount ?: return
        if (_searchQuery.value.isNotBlank()) {
            submitSearch()
        } else {
            loadFolder(account, uiState.value.currentFolderId, resetCrumbs = false)
        }
    }

    private fun loadFolder(
        account: AccountEntity,
        folderId: String?,
        resetCrumbs: Boolean,
        scope: CloudBrowseScope = if (account.provider.isCloud) _browseScope.value else CloudBrowseScope.MY_FILES,
        onError: ((Throwable) -> Boolean)? = null
    ) {
        _resultsQuery.value = ""
        _searchScope.value = if (folderId != null) SearchScope.CURRENT_FOLDER else SearchScope.CURRENT_ACCOUNT
        if (resetCrumbs) _origin.value = null
        if (account.provider == CloudProviderType.LOCAL_STORAGE) {
            _localAccount.value = buildLocalAccount()
        }
        val isSharedRoot = account.provider.isCloud && scope == CloudBrowseScope.SHARED_WITH_ME && folderId == null
        val isTrashRoot = account.provider.isCloud && scope == CloudBrowseScope.TRASH
        if (resetCrumbs) {
            _breadcrumbs.value = when {
                isTrashRoot -> listOf(Breadcrumb(TRASH_ROOT_BREADCRUMB_ID, container.appString(R.string.trash_bin)))
                isSharedRoot -> listOf(Breadcrumb(SHARED_ROOT_BREADCRUMB_ID, container.appString(R.string.shared_with_me)))
                else -> listOf(Breadcrumb(null, providerLabel(account.provider)))
            }
        }
        loadListing(container.appString(R.string.list_error), onError = onError) {
            val provider = container.providerFor(account.provider)
            when {
                isTrashRoot -> provider.listTrash(account.id)
                isSharedRoot -> provider.listSharedWithMe(account.id)
                else -> provider.listChildren(account.id, folderId)
            }
        }
    }

    private fun buildLocalAccount(): AccountEntity = container.localStorageProvider.buildAccountEntity(
        displayName = container.appString(R.string.local_storage),
        subtitle = container.appString(R.string.internal_storage)
    )

    private fun providerLabel(provider: CloudProviderType): String =
        if (provider == CloudProviderType.LOCAL_STORAGE) container.appString(R.string.local_storage)
        else provider.displayName

    // A previous folder or account must never supply actions for the new selection.
    private fun loadListing(
        failure: String,
        onError: ((Throwable) -> Boolean)? = null,
        load: suspend () -> List<CloudItem>
    ) {
        listing?.cancel()
        _isLoading.value = true
        _items.value = emptyList()
        _errorMessage.value = null
        listing = viewModelScope.launch {
            try {
                val result = load().map { item ->
                    if (!item.isVault && item.id in _knownVaultIds) item.copy(isVault = true) else item
                }
                ensureActive()
                _items.value = result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                ensureActive()
                if (onError?.invoke(e) != true) {
                    _errorMessage.value = "$failure: ${e.message}"
                }
            } finally {
                if (isActive) _isLoading.value = false
            }
        }
    }

    @Volatile
    private var pendingReauthAccountId: String? = null
    @Volatile
    private var pendingReauthEmail: String? = null

    fun startAddAccount(
        provider: CloudProviderType,
        loginHint: String? = null,
        stayOnCurrentScreen: Boolean = false
    ) {
        pendingReauthAccountId = null
        pendingReauthEmail = null
        launchAuthFlow(provider, loginHint, stayOnCurrentScreen)
    }

    fun reauthenticateAccount(account: AccountEntity, stayOnCurrentScreen: Boolean = false) {
        if (!account.provider.isCloud) return
        pendingReauthAccountId = account.id
        pendingReauthEmail = account.email
        launchAuthFlow(account.provider, loginHint = account.email, stayOnCurrentScreen = stayOnCurrentScreen)
    }

    private fun launchAuthFlow(
        provider: CloudProviderType,
        loginHint: String? = null,
        stayOnCurrentScreen: Boolean = false
    ) {
        viewModelScope.launch {
            try {
                val intent = container.oauthManager.buildAuthIntent(provider, loginHint = loginHint)
                _events.emit(BrowserEvent.LaunchAuthIntent(intent, stayOnCurrentScreen = stayOnCurrentScreen))
            } catch (e: th.gigabeat.wpscloudbridge.data.auth.InvalidOAuthClientIdException) {
                pendingReauthAccountId = null
                pendingReauthEmail = null
                _events.emit(
                    BrowserEvent.InvalidClientId(
                        provider = provider,
                        message = e.message ?: container.appString(R.string.invalid_google_client_id)
                    )
                )
            } catch (e: Exception) {
                pendingReauthAccountId = null
                pendingReauthEmail = null
                _events.emit(BrowserEvent.Toast(e.message ?: container.appString(R.string.start_sign_in_error)))
            }
        }
    }

    fun handleAuthActivityResult(data: Intent?) {
        val expectedAccountId = pendingReauthAccountId
        val expectedEmail = pendingReauthEmail
        pendingReauthAccountId = null
        pendingReauthEmail = null
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.connecting)
            try {
                val (providerType, tempKey) = container.oauthManager.handleAuthResult(data)
                val profile = container.providerFor(providerType).getAccountProfile(tempKey)
                val finalAccountId = "${providerType.name.lowercase()}_${profile.remoteAccountId}"
                if (expectedAccountId != null && finalAccountId != expectedAccountId) {
                    container.oauthManager.discardTempToken(tempKey)
                    _events.emit(
                        BrowserEvent.Toast(
                            container.appString(
                                R.string.reauth_account_mismatch,
                                expectedEmail ?: profile.email
                            )
                        )
                    )
                    return@launch
                }
                container.oauthManager.promoteAccountToken(tempKey, finalAccountId)
                val existingAccounts = container.database.accountDao().getAll()
                val existingAccount = existingAccounts.firstOrNull { it.id == finalAccountId }
                val assignedLabel = existingAccount?.customLabel?.trim()?.takeIf { it.isNotEmpty() }
                    ?: th.gigabeat.wpscloudbridge.data.local.db.AccountLabels.defaultUniqueLabel(
                        provider = providerType,
                        usedLowerNames = th.gigabeat.wpscloudbridge.data.local.db.AccountLabels
                            .resolveAll(existingAccounts.filter { it.id != finalAccountId })
                            .values
                            .map { it.lowercase() }
                            .toSet()
                    )
                val entity = AccountEntity(
                    id = finalAccountId,
                    provider = providerType,
                    email = profile.email,
                    displayName = profile.displayName,
                    customLabel = assignedLabel,
                    avatarUrl = profile.avatarUrl,
                    quotaUsedBytes = profile.quotaUsedBytes,
                    quotaTotalBytes = profile.quotaTotalBytes,
                    sortOrder = existingAccount?.sortOrder
                        ?: ((existingAccounts.maxOfOrNull { it.sortOrder } ?: -1) + 1),
                    addedAt = existingAccount?.addedAt ?: System.currentTimeMillis()
                )
                container.database.accountDao().upsert(entity)
                if (expectedAccountId == null) {
                    selectAccount(entity)
                    _events.emit(BrowserEvent.Toast(container.appString(R.string.account_connected, providerType.displayName, profile.email)))
                } else {
                    if (_selectedAccountId.value == entity.id) {
                        refresh()
                    }
                    _events.emit(BrowserEvent.Toast(container.appString(R.string.account_reauthenticated, assignedLabel)))
                }
            } catch (e: th.gigabeat.wpscloudbridge.data.auth.MissingOAuthScopeException) {
                _events.emit(
                    BrowserEvent.MissingScope(
                        provider = e.provider,
                        message = e.message ?: container.appString(R.string.missing_google_drive_scope)
                    )
                )
            } catch (e: Exception) {
                _events.emit(BrowserEvent.Toast(e.message ?: container.appString(R.string.sign_in_failed)))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun renameAccount(account: AccountEntity, newLabel: String) {
        viewModelScope.launch {
            val allAccounts = withContext(Dispatchers.IO) {
                container.database.accountDao().getAll()
            }
            when (val validation = th.gigabeat.wpscloudbridge.data.local.db.AccountLabels.validateRename(account.id, newLabel, allAccounts)) {
                is th.gigabeat.wpscloudbridge.data.local.db.AccountLabels.RenameValidation.Empty -> {
                    _events.emit(BrowserEvent.Toast(container.appString(R.string.cloud_account_name_empty)))
                }
                is th.gigabeat.wpscloudbridge.data.local.db.AccountLabels.RenameValidation.Duplicate -> {
                    _events.emit(BrowserEvent.Toast(container.appString(R.string.cloud_account_name_duplicate)))
                }
                is th.gigabeat.wpscloudbridge.data.local.db.AccountLabels.RenameValidation.Valid -> {
                    withContext(Dispatchers.IO) {
                        container.database.accountDao().updateCustomLabel(account.id, validation.normalizedName)
                    }
                    _events.emit(BrowserEvent.Toast(container.appString(R.string.cloud_account_renamed, validation.normalizedName)))
                }
            }
        }
    }

    fun removeAccount(account: AccountEntity) {
        if (!account.provider.isCloud) return
        viewModelScope.launch {
            if (_clipboard.value?.sourceAccountId == account.id) {
                _clipboard.value = null
            }
            clearSelectionInternal()
            container.oauthManager.removeAccountToken(account.id)
            container.oneDriveTrashStore.clearAccount(account.id)
            container.database.trackedFileDao().deleteByAccount(account.id)
            container.database.accountDao().deleteById(account.id)
            container.settingsRepository.removePinnedFoldersForAccount(account.id)
            _events.emit(BrowserEvent.Toast(container.appString(R.string.removed_account, account.email)))
        }
    }

    private fun clearSelectionInternal() {
        _selectedItemIds.value = emptySet()
        selectionAnchor = null
    }

    fun setSelectionAnchor(itemId: String?) {
        if (_sidebarFilter.value != SidebarFilter.CLOUD_FILES) return
        if (itemId == null) {
            selectionAnchor = null
            return
        }
        if (_selectedItemIds.value.isNotEmpty()) return
        selectionAnchor = BrowserSelectionReducer.focusAnchor(itemId)
    }

    fun toggleSelectItem(item: CloudItem) {
        if (_sidebarFilter.value != SidebarFilter.CLOUD_FILES) return
        val result = BrowserSelectionReducer.toggleDirect(_selectedItemIds.value, item.id)
        _selectedItemIds.value = result.selectedIds
        selectionAnchor = result.anchor
    }

    fun handleModifierSelect(
        item: CloudItem,
        focusedId: String?,
        ctrl: Boolean,
        shift: Boolean
    ) {
        if (_sidebarFilter.value != SidebarFilter.CLOUD_FILES) return
        val orderedIds = uiState.value.filteredItems.map { it.id }
        val result = when {
            shift -> BrowserSelectionReducer.rangeSelect(
                orderedIds = orderedIds,
                currentSelected = _selectedItemIds.value,
                currentAnchor = selectionAnchor,
                focusedId = focusedId,
                targetId = item.id,
                keepExisting = ctrl
            )
            ctrl -> BrowserSelectionReducer.ctrlToggle(
                orderedIds = orderedIds,
                currentSelected = _selectedItemIds.value,
                focusedId = focusedId,
                itemId = item.id
            )
            else -> BrowserSelectionReducer.toggleDirect(_selectedItemIds.value, item.id)
        }
        _selectedItemIds.value = result.selectedIds
        selectionAnchor = result.anchor
    }

    fun handleKeyboardRangeExtend(item: CloudItem, previousFocusId: String?) {
        if (_sidebarFilter.value != SidebarFilter.CLOUD_FILES) return
        val orderedIds = uiState.value.filteredItems.map { it.id }
        val result = BrowserSelectionReducer.extendKeyboardRange(
            orderedIds = orderedIds,
            currentSelected = _selectedItemIds.value,
            currentAnchor = selectionAnchor,
            previousFocusId = previousFocusId,
            targetId = item.id
        )
        _selectedItemIds.value = result.selectedIds
        selectionAnchor = result.anchor
    }

    fun toggleSelectAllVisible() {
        if (_sidebarFilter.value != SidebarFilter.CLOUD_FILES) return
        val visibleIds = uiState.value.filteredItems.mapTo(mutableSetOf()) { it.id }
        if (visibleIds.isEmpty()) return
        val current = _selectedItemIds.value
        _selectedItemIds.value = if (visibleIds.all { it in current }) emptySet() else visibleIds
        selectionAnchor = null
    }

    fun clearSelection() {
        clearSelectionInternal()
    }

    fun stageClipboard(mode: ClipboardMode, items: List<CloudItem>) {
        val account = uiState.value.selectedAccount ?: return
        if (items.isEmpty()) return
        val currentFolderId = uiState.value.currentFolderId
        val clipItems = items.map { ClipboardItem(it, if (uiState.value.searchResults) it.parentId else it.parentId ?: currentFolderId) }
        _clipboard.value = FileClipboard(
            mode = mode,
            sourceAccountId = account.id,
            sourceProvider = account.provider,
            sourceFolderId = currentFolderId,
            items = clipItems
        )
        clearSelectionInternal()
        viewModelScope.launch {
            val resId = if (mode == ClipboardMode.MOVE) R.string.cut_ready else R.string.copy_ready
            _events.emit(BrowserEvent.Toast(container.appString(resId, clipItems.size)))
        }
    }

    fun cutSelected() {
        stageClipboard(ClipboardMode.MOVE, uiState.value.selectedItems)
    }

    fun copySelected() {
        stageClipboard(ClipboardMode.COPY, uiState.value.selectedItems)
    }

    fun clearClipboard() {
        _clipboard.value = null
    }

    fun pasteClipboard() {
        val state = uiState.value
        val clipboard = state.clipboard ?: return
        val destAccount = state.selectedAccount ?: return
        if (!state.canWriteInCurrentFolder || state.transferState.isRunning) return
        dismissTransferNotice()
        val destFolderId = state.currentFolderId
        if (clipboard.mode == ClipboardMode.MOVE &&
            clipboard.sourceAccountId == destAccount.id &&
            clipboard.items.all { (it.item.parentId ?: it.sourceParentId) == destFolderId }
        ) {
            viewModelScope.launch {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.already_in_folder)))
            }
            return
        }
        container.transferManager.startPaste(
            clipboard = clipboard,
            destAccount = destAccount,
            destFolderId = destFolderId,
            destBreadcrumbs = state.breadcrumbs
        )
    }

    fun moveItemsToDestination(
        payload: FileDragPayload,
        target: FileDropTarget
    ) {
        val state = uiState.value
        if (payload.items.isEmpty() || state.transferState.isRunning) return
        val destAccount = state.accounts.firstOrNull { it.id == target.accountId } ?: return
        if (!canDropOnTarget(payload, target)) {
            val cycleItem = if (target.accountId == payload.sourceAccountId) {
                payload.items.firstOrNull { item ->
                    item.isFolder && isSelfOrDescendantDestination(item.id, target.folderId, target.breadcrumbs)
                }
            } else null
            viewModelScope.launch {
                val msg = if (cycleItem != null) {
                    container.appString(R.string.transfer_into_self_error, cycleItem.name)
                } else {
                    container.appString(R.string.already_in_folder)
                }
                _events.emit(BrowserEvent.Toast(msg))
            }
            return
        }
        val clipItems = payload.items.map { ClipboardItem(it, it.parentId ?: payload.sourceFolderId) }
        val dragClipboard = FileClipboard(
            mode = ClipboardMode.MOVE,
            sourceAccountId = payload.sourceAccountId,
            sourceProvider = payload.sourceProvider,
            sourceFolderId = payload.sourceFolderId,
            items = clipItems
        )
        clearSelectionInternal()
        container.transferManager.startPaste(
            clipboard = dragClipboard,
            destAccount = destAccount,
            destFolderId = target.folderId,
            destBreadcrumbs = target.breadcrumbs,
            clearClipboardOnComplete = false
        )
    }

    fun handleIncomingShareIntent(context: Context, intent: Intent) {
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.share_preparing_files)
            try {
                val batch = IncomingShareParser.stageSharedIntent(context, intent)
                if (batch == null) {
                    _events.emit(BrowserEvent.Toast(container.appString(R.string.share_no_files)))
                    return@launch
                }
                _incomingShare.value?.sessionDir?.deleteRecursively()
                _incomingShare.value = batch
                clearSelectionInternal()
                if (_sidebarFilter.value != SidebarFilter.CLOUD_FILES) {
                    _sidebarFilter.value = SidebarFilter.CLOUD_FILES
                }
                if (uiState.value.isAtSharedRoot || uiState.value.isTrashScope) {
                    val account = uiState.value.selectedAccount
                    if (account != null) {
                        _browseScope.value = CloudBrowseScope.MY_FILES
                        loadFolder(account, null, resetCrumbs = true, scope = CloudBrowseScope.MY_FILES)
                    }
                }
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun uploadIncomingShare(openAfterUpload: Boolean = false) {
        val state = uiState.value
        val batch = state.incomingShare ?: return
        val destAccount = state.selectedAccount ?: return
        if (!state.canWriteInCurrentFolder || state.transferState.isRunning) return
        container.transferManager.startIncomingUpload(
            batch = batch,
            destAccount = destAccount,
            destFolderId = state.currentFolderId,
            openAfterUpload = openAfterUpload
        )
    }

    fun clearIncomingShare() {
        val current = _incomingShare.value ?: return
        _incomingShare.value = null
        current.sessionDir.deleteRecursively()
    }

    private fun currentSourcePathDisplay(): String =
        SourcePathFormatter.fromBreadcrumbs(_breadcrumbs.value, SHARED_ROOT_BREADCRUMB_ID)

    private fun openUploadedItem(accountId: String, item: CloudItem) {
        if (QuickPreviewHelper.defaultOpenBehavior(item) == DefaultOpenBehavior.QUICK_PREVIEW) {
            openQuickPreview(
                item = item,
                tracked = uiState.value.trackedFiles.firstOrNull { it.accountId == accountId && it.remoteFileId == item.id },
                isShortcut = false
            )
            return
        }
        val sourcePath = currentSourcePathDisplay()
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.opening_file, item.name)
            try {
                handleOpenOutcome(
                    container.syncCoordinator.openCloudFile(
                        accountId = accountId,
                        item = item,
                        sourcePathDisplay = sourcePath
                    )
                )
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun moveItemsToTrash(items: List<CloudItem>) {
        val account = uiState.value.selectedAccount ?: return
        if (items.isEmpty()) return
        clearSelectionInternal()
        container.transferManager.startDelete(account, items)
    }

    fun resolveGoogleNativeChoice(choice: GoogleNativeCrossCloudChoice?) {
        container.transferManager.resolveGoogleNativePrompt(choice)
    }

    fun resolveDuplicateChoice(resolution: DuplicateResolution?, applyToAll: Boolean) {
        container.transferManager.resolveDuplicatePrompt(resolution, applyToAll)
    }

    fun setTransferMinimized(minimized: Boolean) {
        container.transferManager.setMinimized(minimized)
    }

    fun cancelTransfer() {
        container.transferManager.cancel()
    }

    private fun formatTransferSummary(summary: TransferSummary): String {
        if (summary.cancelled) {
            return container.appString(R.string.transfer_done_cancelled, summary.succeeded)
        }
        if (summary.succeeded == 0 && summary.failed == 0 && summary.skipped > 0) {
            return container.appString(R.string.transfer_skipped_only, summary.skipped)
        }
        val base = if (summary.succeeded == 0 && summary.failed > 0) {
            container.appString(when (summary.operation) {
                TransferOperation.COPY -> R.string.transfer_failed_copy
                TransferOperation.MOVE -> R.string.transfer_failed_move
                TransferOperation.DELETE -> R.string.transfer_failed_delete
                TransferOperation.UPLOAD -> R.string.transfer_failed_upload
            })
        } else when (summary.operation) {
            TransferOperation.MOVE -> container.appString(R.string.transfer_done_moved, summary.succeeded)
            TransferOperation.COPY -> container.appString(R.string.transfer_done_copied, summary.succeeded)
            TransferOperation.DELETE -> container.appString(
                if (summary.isLocalAccount) R.string.transfer_done_deleted_local else R.string.transfer_done_deleted,
                summary.succeeded
            )
            TransferOperation.UPLOAD -> container.appString(
                if (summary.isLocalAccount) R.string.transfer_done_saved_local else R.string.transfer_done_uploaded,
                summary.succeeded
            )
        }
        return if (summary.skipped > 0 || summary.failed > 0) {
            val detail = container.appString(R.string.transfer_done_with_issues, base, summary.skipped, summary.failed)
            if (summary.failed == 0) return detail
            val error = summary.firstError.orEmpty()
            val errorLower = error.lowercase(java.util.Locale.ROOT)
            val reason = when {
                error.startsWith("File not found") || error.startsWith("Item not found") ||
                    errorLower.contains("http 404") || errorLower.contains("itemnotfound") -> R.string.transfer_missing_file
                errorLower.contains("http 423") || errorLower.contains("resourcelocked") ||
                    errorLower.contains("is locked") -> R.string.transfer_locked
                errorLower.contains("http 403") || errorLower.contains("accessdenied") -> R.string.transfer_permission_denied
                errorLower.contains("http 409") || errorLower.contains("namealreadyexists") -> R.string.transfer_already_exists
                error.startsWith("Folder not empty") -> R.string.transfer_remaining
                error.startsWith("Source changed") -> R.string.transfer_changed
                else -> R.string.transfer_other
            }
            val extractedDetail = if (reason == R.string.transfer_other) {
                extractReadableTransferError(error)
            } else null
            val name = error.substringAfter(": ", "").takeIf {
                reason != R.string.transfer_other && !error.contains("HTTP ") && it.isNotBlank()
            }
            listOfNotNull(detail, name, extractedDetail ?: container.appString(reason)).joinToString(" · ")
        } else base
    }

    private fun extractReadableTransferError(raw: String): String? {
        if (raw.isBlank()) return null
        val jsonMessage = Regex("\"message\"\\s*:\\s*\"([^\"]+)\"").find(raw)?.groupValues?.getOrNull(1)
        val httpCode = Regex("HTTP\\s+(\\d{3})").find(raw)?.groupValues?.getOrNull(1)
        return when {
            !jsonMessage.isNullOrBlank() && !httpCode.isNullOrBlank() -> "$jsonMessage (HTTP $httpCode)"
            !jsonMessage.isNullOrBlank() -> jsonMessage
            !httpCode.isNullOrBlank() -> "HTTP $httpCode"
            raw.length <= 120 -> raw
            else -> raw.take(120) + "…"
        }
    }

    fun onItemClick(item: CloudItem) {
        if (uiState.value.isTrashScope) {
            viewModelScope.launch {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.trash_restore_to_open)))
            }
            return
        }
        if (item.isFolder) {
            openFolder(item)
            return
        }
        if (QuickPreviewHelper.defaultOpenBehavior(item) == DefaultOpenBehavior.QUICK_PREVIEW) {
            openQuickPreview(
                item = item,
                tracked = uiState.value.trackedByRemoteId[item.id],
                isShortcut = false
            )
            return
        }
        openItemDirectly(item, SyncCoordinator.OpenTarget.DEFAULT)
    }

    private fun openItemDirectly(item: CloudItem, target: SyncCoordinator.OpenTarget) {
        val account = resolveAccountForItem(item) ?: return
        val sourcePath = currentSourcePathDisplay()
        val openInWps = target == SyncCoordinator.OpenTarget.DEFAULT && item.isSupportedOfficeOrPdf
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = when {
                item.isGoogleNativeDoc -> container.appString(R.string.opening_docs)
                openInWps && account.provider.isCloud -> container.appString(R.string.preparing_wps)
                else -> container.appString(R.string.opening_file, item.name)
            }
            try {
                handleOpenOutcome(
                    container.syncCoordinator.openCloudFile(
                        accountId = account.id,
                        item = item,
                        target = target,
                        sourcePathDisplay = sourcePath
                    )
                )
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun openTrackedFile(tracked: TrackedFileEntity) {
        if (QuickPreviewHelper.defaultOpenBehavior(tracked.fileName, tracked.mimeType) == DefaultOpenBehavior.QUICK_PREVIEW &&
            tracked.syncStatus != SyncStatus.CONFLICT
        ) {
            val item = CloudItem(
                id = tracked.remoteFileId,
                name = tracked.fileName,
                mimeType = tracked.mimeType,
                isFolder = false,
                sizeBytes = tracked.fileSizeBytes,
                modifiedTimeMillis = tracked.remoteModifiedAt,
                parentId = tracked.parentRemoteId,
                pathDisplay = tracked.remotePathDisplay,
                eTag = tracked.remoteEtag,
                headRevisionId = tracked.remoteRevisionId,
                md5Checksum = tracked.remoteMd5
            )
            openQuickPreview(item = item, tracked = tracked, isShortcut = true)
            return
        }
        openTrackedFileDirectly(tracked, SyncCoordinator.OpenTarget.DEFAULT)
    }

    private fun openTrackedFileDirectly(
        tracked: TrackedFileEntity,
        target: SyncCoordinator.OpenTarget
    ) {
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.opening_file, tracked.fileName)
            try {
                handleOpenOutcome(container.syncCoordinator.openTrackedFile(tracked, target))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun openItemWithOtherApp(item: CloudItem) {
        if (item.isFolder) return
        openItemDirectly(item, SyncCoordinator.OpenTarget.APP_CHOOSER)
    }

    fun openTrackedFileWithOtherApp(tracked: TrackedFileEntity) {
        openTrackedFileDirectly(tracked, SyncCoordinator.OpenTarget.APP_CHOOSER)
    }

    fun exportGoogleDocToWps(item: CloudItem) {
        val account = uiState.value.selectedAccount ?: return
        val sourcePath = currentSourcePathDisplay()
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.exporting)
            try {
                handleOpenOutcome(container.syncCoordinator.exportGoogleDocAndOpenInWps(account.id, item, sourcePath))
                refresh()
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun createNewFile(docType: NewDocumentType, name: String) {
        val state = uiState.value
        val account = state.selectedAccount ?: return
        if (!state.canWriteInCurrentFolder) return
        val sourcePath = currentSourcePathDisplay()
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(
                if (account.provider == CloudProviderType.LOCAL_STORAGE) R.string.creating_local_file else R.string.creating_file
            )
            try {
                handleOpenOutcome(
                    container.syncCoordinator.createNewCloudFile(
                        accountId = account.id,
                        parentFolderId = uiState.value.currentFolderId,
                        docType = docType,
                        rawName = name,
                        sourcePathDisplay = sourcePath
                    )
                )
                refresh()
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun createFolder(folderName: String) {
        val state = uiState.value
        val account = state.selectedAccount ?: return
        if (!state.canWriteInCurrentFolder || folderName.isBlank()) return
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.creating_folder)
            try {
                container.providerFor(account.provider).createFolder(
                    accountId = account.id,
                    parentFolderId = uiState.value.currentFolderId,
                    folderName = folderName.trim()
                )
                refresh()
                _events.emit(BrowserEvent.Toast(container.appString(R.string.folder_created, folderName)))
            } catch (e: Exception) {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.folder_failed, e.message.orEmpty())))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun renameItem(item: CloudItem, newName: String) {
        val account = uiState.value.selectedAccount ?: return
        if (newName.isBlank()) return
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.renaming)
            try {
                val trimmed = newName.trim()
                val renamed = container.providerFor(account.provider).renameItem(account.id, item.id, trimmed)
                if (item.isFolder) {
                    container.settingsRepository.renamePinnedFolder(account.id, item.id, trimmed, renamed.id)
                }
                refresh()
                _events.emit(BrowserEvent.Toast(container.appString(R.string.renamed)))
            } catch (e: Exception) {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.rename_failed, e.message.orEmpty())))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun moveToTrash(item: CloudItem) {
        val account = uiState.value.selectedAccount ?: return
        val isLocal = !account.provider.isCloud
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(if (isLocal) R.string.deleting_local else R.string.trashing)
            try {
                container.providerFor(account.provider).moveToTrash(account.id, item.id)
                if (account.provider == CloudProviderType.ONEDRIVE) {
                    container.oneDriveTrashStore.recordTrashed(account.id, item)
                }
                if (item.isFolder) {
                    container.settingsRepository.unpinFolder(account.id, item.id)
                }
                refresh()
                _events.emit(
                    BrowserEvent.Toast(
                        container.appString(if (isLocal) R.string.deleted_local else R.string.trashed, item.name)
                    )
                )
            } catch (e: Exception) {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.delete_error, e.message.orEmpty())))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun shareItemLink(item: CloudItem) {
        val account = uiState.value.selectedAccount ?: return
        if (!account.provider.isCloud) {
            if (!item.isFolder) {
                viewModelScope.launch {
                    _events.emit(BrowserEvent.ShareLocalFile(item.id, item.mimeType))
                }
            }
            return
        }
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.creating_link)
            try {
                val url = container.providerFor(account.provider).createShareLink(account.id, item.id)
                _events.emit(BrowserEvent.CopyShareLink(url))
            } catch (e: Exception) {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.share_failed, e.message.orEmpty())))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun togglePinFolder(folder: CloudItem) {
        if (!folder.isFolder) return
        val account = uiState.value.selectedAccount ?: return
        val currentCrumbs = _breadcrumbs.value
        val baseCrumbs = if (currentCrumbs.isEmpty()) {
            listOf(Breadcrumb(null, providerLabel(account.provider)))
        } else {
            currentCrumbs
        }
        val crumbs = if (_resultsQuery.value.isNotEmpty()) {
            searchCrumbs(account, folder)
        } else if (baseCrumbs.lastOrNull()?.id == folder.id) {
            baseCrumbs
        } else {
            baseCrumbs + Breadcrumb(folder.id, folder.name)
        }
        val entry = PinnedFolder(
            accountId = account.id,
            folderId = folder.id,
            name = folder.name,
            breadcrumbs = crumbs,
            pinnedAt = System.currentTimeMillis()
        )
        viewModelScope.launch {
            val pinnedNow = container.settingsRepository.togglePinnedFolder(entry)
            _events.emit(
                BrowserEvent.Toast(
                    container.appString(if (pinnedNow) R.string.folder_pinned else R.string.unpinned)
                )
            )
        }
    }

    fun togglePinCurrentFolder() {
        val account = uiState.value.selectedAccount ?: return
        val crumbs = _breadcrumbs.value
        val current = crumbs.lastOrNull() ?: return
        val folderId = current.id ?: return
        val entry = PinnedFolder(
            accountId = account.id,
            folderId = folderId,
            name = current.name,
            breadcrumbs = crumbs,
            pinnedAt = System.currentTimeMillis()
        )
        viewModelScope.launch {
            val pinnedNow = container.settingsRepository.togglePinnedFolder(entry)
            _events.emit(
                BrowserEvent.Toast(
                    container.appString(if (pinnedNow) R.string.folder_pinned else R.string.unpinned)
                )
            )
        }
    }

    fun openPinnedFolder(pinned: PinnedFolder) {
        val account = uiState.value.accounts.firstOrNull { it.id == pinned.accountId }
        if (account == null) {
            viewModelScope.launch {
                container.settingsRepository.unpinFolder(pinned.accountId, pinned.folderId)
                _events.emit(BrowserEvent.Toast(container.appString(R.string.missing_account)))
            }
            return
        }
        _selectedItemIds.value = emptySet()
        _selectedAccountId.value = account.id
        _sidebarFilter.value = SidebarFilter.CLOUD_FILES
        _searchQuery.value = ""
        _typeFilter.value = FileTypeFilter.ALL
        _origin.value = null
        val restoredCrumbs = if (!account.provider.isCloud) {
            localBreadcrumbs(container.localStorageProvider.rootDir, File(pinned.folderId), Breadcrumb(null, providerLabel(account.provider)))
        } else if (pinned.breadcrumbs.isNotEmpty() && pinned.breadcrumbs.last().id == pinned.folderId) {
            pinned.breadcrumbs
        } else {
            listOf(
                Breadcrumb(null, providerLabel(account.provider)),
                Breadcrumb(pinned.folderId, pinned.name)
            )
        }
        val restoredScope = if (restoredCrumbs.firstOrNull()?.id == SHARED_ROOT_BREADCRUMB_ID && account.provider.isCloud) {
            CloudBrowseScope.SHARED_WITH_ME
        } else {
            CloudBrowseScope.MY_FILES
        }
        _browseScope.value = restoredScope
        _breadcrumbs.value = restoredCrumbs
        loadFolder(account, pinned.folderId, resetCrumbs = false, scope = restoredScope)
    }

    fun unpinFolder(pinned: PinnedFolder) {
        viewModelScope.launch {
            container.settingsRepository.unpinFolder(pinned.accountId, pinned.folderId)
            _events.emit(BrowserEvent.Toast(container.appString(R.string.unpinned)))
        }
    }

    fun togglePin(item: CloudItem) {
        if (item.isFolder || item.isGoogleNativeDoc) return
        val account = uiState.value.selectedAccount ?: return
        if (!account.provider.isCloud) return
        val localKey = TrackedFileEntity.keyOf(account.id, item.id)
        val sourcePath = currentSourcePathDisplay()
        viewModelScope.launch {
            val existing = container.database.trackedFileDao().getByKey(localKey)
            if (existing?.isPinned == true) {
                container.syncCoordinator.removeFromOffline(localKey)
                _events.emit(BrowserEvent.Toast(container.appString(R.string.removed_from_offline)))
                return@launch
            }
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.saving_offline, item.name)
            try {
                when (val result = container.syncCoordinator.makeAvailableOffline(account.id, item, sourcePath)) {
                    is SyncCoordinator.OfflineResult.Saved -> {
                        _events.emit(BrowserEvent.Toast(container.appString(R.string.saved_offline, item.name)))
                    }
                    is SyncCoordinator.OfflineResult.Error -> {
                        _events.emit(BrowserEvent.Toast(result.message))
                    }
                }
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun makeItemsAvailableOffline(items: List<CloudItem>) {
        val account = uiState.value.selectedAccount ?: return
        if (!account.provider.isCloud) return
        val files = items.filter { !it.isFolder && !it.isGoogleNativeDoc }
        if (files.isEmpty()) return
        val sourcePath = currentSourcePathDisplay()
        _selectedItemIds.value = emptySet()
        viewModelScope.launch {
            _isWorking.value = true
            var saved = 0
            var failed = 0
            var firstError: String? = null
            try {
                files.forEachIndexed { idx, file ->
                    _workingMessage.value = container.appString(
                        R.string.saving_offline_progress,
                        idx + 1,
                        files.size,
                        file.name
                    )
                    when (val result = container.syncCoordinator.makeAvailableOffline(account.id, file, sourcePath)) {
                        is SyncCoordinator.OfflineResult.Saved -> saved++
                        is SyncCoordinator.OfflineResult.Error -> {
                            failed++
                            if (firstError == null) firstError = result.message
                        }
                    }
                }
                val toast = if (failed == 0) {
                    container.appString(R.string.saved_offline_batch, saved)
                } else {
                    container.appString(
                        R.string.saved_offline_batch_partial,
                        saved,
                        failed,
                        firstError.orEmpty()
                    )
                }
                _events.emit(BrowserEvent.Toast(toast))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun togglePinTracked(tracked: TrackedFileEntity) {
        viewModelScope.launch {
            if (tracked.isPinned) {
                container.syncCoordinator.removeFromOffline(tracked.localKey)
                _events.emit(BrowserEvent.Toast(container.appString(R.string.removed_from_offline)))
            } else {
                container.syncCoordinator.togglePin(tracked.localKey)
                _events.emit(BrowserEvent.Toast(container.appString(R.string.saved_offline, tracked.fileName)))
            }
        }
    }

    fun syncAllOfflineFiles() {
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.syncing_offline_files)
            try {
                val summary = container.syncCoordinator.syncAllOfflineFiles()
                val msg = when {
                    summary.total == 0 -> container.appString(R.string.offline_empty_sync)
                    summary.downloaded == 0 && summary.uploaded == 0 && summary.conflicts == 0 && summary.failed == 0 ->
                        container.appString(R.string.offline_sync_up_to_date, summary.total)
                    else -> buildList {
                        if (summary.downloaded > 0) add(container.appString(R.string.offline_sync_downloaded, summary.downloaded))
                        if (summary.uploaded > 0) add(container.appString(R.string.offline_sync_uploaded, summary.uploaded))
                        if (summary.conflicts > 0) add(container.appString(R.string.offline_sync_conflicts, summary.conflicts))
                        if (summary.failed > 0) add(container.appString(R.string.offline_sync_failed, summary.failed))
                    }.joinToString(" · ")
                }
                _events.emit(BrowserEvent.Toast(msg))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun clearSyncedOfflineFiles() {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                container.syncCoordinator.clearSyncedOfflineFiles()
            }
            val msg = when {
                result.removedCount == 0 -> container.appString(
                    R.string.clear_synced_offline_none,
                    result.skippedUnsyncedCount
                )
                result.skippedUnsyncedCount > 0 -> container.appString(
                    R.string.clear_synced_offline_done_with_kept,
                    result.removedCount,
                    FileUtils.formatBytes(result.freedBytes),
                    result.skippedUnsyncedCount
                )
                else -> container.appString(
                    R.string.clear_synced_offline_done,
                    result.removedCount,
                    FileUtils.formatBytes(result.freedBytes)
                )
            }
            _events.emit(BrowserEvent.Toast(msg))
        }
    }

    fun clearFileCache(tracked: TrackedFileEntity, force: Boolean = false) {
        viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { container.syncCoordinator.clearFileCache(tracked.localKey, force) }
            } catch (e: java.io.IOException) {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.cache_clear_failed)))
                return@launch
            }
            when (result) {
                is th.gigabeat.wpscloudbridge.sync.CacheManager.SingleFileCacheClearResult.Cleared -> {
                    _events.emit(
                        BrowserEvent.Toast(
                            container.appString(
                                R.string.clear_file_cache_done,
                                tracked.fileName,
                                FileUtils.formatBytes(result.freedBytes)
                            )
                        )
                    )
                }
                is th.gigabeat.wpscloudbridge.sync.CacheManager.SingleFileCacheClearResult.NeedsForceConfirmation -> {
                    _modalStates.value = _modalStates.value.copy(clearFileCachePrompt = tracked)
                }
                th.gigabeat.wpscloudbridge.sync.CacheManager.SingleFileCacheClearResult.NotCached -> {
                    _events.emit(BrowserEvent.Toast(container.appString(R.string.clear_file_cache_none)))
                }
            }
        }
    }

    fun confirmForceClearFileCache() {
        val target = _modalStates.value.clearFileCachePrompt ?: return
        _modalStates.value = _modalStates.value.copy(clearFileCachePrompt = null)
        clearFileCache(target, force = true)
    }

    fun dismissClearFileCachePrompt() {
        _modalStates.value = _modalStates.value.copy(clearFileCachePrompt = null)
    }

    fun openSourceFolder(tracked: TrackedFileEntity) {
        val account = uiState.value.accounts.firstOrNull { it.id == tracked.accountId }
        if (account == null) {
            viewModelScope.launch {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.missing_account)))
            }
            return
        }
        _selectedItemIds.value = emptySet()
        _selectedAccountId.value = account.id
        _sidebarFilter.value = SidebarFilter.CLOUD_FILES
        _searchQuery.value = ""
        _typeFilter.value = FileTypeFilter.ALL

        val parentId = tracked.parentRemoteId?.takeIf { it.isNotBlank() }
        val isSharedPath = tracked.remotePathDisplay.startsWith(
            container.appString(R.string.shared_with_me),
            ignoreCase = true
        ) || tracked.remotePathDisplay.startsWith("Shared with me", ignoreCase = true)

        if (parentId == null) {
            val targetScope = if (isSharedPath && account.provider.isCloud) {
                CloudBrowseScope.SHARED_WITH_ME
            } else {
                CloudBrowseScope.MY_FILES
            }
            _browseScope.value = targetScope
            loadFolder(account, null, resetCrumbs = true, scope = targetScope)
            return
        }

        val leafName = SourcePathFormatter.leafFolderName(tracked.remotePathDisplay, tracked.fileName)
            ?: container.appString(R.string.source_folder)
        val targetScope = if (isSharedPath && account.provider.isCloud) {
            CloudBrowseScope.SHARED_WITH_ME
        } else {
            CloudBrowseScope.MY_FILES
        }
        val rootCrumb = if (targetScope == CloudBrowseScope.SHARED_WITH_ME) {
            Breadcrumb(SHARED_ROOT_BREADCRUMB_ID, container.appString(R.string.shared_with_me))
        } else {
            Breadcrumb(null, providerLabel(account.provider))
        }
        _browseScope.value = targetScope
        _breadcrumbs.value = listOf(rootCrumb, Breadcrumb(parentId, leafName))
        loadFolder(account, parentId, resetCrumbs = false, scope = targetScope)
    }

    fun toggleShortcutsExpanded() {
        val next = !uiState.value.shortcutsExpanded
        viewModelScope.launch {
            container.settingsRepository.setShortcutsExpanded(next)
        }
    }

    fun togglePinnedFoldersExpanded() {
        val next = !uiState.value.pinnedFoldersExpanded
        viewModelScope.launch {
            container.settingsRepository.setPinnedFoldersExpanded(next)
        }
    }

    fun forceSync(tracked: TrackedFileEntity) {
        container.syncCoordinator.forceSync(tracked.localKey)
        viewModelScope.launch { _events.emit(BrowserEvent.Toast(container.appString(R.string.queued))) }
    }

    fun restoreFromTrash(items: List<CloudItem>) {
        val account = uiState.value.selectedAccount ?: return
        if (!account.provider.isCloud || items.isEmpty()) return
        _selectedItemIds.value = emptySet()
        viewModelScope.launch {
            _isWorking.value = true
            var restored = 0
            var failed = 0
            var firstError: String? = null
            try {
                val provider = container.providerFor(account.provider)
                items.forEachIndexed { idx, item ->
                    _workingMessage.value = container.appString(R.string.trash_restoring, idx + 1, items.size, item.name)
                    try {
                        provider.restoreFromTrash(account.id, item.id)
                        restored++
                    } catch (e: Exception) {
                        failed++
                        if (firstError == null) firstError = e.message
                    }
                }
                refresh()
                val msg = if (failed == 0) {
                    container.appString(R.string.trash_restored_count, restored)
                } else {
                    container.appString(R.string.trash_restored_partial, restored, failed, firstError.orEmpty())
                }
                _events.emit(BrowserEvent.Toast(msg))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun deletePermanentlyFromTrash(items: List<CloudItem>) {
        val account = uiState.value.selectedAccount ?: return
        if (!account.provider.isCloud || items.isEmpty()) return
        _selectedItemIds.value = emptySet()
        viewModelScope.launch {
            _isWorking.value = true
            var deleted = 0
            var failed = 0
            var firstError: String? = null
            try {
                val provider = container.providerFor(account.provider)
                items.forEachIndexed { idx, item ->
                    _workingMessage.value = container.appString(R.string.trash_deleting_perm, idx + 1, items.size, item.name)
                    try {
                        provider.deletePermanently(account.id, item.id)
                        deleted++
                    } catch (e: Exception) {
                        failed++
                        if (firstError == null) firstError = e.message
                    }
                }
                refresh()
                val msg = if (failed == 0) {
                    container.appString(R.string.trash_deleted_perm_count, deleted)
                } else {
                    container.appString(R.string.trash_deleted_perm_partial, deleted, failed, firstError.orEmpty())
                }
                _events.emit(BrowserEvent.Toast(msg))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun openConflictPrompt(tracked: TrackedFileEntity) {
        _modalStates.value = _modalStates.value.copy(conflictPrompt = ConflictPrompt(tracked))
        viewModelScope.launch {
            val remote = runCatching {
                container.providerFor(tracked.provider).getMetadata(tracked.accountId, tracked.remoteFileId)
            }.getOrNull()
            val current = _modalStates.value.conflictPrompt
            if (remote != null && current != null && current.trackedFile.localKey == tracked.localKey) {
                _modalStates.value = _modalStates.value.copy(conflictPrompt = current.copy(remoteItem = remote))
            }
        }
    }

    fun dismissConflictPrompt() {
        _modalStates.value = _modalStates.value.copy(conflictPrompt = null)
    }

    fun openQuickPreview(
        item: CloudItem,
        tracked: TrackedFileEntity? = null,
        isShortcut: Boolean = false
    ) {
        val kind = QuickPreviewHelper.detectKind(item)
        previewJob?.cancel()
        val state = uiState.value
        val account = if (isShortcut && tracked != null) {
            state.accounts.firstOrNull { it.id == tracked.accountId }
        } else {
            resolveAccountForItem(item)
        }
        val provider = account?.provider ?: tracked?.provider ?: return
        val accountId = account?.id ?: tracked?.accountId ?: return
        val effectiveTracked = tracked ?: if (!item.isFolder && provider.isCloud) {
            state.trackedFiles.firstOrNull { it.accountId == accountId && it.remoteFileId == item.id }
        } else null
        val canOpenInWps = !item.isFolder && item.isSupportedOfficeOrPdf

        if (kind == PreviewKind.INFO_CARD || item.isFolder) {
            _modalStates.value = _modalStates.value.copy(
                quickPreviewState = QuickPreviewState(
                    item = item,
                    tracked = effectiveTracked,
                    isShortcut = isShortcut,
                    kind = PreviewKind.INFO_CARD,
                    isLoading = false,
                    canOpenInWps = canOpenInWps
                )
            )
            return
        }

        _modalStates.value = _modalStates.value.copy(
            quickPreviewState = QuickPreviewState(
                item = item,
                tracked = effectiveTracked,
                isShortcut = isShortcut,
                kind = kind,
                isLoading = true,
                canOpenInWps = canOpenInWps
            )
        )

        val sourcePath = if (isShortcut) effectiveTracked?.remotePathDisplay.orEmpty() else currentSourcePathDisplay()
        previewJob = viewModelScope.launch {
            try {
                val prepared = container.syncCoordinator.prepareQuickPreview(
                    accountId = accountId,
                    provider = provider,
                    item = item,
                    tracked = effectiveTracked,
                    requestedKind = kind,
                    sourcePathDisplay = sourcePath,
                    onProgress = { read, total ->
                        val frac = if (total > 0L) (read.toFloat() / total).coerceIn(0f, 1f) else null
                        _modalStates.value = _modalStates.value.let { m ->
                            m.copy(quickPreviewState = m.quickPreviewState?.copy(downloadProgress = frac))
                        }
                    }
                )
                ensureActive()
                _modalStates.value = _modalStates.value.let { m ->
                    val updated = when (prepared) {
                        is SyncCoordinator.PreparedPreview.LocalFile -> m.quickPreviewState?.copy(
                            isLoading = false,
                            kind = prepared.resolvedKind,
                            localFile = prepared.file,
                            streamUrl = null,
                            streamHeaders = emptyMap(),
                            isCloudConvertedPdf = prepared.isCloudConvertedPdf,
                            errorMessage = null
                        )
                        is SyncCoordinator.PreparedPreview.MediaStream -> m.quickPreviewState?.copy(
                            isLoading = false,
                            kind = prepared.resolvedKind,
                            localFile = null,
                            streamUrl = prepared.url,
                            streamHeaders = prepared.headers,
                            isCloudConvertedPdf = false,
                            errorMessage = null
                        )
                        SyncCoordinator.PreparedPreview.InfoOnly -> m.quickPreviewState?.copy(
                            isLoading = false,
                            kind = PreviewKind.INFO_CARD,
                            localFile = null,
                            streamUrl = null,
                            streamHeaders = emptyMap(),
                            isCloudConvertedPdf = false,
                            errorMessage = null
                        )
                    }
                    m.copy(quickPreviewState = updated)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                ensureActive()
                _modalStates.value = _modalStates.value.let { m ->
                    m.copy(
                        quickPreviewState = m.quickPreviewState?.copy(
                            isLoading = false,
                            errorMessage = e.message ?: container.appString(R.string.preview_failed)
                        )
                    )
                }
            }
        }
    }

    fun retryQuickPreview() {
        val current = _modalStates.value.quickPreviewState ?: return
        openQuickPreview(current.item, current.tracked, current.isShortcut)
    }

    fun dismissQuickPreview() {
        previewJob?.cancel()
        previewJob = null
        _modalStates.value = _modalStates.value.copy(quickPreviewState = null)
    }

    fun openFromQuickPreview() {
        val current = _modalStates.value.quickPreviewState ?: return
        dismissQuickPreview()
        if (current.item.isFolder) {
            onItemClick(current.item)
            return
        }
        val target = if (current.canOpenInWps || current.item.isGoogleNativeDoc) {
            SyncCoordinator.OpenTarget.DEFAULT
        } else {
            SyncCoordinator.OpenTarget.APP_CHOOSER
        }
        if (current.isShortcut && current.tracked != null) {
            openTrackedFileDirectly(current.tracked, target)
        } else {
            openItemDirectly(current.item, target)
        }
    }

    fun openVersionHistory(tracked: TrackedFileEntity) {
        viewModelScope.launch {
            val snapshots = withContext(Dispatchers.IO) { container.syncCoordinator.listSnapshots(tracked.localKey) }
            _modalStates.value = _modalStates.value.copy(
                propertiesState = null,
                versionHistoryState = VersionHistoryState(tracked = tracked, snapshots = snapshots)
            )
        }
    }

    fun dismissVersionHistory() {
        _modalStates.value = _modalStates.value.copy(versionHistoryState = null)
    }

    fun restoreVersionSnapshot(snapshotId: String, openInWpsAfter: Boolean) {
        val current = _modalStates.value.versionHistoryState ?: return
        _modalStates.value = _modalStates.value.copy(
            versionHistoryState = current.copy(isRestoring = true)
        )
        viewModelScope.launch {
            when (val res = container.syncCoordinator.restoreSnapshot(current.tracked.localKey, snapshotId, openInWpsAfter)) {
                is SyncCoordinator.RestoreSnapshotResult.Restored -> {
                    val refreshed = withContext(Dispatchers.IO) { container.syncCoordinator.listSnapshots(current.tracked.localKey) }
                    _modalStates.value = _modalStates.value.copy(
                        versionHistoryState = if (openInWpsAfter) null else VersionHistoryState(res.trackedFile, refreshed)
                    )
                    _events.emit(BrowserEvent.Toast(container.appString(R.string.snapshot_restored_toast)))
                    res.openedOutcome?.let { handleOpenOutcome(it) }
                }
                is SyncCoordinator.RestoreSnapshotResult.Error -> {
                    _modalStates.value = _modalStates.value.copy(
                        versionHistoryState = current.copy(isRestoring = false)
                    )
                    _events.emit(BrowserEvent.Toast(res.message))
                }
            }
        }
    }

    fun deleteVersionSnapshot(snapshotId: String) {
        val current = _modalStates.value.versionHistoryState ?: return
        viewModelScope.launch {
            val refreshed = withContext(Dispatchers.IO) {
                container.syncCoordinator.deleteSnapshot(current.tracked.localKey, snapshotId)
                container.syncCoordinator.listSnapshots(current.tracked.localKey)
            }
            if (_modalStates.value.versionHistoryState == current) {
                _modalStates.value = _modalStates.value.copy(versionHistoryState = current.copy(snapshots = refreshed))
            }
            _events.emit(BrowserEvent.Toast(container.appString(R.string.snapshot_deleted_toast)))
        }
    }

    fun openProperties(
        item: CloudItem,
        tracked: TrackedFileEntity? = null,
        isShortcut: Boolean = false
    ) {
        propertiesJob?.cancel()
        val state = uiState.value
        val account = if (isShortcut && tracked != null) {
            state.accounts.firstOrNull { it.id == tracked.accountId }
        } else {
            resolveAccountForItem(item)
        }
        val provider = account?.provider ?: tracked?.provider ?: return
        val accountId = account?.id ?: tracked?.accountId
        val accountEmail = when {
            provider == CloudProviderType.LOCAL_STORAGE -> container.appString(R.string.internal_storage)
            !account?.email.isNullOrBlank() -> account!!.email
            else -> ""
        }
        val effectiveTracked = tracked ?: if (!item.isFolder && accountId != null && provider.isCloud) {
            state.trackedFiles.firstOrNull { it.accountId == accountId && it.remoteFileId == item.id }
        } else null

        val isLocal = provider == CloudProviderType.LOCAL_STORAGE
        val localAbsolutePath = if (isLocal) item.id else null
        val localPermissions = if (isLocal) container.localStorageProvider.queryLocalPermissions(item.id) else null
        val locationDisplay = when {
            isLocal -> {
                val relParent = item.pathDisplay.substringBeforeLast('/', "")
                relParent.ifEmpty { "/" }
            }
            isShortcut && effectiveTracked != null -> {
                SourcePathFormatter.normalizeFolderPath(effectiveTracked.remotePathDisplay, effectiveTracked.fileName)
                    .ifEmpty { container.appString(R.string.my_files) }
            }
            else -> {
                currentSourcePathDisplay()
                    .ifBlank { SourcePathFormatter.normalizeFolderPath(item.pathDisplay, item.name) }
                    .ifEmpty { container.appString(R.string.my_files) }
            }
        }
        val fullPathToCopy = when {
            isLocal -> item.id
            locationDisplay == container.appString(R.string.my_files) -> item.name
            else -> "$locationDisplay / ${item.name}"
        }
        val cacheFile = effectiveTracked?.localPath?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }
        val cacheExists = cacheFile?.exists() == true
        val cacheSize = if (cacheExists) cacheFile!!.length() else 0L
        val isPinnedFolder = item.isFolder && accountId != null &&
            state.pinnedFolders.any { it.accountId == accountId && it.folderId == item.id }

        val needsMetadataFetch = account != null && !state.isTrashScope
        val needsFolderStats = item.isFolder && account != null && !state.isTrashScope &&
            (provider == CloudProviderType.LOCAL_STORAGE || provider == CloudProviderType.GOOGLE_DRIVE)


        _modalStates.value = _modalStates.value.copy(
            propertiesState = ItemPropertiesState(
                item = item,
                provider = provider,
                accountEmail = accountEmail,
                locationDisplay = locationDisplay,
                fullPathToCopy = fullPathToCopy,
                tracked = effectiveTracked,
                isPinnedFolder = isPinnedFolder,
                isLoadingMetadata = needsMetadataFetch,
                isLoadingFolderStats = needsFolderStats,
                localPermissions = localPermissions,
                localAbsolutePath = localAbsolutePath,
                localCacheExists = cacheExists,
                localCacheSizeBytes = cacheSize,
                snapshotCount = 0
            )
        )

        propertiesJob = viewModelScope.launch {
            if (effectiveTracked != null) {
                val count = withContext(Dispatchers.IO) { container.syncCoordinator.listSnapshots(effectiveTracked.localKey).size }
                val modals = _modalStates.value
                _modalStates.value = modals.copy(propertiesState = modals.propertiesState?.copy(snapshotCount = count))
            }
            if (account == null || (!needsMetadataFetch && !needsFolderStats)) return@launch
            val cloudProvider = container.providerFor(provider)
            if (needsMetadataFetch) {
                val fresh = runCatching { cloudProvider.getMetadata(account.id, item.id) }.getOrNull()
                ensureActive()
                _modalStates.value = _modalStates.value.let { m ->
                    m.copy(
                        propertiesState = m.propertiesState?.let { current ->
                            val merged = if (fresh != null) {
                                fresh.copy(
                                    pathDisplay = fresh.pathDisplay.ifBlank { current.item.pathDisplay },
                                    sharedBy = fresh.sharedBy ?: current.item.sharedBy,
                                    isSharedWithMe = fresh.isSharedWithMe || current.item.isSharedWithMe
                                )
                            } else current.item
                            current.copy(item = merged, isLoadingMetadata = false)
                        }
                    )
                }
            }
            if (needsFolderStats) {
                val stats = runCatching { cloudProvider.computeFolderStats(account.id, item.id) }.getOrNull()
                ensureActive()
                _modalStates.value = _modalStates.value.let { m ->
                    m.copy(
                        propertiesState = m.propertiesState?.copy(
                            folderStats = stats,
                            isLoadingFolderStats = false
                        )
                    )
                }
            }
        }
    }

    fun dismissProperties() {
        propertiesJob?.cancel()
        propertiesJob = null
        _modalStates.value = _modalStates.value.copy(propertiesState = null)
    }

    fun resolveConflict(choice: ConflictResolutionChoice) {
        val prompt = _modalStates.value.conflictPrompt ?: return
        _modalStates.value = _modalStates.value.copy(conflictPrompt = null)
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.resolving)
            try {
                val outcome = container.syncCoordinator.resolveConflict(prompt.trackedFile.localKey, choice)
                when (outcome) {
                    is th.gigabeat.wpscloudbridge.sync.ConflictResolver.ResolutionOutcome.Failed -> {
                        _events.emit(BrowserEvent.Toast(outcome.message))
                    }
                    is th.gigabeat.wpscloudbridge.sync.ConflictResolver.ResolutionOutcome.StillConflicting -> {
                        _events.emit(BrowserEvent.Toast(outcome.message))
                    }
                    else -> {
                        _events.emit(BrowserEvent.Toast(container.appString(R.string.conflict_resolved)))
                    }
                }
                refresh()
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    private suspend fun handleOpenOutcome(outcome: SyncCoordinator.OpenOutcome) {
        when (outcome) {
            is SyncCoordinator.OpenOutcome.OpenedInWps -> {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.opened_wps, outcome.mode)))
            }
            is SyncCoordinator.OpenOutcome.OpenedLocalInWps -> {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.opened_wps, outcome.mode)))
            }
            is SyncCoordinator.OpenOutcome.OpenedExternal -> Unit
            is SyncCoordinator.OpenOutcome.OpenedGoogleDoc -> Unit
            is SyncCoordinator.OpenOutcome.NeedsConflictResolution -> {
                _modalStates.value = _modalStates.value.copy(
                    conflictPrompt = ConflictPrompt(outcome.trackedFile, outcome.remoteItem)
                )
            }
            is SyncCoordinator.OpenOutcome.Error -> {
                _events.emit(BrowserEvent.Toast(outcome.message))
            }
        }
    }

    override fun onCleared() {
        _incomingShare.value?.sessionDir?.deleteRecursively()
        super.onCleared()
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
private data class Quint<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)
