package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.cloud.OneDriveTrashStore
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*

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
        if (clip != null && clip.mode == ClipboardMode.MOVE) {
            clip.items.mapTo(mutableSetOf()) { it.source.id to it.item.id }
        } else emptySet()
    }
    val (folders, entries) = remember(
        state.items, state.trackedFiles, state.accounts, state.selectedAccountId, state.sidebarFilter,
        state.searchQuery, state.searchResults, state.resultsScope, state.typeFilter, state.order, state.folderOrder, state.pinnedFolders, mixed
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
            val account = current.ownerOf(entry.item)
            if (!latestCanDragItems || entry.shortcut || account == null) {
                null
            } else {
                val itemsToDrag = if (current.isSelectionMode && entry.item.selectionKey in current.selectedItemIds) {
                    current.selectedItems
                } else {
                    listOf(entry.item)
                }
                if (itemsToDrag.isEmpty()) null else FileDragPayload(
                    sourceAccountId = account.id,
                    sourceProvider = account.provider,
                    sourceFolderId = current.currentFolderId.takeUnless { current.searchResults },
                    sourceIsDirectFolderListing = !current.searchResults,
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
        val locationWidth = if (details && width >= 1024.dp && (isRecentOpened || offlineFolder || state.searchResults))
            (width * .165f).coerceAtMost(300.dp) else 0.dp
        val fixedOverheadDp = locationWidth.value + 8f + (if (selectionMode) 44f else 0f) + (if (!isLocalBrowse && !isTrash) 40f else 0f) + 48f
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
        val blank = entries.isEmpty() && folders.isEmpty()
        val loading = blank && state.isLoading && state.errorMessage == null
        val filtered = state.typeFilter != FileTypeFilter.ALL
        val searching = state.searchResults || state.searchQuery.isNotBlank()
        val emptyPage = blank && !filtered && !loading && state.errorMessage == null
        LazyColumn(
            state = list,
            modifier = Modifier
                .fillMaxSize()
                .revealOnChange(mixed to committed)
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
                        OrderButton(state, folders = true, compact = width < 640.dp, setFolderOrder)
                        GroupSelector(state.groupFolders, group, width)
                    }
                }
                items(folderRows, key = { "dir-" + it.first().key }, contentType = { "folder-row" }) { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val folderSortField = state.folderOrder.rules.first().field
                        row.forEach { entry ->
                            val isSelected = selectionMode && entry.item.selectionKey in state.selectedItemIds
                            val isFocused = focusedKey == entry.key
                            val isCut = ((entry.item.accountId ?: state.selectedAccountId) to entry.item.id) in cutIds
                            val canSelect = cloud && !entry.shortcut
                            val accountId = entry.item.accountId ?: state.selectedAccountId
                            val folderDropTarget = remember(canDragItems, accountId, entry.item, state.breadcrumbs) {
                                if (canDragItems && accountId != null) {
                                    FileDropTarget.FolderItem(
                                        folder = entry.item,
                                        accountId = accountId,
                                        breadcrumbs = state.breadcrumbs.takeUnless { state.searchResults }.orEmpty() + Breadcrumb(entry.item.id, entry.item.name)
                                    )
                                } else null
                            }
                            val isDropHovered = folderDropTarget != null && dragController?.isTargetHovered(folderDropTarget.id) == true
                            val isBeingDragged = dragController?.isItemBeingDragged(entry.item.selectionKey) == true
                            val isArmed = dragController?.armedItemKey == entry.key
                            val folderItemAccount = state.ownerOf(entry.item)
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
                if (loading) {
                    LoadingRows()
                    return@item
                }
                if (emptyPage) return@item
                val section = when {
                    (cloud || offlineFolder) && width < 640.dp && state.typeFilter != FileTypeFilter.ALL -> stringResource(state.typeFilter.label)
                    mixed -> stringResource(R.string.items)
                    else -> stringResource(R.string.files)
                }
                SectionTitle(section, entries.size) {
                    if (cloud || offlineFolder) TypeMenu(state.typeFilter, filter, width < 640.dp, showGoogleDocs = cloud && !isLocalBrowse)
                    if (!isRecentOpened && entries.isNotEmpty()) OrderButton(state, folders = false, compact = width < 900.dp, setOrder)
                    if (cloud && folders.isEmpty() && entries.isNotEmpty()) GroupSelector(state.groupFolders, group, width)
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
                    val pending = state.sidebarFilter == SidebarFilter.PENDING_SYNC && !searching && !filtered
                    val title = when {
                        filtered || !blank -> null
                        searching -> R.string.search_empty_title
                        pending -> R.string.sync_complete_title
                        offlineFolder -> R.string.no_offline_title
                        isTrash -> R.string.empty_trash
                        else -> null
                    }
                    val detail = when (title) {
                        R.string.search_empty_title -> stringResource(R.string.search_empty_detail)
                        R.string.sync_complete_title -> stringResource(R.string.sync_complete_detail)
                        R.string.empty_trash -> stringResource(R.string.trash_empty_detail)
                        else -> message
                    }
                    val icon = when {
                        searching -> Icons.Outlined.Search
                        filtered -> Icons.Outlined.FilterList
                        pending -> Icons.Outlined.CloudDone
                        isTrash -> Icons.Outlined.DeleteOutline
                        offlineFolder -> Icons.Outlined.CloudDone
                        isSharedRoot -> Icons.Outlined.PeopleOutline
                        isRecentOpened -> Icons.Outlined.History
                        else -> Icons.Outlined.FolderOpen
                    }
                    val tint = when {
                        pending -> c.onSecondaryContainer
                        else -> c.primary
                    }
                    val area = if (blank) Modifier.fillParentMaxHeight(if (hasOneDriveTrashNotice || filtered) .8f else 1f) else Modifier
                    Column(area.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Box(Modifier.size(94.dp).background(tint.copy(alpha = .09f), CircleShape), contentAlignment = Alignment.Center) {
                            Icon(icon, null, Modifier.size(54.dp), tint)
                        }
                        if (title != null) Text(stringResource(title), Modifier.padding(top = 18.dp),
                            style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                        Text(detail, Modifier.widthIn(max = 440.dp).padding(top = 8.dp), color = c.onSurfaceVariant,
                            textAlign = TextAlign.Center)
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
                    if (locationWidth > 0.dp) Text(stringResource(R.string.prop_location),
                        Modifier.width(locationWidth).padding(horizontal = 10.dp), style = MaterialTheme.typography.labelMedium,
                        color = c.onSurfaceVariant)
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
                        val isSelected = selectionMode && entry.item.selectionKey in state.selectedItemIds
                        val isFocused = focusedKey == entry.key
                        val isCut = ((entry.item.accountId ?: state.selectedAccountId) to entry.item.id) in cutIds
                        val canSelect = cloud && !entry.shortcut
                        val accountId = entry.item.accountId ?: state.selectedAccountId
                        val folderDropTarget = remember(canDragItems, accountId, entry.item, entry.shortcut, state.breadcrumbs) {
                            if (canDragItems && entry.item.isFolder && !entry.shortcut && accountId != null) {
                                FileDropTarget.FolderItem(
                                    folder = entry.item,
                                    accountId = accountId,
                                    breadcrumbs = state.breadcrumbs.takeUnless { state.searchResults }.orEmpty() + Breadcrumb(entry.item.id, entry.item.name)
                                )
                            } else null
                        }
                        val isDropHovered = folderDropTarget != null && dragController?.isTargetHovered(folderDropTarget.id) == true
                        val isBeingDragged = dragController?.isItemBeingDragged(entry.item.selectionKey) == true
                        val isArmed = dragController?.armedItemKey == entry.key
                        Box(Modifier.weight(1f)) {
                            val itemAccount = state.ownerOf(entry.item)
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
                                    locationWidth = locationWidth,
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
                if (mode == FileViewMode.LIST || mode == FileViewMode.DETAILS) HorizontalDivider(color = c.outlineVariant.copy(alpha = .52f))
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
private fun SectionTitle(title: String, count: Int, tools: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$count", Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant, CircleShape).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically, content = tools)
    }
}

@Composable
private fun GroupSelector(grouped: Boolean, group: (Boolean) -> Unit, width: Dp) {
    @Composable fun label(value: Boolean) = if (value) stringResource(R.string.grouped) else stringResource(R.string.mixed)
    if (width >= 640.dp) {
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

@Composable
private fun LoadingRows() {
    val pulse = rememberInfiniteTransition(label = "Loading files")
    val opacity by pulse.animateFloat(.35f, .72f, infiniteRepeatable(tween(750), RepeatMode.Reverse), label = "Pulse")
    val fill = MaterialTheme.colorScheme.outlineVariant
    Column(Modifier.fillMaxWidth().alpha(opacity).padding(top = 14.dp)) {
        repeat(6) { index ->
            Row(Modifier.fillMaxWidth().height(66.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).background(fill, RoundedCornerShape(10.dp)))
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Box(Modifier.fillMaxWidth(.3f + .09f * (index % 3)).height(14.dp).background(fill, CircleShape))
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth(.2f).height(10.dp).background(fill, CircleShape))
                }
            }
        }
    }
}
