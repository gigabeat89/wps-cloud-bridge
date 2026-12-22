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
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils

internal class FileActions(
    val open: (CloudItem) -> Unit,
    val openTracked: (TrackedFileEntity) -> Unit,
    val export: (CloudItem) -> Unit,
    val pin: (CloudItem) -> Unit,
    val pinTracked: (TrackedFileEntity) -> Unit,
    val sync: (TrackedFileEntity) -> Unit,
    val conflict: (TrackedFileEntity) -> Unit,
    val share: (CloudItem) -> Unit,
    val rename: (CloudItem) -> Unit,
    val trash: (CloudItem) -> Unit
)

internal data class BrowserEntry(val item: CloudItem, val tracked: TrackedFileEntity?, val shortcut: Boolean = false) {
    val key get() = if (shortcut) tracked!!.localKey else item.id
}

internal fun BrowserUiState.browserEntries(): List<BrowserEntry> {
    if (sidebarFilter == SidebarFilter.CLOUD_FILES) return filteredItems.map { BrowserEntry(it, trackedByRemoteId[it.id]) }
    val files = when (sidebarFilter) {
        SidebarFilter.PINNED_OFFLINE -> trackedFiles.filter { it.isPinned }
        SidebarFilter.PENDING_SYNC -> trackedFiles.filter { it.syncStatus != SyncStatus.SYNCED }
        else -> trackedFiles
    }
    val order: Comparator<TrackedFileEntity> = when (sortField) {
        FileSortField.NAME -> compareBy<TrackedFileEntity, String>(String.CASE_INSENSITIVE_ORDER) { it.fileName }
        FileSortField.MODIFIED -> compareBy<TrackedFileEntity> { it.lastOpenedAt }
        FileSortField.SIZE -> compareBy<TrackedFileEntity> { it.fileSizeBytes }
        FileSortField.TYPE -> compareBy<TrackedFileEntity> { resolveFileTypeLabel(it.fileName.substringAfterLast('.', "").lowercase(), it.mimeType, false) }
    }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.fileName }
    return files.sortedWith(if (sortAscending) order else order.reversed()).map {
        BrowserEntry(CloudItem(it.remoteFileId, it.fileName, it.mimeType, false, it.fileSizeBytes, it.lastOpenedAt), it, true)
    }
}

