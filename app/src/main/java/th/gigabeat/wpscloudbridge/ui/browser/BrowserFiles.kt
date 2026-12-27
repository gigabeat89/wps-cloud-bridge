package th.gigabeat.wpscloudbridge.ui.browser

import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.cloud.OneDriveTrashStore
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.DefaultOpenBehavior
import th.gigabeat.wpscloudbridge.util.FileUtils
import th.gigabeat.wpscloudbridge.util.QuickPreviewHelper
import th.gigabeat.wpscloudbridge.util.SourcePathFormatter

@Stable
internal class FileActions(
    val open: (CloudItem) -> Unit,
    val openTracked: (TrackedFileEntity) -> Unit,
    val openWith: (CloudItem) -> Unit,
    val openTrackedWith: (TrackedFileEntity) -> Unit,
    val preview: (BrowserEntry) -> Unit,
    val versionHistory: (TrackedFileEntity) -> Unit,
    val export: (CloudItem) -> Unit,
    val pin: (CloudItem) -> Unit,
    val pinFolder: (CloudItem) -> Unit,
    val pinTracked: (TrackedFileEntity) -> Unit,
    val openSourceFolder: (TrackedFileEntity) -> Unit,
    val sync: (TrackedFileEntity) -> Unit,
    val conflict: (TrackedFileEntity) -> Unit,
    val clearCache: (TrackedFileEntity) -> Unit,
    val share: (CloudItem) -> Unit,
    val copyPath: (BrowserEntry) -> Unit,
    val rename: (CloudItem) -> Unit,
    val cut: (CloudItem) -> Unit,
    val copy: (CloudItem) -> Unit,
    val trash: (CloudItem) -> Unit,
    val restoreTrash: (CloudItem) -> Unit,
    val deletePermanently: (CloudItem) -> Unit,
    val openExternalUrl: (String) -> Unit,
    val properties: (BrowserEntry) -> Unit,
    val toggleSelect: (CloudItem) -> Unit,
    val modifierSelect: (CloudItem, Boolean, Boolean) -> Unit
)

private val CardShape16 = RoundedCornerShape(16.dp)
private val RowShape12 = RoundedCornerShape(12.dp)
private val NameShape8 = RoundedCornerShape(8.dp)

@Immutable
internal data class BrowserEntry(
    val item: CloudItem,
    val tracked: TrackedFileEntity?,
    val shortcut: Boolean = false,
    val pinned: Boolean = false
) {
    val key get() = when {
        shortcut -> tracked!!.localKey
        item.accountId != null -> "${item.accountId}|${item.id}"
        else -> item.id
    }
    val isPinned get() = pinned || tracked?.isPinned == true
}

private class IntRef(var value: Int = 0)
private class TapTracker {
    private var previousClick = 0L
    private var mouse = false

    fun down(isMouse: Boolean) {
        mouse = isMouse
        if (!isMouse) previousClick = 0L
    }

    fun shouldOpen(timeout: Long): Boolean {
        if (!mouse) return true // Touch, stylus and accessibility activation.
        mouse = false
        val now = SystemClock.uptimeMillis()
        val open = previousClick != 0L && now - previousClick <= timeout
        previousClick = if (open) 0L else now
        return open
    }
}

// Compact layouts have no Type column. Keep the actual Google format visible
// even when the title ends in an Office extension.
private val BrowserEntry.summaryLabel: String
    @Composable get() = if (item.isGoogleNativeDoc) {
        resolveFileTypeLabel(item.extension, item.mimeType, false)
    } else sizeLabel

internal fun BrowserUiState.browserEntries(): List<BrowserEntry> {
    if (sidebarFilter == SidebarFilter.CLOUD_FILES) {
        val pinnedIds = pinnedFolderIdsForAccount
        val trackedByAccountAndId = if (searchResults && resultsScope == SearchScope.ALL_ACCOUNTS) {
            trackedFiles.associateBy { "${it.accountId}|${it.remoteFileId}" }
        } else null
        return filteredItems.map { item ->
            val tracked = if (trackedByAccountAndId != null && item.accountId != null) {
                trackedByAccountAndId["${item.accountId}|${item.id}"]
            } else {
                trackedByRemoteId[item.id]
            }
            BrowserEntry(item, tracked, pinned = item.isFolder && item.id in pinnedIds)
        }
    }
    val files = when (sidebarFilter) {
        SidebarFilter.PINNED_OFFLINE -> trackedFiles.filter { it.isPinned }
        SidebarFilter.PENDING_SYNC -> trackedFiles.filter { it.syncStatus != SyncStatus.SYNCED }
        else -> trackedFiles
    }
    val accountsById = accounts.associateBy { it.id }
    val resolvedAccountLabels = AccountLabels.resolveAll(accounts)
    val query = searchQuery.trim()
    return files
        .map {
            BrowserEntry(
                CloudItem(
                    id = it.remoteFileId,
                    name = it.fileName,
                    mimeType = it.mimeType,
                    isFolder = false,
                    sizeBytes = it.fileSizeBytes,
                    modifiedTimeMillis = if (sidebarFilter == SidebarFilter.RECENT_OPENED) it.recentActivityAt else it.lastOpenedAt,
                    parentId = it.parentRemoteId,
                    pathDisplay = it.remotePathDisplay
                ),
                it,
                true
            )
        }
        .filter { entry ->
            val item = entry.item
            if (!typeFilter.matches(item)) return@filter false
            if (query.isEmpty()) return@filter true
            val tracked = entry.tracked ?: return@filter false
            val folderPath = SourcePathFormatter.normalizeFolderPath(tracked.remotePathDisplay, tracked.fileName)
            val accountEmail = accountsById[tracked.accountId]?.email.orEmpty()
            val customLabel = resolvedAccountLabels[tracked.accountId].orEmpty()
            tracked.fileName.contains(query, ignoreCase = true) ||
                folderPath.contains(query, ignoreCase = true) ||
                customLabel.contains(query, ignoreCase = true) ||
                tracked.provider.displayName.contains(query, ignoreCase = true) ||
                accountEmail.contains(query, ignoreCase = true)
        }
        .let { list ->
            if (sidebarFilter == SidebarFilter.RECENT_OPENED) {
                list.sortedWith(
                    compareByDescending<BrowserEntry> { it.tracked?.isActiveSyncState == true }
                        .thenByDescending { it.tracked?.recentActivityAt ?: it.item.modifiedTimeMillis }
                        .thenBy { it.item.name.lowercase() }
                )
            } else {
                list.sortedWith(compareBy(order.comparator()) { it.item })
            }
        }
}

