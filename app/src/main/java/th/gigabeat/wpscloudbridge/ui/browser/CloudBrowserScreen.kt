package th.gigabeat.wpscloudbridge.ui.browser

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils
import th.gigabeat.wpscloudbridge.util.QuickPreviewHelper

@Composable
fun CloudBrowserScreen(
    state: BrowserUiState,
    hasAllFilesAccess: Boolean = true,
    onGrantAllFilesAccess: () -> Unit = {},
    onSelectAccount: (AccountEntity) -> Unit,
    onSelectBrowseScope: (CloudBrowseScope) -> Unit,
    onRestoreTrashItems: (List<CloudItem>) -> Unit = {},
    onDeletePermanentlyItems: (List<CloudItem>) -> Unit = {},
    onOpenExternalUrl: (String) -> Unit = {},
    onAddAccount: (CloudProviderType) -> Unit,
    onReauthenticateAccount: (AccountEntity) -> Unit = {},
    onRenameAccount: (AccountEntity, String) -> Unit = { _, _ -> },
    onRemoveAccount: (AccountEntity) -> Unit,
    onSelectSidebarFilter: (SidebarFilter) -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onNavigateUp: () -> Unit,
    onDismissTransferNotice: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onAdvanceSearchScope: () -> Unit = {},
    onResetSearchScope: () -> Unit = {},
    onSubmitSearch: () -> Unit,
    onSelectTypeFilter: (FileTypeFilter) -> Unit,
    onSelectViewMode: (FileViewMode) -> Unit,
    onSetOrder: (FileOrder) -> Unit,
    onSetFolderOrder: (FileOrder) -> Unit,
    onGroupFolders: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onItemClick: (CloudItem) -> Unit,
    onTrackedFileClick: (TrackedFileEntity) -> Unit,
    onOpenWithOtherApp: (CloudItem) -> Unit,
    onOpenTrackedWithOtherApp: (TrackedFileEntity) -> Unit,
    onExportGoogleDoc: (CloudItem) -> Unit,
    onCreateNewFile: (NewDocumentType, String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameItem: (CloudItem, String) -> Unit,
    onMoveToTrash: (CloudItem) -> Unit,
    onMoveItemsToTrash: (List<CloudItem>) -> Unit,
    onToggleSelectItem: (CloudItem) -> Unit,
    onModifierSelectItem: (CloudItem, String?, Boolean, Boolean) -> Unit = { _, _, _, _ -> },
    onKeyboardRangeExtend: (CloudItem, String?) -> Unit = { _, _ -> },
    onFocusSelectionAnchor: (String?) -> Unit = {},
    onToggleSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onCutItems: (List<CloudItem>) -> Unit,
    onCopyItems: (List<CloudItem>) -> Unit,
    onClearClipboard: () -> Unit,
    onPasteClipboard: () -> Unit,
    onDropItemsToDestination: (FileDragPayload, FileDropTarget) -> Unit = { _, _ -> },
    onUploadIncomingShare: (String, Boolean) -> Unit,
    onCancelIncomingShare: (String) -> Unit,
    onRegisterKeyHandler: (((KeyEvent) -> Boolean)?) -> Unit = {},
    onRequestKeyFocus: () -> Unit = {},
    onResolveGoogleNativeChoice: (GoogleNativeCrossCloudChoice?) -> Unit,
    onResolveDuplicateChoice: (DuplicateResolution?, Boolean) -> Unit,
    onSetTransferMinimized: (Boolean) -> Unit,
    onCancelTransfer: () -> Unit,
    onShareLink: (CloudItem) -> Unit,
    onCopyPath: (CloudItem, TrackedFileEntity?, Boolean) -> Unit = { _, _, _ -> },
    onDismissVaultBlockedPrompt: () -> Unit = {},
    onTogglePinItem: (CloudItem) -> Unit,
    onMakeItemsOffline: (List<CloudItem>) -> Unit = {},
    onTogglePinFolder: (CloudItem) -> Unit,
    onTogglePinCurrentFolder: () -> Unit,
    onOpenPinnedFolder: (PinnedFolder) -> Unit,
    onUnpinFolder: (PinnedFolder) -> Unit,
    onToggleShortcutsExpanded: () -> Unit,
    onTogglePinnedFoldersExpanded: () -> Unit,
    onTogglePinTracked: (TrackedFileEntity) -> Unit,
    onClearFileCache: (TrackedFileEntity) -> Unit = {},
    onConfirmForceClearFileCache: () -> Unit = {},
    onDismissClearFileCachePrompt: () -> Unit = {},
    onOpenSourceFolder: (TrackedFileEntity) -> Unit = {},
    onForceSync: (TrackedFileEntity) -> Unit,
    onOpenConflict: (TrackedFileEntity) -> Unit,
    onResolveConflict: (ConflictResolutionChoice) -> Unit,
    onDismissConflict: () -> Unit,
    onOpenProperties: (CloudItem, TrackedFileEntity?, Boolean) -> Unit = { _, _, _ -> },
    onDismissProperties: () -> Unit = {},
    onOpenQuickPreview: (CloudItem, TrackedFileEntity?, Boolean) -> Unit = { _, _, _ -> },
    onRetryQuickPreview: () -> Unit = {},
    onOpenFromQuickPreview: () -> Unit = {},
    onDismissQuickPreview: () -> Unit = {},
    onOpenVersionHistory: (TrackedFileEntity) -> Unit = {},
    onRestoreVersionSnapshot: (String, Boolean) -> Unit = { _, _ -> },
    onDeleteVersionSnapshot: (String) -> Unit = {},
    onDismissVersionHistory: () -> Unit = {},
    onCopyText: (String, String) -> Unit = { _, _ -> },
    onOpenSettings: () -> Unit
) {
    var showShortcutsDialog by rememberSaveable { mutableStateOf(false) }
    var newType by rememberSaveable { mutableStateOf<NewDocumentType?>(null) }
    var showCreateFolderDialog by rememberSaveable { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<CloudItem?>(null) }
    var trashTargets by remember { mutableStateOf<List<CloudItem>>(emptyList()) }
    var permDeleteTargets by remember { mutableStateOf<List<CloudItem>>(emptyList()) }
    var renameAccountTarget by remember { mutableStateOf<AccountEntity?>(null) }
    var removeAccountTarget by remember { mutableStateOf<AccountEntity?>(null) }
    var focusedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var folderColumns by remember { mutableIntStateOf(4) }
    var fileColumns by remember { mutableIntStateOf(1) }
    var typeAheadBuffer by remember { mutableStateOf("") }
    var typeAheadLastMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(
        state.selectedAccountId, state.currentFolderId, state.sidebarFilter, state.browseScope
    ) {
        focusedKey = null
        typeAheadBuffer = ""
    }
    LaunchedEffect(typeAheadBuffer, typeAheadLastMs) {
        if (typeAheadBuffer.isNotEmpty()) {
            delay(1100L)
            typeAheadBuffer = ""
        }
    }
    var keyboardFocusToken by remember { mutableIntStateOf(0) }
    var isSearchFocused by remember { mutableStateOf(false) }
    var searchBoxBounds by remember { mutableStateOf(Rect.Zero) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    val searchFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    val scope = rememberCoroutineScope()
    var pinned by rememberSaveable { mutableStateOf(true) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val dragController = remember { FileDragDropController() }
    val cloud = state.sidebarFilter == SidebarFilter.CLOUD_FILES
    val close = { if (drawer.isOpen) scope.launch { drawer.close() }; Unit }
    val anyDialogOpen = showShortcutsDialog ||
        newType != null ||
        showCreateFolderDialog ||
        renameTarget != null ||
        trashTargets.isNotEmpty() ||
        permDeleteTargets.isNotEmpty() ||
        renameAccountTarget != null ||
        removeAccountTarget != null ||
        state.conflictPrompt != null ||
        state.propertiesState != null ||
        state.quickPreviewState != null ||
        state.versionHistoryState != null ||
        state.clearFileCachePrompt != null ||
        state.vaultBlockedPrompt != null ||
        state.transferState.googleNativePrompt != null ||
        state.transferState.duplicatePrompt != null ||
        (state.transferState.isRunning && !state.transferState.isMinimized)

    val latestKeyAction by rememberUpdatedState(newValue = { event: KeyEvent ->
        if (event.action != KeyEvent.ACTION_DOWN) return@rememberUpdatedState false
        val shortcut = resolveBrowserShortcut(
            keyCode = event.keyCode,
            isCtrlPressed = event.isCtrlPressed,
            isAltPressed = event.isAltPressed,
            isShiftPressed = event.isShiftPressed,
            isMetaPressed = event.isMetaPressed,
            isTextInputFocused = isSearchFocused,
            hasDialogOpen = anyDialogOpen
        )

        val rawEntries = state.browserEntries()
        val mixed = cloud && !state.groupFolders
        val visibleEntries = if (mixed) {
            rawEntries
        } else {
            val (f, e) = rawEntries.partition { it.item.isFolder }
            f + e
        }
        val folderCount = if (mixed) 0 else visibleEntries.count { it.item.isFolder }

        if (shortcut == null) {
            if (!anyDialogOpen && !isSearchFocused &&
                !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed &&
                event.repeatCount == 0 && visibleEntries.isNotEmpty()
            ) {
                val unicode = event.unicodeChar
                if (unicode > 0) {
                    val ch = unicode.toChar()
                    if (isTypeAheadChar(ch)) {
                        val now = SystemClock.uptimeMillis()
                        val currentIdx = visibleEntries.indexOfFirst { it.key == focusedKey }
                        val match = resolveTypeAheadMatch(
                            names = visibleEntries.map { it.item.name },
                            currentIndex = currentIdx,
                            typedChar = ch,
                            previousBuffer = typeAheadBuffer,
                            elapsedMs = now - typeAheadLastMs
                        )
                        if (match != null) {
                            val target = visibleEntries[match.matchedIndex]
                            typeAheadBuffer = match.buffer
                            typeAheadLastMs = now
                            focusedKey = target.key
                            keyboardFocusToken++
                            if (!state.isSelectionMode && cloud && !target.shortcut) {
                                onFocusSelectionAnchor(target.item.selectionKey)
                            }
                            return@rememberUpdatedState true
                        }
                    }
                }
            }
            return@rememberUpdatedState false
        }

        val isRepeatAllowed = shortcut == BrowserShortcutAction.MOVE_FOCUS_UP ||
            shortcut == BrowserShortcutAction.MOVE_FOCUS_DOWN ||
            shortcut == BrowserShortcutAction.MOVE_FOCUS_LEFT ||
            shortcut == BrowserShortcutAction.MOVE_FOCUS_RIGHT ||
            shortcut == BrowserShortcutAction.EXTEND_SELECT_UP ||
            shortcut == BrowserShortcutAction.EXTEND_SELECT_DOWN ||
            shortcut == BrowserShortcutAction.EXTEND_SELECT_LEFT ||
            shortcut == BrowserShortcutAction.EXTEND_SELECT_RIGHT
        if (event.repeatCount > 0 && !isRepeatAllowed) return@rememberUpdatedState true

        val focusedEntry = visibleEntries.firstOrNull { it.key == focusedKey }
        when (shortcut) {
            BrowserShortcutAction.SHOW_SHORTCUTS -> {
                showShortcutsDialog = true
                true
            }
            BrowserShortcutAction.FOCUS_SEARCH -> {
                if (!cloud && state.sidebarFilter != SidebarFilter.PINNED_OFFLINE) {
                    onSelectSidebarFilter(SidebarFilter.CLOUD_FILES)
                }
                runCatching { searchFocusRequester.requestFocus() }
                true
            }
            BrowserShortcutAction.REFRESH -> {
                if (cloud || state.sidebarFilter == SidebarFilter.PINNED_OFFLINE) {
                    onRefresh()
                    true
                } else false
            }
            BrowserShortcutAction.SELECT_ALL -> {
                if (cloud && state.filteredItems.isNotEmpty()) {
                    onToggleSelectAll()
                    true
                } else false
            }
            BrowserShortcutAction.COPY -> {
                if (state.isTrashScope) return@rememberUpdatedState false
                val targets = when {
                    state.isSelectionMode -> state.selectedItems
                    cloud && focusedEntry != null && !focusedEntry.shortcut -> listOf(focusedEntry.item)
                    else -> emptyList()
                }
                if (targets.isNotEmpty()) {
                    onCopyItems(targets)
                    true
                } else false
            }
            BrowserShortcutAction.CUT -> {
                if (state.isAtSharedRoot || state.isTrashScope) return@rememberUpdatedState false
                val targets = when {
                    state.isSelectionMode -> state.selectedItems
                    cloud && focusedEntry != null && !focusedEntry.shortcut -> listOf(focusedEntry.item)
                    else -> emptyList()
                }
                if (targets.isNotEmpty()) {
                    onCutItems(targets)
                    true
                } else false
            }
            BrowserShortcutAction.PASTE -> {
                if (state.clipboard != null && state.canWriteInCurrentFolder && !state.transferState.isRunning) {
                    onPasteClipboard()
                    true
                } else false
            }
            BrowserShortcutAction.RENAME -> {
                if (state.isSelectionMode) return@rememberUpdatedState true
                if (!cloud || state.isAtSharedRoot || state.isTrashScope) return@rememberUpdatedState true
                val target = focusedEntry?.takeIf { !it.shortcut }?.item
                if (target != null) {
                    renameTarget = target
                }
                true
            }
            BrowserShortcutAction.DELETE -> {
                if (!cloud || state.isAtSharedRoot) return@rememberUpdatedState false
                val targets = when {
                    state.isSelectionMode -> state.selectedItems
                    focusedEntry != null && !focusedEntry.shortcut -> listOf(focusedEntry.item)
                    else -> emptyList()
                }
                if (targets.isNotEmpty()) {
                    if (state.isTrashScope) permDeleteTargets = targets else trashTargets = targets
                    true
                } else false
            }
            BrowserShortcutAction.PROPERTIES -> {
                val targetEntry = when {
                    state.selectedItems.size == 1 -> {
                        val selected = state.selectedItems.first()
                        visibleEntries.firstOrNull { it.key == selected.selectionKey }
                    }
                    !state.isSelectionMode && focusedEntry != null -> focusedEntry
                    else -> null
                }
                if (targetEntry != null) {
                    onOpenProperties(targetEntry.item, targetEntry.tracked, targetEntry.shortcut)
                    true
                } else false
            }
            BrowserShortcutAction.OPEN_FOCUSED -> {
                if (state.isSelectionMode) return@rememberUpdatedState true
                if (focusedEntry != null) {
                    if (focusedEntry.shortcut) onTrackedFileClick(focusedEntry.tracked!!)
                    else onItemClick(focusedEntry.item)
                }
                true
            }
            BrowserShortcutAction.QUICK_PREVIEW -> {
                val entry = focusedEntry ?: visibleEntries.firstOrNull()
                if (entry != null) {
                    focusedKey = entry.key
                    onOpenQuickPreview(entry.item, entry.tracked, entry.shortcut)
                }
                true
            }
            BrowserShortcutAction.TOGGLE_SELECT_FOCUSED -> {
                if (!cloud) return@rememberUpdatedState true
                val entry = focusedEntry ?: visibleEntries.firstOrNull() ?: return@rememberUpdatedState true
                if (!entry.shortcut) {
                    val prevFocus = focusedKey
                    focusedKey = entry.key
                    onModifierSelectItem(entry.item, prevFocus, true, false)
                }
                true
            }
            BrowserShortcutAction.EXTEND_SELECT_UP,
            BrowserShortcutAction.EXTEND_SELECT_DOWN,
            BrowserShortcutAction.EXTEND_SELECT_LEFT,
            BrowserShortcutAction.EXTEND_SELECT_RIGHT -> {
                if (visibleEntries.isEmpty()) return@rememberUpdatedState false
                val direction = when (shortcut) {
                    BrowserShortcutAction.EXTEND_SELECT_UP -> FocusDirection.UP
                    BrowserShortcutAction.EXTEND_SELECT_DOWN -> FocusDirection.DOWN
                    BrowserShortcutAction.EXTEND_SELECT_LEFT -> FocusDirection.LEFT
                    else -> FocusDirection.RIGHT
                }
                val currentIdx = visibleEntries.indexOfFirst { it.key == focusedKey }
                val nextIdx = computeNextFocusIndex(
                    folderCount = folderCount,
                    totalCount = visibleEntries.size,
                    currentIndex = currentIdx,
                    folderColumns = folderColumns,
                    fileColumns = fileColumns,
                    direction = direction
                )
                if (nextIdx !in visibleEntries.indices) return@rememberUpdatedState false
                val targetEntry = visibleEntries[nextIdx]
                val prevFocus = focusedKey
                focusedKey = targetEntry.key
                keyboardFocusToken++
                if (cloud && !targetEntry.shortcut) {
                    onKeyboardRangeExtend(targetEntry.item, prevFocus)
                }
                true
            }
            BrowserShortcutAction.NAVIGATE_UP -> {
                if (cloud && state.breadcrumbs.size > 1 && !state.isSelectionMode) {
                    onNavigateUp()
                    true
                } else false
            }
            BrowserShortcutAction.ESCAPE -> {
                when {
                    isSearchFocused -> {
                        focusManager.clearFocus()
                        onRequestKeyFocus()
                        true
                    }
                    state.isSelectionMode -> {
                        onClearSelection()
                        true
                    }
                    state.searchQuery.isNotBlank() -> {
                        onSearchQueryChange("")
                        onSubmitSearch()
                        true
                    }
                    focusedKey != null -> {
                        focusedKey = null
                        onFocusSelectionAnchor(null)
                        true
                    }
                    state.clipboard != null -> {
                        onClearClipboard()
                        true
                    }
                    else -> false
                }
            }
            BrowserShortcutAction.MOVE_FOCUS_UP,
            BrowserShortcutAction.MOVE_FOCUS_DOWN,
            BrowserShortcutAction.MOVE_FOCUS_LEFT,
            BrowserShortcutAction.MOVE_FOCUS_RIGHT -> {
                if (visibleEntries.isEmpty()) return@rememberUpdatedState false
                val direction = when (shortcut) {
                    BrowserShortcutAction.MOVE_FOCUS_UP -> FocusDirection.UP
                    BrowserShortcutAction.MOVE_FOCUS_DOWN -> FocusDirection.DOWN
                    BrowserShortcutAction.MOVE_FOCUS_LEFT -> FocusDirection.LEFT
                    else -> FocusDirection.RIGHT
                }
                val currentIdx = visibleEntries.indexOfFirst { it.key == focusedKey }
                val nextIdx = computeNextFocusIndex(
                    folderCount = folderCount,
                    totalCount = visibleEntries.size,
                    currentIndex = currentIdx,
                    folderColumns = folderColumns,
                    fileColumns = fileColumns,
                    direction = direction
                )
                if (nextIdx !in visibleEntries.indices) return@rememberUpdatedState false
                val nextEntry = visibleEntries[nextIdx]
                focusedKey = nextEntry.key
                keyboardFocusToken++
                if (!state.isSelectionMode && cloud && !nextEntry.shortcut) {
                    onFocusSelectionAnchor(nextEntry.item.selectionKey)
                } else if (state.isSelectionMode) {
                    onFocusSelectionAnchor(null)
                }
                true
            }
        }
    })

    val latestFocusedKey by rememberUpdatedState(focusedKey)
    val latestIsSelectionMode by rememberUpdatedState(state.isSelectionMode)
    val latestCloud by rememberUpdatedState(cloud)
    val latestOnFocusSelectionAnchor by rememberUpdatedState(onFocusSelectionAnchor)
    val latestOnModifierSelectItem by rememberUpdatedState(onModifierSelectItem)
    val latestOnItemClick by rememberUpdatedState(onItemClick)
    val latestOnTrackedFileClick by rememberUpdatedState(onTrackedFileClick)
    val latestOnOpenWithOtherApp by rememberUpdatedState(onOpenWithOtherApp)
    val latestOnOpenTrackedWithOtherApp by rememberUpdatedState(onOpenTrackedWithOtherApp)
    val latestOnOpenQuickPreview by rememberUpdatedState(onOpenQuickPreview)
    val latestOnOpenVersionHistory by rememberUpdatedState(onOpenVersionHistory)
    val latestOnExportGoogleDoc by rememberUpdatedState(onExportGoogleDoc)
    val latestOnTogglePinItem by rememberUpdatedState(onTogglePinItem)
    val latestOnTogglePinFolder by rememberUpdatedState(onTogglePinFolder)
    val latestOnTogglePinTracked by rememberUpdatedState(onTogglePinTracked)
    val latestOnOpenSourceFolder by rememberUpdatedState(onOpenSourceFolder)
    val latestOnForceSync by rememberUpdatedState(onForceSync)
    val latestOnOpenConflict by rememberUpdatedState(onOpenConflict)
    val latestOnClearFileCache by rememberUpdatedState(onClearFileCache)
    val latestOnShareLink by rememberUpdatedState(onShareLink)
    val latestOnCopyPath by rememberUpdatedState(onCopyPath)
    val latestOnCutItems by rememberUpdatedState(onCutItems)
    val latestOnCopyItems by rememberUpdatedState(onCopyItems)
    val latestOnRestoreTrashItems by rememberUpdatedState(onRestoreTrashItems)
    val latestOnOpenExternalUrl by rememberUpdatedState(onOpenExternalUrl)
    val latestOnOpenProperties by rememberUpdatedState(onOpenProperties)
    val latestOnToggleSelectItem by rememberUpdatedState(onToggleSelectItem)

    val latestOnRequestKeyFocus by rememberUpdatedState(onRequestKeyFocus)
    val stableOnFocusedKeyChange = remember<(String?) -> Unit> {
        { key ->
            focusManager.clearFocus()
            latestOnRequestKeyFocus()
            focusedKey = key
            if (!latestIsSelectionMode && latestCloud) {
                latestOnFocusSelectionAnchor(key)
            }
        }
    }

    val fileActions = remember {
        FileActions(
            open = { latestOnItemClick(it) },
            openTracked = { latestOnTrackedFileClick(it) },
            openWith = { latestOnOpenWithOtherApp(it) },
            openTrackedWith = { latestOnOpenTrackedWithOtherApp(it) },
            preview = { entry -> latestOnOpenQuickPreview(entry.item, entry.tracked, entry.shortcut) },
            versionHistory = { latestOnOpenVersionHistory(it) },
            export = { latestOnExportGoogleDoc(it) },
            pin = { latestOnTogglePinItem(it) },
            pinFolder = { latestOnTogglePinFolder(it) },
            pinTracked = { latestOnTogglePinTracked(it) },
            openSourceFolder = { latestOnOpenSourceFolder(it) },
            sync = { latestOnForceSync(it) },
            conflict = { latestOnOpenConflict(it) },
            clearCache = { latestOnClearFileCache(it) },
            share = { latestOnShareLink(it) },
            copyPath = { entry -> latestOnCopyPath(entry.item, entry.tracked, entry.shortcut) },
            rename = { renameTarget = it },
            cut = { latestOnCutItems(listOf(it)) },
            copy = { latestOnCopyItems(listOf(it)) },
            trash = { trashTargets = listOf(it) },
            restoreTrash = { latestOnRestoreTrashItems(listOf(it)) },
            deletePermanently = { permDeleteTargets = listOf(it) },
            openExternalUrl = { latestOnOpenExternalUrl(it) },
            properties = { entry -> latestOnOpenProperties(entry.item, entry.tracked, entry.shortcut) },
            toggleSelect = {
                focusManager.clearFocus()
                latestOnRequestKeyFocus()
                latestOnToggleSelectItem(it)
            },
            modifierSelect = { item, ctrl, shift ->
                focusManager.clearFocus()
                latestOnRequestKeyFocus()
                val prevFocus = latestFocusedKey
                focusedKey = item.selectionKey
                latestOnModifierSelectItem(item, prevFocus, ctrl, shift)
            }
        )
    }

    DisposableEffect(Unit) {
        onRegisterKeyHandler { event -> latestKeyAction(event) }
        onDispose { onRegisterKeyHandler(null) }
    }
    BackHandler(enabled = !drawer.isOpen && (state.isSelectionMode || !cloud || state.breadcrumbs.size > 1 || state.searchQuery.isNotBlank())) {
        when {
            state.isSelectionMode -> onClearSelection()
            !cloud -> onSelectSidebarFilter(SidebarFilter.CLOUD_FILES)
            state.searchQuery.isNotBlank() -> { onSearchQueryChange(""); onSubmitSearch() }
            else -> onNavigateUp()
        }
    }
    val sidebar: @Composable (Modifier, Boolean, () -> Unit) -> Unit = { modifier, dropEnabled, onToggleSidebar ->
        BrowserSidebar(state, modifier,
            dropEnabled = dropEnabled,
            hasAllFilesAccess = hasAllFilesAccess,
            select = { close(); onSelectAccount(it) },
            reauthenticate = { close(); onReauthenticateAccount(it) },
            rename = { renameAccountTarget = it },
            remove = { removeAccountTarget = it },
            navigate = { close(); onSelectSidebarFilter(it) },
            openPinned = { close(); onOpenPinnedFolder(it) },
            unpinFolder = onUnpinFolder,
            toggleShortcuts = onToggleShortcutsExpanded,
            togglePinnedFolders = onTogglePinnedFoldersExpanded,
            toggleSidebar = onToggleSidebar,
            showKeyboardShortcuts = { close(); showShortcutsDialog = true },
            settings = { close(); onOpenSettings() })
    }
    LaunchedEffect(
        anyDialogOpen,
        state.transferState.isRunning,
        state.selectedAccountId,
        state.currentFolderId,
        state.sidebarFilter,
        state.browseScope
    ) {
        if (dragController.isDragging) {
            dragController.cancelDrag()
        }
    }
    CompositionLocalProvider(LocalFileDragDropController provides dragController) {
        Box(
            Modifier
                .fillMaxSize()
                .imePadding()
                .onGloballyPositioned { rootOrigin = it.positionInRoot() }
                .pointerInput(isSearchFocused) {
                    if (!isSearchFocused) return@pointerInput
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val down = event.changes.firstOrNull { it.pressed && !it.previousPressed }
                            if (down != null) {
                                val rootPos = rootOrigin + down.position
                                if (!searchBoxBounds.contains(rootPos)) {
                                    focusManager.clearFocus()
                                }
                            }
                        }
                    }
                }
                .fileDragRootHost(dragController, onDropItemsToDestination)
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val large = maxWidth >= 980.dp
                LaunchedEffect(large) { if (large && drawer.isOpen) drawer.close() }
                val context = LocalContext.current
                var customSidebarWidthDp by remember(context) { mutableStateOf(BrowserLayoutPrefs.loadSidebarWidthDp(context)) }
                val autoSideWidth = (maxWidth * .215f).coerceIn(284.dp, 360.dp)
                val maxAllowedSideWidth = minOf(DetailsColumnWidths.MAX_SIDEBAR_DP.dp, maxWidth * 0.45f)
                val sideWidth = customSidebarWidthDp?.dp?.coerceIn(DetailsColumnWidths.MIN_SIDEBAR_DP.dp, maxAllowedSideWidth)
                    ?: autoSideWidth
                ModalNavigationDrawer(
                    drawerState = drawer, gesturesEnabled = !large && !dragController.isDragging,
                    drawerContent = {
                        if (!large) ModalDrawerSheet(drawerState = drawer, modifier = Modifier.width(310.dp),
                            windowInsets = WindowInsets(0)) { sidebar(Modifier.fillMaxWidth(), drawer.isOpen) { close() } }
                    }
                ) {
                    Row(Modifier.fillMaxSize()) {
                        if (large) {
                            if (pinned) {
                                sidebar(Modifier.width(sideWidth), true) { pinned = false }
                                SidebarResizeDivider(
                                    currentWidth = sideWidth,
                                    onWidthChange = { nextDp ->
                                        customSidebarWidthDp = nextDp.coerceIn(
                                            DetailsColumnWidths.MIN_SIDEBAR_DP,
                                            maxAllowedSideWidth.value
                                        )
                                    },
                                    onDragEnd = {
                                        BrowserLayoutPrefs.saveSidebarWidthDp(context, customSidebarWidthDp)
                                    },
                                    onDoubleTapReset = {
                                        customSidebarWidthDp = null
                                        BrowserLayoutPrefs.saveSidebarWidthDp(context, null)
                                    }
                                )
                            } else {
                                BrowserIconRail(
                                    state = state,
                                    modifier = Modifier.width(80.dp),
                                    dropEnabled = true,
                                    hasAllFilesAccess = hasAllFilesAccess,
                                    toggleSidebar = { pinned = true },
                                    select = { onSelectAccount(it) },
                                    navigate = { onSelectSidebarFilter(it) },
                                    openPinned = { onOpenPinnedFolder(it) },
                                    showKeyboardShortcuts = { showShortcutsDialog = true },
                                    settings = { onOpenSettings() }
                                )
                                VerticalDivider()
                            }
                        }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize().padding(horizontal = when {
                        this@BoxWithConstraints.maxWidth > 1250.dp -> 44.dp
                        this@BoxWithConstraints.maxWidth >= 700.dp -> 28.dp
                        else -> 14.dp
                    })) {
                        if (state.isSelectionMode) {
                            val visibleIds = state.filteredItems.map { it.selectionKey }
                            val allSelected = visibleIds.isNotEmpty() && visibleIds.all { it in state.selectedItemIds }
                            val canMakeOffline = state.selectedItems.any {
                                !it.isFolder && !it.isGoogleNativeDoc && state.ownerOf(it)?.provider?.isCloud == true
                            }
                            SelectionActionBar(
                                selectedCount = state.selectedItemIds.size,
                                allSelected = allSelected,
                                isLocal = state.selectedItems.all { state.ownerOf(it)?.provider?.isCloud == false },
                                isTrash = state.isTrashScope,
                                allowMutate = !state.isAtSharedRoot,
                                canMakeOffline = canMakeOffline && !state.isTrashScope,
                                onClear = onClearSelection,
                                onToggleSelectAll = onToggleSelectAll,
                                onMakeOffline = { onMakeItemsOffline(state.selectedItems) },
                                onRestore = { onRestoreTrashItems(state.selectedItems) },
                                onCut = { onCutItems(state.selectedItems) },
                                onCopy = { onCopyItems(state.selectedItems) },
                                onDelete = {
                                    if (state.isTrashScope) permDeleteTargets = state.selectedItems
                                    else trashTargets = state.selectedItems
                                }
                            )
                        } else {
                            BrowserHeader(
                                state = state,
                                showMenuButton = !large,
                                toggle = { if (large) pinned = !pinned else scope.launch { drawer.open() } },
                                allFiles = { onSelectSidebarFilter(SidebarFilter.CLOUD_FILES) },
                                navigate = onNavigateBreadcrumb,
                                up = onNavigateUp,
                                exitSearch = { onSearchQueryChange(""); onSubmitSearch() },
                                selectScope = onSelectBrowseScope,
                                change = onSearchQueryChange,
                                submit = onSubmitSearch,
                                refresh = onRefresh,
                                view = onSelectViewMode,
                                folder = { showCreateFolderDialog = true },
                                create = { newType = it },
                                togglePinCurrent = onTogglePinCurrentFolder,
                                searchFocusRequester = searchFocusRequester,
                                isSearchFocused = isSearchFocused,
                                onSearchFocusChanged = { focused ->
                                    val wasFocused = isSearchFocused
                                    isSearchFocused = focused
                                    if (wasFocused && !focused) {
                                        onResetSearchScope()
                                    }
                                },
                                onAdvanceSearchScope = onAdvanceSearchScope,
                                onSearchBoxBoundsChanged = { searchBoxBounds = it }
                            )
                        }
                        if (state.transferState.isRunning && state.transferState.isMinimized) {
                            TransferMinimizedBanner(
                                state = state.transferState,
                                onExpand = { onSetTransferMinimized(false) },
                                onCancel = onCancelTransfer
                            )
                        }
                        Box(Modifier.fillMaxWidth().height(4.dp)) {
                            if (state.isLoading || state.isWorking) LinearProgressIndicator(Modifier.fillMaxSize())
                        }
                        if (state.isWorking) state.workingMessage?.let {
                            Text(it, Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.primary)
                        }
                        state.transferNotice?.let { message ->
                            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.errorContainer) {
                                Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.ErrorOutline, null)
                                    Text(message, Modifier.weight(1f).padding(10.dp).heightIn(max = 112.dp)
                                        .verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium)
                                    if (state.retryCopy && (!state.isLocalStorage || hasAllFilesAccess)) {
                                        TextButton(onPasteClipboard) { Text(stringResource(R.string.transfer_retry_copy)) }
                                    }
                                    IconButton(onDismissTransferNotice) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
                                }
                            }
                        }
                        state.errorMessage?.let {
                            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(it, Modifier.weight(1f).heightIn(max = 100.dp).verticalScroll(rememberScrollState()),
                                    color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                                TextButton(onRefresh) { Text(stringResource(R.string.retry)) }
                            }
                        }
                        if (cloud && state.isLocalStorage && !hasAllFilesAccess) {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Outlined.FolderOpen, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(stringResource(R.string.local_permission_title), Modifier.padding(top = 18.dp), style = MaterialTheme.typography.headlineMedium)
                                Text(
                                    stringResource(R.string.local_permission_message),
                                    Modifier.padding(top = 6.dp, bottom = 20.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = onGrantAllFilesAccess,
                                    colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = androidx.compose.ui.graphics.Color.White)
                                ) {
                                    Text(stringResource(R.string.grant_permission))
                                }
                            }
                        } else if (state.accounts.isEmpty() && cloud) {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                BridgeMark(84.dp)
                                Text(stringResource(R.string.connect_cloud), Modifier.padding(top = 20.dp), style = MaterialTheme.typography.headlineMedium)
                                Text(stringResource(R.string.connect_description), Modifier.padding(top = 6.dp, bottom = 20.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                CloudProviderType.cloudProviders.forEach { provider ->
                                    OutlinedButton({ onAddAccount(provider) }, Modifier.width(263.dp).padding(vertical = 4.dp).heightIn(min = 52.dp)) {
                                        ProviderIcon(provider)
                                        Text(stringResource(R.string.connect_provider, provider.displayName), Modifier.padding(start = 12.dp))
                                    }
                                }
                            }
                        } else {
                            BrowserFiles(
                                state = state,
                                onSelectViewMode = onSelectViewMode,
                                focusedKey = focusedKey,
                                keyboardFocusToken = keyboardFocusToken,
                                onFocusedKeyChange = stableOnFocusedKeyChange,
                                onLayoutColumnsChanged = { fCols, iCols ->
                                    folderColumns = fCols
                                    fileColumns = iCols
                                },
                                filter = onSelectTypeFilter,
                                setOrder = onSetOrder,
                                setFolderOrder = onSetFolderOrder,
                                group = onGroupFolders,
                                actions = fileActions
                            )
                        }
                    }
                    val incomingShare = state.incomingShare
                    if (incomingShare != null && !state.isSelectionMode) {
                        val destLabel = state.breadcrumbs.lastOrNull()?.takeIf { it.id != null }?.name
                            ?: state.selectedAccount?.provider?.localizedDisplayName()
                            ?: stringResource(R.string.home)
                        IncomingShareFloatingBar(
                            batch = incomingShare,
                            destinationLabel = destLabel,
                            canUpload = state.canWriteInCurrentFolder && (!state.isLocalStorage || hasAllFilesAccess),
                            isLocal = state.isLocalStorage,
                            isBusy = state.transferState.isRunning || state.isWorking,
                            onUpload = { onUploadIncomingShare(incomingShare.sessionId, false) },
                            onUploadAndOpen = { onUploadIncomingShare(incomingShare.sessionId, true) },
                            onCancel = { onCancelIncomingShare(incomingShare.sessionId) },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    } else {
                        state.clipboard?.let { clip ->
                            if (!state.isSelectionMode) {
                                ClipboardFloatingBar(
                                    clipboard = clip,
                                    canPaste = state.canWriteInCurrentFolder && (!state.isLocalStorage || hasAllFilesAccess),
                                    isBusy = state.transferState.isRunning,
                                    onPaste = onPasteClipboard,
                                    onCancel = onClearClipboard,
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                )
                            }
                        }
                    }
                    if (typeAheadBuffer.isNotEmpty()) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 16.dp, bottom = 16.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.inverseSurface,
                            shadowElevation = 4.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.inverseOnSurface,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.type_ahead_jump, typeAheadBuffer),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.inverseOnSurface
                                )
                            }
                        }
                    }
                    }
                }
            }
            }
            FileDragGhostOverlay(dragController)
        }
    }

    // --- Dialogs ---

    newType?.let { type ->
        CreateNewFileDialog(
            type,
            onDismiss = { newType = null },
            onCreate = { type, name ->
                newType = null
                onCreateNewFile(type, name)
            }
        )
    }

    if (showCreateFolderDialog) {
        TextInputDialog(
            title = stringResource(R.string.create_folder),
            label = stringResource(R.string.folder_name),
            initialValue = "",
            confirmText = stringResource(R.string.create),
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                showCreateFolderDialog = false
                onCreateFolder(name)
            }
        )
    }

    renameTarget?.let { target ->
        TextInputDialog(
            title = stringResource(R.string.rename),
            label = stringResource(R.string.new_name),
            initialValue = target.name,
            confirmText = stringResource(R.string.save),
            selectNameStem = !target.isFolder,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                onRenameItem(target, newName)
            }
        )
    }

    if (trashTargets.isNotEmpty()) {
        val targets = trashTargets
        val localCount = targets.count { state.ownerOf(it)?.provider?.isCloud == false }
        val isLocal = localCount > 0
        AlertDialog(
            onDismissRequest = { trashTargets = emptyList() },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(stringResource(if (isLocal) R.string.delete_local_title else R.string.trash_title)) },
            text = {
                Text(
                    when {
                        isLocal && localCount < targets.size -> stringResource(R.string.mixed_delete_confirmation)
                        isLocal && targets.size == 1 -> stringResource(R.string.delete_local_confirmation, targets.first().name)
                        isLocal -> stringResource(R.string.delete_local_multi_confirmation, targets.size)
                        targets.size == 1 -> stringResource(R.string.trash_confirmation, targets.first().name)
                        else -> stringResource(R.string.trash_multi_confirmation, targets.size)
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        trashTargets = emptyList()
                        onMoveItemsToTrash(targets)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(if (isLocal) R.string.delete_permanently else R.string.trash))
                }
            },
            dismissButton = {
                TextButton(onClick = { trashTargets = emptyList() }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    val transfer = state.transferState
    when {
        transfer.googleNativePrompt != null -> {
            GoogleNativeCrossCloudDialog(
                prompt = transfer.googleNativePrompt,
                onChoice = { onResolveGoogleNativeChoice(it) },
                onCancel = { onResolveGoogleNativeChoice(null) }
            )
        }
        transfer.duplicatePrompt != null -> {
            DuplicateResolutionDialog(
                prompt = transfer.duplicatePrompt,
                onResolve = { resolution, applyAll -> onResolveDuplicateChoice(resolution, applyAll) },
                onCancel = { onResolveDuplicateChoice(null, false) }
            )
        }
        transfer.isRunning && !transfer.isMinimized -> {
            TransferProgressDialog(
                state = transfer,
                onMinimize = { onSetTransferMinimized(true) },
                onCancel = onCancelTransfer
            )
        }
    }

    renameAccountTarget?.let { acc ->
        val currentLabel = remember(acc.id, state.accounts) {
            AccountLabels.resolveFor(acc, state.accounts)
        }
        var nameDraft by remember(acc.id) { mutableStateOf(currentLabel) }
        val validation = remember(nameDraft, state.accounts, acc.id) {
            AccountLabels.validateRename(acc.id, nameDraft, state.accounts)
        }
        val errorText = when (validation) {
            AccountLabels.RenameValidation.Empty -> stringResource(R.string.cloud_account_name_empty)
            AccountLabels.RenameValidation.Duplicate -> stringResource(R.string.cloud_account_name_duplicate)
            is AccountLabels.RenameValidation.Valid -> null
        }
        AlertDialog(
            onDismissRequest = { renameAccountTarget = null },
            title = { Text(stringResource(R.string.rename_cloud_account)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        acc.email,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = errorText != null,
                        label = { Text(stringResource(R.string.cloud_account_name_hint)) },
                        supportingText = errorText?.let { msg ->
                            { Text(msg, color = MaterialTheme.colorScheme.error) }
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = validation is AccountLabels.RenameValidation.Valid,
                    onClick = {
                        onRenameAccount(acc, nameDraft)
                        renameAccountTarget = null
                    }
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameAccountTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    removeAccountTarget?.let { acc ->
        AlertDialog(
            onDismissRequest = { removeAccountTarget = null },
            title = { Text(stringResource(R.string.remove_title)) },
            text = {
                Text(stringResource(R.string.remove_confirmation, acc.email, acc.provider.displayName))
            },
            confirmButton = {
                Button(
                    onClick = {
                        removeAccountTarget = null
                        onRemoveAccount(acc)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.remove_account))
                }
            },
            dismissButton = {
                TextButton(onClick = { removeAccountTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    state.conflictPrompt?.let { prompt ->
        ConflictResolutionDialog(
            prompt = prompt,
            onResolve = onResolveConflict,
            onDismiss = onDismissConflict
        )
    }

    if (permDeleteTargets.isNotEmpty()) {
        val targets = permDeleteTargets
        AlertDialog(
            onDismissRequest = { permDeleteTargets = emptyList() },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(stringResource(R.string.trash_perm_delete_title)) },
            text = {
                Text(
                    if (targets.size == 1) stringResource(R.string.trash_perm_delete_single, targets.first().name)
                    else stringResource(R.string.trash_perm_delete_multi, targets.size)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        permDeleteTargets = emptyList()
                        onDeletePermanentlyItems(targets)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete_permanently))
                }
            },
            dismissButton = {
                TextButton(onClick = { permDeleteTargets = emptyList() }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    state.propertiesState?.let { props ->
        PropertiesDialog(
            state = props,
            onCopyText = onCopyText,
            onOpenVersionHistory = onOpenVersionHistory,
            onDismiss = onDismissProperties
        )
    }

    state.quickPreviewState?.let { preview ->
        val previewableEntries = remember(
            state.items, state.trackedFiles, state.accounts, state.selectedAccountId,
            state.sidebarFilter, state.searchQuery, state.typeFilter, state.order,
            state.folderOrder, state.pinnedFolders, state.groupFolders
        ) {
            val raw = state.browserEntries()
            val ordered = if (cloud && !state.groupFolders) raw else {
                val (f, e) = raw.partition { it.item.isFolder }
                f + e
            }
            if (preview.item.isFolder) ordered else ordered.filter { !it.item.isFolder }
        }
        val previewKey = if (preview.isShortcut && preview.tracked != null) {
            preview.tracked.localKey
        } else {
            preview.item.selectionKey
        }
        val previewIndex = previewableEntries.indexOfFirst { it.key == previewKey }
        val prevEntry = previewableEntries.getOrNull(previewIndex - 1)
        val nextEntry = previewableEntries.getOrNull(previewIndex + 1)
        QuickPreviewDialog(
            state = preview,
            currentIndex = previewIndex,
            totalCount = previewableEntries.size,
            onPrevious = prevEntry?.let { target ->
                {
                    focusedKey = target.key
                    keyboardFocusToken++
                    onOpenQuickPreview(target.item, target.tracked, target.shortcut)
                }
            },
            onNext = nextEntry?.let { target ->
                {
                    focusedKey = target.key
                    keyboardFocusToken++
                    onOpenQuickPreview(target.item, target.tracked, target.shortcut)
                }
            },
            onOpenInWps = onOpenFromQuickPreview,
            onRetry = onRetryQuickPreview,
            onCopyText = onCopyText,
            onDismiss = onDismissQuickPreview
        )
    }

    if (showShortcutsDialog) {
        KeyboardShortcutsDialog(onDismiss = { showShortcutsDialog = false })
    }

    state.versionHistoryState?.let { history ->
        VersionHistoryDialog(
            state = history,
            onRestore = onRestoreVersionSnapshot,
            onDelete = onDeleteVersionSnapshot,
            onDismiss = onDismissVersionHistory
        )
    }

    state.clearFileCachePrompt?.let { target ->
        AlertDialog(
            onDismissRequest = onDismissClearFileCachePrompt,
            icon = {
                Icon(
                    imageVector = Icons.Outlined.CleaningServices,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(stringResource(R.string.clear_file_cache_unsynced_title)) },
            text = { Text(stringResource(R.string.clear_file_cache_unsynced_message, target.fileName)) },
            confirmButton = {
                Button(
                    onClick = onConfirmForceClearFileCache,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.clear_file_cache_force_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissClearFileCachePrompt) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    state.vaultBlockedPrompt?.let { vault ->
        AlertDialog(
            onDismissRequest = onDismissVaultBlockedPrompt,
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text(stringResource(R.string.vault_blocked_title)) },
            text = { Text(stringResource(R.string.vault_blocked_message, vault.name)) },
            confirmButton = {
                Button(onClick = onDismissVaultBlockedPrompt) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }
}
