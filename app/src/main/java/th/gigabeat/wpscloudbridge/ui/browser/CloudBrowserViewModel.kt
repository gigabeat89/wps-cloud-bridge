package th.gigabeat.wpscloudbridge.ui.browser

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import th.gigabeat.wpscloudbridge.AppContainer
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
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
import th.gigabeat.wpscloudbridge.domain.model.GoogleNativeCrossCloudChoice
import th.gigabeat.wpscloudbridge.domain.model.NewDocumentType
import th.gigabeat.wpscloudbridge.domain.model.PinnedFolder
import th.gigabeat.wpscloudbridge.domain.model.SortRule
import th.gigabeat.wpscloudbridge.domain.model.TransferOperation
import th.gigabeat.wpscloudbridge.domain.model.TransferState
import th.gigabeat.wpscloudbridge.domain.model.TransferSummary
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator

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

enum class FileViewMode(@get:androidx.annotation.StringRes val label: Int) {
    LIST(R.string.list_view),
    DETAILS(R.string.details),
    TILES(R.string.tiles),
    GRID(R.string.icons)
}

fun resolveFileTypeLabel(ext: String, mimeType: String, isFolder: Boolean): String = when {
    isFolder -> "Folder"
    mimeType == CloudItem.GOOGLE_DOC_MIME -> "Google Docs"
    mimeType == CloudItem.GOOGLE_SHEET_MIME -> "Google Sheets"
    mimeType == CloudItem.GOOGLE_SLIDE_MIME -> "Google Slides"
    ext in setOf("docx", "doc", "wps", "rtf") -> "Word"
    ext in setOf("xlsx", "xls", "et", "csv") -> "Excel"
    ext in setOf("pptx", "ppt", "dps") -> "PowerPoint"
    ext == "pdf" -> "PDF"
    ext.isNotBlank() -> ext.uppercase()
    else -> "File"
}

data class ConflictPrompt(
    val trackedFile: TrackedFileEntity,
    val remoteItem: CloudItem? = null
)