@Composable
internal fun BrowserFiles(
    state: BrowserUiState,
    filter: (FileTypeFilter) -> Unit,
    sort: (FileSortField) -> Unit,
    view: (FileViewMode) -> Unit,
    actions: FileActions
) {
    val (folders, files) = remember(state.items, state.trackedFiles, state.selectedAccountId, state.sidebarFilter,
        state.typeFilter, state.sortField, state.sortAscending) { state.browserEntries().partition { it.item.isFolder } }
    var expanded by rememberSaveable(state.selectedAccountId, state.currentFolderId, state.sidebarFilter) { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(state.selectedAccountId, state.currentFolderId, state.sidebarFilter, state.typeFilter, state.viewMode) {
        list.scrollToItem(0)
    }
    val cloud = state.sidebarFilter == SidebarFilter.CLOUD_FILES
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
        val folderRows = remember(folders, columns, expanded, files.isEmpty()) {
            (if (expanded || files.isEmpty()) folders else folders.take(columns)).chunked(columns)
        }
        val rows = remember(files, perRow) { files.chunked(perRow) }
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
            if (folders.isNotEmpty()) {
                item("folders") {
                    SectionTitle("โฟลเดอร์", folders.size) {
                        if (files.isEmpty()) OptionsMenu(state, sort, view)
                        if (folders.size > columns && files.isNotEmpty()) {
                            TextButton({ expanded = !expanded }) {
                                Text(if (expanded) "แสดงน้อยลง" else "ดูทั้งหมด")
                                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ChevronRight, null, Modifier.size(19.dp))
                            }
                        }
                    }
                }
                items(folderRows, key = { "dir-" + it.first().key }) { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        row.forEach { entry ->
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable { actions.open(entry.item) }) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    FolderArt(entry.item.name, folderWidth)
                                    Text(entry.item.name, Modifier.padding(top = 9.dp), style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Box(Modifier.align(Alignment.TopEnd)) { FileMenu(entry, actions, folder = true) }
                            }
                        }
                        if (columns > row.size) Spacer(Modifier.weight((columns - row.size).toFloat()))
                    }
                }
                item("separator") { HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 14.dp)) }
            }
            item("options") {
                SectionTitle("ไฟล์", files.size) {
                    if (cloud) TypeMenu(state.typeFilter, filter, width < 440.dp)
                    if (folders.isEmpty() || files.isNotEmpty()) OptionsMenu(state, sort, view)
                }
            }
            if (files.isEmpty() && !state.isLoading && state.errorMessage == null) {
                item("empty") {
                    val message = when {
                        !cloud -> when (state.sidebarFilter) {
                            SidebarFilter.PENDING_SYNC -> "ซิงก์ครบแล้ว ไม่มีไฟล์รออัปโหลด"
                            SidebarFilter.PINNED_OFFLINE -> "ปักหมุดไฟล์จากเมนู ••• เพื่อเปิดใช้ออฟไลน์"
                            else -> "ไฟล์ที่เปิดผ่าน WPS จะแสดงที่นี่"
                        }
                        state.typeFilter != FileTypeFilter.ALL -> "ไม่พบไฟล์ประเภทนี้"
                        state.searchQuery.isNotBlank() -> "ไม่พบไฟล์ ลองค้นหาด้วยชื่ออื่น"
                        folders.isNotEmpty() -> "ยังไม่มีไฟล์ในระดับนี้"
                        else -> "โฟลเดอร์ว่าง แตะ “สร้าง” เพื่อเริ่มเอกสารใหม่"
                    }
                    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.CloudQueue, null, Modifier.size(54.dp), c.primary)
                        Text(message, Modifier.padding(top = 12.dp), color = c.onSurfaceVariant, textAlign = TextAlign.Center)
                        if (cloud && state.typeFilter != FileTypeFilter.ALL) TextButton({ filter(FileTypeFilter.ALL) }) { Text("แสดงทั้งหมด") }
                    }
                }
            }
            if (details && files.isNotEmpty()) item("head") {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    SortHeader(FileSortField.NAME, state, sort, Modifier.weight(1f))
                    SortHeader(FileSortField.MODIFIED, state, sort, Modifier.width(150.dp))
                    if (wide) SortHeader(FileSortField.TYPE, state, sort, Modifier.width(120.dp))
                    SortHeader(FileSortField.SIZE, state, sort, Modifier.width(100.dp))
                    Text("สถานะ", Modifier.width(144.dp), c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(48.dp))
                }
                HorizontalDivider()
            }
            items(rows, key = { "file-" + it.first().key }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { entry ->
                        Box(Modifier.weight(1f)) {
                            if (mode == FileViewMode.GRID) GridFile(entry, actions)
                            else FileRow(entry, actions, details, wide, mode == FileViewMode.TILES, width)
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
private fun SectionTitle(title: String, count: Int, tools: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text("$count", Modifier.padding(start = 9.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        tools()
    }
}

@Composable
private fun TypeMenu(selected: FileTypeFilter, filter: (FileTypeFilter) -> Unit, compact: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }) {
            Icon(Icons.Outlined.Tune, "ตัวกรองไฟล์", Modifier.size(20.dp))
            if (!compact || selected != FileTypeFilter.ALL) Text(if (selected == FileTypeFilter.ALL) " ตัวกรอง" else " ${selected.label}")
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
        }
        DropdownMenu(open, { open = false }) {
            FileTypeFilter.entries.forEach { type ->
                DropdownMenuItem({ Text(type.label) }, { open = false; filter(type) },
                    trailingIcon = { if (type == selected) Icon(Icons.Outlined.Check, null) })
            }
        }
    }
}

private fun FileSortField.heading(state: BrowserUiState) =
    if (this == FileSortField.MODIFIED && state.sidebarFilter != SidebarFilter.CLOUD_FILES) "เปิดล่าสุด" else label

@Composable
private fun OptionsMenu(state: BrowserUiState, sort: (FileSortField) -> Unit, view: (FileViewMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Outlined.MoreHoriz, "จัดเรียงและมุมมอง", tint = MaterialTheme.colorScheme.primary) }
        DropdownMenu(open, { open = false }) {
            Text("มุมมอง", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            FileViewMode.entries.forEach { mode ->
                DropdownMenuItem({ Text(mode.label) }, { open = false; view(mode) },
                    trailingIcon = { if (mode == state.viewMode) Icon(Icons.Outlined.Check, null) })
            }
            HorizontalDivider(Modifier.padding(bottom = 10.dp))
            Text("เรียงตาม", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            FileSortField.entries.forEach { field ->
                DropdownMenuItem({ Text(field.heading(state)) }, { open = false; sort(field) },
                    trailingIcon = { if (field == state.sortField) SortArrow(state.sortAscending) })
            }
        }
    }
}

@Composable
private fun SortArrow(ascending: Boolean) {
    Icon(if (ascending) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward,
        if (ascending) "น้อยไปมาก" else "มากไปน้อย", Modifier.size(16.dp), MaterialTheme.colorScheme.primary)
}

@Composable
private fun SortHeader(field: FileSortField, state: BrowserUiState, sort: (FileSortField) -> Unit, modifier: Modifier) {
    Row(modifier.heightIn(min = 48.dp).clickable { sort(field) }, verticalAlignment = Alignment.CenterVertically) {
        Text(field.heading(state), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (field == state.sortField) SortArrow(state.sortAscending)
    }
}

private fun BrowserEntry.openWith(actions: FileActions) {
    if (shortcut) actions.openTracked(tracked!!) else actions.open(item)
}

private val BrowserEntry.sizeLabel get() = when {
    item.isGoogleNativeDoc -> "บนคลาวด์"
    item.sizeBytes > 0 -> FileUtils.formatBytes(item.sizeBytes)
    else -> "—"
}

@Composable
private fun FileRow(entry: BrowserEntry, actions: FileActions, details: Boolean, wide: Boolean, tile: Boolean, width: Dp) {
    val item = entry.item
    val tracked = entry.tracked
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val date = remember(item.modifiedTimeMillis) { formatTimestamp(item.modifiedTimeMillis).ifEmpty { "—" } }
    val thin = tile || width < 510.dp
    val card = if (tile) Modifier.padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(c.surfaceVariant) else Modifier
    Row(card.fillMaxWidth().heightIn(min = 70.dp).clickable { entry.openWith(actions) }
        .padding(start = if (tile) 13.dp else 0.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Paper(item.extension, item.mimeType)
        Column(Modifier.weight(1f).padding(horizontal = if (thin) 8.dp else 15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.name, Modifier.weight(1f, fill = false), style = t.bodyLarge, fontWeight = FontWeight.Medium,
                    minLines = if (tile) 2 else 1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (tracked?.isPinned == true) PinMark()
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
            if (wide) Text(resolveFileTypeLabel(item.extension, item.mimeType, false), Modifier.width(120.dp),
                c.onSurfaceVariant, style = t.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.sizeLabel, Modifier.width(100.dp), c.onSurfaceVariant, style = t.bodySmall)
        }
        if (!thin) Box(Modifier.width(144.dp)) { Status(entry, actions) }
        FileMenu(entry, actions)
    }
}

@Composable
private fun PinMark() {
    Icon(Icons.Outlined.PushPin, "ปักหมุดออฟไลน์", Modifier.padding(start = 7.dp).size(16.dp).rotate(28f), MaterialTheme.colorScheme.primary)
}

@Composable
private fun GridFile(entry: BrowserEntry, actions: FileActions) {
    Box(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .66f)).clickable { entry.openWith(actions) }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Paper(entry.item.extension, entry.item.mimeType, large = true)
            Text(entry.item.name, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(entry.sizeLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Status(entry, actions)
        }
        Box(Modifier.align(Alignment.TopEnd)) { FileMenu(entry, actions) }
        if (entry.tracked?.isPinned == true) Box(Modifier.padding(top = 16.dp)) { PinMark() }
    }
}

@Composable
private fun Status(entry: BrowserEntry, actions: FileActions) {
    val c = MaterialTheme.colorScheme
    val status = entry.tracked?.syncStatus
    val (label, icon, color) = when (status) {
        null -> Triple("บนคลาวด์", Icons.Outlined.CloudQueue, c.onSurfaceVariant)
        SyncStatus.SYNCED -> Triple("ซิงก์แล้ว", Icons.Outlined.CheckCircle, c.onSecondaryContainer)
        SyncStatus.CONFLICT -> Triple("เลือกเวอร์ชัน", Icons.Outlined.WarningAmber, warningColor)
        SyncStatus.ERROR -> Triple("ซิงก์ไม่สำเร็จ", Icons.Outlined.ErrorOutline, c.error)
        SyncStatus.UPLOADING -> Triple("กำลังอัปโหลด", Icons.Outlined.CloudUpload, c.primary)
        SyncStatus.PENDING_UPLOAD -> Triple("รอซิงก์", Icons.Outlined.CloudSync, c.primary)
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
private fun FileMenu(entry: BrowserEntry, actions: FileActions, folder: Boolean = false) {
    var open by remember(entry.key) { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    val file = entry.item
    val tracked = entry.tracked
    Box {
        IconButton({ open = true }) {
            Icon(Icons.Outlined.MoreHoriz, "ตัวเลือกเพิ่มเติม", Modifier.size(if (folder) 18.dp else 23.dp),
                c.onSurfaceVariant.copy(alpha = if (folder) .72f else 1f))
        }
        DropdownMenu(open, { open = false }) {
            @Composable fun action(text: String, icon: ImageVector, danger: Boolean = false, run: () -> Unit) {
                val tint = if (danger) c.error else c.onSurface
                DropdownMenuItem({ Text(text, color = tint) }, { open = false; run() },
                    leadingIcon = { Icon(icon, null, tint = tint) })
            }
            if (!folder) {
                action(if (file.isGoogleNativeDoc) "เปิดใน Google Docs" else "เปิดใน WPS PC", Icons.AutoMirrored.Outlined.OpenInNew) { entry.openWith(actions) }
                if (file.isGoogleNativeDoc && !entry.shortcut)
                    action("ส่งออกเป็น Office แล้วเปิดใน WPS", Icons.Outlined.SaveAs) { actions.export(file) }
                action(if (tracked?.isPinned == true) "ยกเลิกปักหมุด" else "ปักหมุดออฟไลน์", Icons.Outlined.PushPin) {
                    if (entry.shortcut) actions.pinTracked(tracked!!) else actions.pin(file)
                }
                if (tracked?.syncStatus == SyncStatus.CONFLICT)
                    action("เลือกเวอร์ชัน", Icons.Outlined.WarningAmber) { actions.conflict(tracked) }
                else if (tracked != null) action("ซิงก์ตอนนี้", Icons.Outlined.Sync) { actions.sync(tracked) }
            }
            if (!entry.shortcut) {
                action("แชร์ลิงก์", Icons.Outlined.Link) { actions.share(file) }
                action("เปลี่ยนชื่อ", Icons.Outlined.DriveFileRenameOutline) { actions.rename(file) }
                HorizontalDivider()
                action("ย้ายลงถังขยะ", Icons.Outlined.DeleteOutline, true) { actions.trash(file) }
            }
        }
    }
}
