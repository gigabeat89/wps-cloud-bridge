package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils

internal class FileActions(
    val open: (CloudItem) -> Unit,
    val openTracked: (TrackedFileEntity) -> Unit,
    val export: (CloudItem) -> Unit,
    val pin: (CloudItem) -> Unit,
    val pinFolder: (CloudItem) -> Unit,
    val pinTracked: (TrackedFileEntity) -> Unit,
    val sync: (TrackedFileEntity) -> Unit,
    val conflict: (TrackedFileEntity) -> Unit,
    val share: (CloudItem) -> Unit,
    val rename: (CloudItem) -> Unit,
    val cut: (CloudItem) -> Unit,
    val copy: (CloudItem) -> Unit,
    val trash: (CloudItem) -> Unit,
    val toggleSelect: (CloudItem) -> Unit
)

internal data class BrowserEntry(
    val item: CloudItem,
    val tracked: TrackedFileEntity?,
    val shortcut: Boolean = false,
    val pinned: Boolean = false
) {
    val key get() = if (shortcut) tracked!!.localKey else item.id
    val isPinned get() = pinned || tracked?.isPinned == true
}

internal fun BrowserUiState.browserEntries(): List<BrowserEntry> {
    if (sidebarFilter == SidebarFilter.CLOUD_FILES) {
        val pinnedIds = pinnedFolderIdsForAccount
        return filteredItems.map {
            BrowserEntry(it, trackedByRemoteId[it.id], pinned = it.isFolder && it.id in pinnedIds)
        }
    }
    val files = when (sidebarFilter) {
        SidebarFilter.PINNED_OFFLINE -> trackedFiles.filter { it.isPinned }
        SidebarFilter.PENDING_SYNC -> trackedFiles.filter { it.syncStatus != SyncStatus.SYNCED }
        else -> trackedFiles
    }
    return files.map {
        BrowserEntry(CloudItem(it.remoteFileId, it.fileName, it.mimeType, false, it.fileSizeBytes, it.lastOpenedAt), it, true)
    }.sortedWith(compareBy(order.comparator()) { it.item })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BrowserFiles(
    state: BrowserUiState,
    filter: (FileTypeFilter) -> Unit,
    setOrder: (FileOrder) -> Unit,
    setFolderOrder: (FileOrder) -> Unit,
    group: (Boolean) -> Unit,
    view: (FileViewMode) -> Unit,
    actions: FileActions
) {
    val cloud = state.sidebarFilter == SidebarFilter.CLOUD_FILES
    val mixed = cloud && !state.groupFolders
    val selectionMode = state.isSelectionMode
    val cutIds = remember(state.clipboard, state.selectedAccountId) {
        val clip = state.clipboard
        if (clip != null && clip.mode == ClipboardMode.MOVE && clip.sourceAccountId == state.selectedAccountId) {
            clip.itemIds
        } else emptySet()
    }
    val (folders, entries) = remember(state.items, state.trackedFiles, state.selectedAccountId, state.sidebarFilter,
        state.typeFilter, state.order, state.folderOrder, state.pinnedFolders, mixed) {
        val sorted = state.browserEntries()
        if (mixed) emptyList<BrowserEntry>() to sorted else sorted.partition { it.item.isFolder }
    }
    var expanded by rememberSaveable(state.selectedAccountId, state.currentFolderId, state.sidebarFilter) { mutableStateOf(false) }
    var focusedKey by rememberSaveable(state.selectedAccountId, state.currentFolderId, state.sidebarFilter) { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val sort: (FileSortField) -> Unit = { setOrder(state.order.select(it)) }
    LaunchedEffect(
        state.selectedAccountId, state.currentFolderId, state.sidebarFilter,
        state.typeFilter, state.viewMode, mixed, state.folderOrder
    ) {
        list.scrollToItem(0)
    }
    val mode = state.viewMode
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        val columns = (width.value / 164).toInt().coerceIn(2, 8)
        val folderWidth = (width / columns * .63f).coerceIn(68.dp, 112.dp)
        val details = mode == FileViewMode.DETAILS && width >= 670.dp
        val wide = width >= 950.dp
        val perRow = when (mode) {
            FileViewMode.GRID -> columns
            FileViewMode.TILES -> (width.value / 350).toInt().coerceAtLeast(1)
            else -> 1
        }
        val folderRows = remember(folders, columns, expanded) {
            (if (expanded) folders else folders.take(columns)).chunked(columns)
        }
        val rows = remember(entries, perRow) { entries.chunked(perRow) }
        val bottomPadding = if (state.clipboard != null) 96.dp else 28.dp
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPadding)) {
            if (folders.isNotEmpty()) {
                item("folders") {
                    SectionTitle(stringResource(R.string.folders), folders.size) {
                        OrderButton(state, folders = true, compact = width < 580.dp, setFolderOrder)
                        GroupSelector(state.groupFolders, group, width)
                    }
                }
                items(folderRows, key = { "dir-" + it.first().key }) { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { entry ->
                            val isSelected = selectionMode && entry.item.id in state.selectedItemIds
                            val isFocused = !selectionMode && focusedKey == entry.key
                            val highlighted = isSelected || isFocused
                            val isCut = entry.item.id in cutIds
                            val canSelect = cloud && !entry.shortcut
                            val shape = RoundedCornerShape(16.dp)
                            val onLongSelect: (() -> Unit)? = if (canSelect) {
                                {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    actions.toggleSelect(entry.item)
                                }
                            } else null
                            Box(
                                Modifier
                                    .weight(1f)
                                    .alpha(if (isCut) 0.55f else 1f)
                                    .clip(shape)
                                    .background(if (highlighted) c.primaryContainer.copy(alpha = .68f) else Color.Transparent)
                                    .then(if (highlighted) Modifier.border(1.5.dp, c.primary.copy(alpha = .65f), shape) else Modifier)
                                    .semantics { selected = highlighted }
                                    .combinedClickable(
                                        onClick = {
                                            if (selectionMode) actions.toggleSelect(entry.item)
                                            else focusedKey = entry.key
                                        },
                                        onDoubleClick = if (selectionMode) null else {
                                            {
                                                focusedKey = entry.key
                                                entry.openWith(actions)
                                            }
                                        },
                                        onLongClick = onLongSelect
                                    )
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    FolderArt(entry.item.name, folderWidth)
                                    val nameModifier = Modifier
                                        .padding(top = 6.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .then(
                                            if (selectionMode) Modifier
                                            else Modifier.combinedClickable(
                                                onClick = {
                                                    focusedKey = entry.key
                                                    entry.openWith(actions)
                                                },
                                                onLongClick = onLongSelect
                                            )
                                        )
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                    Text(
                                        entry.item.name,
                                        nameModifier,
                                        color = if (highlighted) c.primary else c.onSurface,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val detail = when (state.folderOrder.rules.first().field) {
                                        FileSortField.MODIFIED -> formatTimestamp(entry.item.modifiedTimeMillis)
                                        FileSortField.SIZE -> entry.sizeLabel
                                        else -> ""
                                    }
                                    if (detail.isNotEmpty()) Text(
                                        detail, color = c.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelSmall, maxLines = 1
                                    )
                                }
                                if (!selectionMode) {
                                    Box(Modifier.align(Alignment.TopEnd)) {
                                        FileMenu(entry, actions, onOpenMenu = { focusedKey = entry.key })
                                    }
                                }
                                if (selectionMode) {
                                    SelectionBadge(
                                        checked = isSelected,
                                        onToggle = { actions.toggleSelect(entry.item) },
                                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                                    )
                                } else if (entry.isPinned) {
                                    Box(Modifier.align(Alignment.TopStart).padding(top = 12.dp, start = 4.dp)) {
                                        PinMark(stringResource(R.string.pinned))
                                    }
                                }
                            }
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
                    cloud && width < 580.dp && state.typeFilter != FileTypeFilter.ALL -> stringResource(state.typeFilter.label)
                    mixed -> stringResource(R.string.items)
                    else -> stringResource(R.string.files)
                }
                SectionTitle(section, entries.size) {
                    if (cloud) TypeMenu(state.typeFilter, filter, width < 580.dp)
                    if (width >= 640.dp) OrderButton(state, folders = false, compact = width < 740.dp, setOrder)
                    OptionsMenu(state, setOrder, view)
                    if (cloud && folders.isEmpty()) GroupSelector(state.groupFolders, group, width)
                }
            }
            if (entries.isEmpty() && !state.isLoading && state.errorMessage == null) {
                item("empty") {
                    val message = when {
                        !cloud -> when (state.sidebarFilter) {
                            SidebarFilter.PENDING_SYNC -> stringResource(R.string.all_synced)
                            SidebarFilter.PINNED_OFFLINE -> stringResource(R.string.pin_hint)
                            else -> stringResource(R.string.recent_hint)
                        }
                        state.typeFilter != FileTypeFilter.ALL -> stringResource(R.string.no_type)
                        folders.isNotEmpty() -> stringResource(R.string.no_files)
                        state.searchQuery.isNotBlank() -> stringResource(R.string.no_results)
                        else -> stringResource(R.string.empty_folder)
                    }
                    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.CloudQueue, null, Modifier.size(54.dp), c.primary)
                        Text(message, Modifier.padding(top = 12.dp), color = c.onSurfaceVariant, textAlign = TextAlign.Center)
                        if (cloud && state.typeFilter != FileTypeFilter.ALL) TextButton({ filter(FileTypeFilter.ALL) }) { Text(stringResource(R.string.show_all)) }
                    }
                }
            }
            if (details && entries.isNotEmpty()) item("head") {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (selectionMode) Spacer(Modifier.width(44.dp))
                    SortHeader(FileSortField.NAME, state, sort, Modifier.weight(1f))
                    SortHeader(FileSortField.MODIFIED, state, sort, Modifier.width(150.dp))
                    if (wide) SortHeader(FileSortField.TYPE, state, sort, Modifier.width(120.dp))
                    SortHeader(FileSortField.SIZE, state, sort, Modifier.width(100.dp))
                    Text(stringResource(R.string.status), Modifier.width(144.dp), c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(48.dp))
                }
                HorizontalDivider()
            }
            items(rows, key = { "file-" + it.first().key }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { entry ->
                        val isSelected = selectionMode && entry.item.id in state.selectedItemIds
                        val isFocused = !selectionMode && focusedKey == entry.key
                        val isCut = entry.item.id in cutIds
                        val canSelect = cloud && !entry.shortcut
                        val focusEntry = { focusedKey = entry.key }
                        val toggleEntry = { actions.toggleSelect(entry.item) }
                        Box(Modifier.weight(1f)) {
                            if (mode == FileViewMode.GRID) {
                                GridFile(
                                    entry = entry,
                                    focused = isFocused,
                                    selected = isSelected,
                                    selectionMode = selectionMode,
                                    canSelect = canSelect,
                                    isCut = isCut,
                                    onFocus = focusEntry,
                                    onToggleSelect = toggleEntry,
                                    actions = actions
                                )
                            } else {
                                FileRow(
                                    entry = entry,
                                    focused = isFocused,
                                    selected = isSelected,
                                    selectionMode = selectionMode,
                                    canSelect = canSelect,
                                    isCut = isCut,
                                    onFocus = focusEntry,
                                    onToggleSelect = toggleEntry,
                                    actions = actions,
                                    details = details,
                                    wide = wide,
                                    tile = mode == FileViewMode.TILES,
                                    width = width
                                )
                            }
                        }
                    }
                    repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                }
                if (mode == FileViewMode.LIST || mode == FileViewMode.DETAILS) HorizontalDivider()
            }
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
private fun TypeMenu(selected: FileTypeFilter, filter: (FileTypeFilter) -> Unit, compact: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }, contentPadding = PaddingValues(horizontal = 5.dp)) {
            Icon(if (selected == FileTypeFilter.ALL) Icons.Outlined.Tune else Icons.Outlined.FilterAlt,
                stringResource(R.string.filter_label, stringResource(selected.label)), Modifier.size(20.dp))
            if (!compact) Text(" ${if (selected == FileTypeFilter.ALL) stringResource(R.string.filter) else stringResource(selected.label)}")
            if (!compact) Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
        }
        DropdownMenu(open, { open = false }) {
            FileTypeFilter.entries.forEach { type ->
                DropdownMenuItem({ Text(stringResource(type.label)) }, { open = false; filter(type) },
                    trailingIcon = { if (type == selected) Icon(Icons.Outlined.Check, null) })
            }
        }
    }
}