data class BrowserUiState(
    val accounts: List<AccountEntity> = emptyList(),
    val selectedAccountId: String? = null,
    val sidebarFilter: SidebarFilter = SidebarFilter.CLOUD_FILES,
    val breadcrumbs: List<Breadcrumb> = listOf(Breadcrumb(null, "")),
    val items: List<CloudItem> = emptyList(),
    val trackedFiles: List<TrackedFileEntity> = emptyList(),
    val trackedByRemoteId: Map<String, TrackedFileEntity> = emptyMap(),
    val searchQuery: String = "",
    val typeFilter: FileTypeFilter = FileTypeFilter.ALL,
    val viewMode: FileViewMode = FileViewMode.DETAILS,
    val groupFolders: Boolean = true,
    val order: FileOrder = FileOrder(),
    val folderOrder: FileOrder = FileOrder(),
    val pinnedFolders: List<PinnedFolder> = emptyList(),
    val isLoading: Boolean = false,
    val isWorking: Boolean = false,
    val workingMessage: String? = null,
    val errorMessage: String? = null,
    val conflictPrompt: ConflictPrompt? = null,
    val attentionCount: Int = 0,
    val selectedItemIds: Set<String> = emptySet(),
    val clipboard: FileClipboard? = null,
    val transferState: TransferState = TransferState()
) {
    val selectedAccount: AccountEntity?
        get() = accounts.firstOrNull { it.id == selectedAccountId } ?: accounts.firstOrNull()

    val isSelectionMode: Boolean
        get() = sidebarFilter == SidebarFilter.CLOUD_FILES && selectedItemIds.isNotEmpty()

    val selectedItems: List<CloudItem>
        get() = items.filter { it.id in selectedItemIds }

    val currentFolderId: String?
        get() = breadcrumbs.lastOrNull()?.id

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
        get() {
            val filtered = items.filter { item ->
                if (item.isFolder) return@filter typeFilter == FileTypeFilter.ALL
                when (typeFilter) {
                    FileTypeFilter.ALL -> true
                    FileTypeFilter.WORD -> item.extension in setOf("docx", "doc", "wps", "rtf")
                    FileTypeFilter.EXCEL -> item.extension in setOf("xlsx", "xls", "et", "csv")
                    FileTypeFilter.PPT -> item.extension in setOf("pptx", "ppt", "dps")
                    FileTypeFilter.PDF -> item.extension == "pdf"
                    FileTypeFilter.GOOGLE_DOCS -> item.isGoogleNativeDoc
                }
            }
            val pinnedIds = pinnedFolderIdsForAccount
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

sealed class BrowserEvent {
    data class Toast(val message: String) : BrowserEvent()
    data class CopyShareLink(val url: String) : BrowserEvent()
    data class LaunchAuthIntent(val intent: Intent) : BrowserEvent()
}

class CloudBrowserViewModel(private val container: AppContainer) : ViewModel() {

    private val _selectedAccountId = MutableStateFlow<String?>(null)
    private val _sidebarFilter = MutableStateFlow(SidebarFilter.CLOUD_FILES)
    private val _breadcrumbs = MutableStateFlow(listOf(Breadcrumb(null, "")))
    private var listing: Job? = null
    private val _items = MutableStateFlow<List<CloudItem>>(emptyList())
    private val _searchQuery = MutableStateFlow("")
    private val _typeFilter = MutableStateFlow(FileTypeFilter.ALL)
    private val _isLoading = MutableStateFlow(false)
    private val _isWorking = MutableStateFlow(false)
    private val _workingMessage = MutableStateFlow<String?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _conflictPrompt = MutableStateFlow<ConflictPrompt?>(null)
    private val _selectedItemIds = MutableStateFlow<Set<String>>(emptySet())
    private val _clipboard = MutableStateFlow<FileClipboard?>(null)

    private val _events = MutableSharedFlow<BrowserEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private val baseFlow = combine(
        container.database.accountDao().observeAll(),
        container.database.trackedFileDao().observeAll(),
        _selectedAccountId,
        _sidebarFilter,
        _breadcrumbs
    ) { accounts, tracked, selectedId, filter, crumbs ->
        Quint(accounts, tracked, selectedId, filter, crumbs)
    }

    private val filterFlow = combine(
        _items,
        _searchQuery,
        _typeFilter,
        _isLoading,
        _errorMessage
    ) { items, query, type, loading, error ->
        Quint(items, query, type, loading, error)
    }

    private val workFlow = combine(
        _isWorking,
        _workingMessage,
        _conflictPrompt
    ) { working, msg, conflict ->
        Triple(working, msg, conflict)
    }

    private val transferFlow = combine(
        _selectedItemIds,
        _clipboard,
        container.transferManager.state
    ) { selectedIds, clipboard, transferState ->
        Triple(selectedIds, clipboard, transferState)
    }

    val uiState: StateFlow<BrowserUiState> = combine(
        baseFlow, filterFlow, container.settingsRepository.settingsFlow, workFlow, transferFlow
    ) { base, filt, settings, work, transfer ->
        val (accounts, tracked, selectedId, sidebar, crumbs) = base
        val (items, query, type, loading, error) = filt
        val (working, msg, conflict) = work
        val (rawSelectedIds, clipboard, transferState) = transfer
        val effectiveAccountId = selectedId?.takeIf { id -> accounts.any { it.id == id } }
            ?: accounts.firstOrNull()?.id
        val trackedMap = tracked
            .filter { it.accountId == effectiveAccountId }
            .associateBy { it.remoteFileId }
        val attentionCount = tracked.count { it.syncStatus.name != "SYNCED" }
        val validAccountIds = accounts.map { it.id }.toSet()
        val activePinnedFolders = settings.pinnedFolders.filter { it.accountId in validAccountIds }
        val itemIdsInFolder = items.mapTo(mutableSetOf()) { it.id }
        val validSelectedIds = if (sidebar == SidebarFilter.CLOUD_FILES) {
            rawSelectedIds.filterTo(mutableSetOf()) { it in itemIdsInFolder }
        } else emptySet()
        val activeClipboard = clipboard?.takeIf { it.sourceAccountId in validAccountIds }

        BrowserUiState(
            accounts = accounts,
            selectedAccountId = effectiveAccountId,
            sidebarFilter = sidebar,
            breadcrumbs = crumbs,
            items = items,
            trackedFiles = tracked,
            trackedByRemoteId = trackedMap,
            searchQuery = query,
            typeFilter = type,
            viewMode = FileViewMode.entries.firstOrNull { it.name == settings.fileViewMode } ?: FileViewMode.DETAILS,
            groupFolders = settings.groupFolders,
            order = settings.order,
            folderOrder = settings.folderOrder,
            pinnedFolders = activePinnedFolders,
            isLoading = loading,
            isWorking = working,
            workingMessage = msg,
            errorMessage = error,
            conflictPrompt = conflict,
            attentionCount = attentionCount,
            selectedItemIds = validSelectedIds,
            clipboard = activeClipboard,
            transferState = transferState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BrowserUiState()
    )

    init {
        viewModelScope.launch {
            container.database.accountDao().observeAll().collect { accounts ->
                if (accounts.isNotEmpty() && (_selectedAccountId.value == null || accounts.none { it.id == _selectedAccountId.value })) {
                    val first = accounts.first()
                    _selectedAccountId.value = first.id
                    loadFolder(first, null, resetCrumbs = true)
                }
            }
        }
        viewModelScope.launch {
            container.transferManager.events.collect { summary ->
                if (summary.clearClipboard) {
                    _clipboard.value = null
                }
                if (_sidebarFilter.value == SidebarFilter.CLOUD_FILES) {
                    refresh()
                }
                _events.emit(BrowserEvent.Toast(formatTransferSummary(summary)))
            }
        }
    }

    fun selectAccount(account: AccountEntity) {
        _selectedItemIds.value = emptySet()
        _selectedAccountId.value = account.id
        _sidebarFilter.value = SidebarFilter.CLOUD_FILES
        _searchQuery.value = ""
        _typeFilter.value = FileTypeFilter.ALL
        loadFolder(account, null, resetCrumbs = true)
    }

    fun selectSidebarFilter(filter: SidebarFilter) {
        _selectedItemIds.value = emptySet()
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

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun submitSearch() {
        val account = uiState.value.selectedAccount ?: return
        _selectedItemIds.value = emptySet()
        val q = _searchQuery.value.trim()
        if (q.isBlank()) {
            loadFolder(account, uiState.value.currentFolderId, resetCrumbs = false)
            return
        }
        loadListing(container.appString(R.string.search_error)) {
            container.providerFor(account.provider).searchFiles(account.id, q)
        }
    }

    fun openFolder(folder: CloudItem) {
        val account = uiState.value.selectedAccount ?: return
        _selectedItemIds.value = emptySet()
        _searchQuery.value = ""
        _breadcrumbs.value = _breadcrumbs.value + Breadcrumb(folder.id, folder.name)
        loadFolder(account, folder.id, resetCrumbs = false)
    }

    fun navigateToBreadcrumb(index: Int) {
        val account = uiState.value.selectedAccount ?: return
        val current = _breadcrumbs.value
        if (index < 0 || index >= current.size) return
        _selectedItemIds.value = emptySet()
        val sliced = current.take(index + 1)
        _breadcrumbs.value = sliced
        _searchQuery.value = ""
        loadFolder(account, sliced.last().id, resetCrumbs = false)
    }

    fun refresh() {
        val account = uiState.value.selectedAccount ?: return
        if (_searchQuery.value.isNotBlank()) {
            submitSearch()
        } else {
            loadFolder(account, uiState.value.currentFolderId, resetCrumbs = false)
        }
    }

    private fun loadFolder(account: AccountEntity, folderId: String?, resetCrumbs: Boolean) {
        if (resetCrumbs) {
            _breadcrumbs.value = listOf(Breadcrumb(null, account.provider.displayName))
        }
        loadListing(container.appString(R.string.list_error)) {
            container.providerFor(account.provider).listChildren(account.id, folderId)
        }
    }

    // A previous folder or account must never supply actions for the new selection.
    private fun loadListing(failure: String, load: suspend () -> List<CloudItem>) {
        listing?.cancel()
        _isLoading.value = true
        _items.value = emptyList()
        _errorMessage.value = null
        listing = viewModelScope.launch {
            try {
                val result = load()
                ensureActive()
                _items.value = result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                ensureActive()
                _errorMessage.value = "$failure: ${e.message}"
            } finally {
                if (isActive) _isLoading.value = false
            }
        }
    }

    fun startAddAccount(provider: CloudProviderType) {
        viewModelScope.launch {
            try {
                val intent = container.oauthManager.buildAuthIntent(provider)
                _events.emit(BrowserEvent.LaunchAuthIntent(intent))
            } catch (e: Exception) {
                _events.emit(BrowserEvent.Toast(e.message ?: container.appString(R.string.start_sign_in_error)))
            }
        }
    }

    fun handleAuthActivityResult(data: Intent?) {
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.connecting)
            try {
                val (providerType, tempKey) = container.oauthManager.handleAuthResult(data)
                val profile = container.providerFor(providerType).getAccountProfile(tempKey)
                val finalAccountId = "${providerType.name.lowercase()}_${profile.remoteAccountId}"
                container.oauthManager.promoteAccountToken(tempKey, finalAccountId)
                val entity = AccountEntity(
                    id = finalAccountId,
                    provider = providerType,
                    email = profile.email,
                    displayName = profile.displayName,
                    avatarUrl = profile.avatarUrl,
                    quotaUsedBytes = profile.quotaUsedBytes,
                    quotaTotalBytes = profile.quotaTotalBytes
                )
                container.database.accountDao().upsert(entity)
                selectAccount(entity)
                _events.emit(BrowserEvent.Toast(container.appString(R.string.account_connected, providerType.displayName, profile.email)))
            } catch (e: Exception) {
                _events.emit(BrowserEvent.Toast(e.message ?: container.appString(R.string.sign_in_failed)))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun removeAccount(account: AccountEntity) {
        viewModelScope.launch {
            if (_clipboard.value?.sourceAccountId == account.id) {
                _clipboard.value = null
            }
            _selectedItemIds.value = emptySet()
            container.oauthManager.removeAccountToken(account.id)
            container.database.trackedFileDao().deleteByAccount(account.id)
            container.database.accountDao().deleteById(account.id)
            container.settingsRepository.removePinnedFoldersForAccount(account.id)
            _events.emit(BrowserEvent.Toast(container.appString(R.string.removed_account, account.email)))
        }
    }

    fun toggleSelectItem(item: CloudItem) {
        if (_sidebarFilter.value != SidebarFilter.CLOUD_FILES) return
        val current = _selectedItemIds.value
        _selectedItemIds.value = if (item.id in current) current - item.id else current + item.id
    }

    fun toggleSelectAllVisible() {
        if (_sidebarFilter.value != SidebarFilter.CLOUD_FILES) return
        val visibleIds = uiState.value.filteredItems.mapTo(mutableSetOf()) { it.id }
        if (visibleIds.isEmpty()) return
        val current = _selectedItemIds.value
        _selectedItemIds.value = if (visibleIds.all { it in current }) emptySet() else visibleIds
    }

    fun clearSelection() {
        _selectedItemIds.value = emptySet()
    }

    fun stageClipboard(mode: ClipboardMode, items: List<CloudItem>) {
        val account = uiState.value.selectedAccount ?: return
        if (items.isEmpty()) return
        val currentFolderId = uiState.value.currentFolderId
        val clipItems = items.map { ClipboardItem(it, it.parentId ?: currentFolderId) }
        _clipboard.value = FileClipboard(
            mode = mode,
            sourceAccountId = account.id,
            sourceProvider = account.provider,
            sourceFolderId = currentFolderId,
            items = clipItems
        )
        _selectedItemIds.value = emptySet()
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
        if (state.sidebarFilter != SidebarFilter.CLOUD_FILES || state.transferState.isRunning) return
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

    fun moveItemsToTrash(items: List<CloudItem>) {
        val account = uiState.value.selectedAccount ?: return
        if (items.isEmpty()) return
        _selectedItemIds.value = emptySet()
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
        val base = when (summary.operation) {
            TransferOperation.MOVE -> container.appString(R.string.transfer_done_moved, summary.succeeded)
            TransferOperation.COPY -> container.appString(R.string.transfer_done_copied, summary.succeeded)
            TransferOperation.DELETE -> container.appString(R.string.transfer_done_deleted, summary.succeeded)
        }
        return if (summary.skipped > 0 || summary.failed > 0) {
            val detail = container.appString(R.string.transfer_done_with_issues, base, summary.skipped, summary.failed)
            if (summary.firstError != null) "$detail (${summary.firstError})" else detail
        } else base
    }

    fun onItemClick(item: CloudItem) {
        if (item.isFolder) {
            openFolder(item)
            return
        }
        val account = uiState.value.selectedAccount ?: return
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = if (item.isGoogleNativeDoc) container.appString(R.string.opening_docs) else container.appString(R.string.preparing_wps)
            try {
                handleOpenOutcome(container.syncCoordinator.openCloudFile(account.id, item))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun openTrackedFile(tracked: TrackedFileEntity) {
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
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.opening_file, tracked.fileName)
            try {
                handleOpenOutcome(container.syncCoordinator.openCloudFile(tracked.accountId, item))
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun exportGoogleDocToWps(item: CloudItem) {
        val account = uiState.value.selectedAccount ?: return
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.exporting)
            try {
                handleOpenOutcome(container.syncCoordinator.exportGoogleDocAndOpenInWps(account.id, item))
                refresh()
            } finally {
                _isWorking.value = false
                _workingMessage.value = null
            }
        }
    }

    fun createNewFile(docType: NewDocumentType, name: String) {
        val account = uiState.value.selectedAccount ?: return
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.creating_file)
            try {
                handleOpenOutcome(
                    container.syncCoordinator.createNewCloudFile(
                        accountId = account.id,
                        parentFolderId = uiState.value.currentFolderId,
                        docType = docType,
                        rawName = name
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
        val account = uiState.value.selectedAccount ?: return
        if (folderName.isBlank()) return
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
                container.providerFor(account.provider).renameItem(account.id, item.id, trimmed)
                if (item.isFolder) {
                    container.settingsRepository.renamePinnedFolder(account.id, item.id, trimmed)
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
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.trashing)
            try {
                container.providerFor(account.provider).moveToTrash(account.id, item.id)
                if (item.isFolder) {
                    container.settingsRepository.unpinFolder(account.id, item.id)
                }
                refresh()
                _events.emit(BrowserEvent.Toast(container.appString(R.string.trashed, item.name)))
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
            listOf(Breadcrumb(null, account.provider.displayName))
        } else {
            currentCrumbs
        }
        val crumbs = if (baseCrumbs.lastOrNull()?.id == folder.id) {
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
        val restoredCrumbs = if (pinned.breadcrumbs.isNotEmpty() && pinned.breadcrumbs.last().id == pinned.folderId) {
            pinned.breadcrumbs
        } else {
            listOf(
                Breadcrumb(null, account.provider.displayName),
                Breadcrumb(pinned.folderId, pinned.name)
            )
        }
        _breadcrumbs.value = restoredCrumbs
        loadFolder(account, pinned.folderId, resetCrumbs = false)
    }

    fun unpinFolder(pinned: PinnedFolder) {
        viewModelScope.launch {
            container.settingsRepository.unpinFolder(pinned.accountId, pinned.folderId)
            _events.emit(BrowserEvent.Toast(container.appString(R.string.unpinned)))
        }
    }

    fun togglePin(item: CloudItem) {
        val account = uiState.value.selectedAccount ?: return
        val localKey = TrackedFileEntity.keyOf(account.id, item.id)
        viewModelScope.launch {
            val existing = container.database.trackedFileDao().getByKey(localKey)
            if (existing == null) {
                _events.emit(BrowserEvent.Toast(container.appString(R.string.open_before_pin)))
            } else {
                container.syncCoordinator.togglePin(localKey)
                _events.emit(BrowserEvent.Toast(if (!existing.isPinned) container.appString(R.string.pinned_offline) else container.appString(R.string.unpinned)))
            }
        }
    }

    fun togglePinTracked(tracked: TrackedFileEntity) {
        viewModelScope.launch {
            container.syncCoordinator.togglePin(tracked.localKey)
        }
    }

    fun forceSync(tracked: TrackedFileEntity) {
        container.syncCoordinator.forceSync(tracked.localKey)
        viewModelScope.launch { _events.emit(BrowserEvent.Toast(container.appString(R.string.queued))) }
    }

    fun openConflictPrompt(tracked: TrackedFileEntity) {
        _conflictPrompt.value = ConflictPrompt(tracked)
    }

    fun dismissConflictPrompt() {
        _conflictPrompt.value = null
    }

    fun resolveConflict(choice: ConflictResolutionChoice) {
        val prompt = _conflictPrompt.value ?: return
        _conflictPrompt.value = null
        viewModelScope.launch {
            _isWorking.value = true
            _workingMessage.value = container.appString(R.string.resolving)
            try {
                val outcome = container.syncCoordinator.resolveConflict(prompt.trackedFile.localKey, choice)
                _events.emit(BrowserEvent.Toast(container.appString(R.string.conflict_resolved)))
                if (outcome is th.gigabeat.wpscloudbridge.sync.ConflictResolver.ResolutionOutcome.Failed) {
                    _events.emit(BrowserEvent.Toast(outcome.message))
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
            is SyncCoordinator.OpenOutcome.OpenedGoogleDoc -> Unit
            is SyncCoordinator.OpenOutcome.NeedsConflictResolution -> {
                _conflictPrompt.value = ConflictPrompt(outcome.trackedFile, outcome.remoteItem)
            }
            is SyncCoordinator.OpenOutcome.Error -> {
                _events.emit(BrowserEvent.Toast(outcome.message))
            }
        }
    }
}

private data class Quint<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)