@Composable
internal fun BrowserFiles(
    state: BrowserUiState,
    onSelectViewMode: (FileViewMode) -> Unit,
    focusedKey: String?,
    keyboardFocusToken: Int = 0,
    onFocusedKeyChange: (String?) -> Unit,
    onLayoutColumnsChanged: (folderColumns: Int, fileColumns: Int) -> Unit = { _, _ -> },
    filter: (FileTypeFilter) -> Unit,
    setOrder: (FileOrder) -> Unit,
    setFolderOrder: (FileOrder) -> Unit,
    group: (Boolean) -> Unit,
    actions: FileActions
) {
    val cloud = state.sidebarFilter == SidebarFilter.CLOUD_FILES
    val offlineFolder = state.sidebarFilter == SidebarFilter.PINNED_OFFLINE
    val isRecentOpened = state.sidebarFilter == SidebarFilter.RECENT_OPENED
    val isLocalBrowse = cloud && state.isLocalStorage
    val isSharedRoot = state.isAtSharedRoot
    val isTrash = state.isTrashScope
    val mixed = cloud && !state.groupFolders
    val selectionMode = state.isSelectionMode
    val accountsById = remember(state.accounts) { state.accounts.associateBy { it.id } }
    val resolvedAccountLabels = remember(state.accounts) { AccountLabels.resolveAll(state.accounts) }
    val cutIds = remember(state.clipboard, state.selectedAccountId) {
        val clip = state.clipboard
        if (clip != null && clip.mode == ClipboardMode.MOVE && clip.sourceAccountId == state.selectedAccountId) {
            clip.itemIds
        } else emptySet()
    }
    val (folders, entries) = remember(
        state.items, state.trackedFiles, state.accounts, state.selectedAccountId, state.sidebarFilter,
        state.searchQuery, state.typeFilter, state.order, state.folderOrder, state.pinnedFolders, mixed
    ) {
        val sorted = state.browserEntries().distinctBy { it.key }
        if (mixed) emptyList<BrowserEntry>() to sorted else sorted.partition { it.item.isFolder }
    }
    var expanded by rememberSaveable(state.selectedAccountId, state.currentFolderId, state.sidebarFilter, state.browseScope) { mutableStateOf(false) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val density = LocalDensity.current
    var rawColumnWidths by remember(context) { mutableStateOf(BrowserLayoutPrefs.loadDetailsColumns(context)) }
    var dragStartWidths by remember { mutableStateOf(rawColumnWidths) }
    val dragController = LocalFileDragDropController.current
    val canDragItems = cloud && !isSharedRoot && !isTrash && !state.transferState.isRunning && state.selectedAccount != null
    val latestState by rememberUpdatedState(state)
    val latestCanDragItems by rememberUpdatedState(canDragItems)
    val buildDragPayload = remember<(BrowserEntry, Boolean) -> FileDragPayload?> {
        { entry, isMouseDrag ->
            val current = latestState
            val account = current.selectedAccount
            if (!latestCanDragItems || entry.shortcut || account == null) {
                null
            } else {
                val itemsToDrag = if (current.isSelectionMode && entry.item.id in current.selectedItemIds) {
                    current.selectedItems
                } else {
                    listOf(entry.item)
                }
                if (itemsToDrag.isEmpty()) null else FileDragPayload(
                    sourceAccountId = account.id,
                    sourceProvider = account.provider,
                    sourceFolderId = current.currentFolderId,
                    sourceIsDirectFolderListing = current.searchQuery.isBlank(),
                    items = itemsToDrag,
                    isMouseDrag = isMouseDrag
                )
            }
        }
    }
    DisposableEffect(dragController) {
        onDispose {
            dragController?.listViewportBounds = null
        }
    }
    LaunchedEffect(dragController?.isDragging) {
        if (dragController?.isDragging == true) {
            val edgePx = with(density) { 68.dp.toPx() }
            val maxSpeedPx = with(density) { 18.dp.toPx() }
            while (dragController.isDragging) {
                val viewport = dragController.listViewportBounds
                val pointer = dragController.pointerInRoot
                if (viewport != null && pointer != Offset.Unspecified && pointer.x in viewport.left..viewport.right) {
                    val delta = when {
                        pointer.y in viewport.top..(viewport.top + edgePx) -> {
                            val factor = 1f - ((pointer.y - viewport.top) / edgePx).coerceIn(0f, 1f)
                            -maxSpeedPx * (0.35f + 0.65f * factor)
                        }
                        pointer.y in (viewport.bottom - edgePx)..viewport.bottom -> {
                            val factor = 1f - ((viewport.bottom - pointer.y) / edgePx).coerceIn(0f, 1f)
                            maxSpeedPx * (0.35f + 0.65f * factor)
                        }
                        else -> 0f
                    }
                    if (delta != 0f) {
                        list.scrollBy(delta)
                    }
                }
                delay(16L)
            }
        }
    }
    val sort: (FileSortField) -> Unit = { setOrder(state.order.select(it)) }
    LaunchedEffect(
        state.selectedAccountId, state.currentFolderId, state.sidebarFilter, state.browseScope,
        state.typeFilter, mixed, state.folderOrder, state.order, state.searchResults, state.isLoading
    ) {
        // Loading temporarily leaves only the options header, which LazyColumn otherwise
        // keeps at the top even when folder rows have just been inserted before it.
        if (!state.isLoading) list.scrollToItem(0)
    }
    // Preview the intermediate steps locally. Persist just the final step on release.
    var preview by remember { mutableStateOf<FileViewMode?>(null) }
    var committed by remember(state.viewMode) { mutableStateOf(state.viewMode) }
    val mode = preview ?: committed
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        val columns = (width.value / mode.folderCellDp).toInt().coerceIn(
            if (mode == FileViewMode.GRID_LARGE || mode == FileViewMode.GRID_EXTRA_LARGE) 1 else 2, 10
        )
        val folderWidth = (width / columns * .63f).coerceIn(64.dp, mode.folderWidthDp.dp)
        val details = mode == FileViewMode.DETAILS && width >= 670.dp
        val wide = width >= 950.dp
        val fixedOverheadDp = 8f + (if (selectionMode) 44f else 0f) + (if (!isLocalBrowse && !isTrash) 40f else 0f) + 48f
        val columnWidths = remember(rawColumnWidths, width, wide, fixedOverheadDp) {
            rawColumnWidths.clampedToFit(width.value, wide, fixedOverheadDp)
        }
        val latestColumnWidths by rememberUpdatedState(columnWidths)
        val perRow = when {
            mode.isGrid -> columns
            mode == FileViewMode.TILES -> (width.value / 350).toInt().coerceAtLeast(1)
            else -> 1
        }
        LaunchedEffect(columns, perRow) {
            onLayoutColumnsChanged(columns, perRow)
        }
        val folderRows = remember(folders, columns, expanded) {
            (if (expanded) folders else folders.take(columns)).chunked(columns)
        }
        val rows = remember(entries, perRow) { entries.chunked(perRow) }
        val hasOneDriveTrashNotice = isTrash && state.selectedAccount?.provider == CloudProviderType.ONEDRIVE
        // A row key is its first entry. Remap that entry when reflow changes row boundaries.
        val anchor = remember { BrowserZoomAnchor(mode) }
        SideEffect {
            if (anchor.mode != mode) {
                val key = anchor.reflow(mode, list.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String)
                val entryKey = key?.substringAfter('-')
                val folderHeader = if (hasOneDriveTrashNotice) 1 else 0
                val options = folderHeader + if (folders.isEmpty()) 0 else
                    2 + folderRows.size + (if (folders.size > columns) 1 else 0)
                val rowIndex = when {
                    key == null -> null
                    key.startsWith("dir-") -> folders.indexOfFirst { it.key == entryKey }
                        .takeIf { it >= 0 }?.let { folderHeader + 1 + it / columns }
                    key.startsWith("file-") -> entries.indexOfFirst { it.key == entryKey }
                        .takeIf { it >= 0 }?.let { options + (if (details) 2 else 1) + it / perRow }
                    key == "head" -> options + 1
                    else -> null
                }
                if (rowIndex != null) list.requestScrollToItem(rowIndex)
            }
            if (preview == null) anchor.release()
        }
        LaunchedEffect(keyboardFocusToken, expanded) {
            if (keyboardFocusToken <= 0) return@LaunchedEffect
            val targetKey = focusedKey ?: return@LaunchedEffect
            // If focused folder is hidden behind collapsed folders, expand folders so it is visible.
            if (!expanded && folders.size > columns &&
                folders.drop(columns).any { it.key == targetKey }
            ) {
                expanded = true
                return@LaunchedEffect
            }
            var targetLazyKey: String? = null
            var targetLazyIndex = -1
            var offset = if (hasOneDriveTrashNotice) 1 else 0
            if (folders.isNotEmpty()) {
                offset += 1 // "folders" header
                val dirRowIdx = folderRows.indexOfFirst { row -> row.any { it.key == targetKey } }
                if (dirRowIdx >= 0) {
                    targetLazyKey = "dir-" + folderRows[dirRowIdx].first().key
                    targetLazyIndex = offset + dirRowIdx
                }
                offset += folderRows.size
                if (folders.size > columns) offset += 1 // "expand-folders"
                offset += 1 // "separator"
            }
            if (targetLazyIndex < 0) {
                offset += 1 // "options" header
                if (entries.isEmpty() && !state.isLoading && state.errorMessage == null) offset += 1 // "empty"
                if (details && entries.isNotEmpty()) offset += 1 // "head"
                val fileRowIdx = rows.indexOfFirst { row -> row.any { it.key == targetKey } }
                if (fileRowIdx >= 0) {
                    targetLazyKey = "file-" + rows[fileRowIdx].first().key
                    targetLazyIndex = offset + fileRowIdx
                }
            }
            if (targetLazyIndex >= 0 && targetLazyKey != null) {
                val visible = list.layoutInfo.visibleItemsInfo
                val alreadyFullyVisible = visible.any { info ->
                    info.key == targetLazyKey &&
                        info.offset >= list.layoutInfo.viewportStartOffset &&
                        (info.offset + info.size) <= list.layoutInfo.viewportEndOffset
                }
                if (!alreadyFullyVisible) {
                    list.animateScrollToItem(targetLazyIndex)
                }
            }
        }
        val bottomPadding = if (state.clipboard != null || state.incomingShare != null) 110.dp else 28.dp
        LazyColumn(
            state = list,
            modifier = Modifier
                .fillMaxSize()
                .browserPinch(mode, dragController, preview = { preview = it }) {
                    committed = it
                    onSelectViewMode(it)
                }
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) {
                        dragController?.listViewportBounds = coords.boundsInRoot()
                    }
                },
            contentPadding = PaddingValues(bottom = bottomPadding)
        ) {
            if (isTrash && state.selectedAccount?.provider == CloudProviderType.ONEDRIVE) {
                item("onedrive-trash-notice") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = c.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, c.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Outlined.Info, null, tint = c.primary, modifier = Modifier.size(20.dp))
                            Text(
                                text = stringResource(R.string.trash_onedrive_note),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.onSurfaceVariant
                            )
                            TextButton(
                                onClick = { actions.openExternalUrl(OneDriveTrashStore.ONEDRIVE_WEB_RECYCLE_BIN_URL) }
                            ) {
                                Text(stringResource(R.string.trash_open_onedrive_web))
                            }
                        }
                    }
                }
            }
            if (folders.isNotEmpty()) {
                item("folders") {
                    SectionTitle(stringResource(R.string.folders), folders.size) {
                        OrderButton(state, folders = true, compact = width < 580.dp, setFolderOrder)
                        GroupSelector(state.groupFolders, group, width)
                    }
                }
                items(folderRows, key = { "dir-" + it.first().key }, contentType = { "folder-row" }) { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val folderSortField = state.folderOrder.rules.first().field
                        row.forEach { entry ->
                            val isSelected = selectionMode && entry.item.id in state.selectedItemIds
                            val isFocused = focusedKey == entry.key
                            val isCut = entry.item.id in cutIds
                            val canSelect = cloud && !entry.shortcut
                            val accountId = state.selectedAccountId
                            val folderDropTarget = remember(canDragItems, accountId, entry.item, state.breadcrumbs) {
                                if (canDragItems && accountId != null) {
                                    FileDropTarget.FolderItem(
                                        folder = entry.item,
                                        accountId = accountId,
                                        breadcrumbs = state.breadcrumbs + Breadcrumb(entry.item.id, entry.item.name)
                                    )
                                } else null
                            }
                            val isDropHovered = folderDropTarget != null && dragController?.isTargetHovered(folderDropTarget.id) == true
                            val isBeingDragged = dragController?.isItemBeingDragged(entry.item.id) == true
                            val isArmed = dragController?.armedItemKey == entry.key
                            val folderItemAccount = entry.item.accountId?.let { accountsById[it] } ?: state.selectedAccount
                            val folderAccountPrefix = if (state.searchResults && state.resultsScope == SearchScope.ALL_ACCOUNTS && folderItemAccount != null) {
                                if (folderItemAccount.provider.isCloud) {
                                    resolvedAccountLabels[folderItemAccount.id] ?: folderItemAccount.provider.displayName
                                } else {
                                    folderItemAccount.provider.localizedDisplayName()
                                }
                            } else null
                            FolderCard(
                                entry = entry,
                                folderWidth = folderWidth,
                                folderSortField = folderSortField,
                                parentLabel = if (state.searchResults) entry.item.searchParent(folderAccountPrefix) else null,
                                isLocal = folderItemAccount?.provider == CloudProviderType.LOCAL_STORAGE,
                                isSharedRoot = isSharedRoot,
                                isTrash = isTrash,
                                focused = isFocused,
                                selected = isSelected,
                                selectionMode = selectionMode,
                                canSelect = canSelect,
                                isCut = isCut,
                                dragEnabled = canDragItems && !entry.shortcut,
                                dropTarget = folderDropTarget,
                                isDropHovered = isDropHovered,
                                isBeingDragged = isBeingDragged,
                                isArmed = isArmed,
                                onBuildDragPayload = buildDragPayload,
                                onFocusedKeyChange = onFocusedKeyChange,
                                actions = actions,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (columns > row.size) Spacer(Modifier.weight((columns - row.size).toFloat()))
                    }
                }
                if (folders.size > columns) item("expand-folders") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        FilledTonalButton(
                            onClick = {
                                expanded = !expanded
                                if (!expanded) scope.launch { list.scrollToItem(0) }
                            },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = c.primary.copy(alpha = .09f), contentColor = c.primary
                            ),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
                        ) {
                            Text(if (expanded) stringResource(R.string.show_less) else stringResource(R.string.show_folders, folders.size),
                                style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.width(6.dp))
                            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                        }
                    }
                }
                item("separator") { HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 14.dp)) }
            }
            item("options") {
                val section = when {
                    (cloud || offlineFolder) && width < 580.dp && state.typeFilter != FileTypeFilter.ALL -> stringResource(state.typeFilter.label)
                    mixed -> stringResource(R.string.items)
                    else -> stringResource(R.string.files)
                }
                SectionTitle(section, entries.size) {
                    if (cloud || offlineFolder) TypeMenu(state.typeFilter, filter, width < 580.dp, showGoogleDocs = cloud && !isLocalBrowse)
                    if (!isRecentOpened) OrderButton(state, folders = false, compact = width < 740.dp, setOrder)
                    if (cloud && folders.isEmpty()) GroupSelector(state.groupFolders, group, width)
                }
            }
            if (entries.isEmpty() && !state.isLoading && state.errorMessage == null) {
                item("empty") {
                    val message = when {
                        !cloud && state.searchQuery.isNotBlank() -> stringResource(R.string.no_results)
                        !cloud && state.typeFilter != FileTypeFilter.ALL -> stringResource(R.string.no_type)
                        !cloud -> when (state.sidebarFilter) {
                            SidebarFilter.PENDING_SYNC -> stringResource(R.string.all_synced)
                            SidebarFilter.PINNED_OFFLINE -> stringResource(R.string.pin_hint)
                            else -> stringResource(R.string.recent_hint)
                        }
                        state.typeFilter != FileTypeFilter.ALL -> stringResource(R.string.no_type)
                        folders.isNotEmpty() -> stringResource(R.string.no_files)
                        state.searchQuery.isNotBlank() -> stringResource(R.string.no_results)
                        isTrash -> stringResource(R.string.empty_trash)
                        isSharedRoot -> stringResource(R.string.empty_shared_with_me)
                        else -> stringResource(R.string.empty_folder)
                    }
                    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            when {
                                isTrash -> Icons.Outlined.DeleteOutline
                                offlineFolder -> Icons.Outlined.StarOutline
                                isSharedRoot -> Icons.Outlined.PeopleOutline
                                isLocalBrowse -> Icons.Outlined.FolderOpen
                                else -> Icons.Outlined.CloudQueue
                            },
                            null, Modifier.size(54.dp), if (offlineFolder) starColor else c.primary
                        )
                        Text(message, Modifier.padding(top = 12.dp), color = c.onSurfaceVariant, textAlign = TextAlign.Center)
                        if ((cloud || offlineFolder) && state.typeFilter != FileTypeFilter.ALL) {
                            TextButton({ filter(FileTypeFilter.ALL) }) { Text(stringResource(R.string.show_all)) }
                        }
                    }
                }
            }
            if (details && entries.isNotEmpty()) item("head") {
                val saveColumns = { BrowserLayoutPrefs.saveDetailsColumns(context, rawColumnWidths) }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (selectionMode) Spacer(Modifier.width(44.dp))
                    SortHeader(FileSortField.NAME, state, sort, Modifier.weight(1f).padding(end = 6.dp))
                    Box(Modifier.width(columnWidths.modifiedDp.dp), contentAlignment = Alignment.CenterStart) {
                        SortHeader(FileSortField.MODIFIED, state, sort, Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp))
                        ColumnResizeHandle(
                            modifier = Modifier.align(Alignment.CenterStart),
                            onDragStart = { dragStartWidths = latestColumnWidths },
                            onDragDeltaDp = { dx ->
                                rawColumnWidths = dragStartWidths.resizeNameModified(dx, width.value, wide, fixedOverheadDp)
                            },
                            onDragEnd = saveColumns,
                            onDoubleTapReset = {
                                rawColumnWidths = rawColumnWidths.copy(modifiedDp = DetailsColumnWidths.DEFAULT_MODIFIED_DP)
                                saveColumns()
                            }
                        )
                    }
                    if (wide) {
                        Box(Modifier.width(columnWidths.typeDp.dp), contentAlignment = Alignment.CenterStart) {
                            SortHeader(FileSortField.TYPE, state, sort, Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp))
                            ColumnResizeHandle(
                                modifier = Modifier.align(Alignment.CenterStart),
                                onDragStart = { dragStartWidths = latestColumnWidths },
                                onDragDeltaDp = { dx ->
                                    rawColumnWidths = dragStartWidths.resizeModifiedNext(dx, wide = true)
                                },
                                onDragEnd = saveColumns,
                                onDoubleTapReset = {
                                    rawColumnWidths = rawColumnWidths.copy(
                                        modifiedDp = DetailsColumnWidths.DEFAULT_MODIFIED_DP,
                                        typeDp = DetailsColumnWidths.DEFAULT_TYPE_DP
                                    )
                                    saveColumns()
                                }
                            )
                        }
                    }
                    Box(Modifier.width(columnWidths.sizeDp.dp), contentAlignment = Alignment.CenterStart) {
                        SortHeader(FileSortField.SIZE, state, sort, Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp))
                        ColumnResizeHandle(
                            modifier = Modifier.align(Alignment.CenterStart),
                            onDragStart = { dragStartWidths = latestColumnWidths },
                            onDragDeltaDp = { dx ->
                                rawColumnWidths = if (wide) {
                                    dragStartWidths.resizeTypeSize(dx)
                                } else {
                                    dragStartWidths.resizeModifiedNext(dx, wide = false)
                                }
                            },
                            onDragEnd = saveColumns,
                            onDoubleTapReset = {
                                rawColumnWidths = rawColumnWidths.copy(
                                    sizeDp = DetailsColumnWidths.DEFAULT_SIZE_DP,
                                    typeDp = if (wide) DetailsColumnWidths.DEFAULT_TYPE_DP else rawColumnWidths.typeDp
                                )
                                saveColumns()
                            }
                        )
                    }
                    Box(Modifier.width(columnWidths.statusDp.dp), contentAlignment = Alignment.CenterStart) {
                        Text(
                            stringResource(R.string.status),
                            Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp),
                            c.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        ColumnResizeHandle(
                            modifier = Modifier.align(Alignment.CenterStart),
                            onDragStart = { dragStartWidths = latestColumnWidths },
                            onDragDeltaDp = { dx ->
                                rawColumnWidths = dragStartWidths.resizeSizeStatus(dx)
                            },
                            onDragEnd = saveColumns,
                            onDoubleTapReset = {
                                rawColumnWidths = rawColumnWidths.copy(
                                    sizeDp = DetailsColumnWidths.DEFAULT_SIZE_DP,
                                    statusDp = DetailsColumnWidths.DEFAULT_STATUS_DP
                                )
                                saveColumns()
                            }
                        )
                    }
                    if (!isLocalBrowse && !isTrash) Spacer(Modifier.width(40.dp))
                    Spacer(Modifier.width(48.dp))
                }
                HorizontalDivider()
            }
            items(rows, key = { "file-" + it.first().key }, contentType = { mode }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { entry ->
                        val isSelected = selectionMode && entry.item.id in state.selectedItemIds
                        val isFocused = focusedKey == entry.key
                        val isCut = entry.item.id in cutIds
                        val canSelect = cloud && !entry.shortcut
                        val accountId = state.selectedAccountId
                        val folderDropTarget = remember(canDragItems, accountId, entry.item, entry.shortcut, state.breadcrumbs) {
                            if (canDragItems && entry.item.isFolder && !entry.shortcut && accountId != null) {
                                FileDropTarget.FolderItem(
                                    folder = entry.item,
                                    accountId = accountId,
                                    breadcrumbs = state.breadcrumbs + Breadcrumb(entry.item.id, entry.item.name)
                                )
                            } else null
                        }
                        val isDropHovered = folderDropTarget != null && dragController?.isTargetHovered(folderDropTarget.id) == true
                        val isBeingDragged = dragController?.isItemBeingDragged(entry.item.id) == true
                        val isArmed = dragController?.armedItemKey == entry.key
                        Box(Modifier.weight(1f)) {
                            val itemAccount = entry.item.accountId?.let { accountsById[it] } ?: state.selectedAccount
                            val isLocalEntry = if (entry.shortcut) false else (itemAccount?.provider == CloudProviderType.LOCAL_STORAGE)
                            val entryAccountId = entry.tracked?.accountId ?: entry.item.accountId ?: state.selectedAccountId
                            val entryProvider = entry.tracked?.provider ?: itemAccount?.provider
                            val itemAccountPrefix = if (state.searchResults && state.resultsScope == SearchScope.ALL_ACCOUNTS && itemAccount != null) {
                                if (itemAccount.provider.isCloud) {
                                    resolvedAccountLabels[itemAccount.id] ?: itemAccount.provider.displayName
                                } else {
                                    itemAccount.provider.localizedDisplayName()
                                }
                            } else null
                            val sourceLocation = if (entry.shortcut && entry.tracked != null) {
                                formatTrackedSourceLocation(entry.tracked, accountsById, resolvedAccountLabels)
                            } else if (state.searchResults) entry.item.searchParent(itemAccountPrefix) else null
                            if (mode.isGrid) {
                                GridFile(
                                    mode = mode,
                                    entry = entry,
                                    accountId = entryAccountId,
                                    provider = entryProvider,
                                    sourceLocation = sourceLocation,
                                    isLocal = isLocalEntry,
                                    isSharedRoot = isSharedRoot,
                                    isTrash = isTrash,
                                    focused = isFocused,
                                    selected = isSelected,
                                    selectionMode = selectionMode,
                                    canSelect = canSelect,
                                    isCut = isCut,
                                    dragEnabled = canDragItems && !entry.shortcut,
                                    dropTarget = folderDropTarget,
                                    isDropHovered = isDropHovered,
                                    isBeingDragged = isBeingDragged,
                                    isArmed = isArmed,
                                    onBuildDragPayload = buildDragPayload,
                                    onFocusedKeyChange = onFocusedKeyChange,
                                    actions = actions
                                )
                            } else {
                                FileRow(
                                    entry = entry,
                                    accountId = entryAccountId,
                                    provider = entryProvider,
                                    sourceLocation = sourceLocation,
                                    isLocal = isLocalEntry,
                                    isSharedRoot = isSharedRoot,
                                    isTrash = isTrash,
                                    focused = isFocused,
                                    selected = isSelected,
                                    selectionMode = selectionMode,
                                    canSelect = canSelect,
                                    isCut = isCut,
                                    dragEnabled = canDragItems && !entry.shortcut,
                                    dropTarget = folderDropTarget,
                                    isDropHovered = isDropHovered,
                                    isBeingDragged = isBeingDragged,
                                    isArmed = isArmed,
                                    onBuildDragPayload = buildDragPayload,
                                    onFocusedKeyChange = onFocusedKeyChange,
                                    actions = actions,
                                    details = details,
                                    wide = wide,
                                    mode = mode,
                                    width = width,
                                    columnWidths = columnWidths
                                )
                            }
                        }
                    }
                    repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                }
                if (mode == FileViewMode.LIST || mode == FileViewMode.DETAILS) HorizontalDivider()
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = preview != null,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut()
        ) {
            Text(
                stringResource(mode.label),
                modifier = Modifier.background(c.inverseSurface, CircleShape)
                    .padding(horizontal = 18.dp, vertical = 9.dp),
                color = c.inverseOnSurface,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun SelectionBadge(
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Checkbox(
        checked = checked,
        onCheckedChange = { onToggle() },
        modifier = modifier.size(32.dp)
    )
}

@Composable
private fun SectionTitle(title: String, count: Int, tools: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$count", Modifier.padding(start = 9.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        tools()
    }
}

@Composable
private fun GroupSelector(grouped: Boolean, group: (Boolean) -> Unit, width: Dp) {
    @Composable fun label(value: Boolean) = if (value) stringResource(R.string.grouped) else stringResource(R.string.mixed)
    if (width >= 580.dp) {
        Segments(listOf(true, false), grouped, group, Modifier.padding(start = 10.dp).width(184.dp)) {
            Text(label(it), style = MaterialTheme.typography.labelMedium)
        }
    } else {
        var open by remember { mutableStateOf(false) }
        Box {
            IconButton({ open = true }) {
                Icon(if (grouped) Icons.Outlined.ViewAgenda else Icons.AutoMirrored.Outlined.ViewList,
                    stringResource(R.string.group_label, label(grouped)), tint = MaterialTheme.colorScheme.primary)
            }
            DropdownMenu(open, { open = false }) {
                listOf(true, false).forEach { value ->
                    DropdownMenuItem({ Text(label(value)) }, { open = false; group(value) },
                        trailingIcon = { if (value == grouped) Icon(Icons.Outlined.Check, null) })
                }
            }
        }
    }
}

@Composable
private fun TypeMenu(
    selected: FileTypeFilter,
    filter: (FileTypeFilter) -> Unit,
    compact: Boolean,
    showGoogleDocs: Boolean = true
) {
    var open by remember { mutableStateOf(false) }
    val options = if (showGoogleDocs) FileTypeFilter.entries else FileTypeFilter.entries.filterNot { it == FileTypeFilter.GOOGLE_DOCS }
    Box {
        TextButton({ open = true }, contentPadding = PaddingValues(horizontal = 5.dp)) {
            Icon(if (selected == FileTypeFilter.ALL) Icons.Outlined.Tune else Icons.Outlined.FilterAlt,
                stringResource(R.string.filter_label, stringResource(selected.label)), Modifier.size(20.dp))
            if (!compact) Text(" ${if (selected == FileTypeFilter.ALL) stringResource(R.string.filter) else stringResource(selected.label)}")
            if (!compact) Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { type ->
                DropdownMenuItem({ Text(stringResource(type.label)) }, { open = false; filter(type) },
                    trailingIcon = { if (type == selected) Icon(Icons.Outlined.Check, null) })
            }
        }
    }
}

@Composable
private fun SortHeader(field: FileSortField, state: BrowserUiState, sort: (FileSortField) -> Unit, modifier: Modifier) {
    val isRecentOpened = state.sidebarFilter == SidebarFilter.RECENT_OPENED
    val displayOrder = if (isRecentOpened) FileOrder(FileSortField.MODIFIED, ascending = false) else state.order
    Row(
        modifier
            .heightIn(min = 48.dp)
            .then(if (isRecentOpened) Modifier else Modifier.clickable { sort(field) }),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            field.heading(state),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        OrderIndicator(displayOrder, field)
    }
}

private fun CloudItem.searchParent(accountPrefix: String? = null): String {
    val rawParent = pathDisplay.substringBeforeLast('/', "").trim()
    val cleanParent = rawParent.trim('/')
    return when {
        !accountPrefix.isNullOrBlank() && cleanParent.isNotEmpty() -> "$accountPrefix/$cleanParent"
        !accountPrefix.isNullOrBlank() -> accountPrefix
        cleanParent.isNotEmpty() -> "/$cleanParent"
        else -> "/"
    }
}

private fun BrowserEntry.openWith(actions: FileActions) {
    if (shortcut) actions.openTracked(tracked!!) else actions.open(item)
}

private val BrowserEntry.sizeLabel: String @Composable get() = when {
    item.isGoogleNativeDoc -> stringResource(R.string.in_cloud)
    item.sizeBytes > 0 -> FileUtils.formatBytes(item.sizeBytes)
    else -> "—"
}

@Composable
private fun formatTrackedSourceLocation(
    tracked: TrackedFileEntity,
    accountsById: Map<String, AccountEntity>,
    resolvedAccountLabels: Map<String, String>
): String {
    val account = accountsById[tracked.accountId]
    val providerLabel = when {
        account != null && account.provider.isCloud ->
            resolvedAccountLabels[account.id] ?: tracked.provider.localizedDisplayName()
        else -> tracked.provider.localizedDisplayName()
    }
    val rootLabel = stringResource(R.string.my_files)
    return remember(tracked.localKey, providerLabel, tracked.remotePathDisplay, tracked.fileName, rootLabel) {
        SourcePathFormatter.formatSourceLocation(
            providerLabel = providerLabel,
            accountEmail = account?.email,
            includeAccountEmail = false,
            rawPathDisplay = tracked.remotePathDisplay,
            fileName = tracked.fileName,
            rootLabel = rootLabel
        )
    }
}

@Composable
private fun FolderCard(
    entry: BrowserEntry,
    folderWidth: Dp,
    folderSortField: FileSortField,
    parentLabel: String?,
    isLocal: Boolean,
    isSharedRoot: Boolean,
    isTrash: Boolean,
    focused: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    canSelect: Boolean,
    isCut: Boolean,
    dragEnabled: Boolean,
    dropTarget: FileDropTarget?,
    isDropHovered: Boolean,
    isBeingDragged: Boolean,
    isArmed: Boolean,
    onBuildDragPayload: (BrowserEntry, Boolean) -> FileDragPayload?,
    onFocusedKeyChange: (String?) -> Unit,
    actions: FileActions,
    modifier: Modifier = Modifier
) {
    val c = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val doubleTapTimeoutMs = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val highlighted = if (selectionMode) selected else focused
    val folderScale = when {
        isDropHovered -> 1.04f
        isArmed -> 1.02f
        else -> 1f
    }
    val shape = CardShape16
    var contextMenuOpen by remember(entry.key) { mutableStateOf(false) }
    var contextMenuOffset by remember(entry.key) { mutableStateOf(DpOffset.Zero) }
    val boxHeightRef = remember(entry.key) { IntRef() }
    val tapTracker = remember(entry.key) { TapTracker() }
    val onFocus = remember(entry.key, onFocusedKeyChange) { { onFocusedKeyChange(entry.key) } }
    val onToggleSelect = remember(entry.key, entry.item, onFocusedKeyChange, actions) {
        {
            onFocusedKeyChange(entry.key)
            actions.toggleSelect(entry.item)
        }
    }
    Box(
        modifier
            .onSizeChanged { boxHeightRef.value = it.height }
            .fileDropTarget(dropTarget, enabled = dropTarget != null)
            .fileDragAndLongPress(
                itemKey = entry.key,
                dragEnabled = dragEnabled,
                canSelect = canSelect,
                isSelected = selected,
                rightClickEnabled = !selectionMode,
                onRightClick = { pos ->
                    onFocus()
                    contextMenuOffset = with(density) {
                        DpOffset(pos.x.toDp(), (pos.y - boxHeightRef.value).toDp())
                    }
                    contextMenuOpen = true
                },
                onPointerDown = tapTracker::down,
                onLongSelect = if (canSelect) onToggleSelect else null,
                onModifierSelect = if (canSelect) { ctrl, shift -> actions.modifierSelect(entry.item, ctrl, shift) } else null,
                buildPayload = { onBuildDragPayload(entry, it) }
            )
            .then(
                if (folderScale != 1f) Modifier.graphicsLayer {
                    scaleX = folderScale
                    scaleY = folderScale
                } else Modifier
            )
            .alpha(if (isBeingDragged) 0.42f else if (isCut) 0.55f else 1f)
            .clip(shape)
            .background(
                when {
                    isDropHovered -> c.primaryContainer.copy(alpha = 0.88f)
                    highlighted || isArmed -> c.primaryContainer.copy(alpha = .68f)
                    else -> Color.Transparent
                }
            )
            .then(
                when {
                    isDropHovered -> Modifier.border(2.dp, c.primary, shape)
                    selectionMode && selected && focused -> Modifier.border(2.dp, c.primary, shape)
                    highlighted || isArmed || focused -> Modifier.border(1.5.dp, c.primary.copy(alpha = .65f), shape)
                    else -> Modifier
                }
            )
            .semantics { this.selected = highlighted }
            .clickable {
                if (selectionMode) {
                    onToggleSelect()
                } else {
                    onFocus()
                    if (tapTracker.shouldOpen(doubleTapTimeoutMs)) entry.openWith(actions)
                }
            }
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            FolderArt(entry.item.name, folderWidth, isVault = entry.item.isVault)
            val nameModifier = Modifier
                .padding(top = 6.dp)
                .clip(NameShape8)
                .padding(horizontal = 6.dp, vertical = 3.dp)
            Text(
                entry.item.name,
                nameModifier,
                color = if (highlighted || isDropHovered || isArmed) c.primary else c.onSurface,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (highlighted || isDropHovered) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (isDropHovered) {
                DropHereBadge(Modifier.padding(top = 4.dp))
            } else {
                val detail = parentLabel ?: when (folderSortField) {
                    FileSortField.MODIFIED -> formatTimestamp(entry.item.modifiedTimeMillis)
                    FileSortField.SIZE -> entry.sizeLabel
                    else -> entry.item.sharedBy?.let { stringResource(R.string.shared_by, it) } ?: ""
                }
                if (detail.isNotEmpty()) Text(
                    detail, color = c.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall, maxLines = if (parentLabel != null) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!selectionMode) {
            Box(Modifier.align(Alignment.TopEnd)) {
                FileMenu(
                    entry = entry,
                    actions = actions,
                    isLocal = isLocal,
                    isSharedRoot = isSharedRoot,
                    isTrash = isTrash,
                    onOpenMenu = onFocus
                )
            }
            if (contextMenuOpen) {
                DropdownMenu(
                    expanded = true,
                    onDismissRequest = { contextMenuOpen = false },
                    offset = contextMenuOffset
                ) {
                    FileMenuContent(
                        entry = entry,
                        actions = actions,
                        isLocal = isLocal,
                        isSharedRoot = isSharedRoot,
                        isTrash = isTrash,
                        onDismiss = { contextMenuOpen = false }
                    )
                }
            }
        }
        if (selectionMode) {
            SelectionBadge(
                checked = selected,
                onToggle = onToggleSelect,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
            )
        } else if (entry.isPinned) {
            Box(Modifier.align(Alignment.TopStart).padding(top = 12.dp, start = 4.dp)) {
                PinMark(stringResource(R.string.pinned))
            }
        }
    }
}

@Composable
private fun FileRow(
    entry: BrowserEntry,
    accountId: String?,
    provider: CloudProviderType?,
    sourceLocation: String?,
    isLocal: Boolean,
    isSharedRoot: Boolean,
    isTrash: Boolean,
    focused: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    canSelect: Boolean,
    isCut: Boolean,
    dragEnabled: Boolean,
    dropTarget: FileDropTarget?,
    isDropHovered: Boolean,
    isBeingDragged: Boolean,
    isArmed: Boolean,
    onBuildDragPayload: (BrowserEntry, Boolean) -> FileDragPayload?,
    onFocusedKeyChange: (String?) -> Unit,
    actions: FileActions,
    details: Boolean,
    wide: Boolean,
    mode: FileViewMode,
    width: Dp,
    columnWidths: DetailsColumnWidths = DetailsColumnWidths()
) {
    val item = entry.item
    val tracked = entry.tracked
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val density = LocalDensity.current
    val doubleTapTimeoutMs = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val date = formatTimestamp(item.modifiedTimeMillis).ifEmpty { "—" }
    val tile = mode == FileViewMode.TILES
    val compact = mode == FileViewMode.LIST
    val thin = tile || width < 510.dp
    val highlighted = if (selectionMode) selected else focused
    val shape = if (tile) CardShape16 else RowShape12
    val containerColor = when {
        isDropHovered -> c.primaryContainer.copy(alpha = 0.88f)
        highlighted || isArmed -> c.primaryContainer.copy(alpha = if (tile) .68f else .55f)
        tile -> c.surfaceVariant
        else -> Color.Transparent
    }
    var contextMenuOpen by remember(entry.key) { mutableStateOf(false) }
    var contextMenuOffset by remember(entry.key) { mutableStateOf(DpOffset.Zero) }
    val boxHeightRef = remember(entry.key) { IntRef() }
    val tapTracker = remember(entry.key) { TapTracker() }
    val onFocus = remember(entry.key, onFocusedKeyChange) { { onFocusedKeyChange(entry.key) } }
    val onToggleSelect = remember(entry.key, item, onFocusedKeyChange, actions) {
        {
            onFocusedKeyChange(entry.key)
            actions.toggleSelect(item)
        }
    }
    val card = Modifier
        .padding(vertical = if (tile) 6.dp else 2.dp)
        .alpha(if (isBeingDragged) 0.42f else if (isCut) 0.55f else 1f)
        .clip(shape)
        .background(containerColor)
        .then(
            when {
                isDropHovered -> Modifier.border(2.dp, c.primary, shape)
                selectionMode && selected && focused -> Modifier.border(2.dp, c.primary, shape)
                highlighted || isArmed || focused -> Modifier.border(1.5.dp, c.primary.copy(alpha = .65f), shape)
                else -> Modifier
            }
        )
        .semantics { this.selected = highlighted }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { boxHeightRef.value = it.height }
            .fileDropTarget(dropTarget, enabled = dropTarget != null)
            .fileDragAndLongPress(
                itemKey = entry.key,
                dragEnabled = dragEnabled,
                canSelect = canSelect,
                isSelected = selected,
                rightClickEnabled = !selectionMode,
                onRightClick = { pos ->
                    onFocus()
                    contextMenuOffset = with(density) {
                        DpOffset(pos.x.toDp(), (pos.y - boxHeightRef.value).toDp())
                    }
                    contextMenuOpen = true
                },
                onPointerDown = tapTracker::down,
                onLongSelect = if (canSelect) onToggleSelect else null,
                onModifierSelect = if (canSelect) { ctrl, shift -> actions.modifierSelect(item, ctrl, shift) } else null,
                buildPayload = { onBuildDragPayload(entry, it) }
            )
    ) {
        Row(
            card.fillMaxWidth().heightIn(min = if (compact) 54.dp else 70.dp).clickable {
                if (selectionMode) {
                    onToggleSelect()
                } else {
                    onFocus()
                    if (tapTracker.shouldOpen(doubleTapTimeoutMs)) entry.openWith(actions)
                }
            }.padding(start = if (tile) 13.dp else 8.dp).padding(vertical = if (compact) 3.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggleSelect() },
                    modifier = Modifier.padding(end = 4.dp)
                )
            }
            if (item.isFolder) FolderArt(item.name, 40.dp * mode.iconScale, isVault = item.isVault)
            else FileVisual(
                item = item,
                tracked = tracked,
                accountId = accountId,
                provider = provider,
                isLocal = isLocal,
                mode = mode
            )
            Column(Modifier.weight(1f).padding(horizontal = if (thin) 8.dp else 15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val nameModifier = Modifier
                        .weight(1f, fill = false)
                        .clip(NameShape8)
                        .padding(horizontal = 4.dp, vertical = 3.dp)
                    Text(
                        item.name,
                        nameModifier,
                        color = if (highlighted || isDropHovered || isArmed) c.primary else c.onSurface,
                        style = if (compact) t.bodyMedium else t.bodyLarge,
                        fontWeight = if (highlighted || isDropHovered) FontWeight.SemiBold else FontWeight.Medium,
                        minLines = if (tile) 2 else 1,
                        maxLines = if (compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isDropHovered) {
                        DropHereBadge(Modifier.padding(start = 6.dp))
                    }
                    if (entry.isPinned && item.isFolder) {
                        PinMark(stringResource(R.string.pinned))
                    }
                }
                if (!sourceLocation.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.padding(top = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = c.onSurfaceVariant
                        )
                        Text(
                            text = sourceLocation,
                            style = t.labelSmall,
                            color = c.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (!entry.shortcut && !item.sharedBy.isNullOrBlank()) {
                    Text(
                        stringResource(R.string.shared_by, item.sharedBy),
                        style = t.labelSmall,
                        color = c.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!details) Text("$date  ·  ${entry.summaryLabel}", style = t.labelSmall, color = c.onSurfaceVariant, maxLines = 1)
                if (tracked?.lastError != null &&
                    (tracked.syncStatus == SyncStatus.ERROR ||
                        tracked.syncStatus == SyncStatus.CONFLICT ||
                        tracked.syncStatus == SyncStatus.PENDING_UPLOAD)
                ) {
                    val errorTint = when (tracked.syncStatus) {
                        SyncStatus.ERROR -> c.error
                        SyncStatus.CONFLICT -> warningColor
                        else -> c.onSurfaceVariant
                    }
                    Text(tracked.lastError, color = errorTint, style = t.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (thin) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Status(entry, isLocal, isTrash, actions)
                        if (!selectionMode && entry.canStar(isLocal, isTrash)) {
                            StarToggleButton(
                                starred = tracked?.isPinned == true,
                                onClick = {
                                    onFocus()
                                    if (entry.shortcut) actions.pinTracked(tracked!!) else actions.pin(item)
                                }
                            )
                        }
                    }
                }
            }
            if (details) {
                Text(
                    date,
                    Modifier.width(columnWidths.modifiedDp.dp).padding(start = 10.dp, end = 6.dp),
                    c.onSurfaceVariant,
                    style = t.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (wide) Text(
                    when {
                        item.isFolder -> stringResource(R.string.folder)
                        item.extension.isEmpty() && !item.isGoogleNativeDoc -> stringResource(R.string.file)
                        else -> resolveFileTypeLabel(item.extension, item.mimeType, false)
                    },
                    Modifier.width(columnWidths.typeDp.dp).padding(start = 10.dp, end = 6.dp),
                    c.onSurfaceVariant,
                    style = t.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    entry.sizeLabel,
                    Modifier.width(columnWidths.sizeDp.dp).padding(start = 10.dp, end = 6.dp),
                    c.onSurfaceVariant,
                    style = t.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!thin) Box(
                Modifier.width(if (details) columnWidths.statusDp.dp else 136.dp)
                    .padding(start = if (details) 10.dp else 0.dp, end = if (details) 6.dp else 0.dp)
            ) { Status(entry, isLocal, isTrash, actions) }
            if (!thin) {
                if (!selectionMode && entry.canStar(isLocal, isTrash)) {
                    StarToggleButton(
                        starred = tracked?.isPinned == true,
                        onClick = {
                            onFocus()
                            if (entry.shortcut) actions.pinTracked(tracked!!) else actions.pin(item)
                        }
                    )
                } else if (!isLocal && !isTrash) {
                    Spacer(Modifier.width(40.dp))
                }
            }
            if (!selectionMode) {
                FileMenu(entry, actions, isLocal = isLocal, isSharedRoot = isSharedRoot, isTrash = isTrash, onOpenMenu = onFocus)
            } else {
                Spacer(Modifier.width(48.dp))
            }
        }
        if (!selectionMode && contextMenuOpen) {
            DropdownMenu(
                expanded = true,
                onDismissRequest = { contextMenuOpen = false },
                offset = contextMenuOffset
            ) {
                FileMenuContent(
                    entry = entry,
                    actions = actions,
                    isLocal = isLocal,
                    isSharedRoot = isSharedRoot,
                    isTrash = isTrash,
                    onDismiss = { contextMenuOpen = false }
                )
            }
        }
    }
}

@Composable
private fun PinMark(description: String = stringResource(R.string.pinned)) {
    Icon(Icons.Outlined.PushPin, description, Modifier.padding(start = 7.dp).size(16.dp).rotate(28f), MaterialTheme.colorScheme.primary)
}

private fun BrowserEntry.canStar(isLocal: Boolean, isTrash: Boolean): Boolean =
    !isLocal && !isTrash && !item.isFolder && !item.isGoogleNativeDoc

@Composable
private fun StarToggleButton(
    starred: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = MaterialTheme.colorScheme
    IconButton(onClick = onClick, modifier = modifier.size(40.dp)) {
        Icon(
            imageVector = if (starred) Icons.Filled.Star else Icons.Outlined.StarOutline,
            contentDescription = stringResource(if (starred) R.string.remove_offline else R.string.make_offline),
            modifier = Modifier.size(21.dp),
            tint = if (starred) starColor else c.onSurfaceVariant.copy(alpha = 0.65f)
        )
    }
}

@Composable
private fun DropHereBadge(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(c.primary)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.DriveFileMove,
            contentDescription = null,
            tint = c.onPrimary,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = stringResource(R.string.drag_drop_here),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = c.onPrimary,
            maxLines = 1
        )
    }
}

@Composable
private fun GridFile(
    mode: FileViewMode,
    entry: BrowserEntry,
    accountId: String?,
    provider: CloudProviderType?,
    sourceLocation: String?,
    isLocal: Boolean,
    isSharedRoot: Boolean,
    isTrash: Boolean,
    focused: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    canSelect: Boolean,
    isCut: Boolean,
    dragEnabled: Boolean,
    dropTarget: FileDropTarget?,
    isDropHovered: Boolean,
    isBeingDragged: Boolean,
    isArmed: Boolean,
    onBuildDragPayload: (BrowserEntry, Boolean) -> FileDragPayload?,
    onFocusedKeyChange: (String?) -> Unit,
    actions: FileActions
) {
    val c = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val doubleTapTimeoutMs = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val highlighted = if (selectionMode) selected else focused
    val cardScale = when {
        isDropHovered -> 1.04f
        isArmed -> 1.02f
        else -> 1f
    }
    val shape = CardShape16
    var contextMenuOpen by remember(entry.key) { mutableStateOf(false) }
    var contextMenuOffset by remember(entry.key) { mutableStateOf(DpOffset.Zero) }
    val boxHeightRef = remember(entry.key) { IntRef() }
    val tapTracker = remember(entry.key) { TapTracker() }
    val onFocus = remember(entry.key, onFocusedKeyChange) { { onFocusedKeyChange(entry.key) } }
    val onToggleSelect = remember(entry.key, entry.item, onFocusedKeyChange, actions) {
        {
            onFocusedKeyChange(entry.key)
            actions.toggleSelect(entry.item)
        }
    }
    Box(
        Modifier
            .padding(vertical = 6.dp)
            .fillMaxWidth()
            .onSizeChanged { boxHeightRef.value = it.height }
            .fileDropTarget(dropTarget, enabled = dropTarget != null)
            .fileDragAndLongPress(
                itemKey = entry.key,
                dragEnabled = dragEnabled,
                canSelect = canSelect,
                isSelected = selected,
                rightClickEnabled = !selectionMode,
                onRightClick = { pos ->
                    onFocus()
                    contextMenuOffset = with(density) {
                        DpOffset(pos.x.toDp(), (pos.y - boxHeightRef.value).toDp())
                    }
                    contextMenuOpen = true
                },
                onPointerDown = tapTracker::down,
                onLongSelect = if (canSelect) onToggleSelect else null,
                onModifierSelect = if (canSelect) { ctrl, shift -> actions.modifierSelect(entry.item, ctrl, shift) } else null,
                buildPayload = { onBuildDragPayload(entry, it) }
            )
            .then(
                if (cardScale != 1f) Modifier.graphicsLayer {
                    scaleX = cardScale
                    scaleY = cardScale
                } else Modifier
            )
            .alpha(if (isBeingDragged) 0.42f else if (isCut) 0.55f else 1f)
            .clip(shape)
            .background(
                when {
                    isDropHovered -> c.primaryContainer.copy(alpha = 0.88f)
                    highlighted || isArmed -> c.primaryContainer.copy(alpha = .68f)
                    else -> c.surfaceVariant.copy(alpha = .66f)
                }
            )
            .then(
                when {
                    isDropHovered -> Modifier.border(2.dp, c.primary, shape)
                    selectionMode && selected && focused -> Modifier.border(2.dp, c.primary, shape)
                    highlighted || isArmed || focused -> Modifier.border(1.5.dp, c.primary.copy(alpha = .65f), shape)
                    else -> Modifier
                }
            )
            .semantics { this.selected = highlighted }
            .clickable {
                if (selectionMode) {
                    onToggleSelect()
                } else {
                    onFocus()
                    if (tapTracker.shouldOpen(doubleTapTimeoutMs)) entry.openWith(actions)
                }
            }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (entry.item.isFolder) FolderArt(entry.item.name, 54.dp * mode.iconScale, isVault = entry.item.isVault)
            else FileVisual(
                item = entry.item,
                tracked = entry.tracked,
                accountId = accountId,
                provider = provider,
                isLocal = isLocal,
                mode = mode
            )
            val nameModifier = Modifier
                .padding(top = 8.dp)
                .clip(NameShape8)
                .padding(horizontal = 6.dp, vertical = 3.dp)
            Text(
                entry.item.name,
                nameModifier,
                color = if (highlighted || isDropHovered || isArmed) c.primary else c.onSurface,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (highlighted || isDropHovered) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (isDropHovered) {
                DropHereBadge(Modifier.padding(top = 4.dp))
            }
            if (!sourceLocation.isNullOrBlank()) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = c.onSurfaceVariant
                    )
                    Text(
                        text = sourceLocation,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!entry.shortcut && !entry.item.sharedBy.isNullOrBlank()) {
                Text(
                    stringResource(R.string.shared_by, entry.item.sharedBy),
                    style = MaterialTheme.typography.labelSmall,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(entry.summaryLabel, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Status(entry, isLocal, isTrash, actions)
                if (!selectionMode && entry.canStar(isLocal, isTrash)) {
                    StarToggleButton(
                        starred = entry.tracked?.isPinned == true,
                        onClick = {
                            onFocus()
                            if (entry.shortcut) actions.pinTracked(entry.tracked!!) else actions.pin(entry.item)
                        }
                    )
                }
            }
        }
        if (!selectionMode) {
            Box(Modifier.align(Alignment.TopEnd)) {
                FileMenu(entry, actions, isLocal = isLocal, isSharedRoot = isSharedRoot, isTrash = isTrash, onOpenMenu = onFocus)
            }
            if (contextMenuOpen) {
                DropdownMenu(
                    expanded = true,
                    onDismissRequest = { contextMenuOpen = false },
                    offset = contextMenuOffset
                ) {
                    FileMenuContent(
                        entry = entry,
                        actions = actions,
                        isLocal = isLocal,
                        isSharedRoot = isSharedRoot,
                        isTrash = isTrash,
                        onDismiss = { contextMenuOpen = false }
                    )
                }
            }
        }
        if (selectionMode) {
            SelectionBadge(
                checked = selected,
                onToggle = onToggleSelect,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
            )
        } else if (entry.isPinned && entry.item.isFolder) {
            Box(Modifier.padding(top = 16.dp)) {
                PinMark(stringResource(R.string.pinned))
            }
        }
    }
}

@Composable
private fun Status(entry: BrowserEntry, isLocal: Boolean, isTrash: Boolean, actions: FileActions) {
    val c = MaterialTheme.colorScheme
    if (isTrash) {
        Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(18.dp), c.onSurfaceVariant)
            Text(stringResource(R.string.trash_bin), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        return
    }
    if (isLocal) {
        Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.TabletAndroid, null, Modifier.size(18.dp), c.onSurfaceVariant)
            Text(stringResource(R.string.on_device), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        return
    }
    val status = entry.tracked?.syncStatus
    val (label, icon, color) = when (status) {
        null -> Triple(stringResource(R.string.in_cloud), Icons.Outlined.CloudQueue, c.onSurfaceVariant)
        SyncStatus.SYNCED -> Triple(stringResource(R.string.synced), Icons.Outlined.CheckCircle, c.onSecondaryContainer)
        SyncStatus.CONFLICT -> Triple(stringResource(R.string.choose_version), Icons.Outlined.WarningAmber, warningColor)
        SyncStatus.ERROR -> Triple(stringResource(R.string.sync_failed), Icons.Outlined.ErrorOutline, c.error)
        SyncStatus.UPLOADING -> Triple(stringResource(R.string.uploading), Icons.Outlined.CloudUpload, c.primary)
        SyncStatus.PENDING_UPLOAD -> Triple(stringResource(R.string.pending_sync), Icons.Outlined.CloudSync, c.primary)
    }
    val modifier = if (status == SyncStatus.CONFLICT) Modifier.clip(CircleShape)
        .background(Color(0x22FF9A00)).clickable { actions.conflict(entry.tracked!!) }.padding(horizontal = 9.dp, vertical = 5.dp)
        else Modifier.padding(vertical = 3.dp)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, Modifier.size(18.dp), color)
        Text(label, style = MaterialTheme.typography.bodySmall, color = if (status == SyncStatus.SYNCED) c.onSurfaceVariant else color)
    }
}

@Composable
private fun FileMenu(
    entry: BrowserEntry,
    actions: FileActions,
    isLocal: Boolean = false,
    isSharedRoot: Boolean = false,
    isTrash: Boolean = false,
    onOpenMenu: (() -> Unit)? = null
) {
    val folder = entry.item.isFolder
    var open by remember(entry.key) { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    Box {
        IconButton({ onOpenMenu?.invoke(); open = true }) {
            Icon(Icons.Outlined.MoreHoriz, stringResource(R.string.more_options), Modifier.size(if (folder) 18.dp else 23.dp),
                c.onSurfaceVariant.copy(alpha = if (folder) .72f else 1f))
        }
        if (open) {
            DropdownMenu(expanded = true, onDismissRequest = { open = false }) {
                FileMenuContent(
                    entry = entry,
                    actions = actions,
                    isLocal = isLocal,
                    isSharedRoot = isSharedRoot,
                    isTrash = isTrash,
                    onDismiss = { open = false }
                )
            }
        }
    }
}

@Composable
private fun FileMenuContent(
    entry: BrowserEntry,
    actions: FileActions,
    isLocal: Boolean,
    isSharedRoot: Boolean,
    isTrash: Boolean,
    onDismiss: () -> Unit
) {
    val folder = entry.item.isFolder
    val c = MaterialTheme.colorScheme
    val file = entry.item
    val tracked = entry.tracked
    @Composable fun action(text: String, icon: ImageVector, danger: Boolean = false, run: () -> Unit) {
        val tint = if (danger) c.error else c.onSurface
        DropdownMenuItem({ Text(text, color = tint) }, { onDismiss(); run() },
            leadingIcon = { Icon(icon, null, tint = tint) })
    }
    if (isTrash) {
        action(stringResource(R.string.trash_restore), Icons.Outlined.RestoreFromTrash) {
            actions.restoreTrash(file)
        }
        action(stringResource(R.string.delete_permanently), Icons.Outlined.DeleteForever, danger = true) {
            actions.deletePermanently(file)
        }
        HorizontalDivider()
        action(stringResource(R.string.copy_path), Icons.Outlined.FolderCopy) { actions.copyPath(entry) }
        action(stringResource(R.string.properties), Icons.Outlined.Info) { actions.properties(entry) }
        return
    }
    if (file.isVault) {
        action(stringResource(R.string.copy_path), Icons.Outlined.FolderCopy) { actions.copyPath(entry) }
        HorizontalDivider()
        action(stringResource(R.string.properties), Icons.Outlined.Info) { actions.properties(entry) }
        return
    }
    if (folder && !entry.shortcut) {
        action(if (entry.pinned) stringResource(R.string.unpin) else stringResource(R.string.pin_folder), Icons.Outlined.PushPin) {
            actions.pinFolder(file)
        }
    }
    if (!folder) {
        when (QuickPreviewHelper.defaultOpenBehavior(file)) {
            DefaultOpenBehavior.GOOGLE_DOCS -> {
                action(stringResource(R.string.open_docs), Icons.AutoMirrored.Outlined.OpenInNew) {
                    entry.openWith(actions)
                }
                action(stringResource(R.string.quick_preview), Icons.Outlined.Visibility) {
                    actions.preview(entry)
                }
            }
            DefaultOpenBehavior.WPS_PC -> {
                action(stringResource(R.string.open_wps), Icons.AutoMirrored.Outlined.OpenInNew) {
                    entry.openWith(actions)
                }
                action(stringResource(R.string.quick_preview), Icons.Outlined.Visibility) {
                    actions.preview(entry)
                }
            }
            DefaultOpenBehavior.QUICK_PREVIEW -> {
                action(stringResource(R.string.quick_preview), Icons.Outlined.Visibility) {
                    actions.preview(entry)
                }
            }
            DefaultOpenBehavior.SYSTEM_APP -> {
                action(stringResource(R.string.open_file), Icons.AutoMirrored.Outlined.OpenInNew) {
                    entry.openWith(actions)
                }
                action(stringResource(R.string.quick_preview), Icons.Outlined.Visibility) {
                    actions.preview(entry)
                }
            }
        }
        if (!file.isGoogleNativeDoc) {
            action(stringResource(R.string.open_with), Icons.Outlined.Apps) {
                if (entry.shortcut) actions.openTrackedWith(tracked!!) else actions.openWith(file)
            }
        }
        if (!isLocal) {
            if (file.isGoogleNativeDoc && !entry.shortcut)
                action(stringResource(R.string.export_wps), Icons.Outlined.SaveAs) { actions.export(file) }
            if (entry.shortcut && tracked != null) {
                action(stringResource(R.string.open_source_folder), Icons.Outlined.FolderOpen) {
                    actions.openSourceFolder(tracked)
                }
            }
            if (!file.isGoogleNativeDoc) {
                val isStarredNow = tracked?.isPinned == true
                DropdownMenuItem(
                    text = { Text(stringResource(if (isStarredNow) R.string.remove_offline else R.string.make_offline)) },
                    onClick = {
                        onDismiss()
                        if (entry.shortcut) actions.pinTracked(tracked!!) else actions.pin(file)
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isStarredNow) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = null,
                            tint = if (isStarredNow) starColor else c.onSurface
                        )
                    }
                )
            }
            if (tracked != null) {
                action(stringResource(R.string.version_history), Icons.Outlined.History) {
                    actions.versionHistory(tracked)
                }
            }
            if (tracked?.syncStatus == SyncStatus.CONFLICT)
                action(stringResource(R.string.choose_version), Icons.Outlined.WarningAmber) { actions.conflict(tracked) }
            else if (tracked != null) action(stringResource(R.string.sync_now), Icons.Outlined.Sync) { actions.sync(tracked) }
        }
    }
    val clearableTracked = if (!folder && !isLocal && tracked != null) {
        val hasLocalCache = remember(tracked.localKey, tracked.localPath, tracked.lastOpenedAt) {
            java.io.File(tracked.localPath).let { it.exists() && it.isFile }
        }
        if (hasLocalCache) tracked else null
    } else null
    if (!entry.shortcut) {
        HorizontalDivider()
        if (!isSharedRoot) {
            action(stringResource(R.string.move), Icons.Outlined.ContentCut) { actions.cut(file) }
        }
        action(stringResource(R.string.copy), Icons.Outlined.ContentCopy) { actions.copy(file) }
        action(stringResource(R.string.copy_path), Icons.Outlined.FolderCopy) { actions.copyPath(entry) }
        if (isLocal) {
            if (!folder) {
                action(stringResource(R.string.share_file), Icons.Outlined.Share) { actions.share(file) }
            }
        } else {
            action(stringResource(R.string.share_link), Icons.Outlined.Link) { actions.share(file) }
        }
        if (!isSharedRoot) {
            action(stringResource(R.string.rename), Icons.Outlined.DriveFileRenameOutline) { actions.rename(file) }
            HorizontalDivider()
            if (clearableTracked != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.clear_cache), color = starColor) },
                    onClick = { onDismiss(); actions.clearCache(clearableTracked) },
                    leadingIcon = { Icon(Icons.Outlined.CleaningServices, null, tint = starColor) }
                )
            }
            action(
                stringResource(if (isLocal) R.string.delete_permanently else R.string.trash),
                Icons.Outlined.DeleteOutline,
                true
            ) { actions.trash(file) }
        } else if (clearableTracked != null) {
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.clear_cache), color = starColor) },
                onClick = { onDismiss(); actions.clearCache(clearableTracked) },
                leadingIcon = { Icon(Icons.Outlined.CleaningServices, null, tint = starColor) }
            )
        }
    } else if (clearableTracked != null) {
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(stringResource(R.string.clear_cache), color = starColor) },
            onClick = { onDismiss(); actions.clearCache(clearableTracked) },
            leadingIcon = { Icon(Icons.Outlined.CleaningServices, null, tint = starColor) }
        )
    }
    HorizontalDivider()
    if (entry.shortcut) {
        action(stringResource(R.string.copy_path), Icons.Outlined.FolderCopy) { actions.copyPath(entry) }
    }
    action(stringResource(R.string.properties), Icons.Outlined.Info) { actions.properties(entry) }
}