@Composable
private fun OptionsMenu(state: BrowserUiState, setOrder: (FileOrder) -> Unit, view: (FileViewMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Outlined.MoreHoriz, stringResource(R.string.sort_view), tint = MaterialTheme.colorScheme.primary) }
        OrderMenu(open, { open = false }, state, folders = false, setOrder) {
            Text(stringResource(R.string.view), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            FileViewMode.entries.forEach { mode ->
                DropdownMenuItem({ Text(stringResource(mode.label)) }, { open = false; view(mode) },
                    trailingIcon = { if (mode == state.viewMode) Icon(Icons.Outlined.Check, null) })
            }
            HorizontalDivider(Modifier.padding(bottom = 10.dp))
        }
    }
}

@Composable
private fun SortHeader(field: FileSortField, state: BrowserUiState, sort: (FileSortField) -> Unit, modifier: Modifier) {
    Row(modifier.heightIn(min = 48.dp).clickable { sort(field) }, verticalAlignment = Alignment.CenterVertically) {
        Text(field.heading(state), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OrderIndicator(state.order, field)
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    entry: BrowserEntry,
    focused: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    canSelect: Boolean,
    isCut: Boolean,
    onFocus: () -> Unit,
    onToggleSelect: () -> Unit,
    actions: FileActions,
    details: Boolean,
    wide: Boolean,
    tile: Boolean,
    width: Dp
) {
    val item = entry.item
    val tracked = entry.tracked
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val haptic = LocalHapticFeedback.current
    val date = formatTimestamp(item.modifiedTimeMillis).ifEmpty { "—" }
    val thin = tile || width < 510.dp
    val highlighted = selected || focused
    val shape = RoundedCornerShape(if (tile) 16.dp else 12.dp)
    val containerColor = when {
        highlighted -> c.primaryContainer.copy(alpha = if (tile) .68f else .55f)
        tile -> c.surfaceVariant
        else -> Color.Transparent
    }
    val onLongSelect: (() -> Unit)? = if (canSelect) {
        {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onToggleSelect()
        }
    } else null
    val card = Modifier
        .padding(vertical = if (tile) 6.dp else 2.dp)
        .alpha(if (isCut) 0.55f else 1f)
        .clip(shape)
        .background(containerColor)
        .then(if (highlighted) Modifier.border(1.5.dp, c.primary.copy(alpha = .65f), shape) else Modifier)
        .semantics { this.selected = highlighted }
    Row(
        card.fillMaxWidth().heightIn(min = 70.dp).combinedClickable(
            onClick = {
                if (selectionMode) onToggleSelect() else onFocus()
            },
            onDoubleClick = if (selectionMode) null else {
                {
                    onFocus()
                    entry.openWith(actions)
                }
            },
            onLongClick = onLongSelect
        ).padding(start = if (tile) 13.dp else 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onToggleSelect() },
                modifier = Modifier.padding(end = 4.dp)
            )
        }
        if (item.isFolder) FolderArt(item.name, 40.dp) else Paper(item.extension, item.mimeType)
        Column(Modifier.weight(1f).padding(horizontal = if (thin) 8.dp else 15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val nameModifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(8.dp))
                    .then(
                        if (selectionMode) Modifier
                        else Modifier.combinedClickable(
                            onClick = {
                                onFocus()
                                entry.openWith(actions)
                            },
                            onLongClick = onLongSelect
                        )
                    )
                    .padding(horizontal = 4.dp, vertical = 3.dp)
                Text(
                    item.name,
                    nameModifier,
                    color = if (highlighted) c.primary else c.onSurface,
                    style = t.bodyLarge,
                    fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                    minLines = if (tile) 2 else 1,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (entry.isPinned) PinMark(stringResource(if (item.isFolder) R.string.pinned else R.string.offline))
            }
            if (entry.shortcut && tracked != null) {
                Text(listOf(tracked.provider.displayName, tracked.remotePathDisplay).filter { it.isNotBlank() }.joinToString(" / "),
                    style = t.labelSmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!details) Text("$date  ·  ${entry.sizeLabel}", style = t.labelSmall, color = c.onSurfaceVariant, maxLines = 1)
            if (tracked?.syncStatus == SyncStatus.ERROR && tracked.lastError != null)
                Text(tracked.lastError, color = c.error, style = t.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (thin) Status(entry, actions)
        }
        if (details) {
            Text(date, Modifier.width(150.dp), c.onSurfaceVariant, style = t.bodyMedium)
            if (wide) Text(when {
                item.isFolder -> stringResource(R.string.folder)
                item.extension.isEmpty() && !item.isGoogleNativeDoc -> stringResource(R.string.file)
                else -> resolveFileTypeLabel(item.extension, item.mimeType, false)
            }, Modifier.width(120.dp),
                c.onSurfaceVariant, style = t.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.sizeLabel, Modifier.width(100.dp), c.onSurfaceVariant, style = t.bodySmall)
        }
        if (!thin) Box(Modifier.width(144.dp)) { Status(entry, actions) }
        if (!selectionMode) {
            FileMenu(entry, actions, onOpenMenu = onFocus)
        } else {
            Spacer(Modifier.width(48.dp))
        }
    }
}

@Composable
private fun PinMark(description: String = stringResource(R.string.offline)) {
    Icon(Icons.Outlined.PushPin, description, Modifier.padding(start = 7.dp).size(16.dp).rotate(28f), MaterialTheme.colorScheme.primary)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridFile(
    entry: BrowserEntry,
    focused: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    canSelect: Boolean,
    isCut: Boolean,
    onFocus: () -> Unit,
    onToggleSelect: () -> Unit,
    actions: FileActions
) {
    val c = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val highlighted = selected || focused
    val shape = RoundedCornerShape(16.dp)
    val onLongSelect: (() -> Unit)? = if (canSelect) {
        {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onToggleSelect()
        }
    } else null
    Box(
        Modifier
            .padding(vertical = 6.dp)
            .fillMaxWidth()
            .alpha(if (isCut) 0.55f else 1f)
            .clip(shape)
            .background(if (highlighted) c.primaryContainer.copy(alpha = .68f) else c.surfaceVariant.copy(alpha = .66f))
            .then(if (highlighted) Modifier.border(1.5.dp, c.primary.copy(alpha = .65f), shape) else Modifier)
            .semantics { this.selected = highlighted }
            .combinedClickable(
                onClick = {
                    if (selectionMode) onToggleSelect() else onFocus()
                },
                onDoubleClick = if (selectionMode) null else {
                    {
                        onFocus()
                        entry.openWith(actions)
                    }
                },
                onLongClick = onLongSelect
            )
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (entry.item.isFolder) FolderArt(entry.item.name, 80.dp)
            else Paper(entry.item.extension, entry.item.mimeType, large = true)
            val nameModifier = Modifier
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(8.dp))
                .then(
                    if (selectionMode) Modifier
                    else Modifier.combinedClickable(
                        onClick = {
                            onFocus()
                            entry.openWith(actions)
                        },
                        onLongClick = onLongSelect
                    )
                )
                .padding(horizontal = 6.dp, vertical = 3.dp)
            Text(
                entry.item.name,
                nameModifier,
                color = if (highlighted) c.primary else c.onSurface,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(entry.sizeLabel, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            Status(entry, actions)
        }
        if (!selectionMode) {
            Box(Modifier.align(Alignment.TopEnd)) {
                FileMenu(entry, actions, onOpenMenu = onFocus)
            }
        }
        if (selectionMode) {
            SelectionBadge(
                checked = selected,
                onToggle = onToggleSelect,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
            )
        } else if (entry.isPinned) {
            Box(Modifier.padding(top = 16.dp)) {
                PinMark(stringResource(if (entry.item.isFolder) R.string.pinned else R.string.offline))
            }
        }
    }
}

@Composable
private fun Status(entry: BrowserEntry, actions: FileActions) {
    val c = MaterialTheme.colorScheme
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
private fun FileMenu(entry: BrowserEntry, actions: FileActions, onOpenMenu: (() -> Unit)? = null) {
    val folder = entry.item.isFolder
    var open by remember(entry.key) { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    val file = entry.item
    val tracked = entry.tracked
    Box {
        IconButton({ onOpenMenu?.invoke(); open = true }) {
            Icon(Icons.Outlined.MoreHoriz, stringResource(R.string.more_options), Modifier.size(if (folder) 18.dp else 23.dp),
                c.onSurfaceVariant.copy(alpha = if (folder) .72f else 1f))
        }
        DropdownMenu(open, { open = false }) {
            @Composable fun action(text: String, icon: ImageVector, danger: Boolean = false, run: () -> Unit) {
                val tint = if (danger) c.error else c.onSurface
                DropdownMenuItem({ Text(text, color = tint) }, { open = false; run() },
                    leadingIcon = { Icon(icon, null, tint = tint) })
            }
            if (folder && !entry.shortcut) {
                action(if (entry.pinned) stringResource(R.string.unpin) else stringResource(R.string.pin_folder), Icons.Outlined.PushPin) {
                    actions.pinFolder(file)
                }
            }
            if (!folder) {
                action(if (file.isGoogleNativeDoc) stringResource(R.string.open_docs) else stringResource(R.string.open_wps), Icons.AutoMirrored.Outlined.OpenInNew) { entry.openWith(actions) }
                if (file.isGoogleNativeDoc && !entry.shortcut)
                    action(stringResource(R.string.export_wps), Icons.Outlined.SaveAs) { actions.export(file) }
                action(if (tracked?.isPinned == true) stringResource(R.string.unpin) else stringResource(R.string.pin_offline), Icons.Outlined.PushPin) {
                    if (entry.shortcut) actions.pinTracked(tracked!!) else actions.pin(file)
                }
                if (tracked?.syncStatus == SyncStatus.CONFLICT)
                    action(stringResource(R.string.choose_version), Icons.Outlined.WarningAmber) { actions.conflict(tracked) }
                else if (tracked != null) action(stringResource(R.string.sync_now), Icons.Outlined.Sync) { actions.sync(tracked) }
            }
            if (!entry.shortcut) {
                HorizontalDivider()
                action(stringResource(R.string.move), Icons.Outlined.ContentCut) { actions.cut(file) }
                action(stringResource(R.string.copy), Icons.Outlined.ContentCopy) { actions.copy(file) }
                action(stringResource(R.string.share_link), Icons.Outlined.Link) { actions.share(file) }
                action(stringResource(R.string.rename), Icons.Outlined.DriveFileRenameOutline) { actions.rename(file) }
                HorizontalDivider()
                action(stringResource(R.string.trash), Icons.Outlined.DeleteOutline, true) { actions.trash(file) }
            }
        }
    }
}
