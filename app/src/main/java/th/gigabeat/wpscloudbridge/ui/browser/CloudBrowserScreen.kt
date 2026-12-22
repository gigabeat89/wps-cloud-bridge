package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TableRows
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.Breadcrumb
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.ConflictResolutionChoice
import th.gigabeat.wpscloudbridge.domain.model.NewDocumentType
import th.gigabeat.wpscloudbridge.ui.theme.BadgeExcelGreen
import th.gigabeat.wpscloudbridge.ui.theme.BadgeFolderAmber
import th.gigabeat.wpscloudbridge.ui.theme.BadgeGenericSlate
import th.gigabeat.wpscloudbridge.ui.theme.BadgeGoogleDocBlue
import th.gigabeat.wpscloudbridge.ui.theme.BadgeGoogleSheetGreen
import th.gigabeat.wpscloudbridge.ui.theme.BadgeGoogleSlideAmber
import th.gigabeat.wpscloudbridge.ui.theme.BadgePdfRed
import th.gigabeat.wpscloudbridge.ui.theme.BadgePptOrange
import th.gigabeat.wpscloudbridge.ui.theme.BadgeWordBlue
import th.gigabeat.wpscloudbridge.ui.theme.GoogleDriveGreen
import th.gigabeat.wpscloudbridge.ui.theme.GoogleDriveSoft
import th.gigabeat.wpscloudbridge.ui.theme.OneDriveBlue
import th.gigabeat.wpscloudbridge.ui.theme.OneDriveBlueSoft
import th.gigabeat.wpscloudbridge.ui.theme.RoyalBlue
import th.gigabeat.wpscloudbridge.ui.theme.SyncConflictAmber
import th.gigabeat.wpscloudbridge.ui.theme.SyncConflictAmberDark
import th.gigabeat.wpscloudbridge.ui.theme.SyncConflictAmberSoft
import th.gigabeat.wpscloudbridge.ui.theme.SyncErrorRose
import th.gigabeat.wpscloudbridge.ui.theme.SyncErrorRoseSoft
import th.gigabeat.wpscloudbridge.ui.theme.SyncSyncedEmerald
import th.gigabeat.wpscloudbridge.ui.theme.SyncSyncedEmeraldSoft
import th.gigabeat.wpscloudbridge.ui.theme.SyncUploadingSky
import th.gigabeat.wpscloudbridge.ui.theme.SyncUploadingSkySoft
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CloudBrowserScreen(
    state: BrowserUiState,
    onSelectAccount: (AccountEntity) -> Unit,
    onAddAccount: (CloudProviderType) -> Unit,
    onRemoveAccount: (AccountEntity) -> Unit,
    onSelectSidebarFilter: (SidebarFilter) -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onSelectTypeFilter: (FileTypeFilter) -> Unit,
    onSelectViewMode: (FileViewMode) -> Unit,
    onToggleSort: (FileSortField) -> Unit,
    onRefresh: () -> Unit,
    onItemClick: (CloudItem) -> Unit,
    onTrackedFileClick: (TrackedFileEntity) -> Unit,
    onExportGoogleDoc: (CloudItem) -> Unit,
    onCreateNewFile: (NewDocumentType, String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameItem: (CloudItem, String) -> Unit,
    onMoveToTrash: (CloudItem) -> Unit,
    onShareLink: (CloudItem) -> Unit,
    onTogglePinItem: (CloudItem) -> Unit,
    onTogglePinTracked: (TrackedFileEntity) -> Unit,
    onForceSync: (TrackedFileEntity) -> Unit,
    onOpenConflict: (TrackedFileEntity) -> Unit,
    onResolveConflict: (ConflictResolutionChoice) -> Unit,
    onDismissConflict: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var showAddAccountDialog by remember { mutableStateOf(false) }
    var showCreateFileDialog by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<CloudItem?>(null) }
    var trashTarget by remember { mutableStateOf<CloudItem?>(null) }
    var removeAccountTarget by remember { mutableStateOf<AccountEntity?>(null) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Left Sidebar (260.dp)
            BrowserSidebar(
                state = state,
                onSelectAccount = onSelectAccount,
                onAddAccountClick = { showAddAccountDialog = true },
                onRemoveAccountClick = { removeAccountTarget = it },
                onSelectSidebarFilter = onSelectSidebarFilter,
                onOpenSettings = onOpenSettings
            )

            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Main Content Area
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                // Top Bar
                BrowserTopBar(
                    state = state,
                    onNavigateBreadcrumb = onNavigateBreadcrumb,
                    onSearchQueryChange = onSearchQueryChange,
                    onSubmitSearch = onSubmitSearch,
                    onRefresh = onRefresh,
                    onNewFolderClick = { showCreateFolderDialog = true },
                    onNewFileClick = { showCreateFileDialog = true }
                )

                // Working / Loading progress bar
                if (state.isLoading || state.isWorking) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = RoyalBlue,
                        trackColor = MaterialTheme.colorScheme.primaryContainer
                    )
                }

                // Working message banner
                if (state.isWorking && !state.workingMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = SyncUploadingSkySoft,
                        border = BorderStroke(1.dp, SyncUploadingSky.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = SyncUploadingSky
                            )
                            Text(
                                text = state.workingMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF0C4A6E),
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                // Error message banner
                if (!state.errorMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = SyncErrorRoseSoft,
                        border = BorderStroke(1.dp, SyncErrorRose.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = SyncErrorRose,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF991B1B),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRefresh) {
                                Text("ลองใหม่", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                // Main Content Body
                when {
                    state.sidebarFilter == SidebarFilter.CLOUD_FILES && state.accounts.isEmpty() -> {
                        NoAccountEmptyState(onAddAccount = onAddAccount)
                    }

                    state.sidebarFilter == SidebarFilter.CLOUD_FILES -> {
                        val items = state.filteredItems

                        // Type Filter Chips + Sort + View Mode Switcher
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FileTypeFilter.entries.forEach { filter ->
                                    FilterChip(
                                        selected = state.typeFilter == filter,
                                        onClick = { onSelectTypeFilter(filter) },
                                        label = {
                                            Text(
                                                text = filter.label,
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = RoyalBlue,
                                            selectedLabelColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(999.dp)
                                    )
                                }
                            }

                            SortDropdownButton(
                                sortField = state.sortField,
                                sortAscending = state.sortAscending,
                                onToggleSort = onToggleSort
                            )

                            ViewModeSegmentedControl(
                                viewMode = state.viewMode,
                                onSelectViewMode = onSelectViewMode
                            )
                        }

                        if (!state.isLoading && items.isEmpty()) {
                            EmptyListPlaceholder(
                                icon = Icons.Rounded.Folder,
                                title = if (state.searchQuery.isNotBlank()) "ไม่พบไฟล์ที่ตรงกับการค้นหา" else "โฟลเดอร์นี้ยังไม่มีไฟล์",
                                subtitle = if (state.searchQuery.isNotBlank()) {
                                    "ลองเปลี่ยนคำค้นหา หรือเลือกตัวกรองเป็น \"ทั้งหมด\""
                                } else {
                                    "กด \"+ สร้างไฟล์ใหม่\" เพื่อสร้าง Word, Excel หรือ PowerPoint บน Cloud"
                                }
                            )
                        } else {
                            when (state.viewMode) {
                                FileViewMode.LIST -> {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 20.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                                            itemsIndexed(items, key = { _, it -> it.id }) { index, item ->
                                                val tracked = state.trackedByRemoteId[item.id]
                                                CloudItemListRow(
                                                    item = item,
                                                    tracked = tracked,
                                                    onClick = { onItemClick(item) },
                                                    onExportGoogleDoc = { onExportGoogleDoc(item) },
                                                    onTogglePin = { onTogglePinItem(item) },
                                                    onShareLink = { onShareLink(item) },
                                                    onRename = { renameTarget = item },
                                                    onMoveToTrash = { trashTarget = item },
                                                    onOpenConflict = { tracked?.let(onOpenConflict) }
                                                )
                                                if (index < items.lastIndex) {
                                                    HorizontalDivider(
                                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                                        modifier = Modifier.padding(horizontal = 14.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                FileViewMode.DETAILS -> {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 20.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Column(modifier = Modifier.fillMaxSize()) {
                                            DetailsTableHeader(
                                                sortField = state.sortField,
                                                sortAscending = state.sortAscending,
                                                onToggleSort = onToggleSort
                                            )
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                                itemsIndexed(items, key = { _, it -> it.id }) { index, item ->
                                                    val tracked = state.trackedByRemoteId[item.id]
                                                    CloudItemDetailsRow(
                                                        item = item,
                                                        tracked = tracked,
                                                        onClick = { onItemClick(item) },
                                                        onExportGoogleDoc = { onExportGoogleDoc(item) },
                                                        onTogglePin = { onTogglePinItem(item) },
                                                        onShareLink = { onShareLink(item) },
                                                        onRename = { renameTarget = item },
                                                        onMoveToTrash = { trashTarget = item },
                                                        onOpenConflict = { tracked?.let(onOpenConflict) }
                                                    )
                                                    if (index < items.lastIndex) {
                                                        HorizontalDivider(
                                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                                            modifier = Modifier.padding(horizontal = 14.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                FileViewMode.TILES -> {
                                    LazyVerticalGrid(
                                        columns = GridCells.Adaptive(minSize = 290.dp),
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(
                                            start = 20.dp,
                                            end = 20.dp,
                                            top = 4.dp,
                                            bottom = 24.dp
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        gridItems(items, key = { it.id }) { item ->
                                            val tracked = state.trackedByRemoteId[item.id]
                                            CloudItemTileCard(
                                                item = item,
                                                tracked = tracked,
                                                onClick = { onItemClick(item) },
                                                onExportGoogleDoc = { onExportGoogleDoc(item) },
                                                onTogglePin = { onTogglePinItem(item) },
                                                onShareLink = { onShareLink(item) },
                                                onRename = { renameTarget = item },
                                                onMoveToTrash = { trashTarget = item },
                                                onOpenConflict = { tracked?.let(onOpenConflict) }
                                            )
                                        }
                                    }
                                }

                                FileViewMode.GRID -> {
                                    LazyVerticalGrid(
                                        columns = GridCells.Adaptive(minSize = 164.dp),
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(
                                            start = 20.dp,
                                            end = 20.dp,
                                            top = 4.dp,
                                            bottom = 24.dp
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        gridItems(items, key = { it.id }) { item ->
                                            val tracked = state.trackedByRemoteId[item.id]
                                            CloudItemGridCard(
                                                item = item,
                                                tracked = tracked,
                                                onClick = { onItemClick(item) },
                                                onExportGoogleDoc = { onExportGoogleDoc(item) },
                                                onTogglePin = { onTogglePinItem(item) },
                                                onShareLink = { onShareLink(item) },
                                                onRename = { renameTarget = item },
                                                onMoveToTrash = { trashTarget = item },
                                                onOpenConflict = { tracked?.let(onOpenConflict) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        val baseTracked = when (state.sidebarFilter) {
                            SidebarFilter.RECENT_OPENED -> state.trackedFiles
                            SidebarFilter.PINNED_OFFLINE -> state.trackedFiles.filter { it.isPinned }
                            SidebarFilter.PENDING_SYNC -> state.trackedFiles.filter { it.syncStatus != SyncStatus.SYNCED }
                            SidebarFilter.CLOUD_FILES -> emptyList()
                        }
                        val trackedComparator: Comparator<TrackedFileEntity> = when (state.sortField) {
                            FileSortField.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.fileName }
                            FileSortField.MODIFIED -> compareBy<TrackedFileEntity> { it.lastOpenedAt }
                                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.fileName }
                            FileSortField.SIZE -> compareBy<TrackedFileEntity> { it.fileSizeBytes }
                                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.fileName }
                            FileSortField.TYPE -> compareBy<TrackedFileEntity, String>(String.CASE_INSENSITIVE_ORDER) {
                                resolveFileTypeLabel(
                                    ext = it.fileName.substringAfterLast('.', "").lowercase(),
                                    mimeType = it.mimeType,
                                    isFolder = false
                                )
                            }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.fileName }
                        }
                        val filteredTracked = if (state.sidebarFilter == SidebarFilter.RECENT_OPENED && state.sortField == FileSortField.NAME && state.sortAscending) {
                            baseTracked.sortedByDescending { it.lastOpenedAt }
                        } else {
                            baseTracked.sortedWith(if (state.sortAscending) trackedComparator else trackedComparator.reversed())
                        }

                        // Compact toolbar for tracked views
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "${filteredTracked.size} รายการ",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            SortDropdownButton(
                                sortField = state.sortField,
                                sortAscending = state.sortAscending,
                                onToggleSort = onToggleSort
                            )
                            ViewModeSegmentedControl(
                                viewMode = state.viewMode,
                                onSelectViewMode = onSelectViewMode
                            )
                        }

                        if (filteredTracked.isEmpty()) {
                            val (icon, title, subtitle) = when (state.sidebarFilter) {
                                SidebarFilter.RECENT_OPENED -> Triple(
                                    Icons.Rounded.History,
                                    "ยังไม่มีไฟล์ที่เปิดล่าสุด",
                                    "เปิดไฟล์จาก OneDrive หรือ Google Drive เพื่อดูประวัติการใช้งานที่นี่"
                                )
                                SidebarFilter.PINNED_OFFLINE -> Triple(
                                    Icons.Rounded.PushPin,
                                    "ยังไม่มีไฟล์ที่ปักหมุด Offline",
                                    "กดเมนู ⋮ บนไฟล์ที่เคยเปิดแล้วเลือก \"ปักหมุด Offline\" เพื่อกันการลบแคชอัตโนมัติ"
                                )
                                else -> Triple(
                                    Icons.Rounded.CloudDone,
                                    "ทุกไฟล์ซิงค์เรียบร้อยแล้ว",
                                    "ไม่มีไฟล์รออัปโหลด เกิด Conflict หรือมีข้อผิดพลาดในตอนนี้"
                                )
                            }
                            EmptyListPlaceholder(icon = icon, title = title, subtitle = subtitle)
                        } else {
                            when (state.viewMode) {
                                FileViewMode.LIST -> {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 20.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                                            itemsIndexed(filteredTracked, key = { _, it -> it.localKey }) { index, tracked ->
                                                TrackedFileListRow(
                                                    tracked = tracked,
                                                    onClick = { onTrackedFileClick(tracked) },
                                                    onForceSync = { onForceSync(tracked) },
                                                    onTogglePin = { onTogglePinTracked(tracked) },
                                                    onOpenConflict = { onOpenConflict(tracked) }
                                                )
                                                if (index < filteredTracked.lastIndex) {
                                                    HorizontalDivider(
                                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                                        modifier = Modifier.padding(horizontal = 14.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                FileViewMode.DETAILS -> {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 20.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Column(modifier = Modifier.fillMaxSize()) {
                                            DetailsTableHeader(
                                                sortField = state.sortField,
                                                sortAscending = state.sortAscending,
                                                onToggleSort = onToggleSort,
                                                modifiedLabel = "เปิดล่าสุด",
                                                actionWidth = 96.dp
                                            )
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                                itemsIndexed(filteredTracked, key = { _, it -> it.localKey }) { index, tracked ->
                                                    TrackedFileDetailsRow(
                                                        tracked = tracked,
                                                        onClick = { onTrackedFileClick(tracked) },
                                                        onForceSync = { onForceSync(tracked) },
                                                        onTogglePin = { onTogglePinTracked(tracked) },
                                                        onOpenConflict = { onOpenConflict(tracked) }
                                                    )
                                                    if (index < filteredTracked.lastIndex) {
                                                        HorizontalDivider(
                                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                                            modifier = Modifier.padding(horizontal = 14.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                FileViewMode.TILES -> {
                                    LazyVerticalGrid(
                                        columns = GridCells.Adaptive(minSize = 310.dp),
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        gridItems(filteredTracked, key = { it.localKey }) { tracked ->
                                            TrackedFileRow(
                                                tracked = tracked,
                                                onClick = { onTrackedFileClick(tracked) },
                                                onForceSync = { onForceSync(tracked) },
                                                onTogglePin = { onTogglePinTracked(tracked) },
                                                onOpenConflict = { onOpenConflict(tracked) }
                                            )
                                        }
                                    }
                                }

                                FileViewMode.GRID -> {
                                    LazyVerticalGrid(
                                        columns = GridCells.Adaptive(minSize = 172.dp),
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        gridItems(filteredTracked, key = { it.localKey }) { tracked ->
                                            TrackedFileGridCard(
                                                tracked = tracked,
                                                onClick = { onTrackedFileClick(tracked) },
                                                onForceSync = { onForceSync(tracked) },
                                                onTogglePin = { onTogglePinTracked(tracked) },
                                                onOpenConflict = { onOpenConflict(tracked) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // --- Dialogs ---

    if (showAddAccountDialog) {
        AddAccountProviderDialog(
            onDismiss = { showAddAccountDialog = false },
            onSelectProvider = { provider ->
                showAddAccountDialog = false
                onAddAccount(provider)
            }
        )
    }

    if (showCreateFileDialog) {
        CreateNewFileDialog(
            onDismiss = { showCreateFileDialog = false },
            onCreate = { type, name ->
                showCreateFileDialog = false
                onCreateNewFile(type, name)
            }
        )
    }

    if (showCreateFolderDialog) {
        TextInputDialog(
            title = "สร้างโฟลเดอร์ใหม่",
            label = "ชื่อโฟลเดอร์",
            initialValue = "",
            confirmText = "สร้าง",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                showCreateFolderDialog = false
                onCreateFolder(name)
            }
        )
    }

    renameTarget?.let { target ->
        TextInputDialog(
            title = "เปลี่ยนชื่อ",
            label = "ชื่อใหม่",
            initialValue = target.name,
            confirmText = "บันทึก",
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                onRenameItem(target, newName)
            }
        )
    }

    trashTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { trashTarget = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = SyncErrorRose
                )
            },
            title = { Text("ย้ายลงถังขยะ?") },
            text = {
                Text(
                    "ต้องการย้าย \"${target.name}\" ลงถังขยะบน Cloud หรือไม่? คุณยังสามารถกู้คืนจากถังขยะของผู้ให้บริการได้"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        trashTarget = null
                        onMoveToTrash(target)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SyncErrorRose)
                ) {
                    Text("ย้ายลงถังขยะ")
                }
            },
            dismissButton = {
                TextButton(onClick = { trashTarget = null }) {
                    Text("ยกเลิก")
                }
            }
        )
    }

    removeAccountTarget?.let { acc ->
        AlertDialog(
            onDismissRequest = { removeAccountTarget = null },
            title = { Text("นำบัญชีออก?") },
            text = {
                Text("ต้องการนำบัญชี ${acc.email} (${acc.provider.displayName}) ออกจากแอปหรือไม่? ไฟล์บน Cloud จะไม่ถูกลบ")
            },
            confirmButton = {
                Button(
                    onClick = {
                        removeAccountTarget = null
                        onRemoveAccount(acc)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SyncErrorRose)
                ) {
                    Text("นำบัญชีออก")
                }
            },
            dismissButton = {
                TextButton(onClick = { removeAccountTarget = null }) {
                    Text("ยกเลิก")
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
}

@Composable
private fun BrowserSidebar(
    state: BrowserUiState,
    onSelectAccount: (AccountEntity) -> Unit,
    onAddAccountClick: () -> Unit,
    onRemoveAccountClick: (AccountEntity) -> Unit,
    onSelectSidebarFilter: (SidebarFilter) -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(260.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // App Brand Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(RoyalBlue),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudDone,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column {
                Text(
                    text = "WPS Cloud Bridge",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "MatePad Companion",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Accounts Section
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "บัญชี Cloud",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )

                state.accounts.forEach { account ->
                    val isSelected = state.sidebarFilter == SidebarFilter.CLOUD_FILES &&
                        state.selectedAccount?.id == account.id
                    val providerColor = if (account.provider == CloudProviderType.ONEDRIVE) OneDriveBlue else GoogleDriveGreen
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectAccount(account) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent,
                        border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)) else null
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(providerColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (account.provider == CloudProviderType.ONEDRIVE) "OD" else "GD",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = providerColor
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = account.provider.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = account.email,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onRemoveAccountClick(account) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "นำบัญชีออก",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onAddAccountClick,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("เพิ่มบัญชี", style = MaterialTheme.typography.labelLarge)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Quick Filters
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "มุมมองด่วน",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )

                SidebarNavItem(
                    icon = Icons.Rounded.Cloud,
                    label = "ไฟล์ทั้งหมด",
                    selected = state.sidebarFilter == SidebarFilter.CLOUD_FILES,
                    onClick = { onSelectSidebarFilter(SidebarFilter.CLOUD_FILES) }
                )
                SidebarNavItem(
                    icon = Icons.Rounded.History,
                    label = "เปิดล่าสุด",
                    selected = state.sidebarFilter == SidebarFilter.RECENT_OPENED,
                    onClick = { onSelectSidebarFilter(SidebarFilter.RECENT_OPENED) }
                )
                SidebarNavItem(
                    icon = Icons.Rounded.PushPin,
                    label = "ปักหมุด Offline",
                    selected = state.sidebarFilter == SidebarFilter.PINNED_OFFLINE,
                    badgeCount = state.trackedFiles.count { it.isPinned }.takeIf { it > 0 },
                    onClick = { onSelectSidebarFilter(SidebarFilter.PINNED_OFFLINE) }
                )
                SidebarNavItem(
                    icon = Icons.Rounded.SyncProblem,
                    label = "รอซิงค์ / Conflict",
                    selected = state.sidebarFilter == SidebarFilter.PENDING_SYNC,
                    badgeCount = state.attentionCount.takeIf { it > 0 },
                    badgeColor = SyncConflictAmberDark,
                    onClick = { onSelectSidebarFilter(SidebarFilter.PENDING_SYNC) }
                )
            }
        }

        // Quota card for selected account
        state.selectedAccount?.let { account ->
            if (account.quotaTotalBytes > 0L) {
                val fraction = (account.quotaUsedBytes.toFloat() / account.quotaTotalBytes.toFloat())
                    .coerceIn(0f, 1f)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "พื้นที่ ${account.provider.displayName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${(fraction * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = if (account.provider == CloudProviderType.ONEDRIVE) OneDriveBlue else GoogleDriveGreen,
                            trackColor = MaterialTheme.colorScheme.outlineVariant
                        )
                        Text(
                            text = "${FileUtils.formatBytes(account.quotaUsedBytes)} / ${FileUtils.formatBytes(account.quotaTotalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Bottom Settings Button
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onOpenSettings),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Sync Log & ตั้งค่า",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun SidebarNavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    badgeCount: Int? = null,
    badgeColor: Color = RoyalBlue,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (badgeCount != null) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeColor
                ) {
                    Text(
                        text = badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowserTopBar(
    state: BrowserUiState,
    onNavigateBreadcrumb: (Int) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onRefresh: () -> Unit,
    onNewFolderClick: () -> Unit,
    onNewFileClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Title / Breadcrumbs
                if (state.sidebarFilter == SidebarFilter.CLOUD_FILES) {
                    BreadcrumbBar(
                        breadcrumbs = state.breadcrumbs,
                        onNavigate = onNavigateBreadcrumb,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    val heading = when (state.sidebarFilter) {
                        SidebarFilter.RECENT_OPENED -> "ไฟล์ที่เปิดล่าสุด"
                        SidebarFilter.PINNED_OFFLINE -> "ไฟล์ที่ปักหมุด Offline"
                        SidebarFilter.PENDING_SYNC -> "คิวรอซิงค์ / Conflict"
                        SidebarFilter.CLOUD_FILES -> ""
                    }
                    Text(
                        text = heading,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Search Bar (only in CLOUD_FILES with an account)
                if (state.sidebarFilter == SidebarFilter.CLOUD_FILES && state.selectedAccount != null) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        modifier = Modifier.width(230.dp),
                        placeholder = {
                            Text(
                                text = "ค้นหาไฟล์...",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        textStyle = MaterialTheme.typography.bodySmall,
                        trailingIcon = {
                            IconButton(onClick = onSubmitSearch) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "ค้นหา",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSubmitSearch() })
                    )

                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "รีเฟรช"
                        )
                    }

                    OutlinedButton(
                        onClick = onNewFolderClick,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CreateNewFolder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("โฟลเดอร์", style = MaterialTheme.typography.labelLarge)
                    }

                    Button(
                        onClick = onNewFileClick,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("สร้างไฟล์ใหม่", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun BreadcrumbBar(
    breadcrumbs: List<Breadcrumb>,
    onNavigate: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        breadcrumbs.forEachIndexed { index, crumb ->
            val isLast = index == breadcrumbs.lastIndex
            Text(
                text = crumb.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal,
                color = if (isLast) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = !isLast) { onNavigate(index) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                maxLines = 1
            )
            if (!isLast) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SortDropdownButton(
    sortField: FileSortField,
    sortAscending: Boolean,
    onToggleSort: (FileSortField) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable { expanded = true },
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SwapVert,
                    contentDescription = "เรียงลำดับ",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = sortField.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Icon(
                    imageVector = if (sortAscending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                    contentDescription = if (sortAscending) "น้อยไปมาก" else "มากไปน้อย",
                    tint = RoyalBlue,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            FileSortField.entries.forEach { field ->
                val isSelected = field == sortField
                DropdownMenuItem(
                    text = {
                        Text(
                            text = field.label,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    leadingIcon = {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = RoyalBlue,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Spacer(modifier = Modifier.size(18.dp))
                        }
                    },
                    trailingIcon = {
                        if (isSelected) {
                            Icon(
                                imageVector = if (sortAscending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                                contentDescription = null,
                                tint = RoyalBlue,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    },
                    onClick = {
                        expanded = false
                        onToggleSort(field)
                    }
                )
            }
        }
    }
}

@Composable
private fun ViewModeSegmentedControl(
    viewMode: FileViewMode,
    onSelectViewMode: (FileViewMode) -> Unit
) {
    val options = listOf(
        FileViewMode.LIST to Icons.AutoMirrored.Rounded.FormatListBulleted,
        FileViewMode.DETAILS to Icons.Rounded.TableRows,
        FileViewMode.TILES to Icons.Rounded.ViewModule,
        FileViewMode.GRID to Icons.Rounded.GridView
    )
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            options.forEach { (mode, icon) ->
                val selected = mode == viewMode
                Box(
                    modifier = Modifier
                        .size(width = 34.dp, height = 30.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (selected) RoyalBlue else Color.Transparent)
                        .clickable { onSelectViewMode(mode) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = mode.label,
                        tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailsTableHeader(
    sortField: FileSortField,
    sortAscending: Boolean,
    onToggleSort: (FileSortField) -> Unit,
    modifiedLabel: String = "แก้ไขล่าสุด",
    actionWidth: Dp = 44.dp
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SortableHeaderCell(
            label = "ชื่อ",
            field = FileSortField.NAME,
            activeField = sortField,
            ascending = sortAscending,
            onClick = { onToggleSort(FileSortField.NAME) },
            modifier = Modifier.weight(2.6f)
        )
        SortableHeaderCell(
            label = modifiedLabel,
            field = FileSortField.MODIFIED,
            activeField = sortField,
            ascending = sortAscending,
            onClick = { onToggleSort(FileSortField.MODIFIED) },
            modifier = Modifier.weight(1.1f)
        )
        SortableHeaderCell(
            label = "ประเภท",
            field = FileSortField.TYPE,
            activeField = sortField,
            ascending = sortAscending,
            onClick = { onToggleSort(FileSortField.TYPE) },
            modifier = Modifier.weight(0.95f)
        )
        SortableHeaderCell(
            label = "ขนาด",
            field = FileSortField.SIZE,
            activeField = sortField,
            ascending = sortAscending,
            onClick = { onToggleSort(FileSortField.SIZE) },
            modifier = Modifier.weight(0.75f),
            alignEnd = true
        )
        Text(
            text = "สถานะ",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1.0f),
            textAlign = TextAlign.Center,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(actionWidth))
    }
}

@Composable
private fun SortableHeaderCell(
    label: String,
    field: FileSortField,
    activeField: FileSortField,
    ascending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false
) {
    val active = field == activeField
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (active) RoyalBlue else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (active) {
            Spacer(modifier = Modifier.width(3.dp))
            Icon(
                imageVector = if (ascending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                contentDescription = null,
                tint = RoyalBlue,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun CloudItemListRow(
    item: CloudItem,
    tracked: TrackedFileEntity?,
    onClick: () -> Unit,
    onExportGoogleDoc: () -> Unit,
    onTogglePin: () -> Unit,
    onShareLink: () -> Unit,
    onRename: () -> Unit,
    onMoveToTrash: () -> Unit,
    onOpenConflict: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FileBadgeIcon(item = item, containerSize = 30.dp, iconSize = 17.dp)

        Text(
            text = item.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (item.isFolder) FontWeight.SemiBold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (tracked != null) {
            if (tracked.isPinned) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = "Offline",
                    tint = RoyalBlue,
                    modifier = Modifier.size(15.dp)
                )
            }
            SyncStatusChip(
                status = tracked.syncStatus,
                onClick = if (tracked.syncStatus == SyncStatus.CONFLICT) onOpenConflict else null
            )
        }

        CloudItemOverflowMenu(
            item = item,
            tracked = tracked,
            onClick = onClick,
            onExportGoogleDoc = onExportGoogleDoc,
            onTogglePin = onTogglePin,
            onShareLink = onShareLink,
            onRename = onRename,
            onMoveToTrash = onMoveToTrash
        )
    }
}

@Composable
private fun CloudItemDetailsRow(
    item: CloudItem,
    tracked: TrackedFileEntity?,
    onClick: () -> Unit,
    onExportGoogleDoc: () -> Unit,
    onTogglePin: () -> Unit,
    onShareLink: () -> Unit,
    onRename: () -> Unit,
    onMoveToTrash: () -> Unit,
    onOpenConflict: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (tracked?.syncStatus == SyncStatus.CONFLICT) SyncConflictAmberSoft.copy(alpha = 0.45f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.weight(2.6f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FileBadgeIcon(item = item, containerSize = 32.dp, iconSize = 18.dp)
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (item.isFolder) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Text(
            text = if (item.modifiedTimeMillis > 0L) formatTimestamp(item.modifiedTimeMillis) else "-",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.1f)
        )

        Text(
            text = resolveFileTypeLabel(item.extension, item.mimeType, item.isFolder),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.95f)
        )

        Text(
            text = when {
                item.isFolder -> "-"
                item.isGoogleNativeDoc -> "Cloud"
                item.sizeBytes > 0L -> FileUtils.formatBytes(item.sizeBytes)
                else -> "-"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.weight(0.75f)
        )

        Row(
            modifier = Modifier.weight(1.0f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (tracked != null) {
                if (tracked.isPinned) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = "Offline",
                        tint = RoyalBlue,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                SyncStatusChip(
                    status = tracked.syncStatus,
                    onClick = if (tracked.syncStatus == SyncStatus.CONFLICT) onOpenConflict else null
                )
            } else {
                Text(
                    text = "-",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }

        Box(modifier = Modifier.width(44.dp), contentAlignment = Alignment.Center) {
            CloudItemOverflowMenu(
                item = item,
                tracked = tracked,
                onClick = onClick,
                onExportGoogleDoc = onExportGoogleDoc,
                onTogglePin = onTogglePin,
                onShareLink = onShareLink,
                onRename = onRename,
                onMoveToTrash = onMoveToTrash
            )
        }
    }
}

@Composable
private fun CloudItemTileCard(
    item: CloudItem,
    tracked: TrackedFileEntity?,
    onClick: () -> Unit,
    onExportGoogleDoc: () -> Unit,
    onTogglePin: () -> Unit,
    onShareLink: () -> Unit,
    onRename: () -> Unit,
    onMoveToTrash: () -> Unit,
    onOpenConflict: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (tracked?.syncStatus == SyncStatus.CONFLICT) SyncConflictAmber else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FileBadgeIcon(item = item, containerSize = 42.dp, iconSize = 23.dp)

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildString {
                    if (!item.isFolder && !item.isGoogleNativeDoc && item.sizeBytes > 0L) {
                        append(FileUtils.formatBytes(item.sizeBytes))
                    } else if (item.isGoogleNativeDoc) {
                        append("Google Native")
                    } else if (item.isFolder) {
                        append("โฟลเดอร์")
                    }
                    if (item.modifiedTimeMillis > 0L) {
                        if (isNotEmpty()) append(" • ")
                        append(formatTimestamp(item.modifiedTimeMillis))
                    }
                }
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (tracked != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        if (tracked.isPinned) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PushPin,
                                        contentDescription = null,
                                        tint = RoyalBlue,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = "Offline",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = RoyalBlue,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        SyncStatusChip(
                            status = tracked.syncStatus,
                            onClick = if (tracked.syncStatus == SyncStatus.CONFLICT) onOpenConflict else null
                        )
                    }
                }
            }

            CloudItemOverflowMenu(
                item = item,
                tracked = tracked,
                onClick = onClick,
                onExportGoogleDoc = onExportGoogleDoc,
                onTogglePin = onTogglePin,
                onShareLink = onShareLink,
                onRename = onRename,
                onMoveToTrash = onMoveToTrash
            )
        }
    }
}

@Composable
private fun CloudItemGridCard(
    item: CloudItem,
    tracked: TrackedFileEntity?,
    onClick: () -> Unit,
    onExportGoogleDoc: () -> Unit,
    onTogglePin: () -> Unit,
    onShareLink: () -> Unit,
    onRename: () -> Unit,
    onMoveToTrash: () -> Unit,
    onOpenConflict: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (tracked?.syncStatus == SyncStatus.CONFLICT) SyncConflictAmber else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(modifier = Modifier.padding(start = 4.dp)) {
                    if (tracked?.isPinned == true) {
                        Icon(
                            imageVector = Icons.Rounded.PushPin,
                            contentDescription = "Offline",
                            tint = RoyalBlue,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                CloudItemOverflowMenu(
                    item = item,
                    tracked = tracked,
                    onClick = onClick,
                    onExportGoogleDoc = onExportGoogleDoc,
                    onTogglePin = onTogglePin,
                    onShareLink = onShareLink,
                    onRename = onRename,
                    onMoveToTrash = onMoveToTrash
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FileBadgeIcon(item = item, containerSize = 58.dp, iconSize = 32.dp)

                Text(
                    text = item.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (item.isFolder) FontWeight.SemiBold else FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )

                val meta = when {
                    item.isFolder -> "โฟลเดอร์"
                    item.isGoogleNativeDoc -> "Google Native"
                    item.sizeBytes > 0L -> FileUtils.formatBytes(item.sizeBytes)
                    else -> formatTimestamp(item.modifiedTimeMillis)
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (tracked != null) {
                    SyncStatusChip(
                        status = tracked.syncStatus,
                        onClick = if (tracked.syncStatus == SyncStatus.CONFLICT) onOpenConflict else null
                    )
                } else {
                    Spacer(modifier = Modifier.height(22.dp))
                }
            }
        }
    }
}

@Composable
private fun CloudItemOverflowMenu(
    item: CloudItem,
    tracked: TrackedFileEntity?,
    onClick: () -> Unit,
    onExportGoogleDoc: () -> Unit,
    onTogglePin: () -> Unit,
    onShareLink: () -> Unit,
    onRename: () -> Unit,
    onMoveToTrash: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box {
        IconButton(
            onClick = { menuExpanded = true },
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "ตัวเลือกเพิ่มเติม",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            if (!item.isFolder) {
                DropdownMenuItem(
                    text = { Text(if (item.isGoogleNativeDoc) "เปิดใน Google Docs" else "เปิดใน WPS PC") },
                    leadingIcon = { Icon(Icons.Rounded.OpenInNew, null) },
                    onClick = {
                        menuExpanded = false
                        onClick()
                    }
                )
                if (item.isGoogleNativeDoc) {
                    DropdownMenuItem(
                        text = { Text("Export เป็น Office แล้วเปิดใน WPS") },
                        leadingIcon = { Icon(Icons.Rounded.SaveAs, null) },
                        onClick = {
                            menuExpanded = false
                            onExportGoogleDoc()
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text(if (tracked?.isPinned == true) "ยกเลิกปักหมุด Offline" else "ปักหมุด Offline") },
                    leadingIcon = { Icon(Icons.Rounded.PushPin, null) },
                    onClick = {
                        menuExpanded = false
                        onTogglePin()
                    }
                )
            }
            DropdownMenuItem(
                text = { Text("แชร์ลิงก์") },
                leadingIcon = { Icon(Icons.Rounded.Link, null) },
                onClick = {
                    menuExpanded = false
                    onShareLink()
                }
            )
            DropdownMenuItem(
                text = { Text("เปลี่ยนชื่อ") },
                leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                onClick = {
                    menuExpanded = false
                    onRename()
                }
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("ย้ายลงถังขยะ", color = SyncErrorRose) },
                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = SyncErrorRose) },
                onClick = {
                    menuExpanded = false
                    onMoveToTrash()
                }
            )
        }
    }
}

@Composable
private fun TrackedFileListRow(
    tracked: TrackedFileEntity,
    onClick: () -> Unit,
    onForceSync: () -> Unit,
    onTogglePin: () -> Unit,
    onOpenConflict: () -> Unit
) {
    val ext = tracked.fileName.substringAfterLast('.', "").lowercase()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FileTypeSquareBadge(
            ext = ext,
            mimeType = tracked.mimeType,
            isFolder = false,
            containerSize = 30.dp,
            iconSize = 17.dp
        )
        Text(
            text = tracked.fileName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = tracked.provider.displayName,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        SyncStatusChip(
            status = tracked.syncStatus,
            onClick = if (tracked.syncStatus == SyncStatus.CONFLICT) onOpenConflict else null
        )
        IconButton(onClick = onForceSync, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = Icons.Rounded.Sync,
                contentDescription = "Force Sync",
                tint = RoyalBlue,
                modifier = Modifier.size(18.dp)
            )
        }
        IconButton(onClick = onTogglePin, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = Icons.Rounded.PushPin,
                contentDescription = if (tracked.isPinned) "ยกเลิกปักหมุด" else "ปักหมุด Offline",
                tint = if (tracked.isPinned) RoyalBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun TrackedFileDetailsRow(
    tracked: TrackedFileEntity,
    onClick: () -> Unit,
    onForceSync: () -> Unit,
    onTogglePin: () -> Unit,
    onOpenConflict: () -> Unit
) {
    val ext = tracked.fileName.substringAfterLast('.', "").lowercase()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (tracked.syncStatus == SyncStatus.CONFLICT) SyncConflictAmberSoft.copy(alpha = 0.45f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.weight(2.6f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FileTypeSquareBadge(
                ext = ext,
                mimeType = tracked.mimeType,
                isFolder = false,
                containerSize = 32.dp,
                iconSize = 18.dp
            )
            Column {
                Text(
                    text = tracked.fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = tracked.provider.displayName + if (tracked.remotePathDisplay.isNotBlank()) " / ${tracked.remotePathDisplay}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = formatTimestamp(tracked.lastOpenedAt).ifEmpty { "-" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.weight(1.1f)
        )
        Text(
            text = resolveFileTypeLabel(ext, tracked.mimeType, isFolder = false),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.weight(0.95f)
        )
        Text(
            text = FileUtils.formatBytes(tracked.fileSizeBytes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.weight(0.75f)
        )
        Box(modifier = Modifier.weight(1.0f), contentAlignment = Alignment.Center) {
            SyncStatusChip(
                status = tracked.syncStatus,
                onClick = if (tracked.syncStatus == SyncStatus.CONFLICT) onOpenConflict else null
            )
        }
        Row(
            modifier = Modifier.width(96.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onForceSync, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = "Force Sync",
                    tint = RoyalBlue,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = onTogglePin, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = if (tracked.isPinned) "ยกเลิกปักหมุด" else "ปักหมุด Offline",
                    tint = if (tracked.isPinned) RoyalBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun TrackedFileGridCard(
    tracked: TrackedFileEntity,
    onClick: () -> Unit,
    onForceSync: () -> Unit,
    onTogglePin: () -> Unit,
    onOpenConflict: () -> Unit
) {
    val ext = tracked.fileName.substringAfterLast('.', "").lowercase()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (tracked.syncStatus == SyncStatus.CONFLICT) SyncConflictAmber else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onTogglePin, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = "ปักหมุด Offline",
                        tint = if (tracked.isPinned) RoyalBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(onClick = onForceSync, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = "Force Sync",
                        tint = RoyalBlue,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            FileTypeSquareBadge(
                ext = ext,
                mimeType = tracked.mimeType,
                isFolder = false,
                containerSize = 54.dp,
                iconSize = 30.dp
            )

            Text(
                text = tracked.fileName,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = "${tracked.provider.displayName} • ${FileUtils.formatBytes(tracked.fileSizeBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            SyncStatusChip(
                status = tracked.syncStatus,
                onClick = if (tracked.syncStatus == SyncStatus.CONFLICT) onOpenConflict else null
            )
        }
    }
}

@Composable
private fun TrackedFileRow(
    tracked: TrackedFileEntity,
    onClick: () -> Unit,
    onForceSync: () -> Unit,
    onTogglePin: () -> Unit,
    onOpenConflict: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (tracked.syncStatus == SyncStatus.CONFLICT) SyncConflictAmber else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val ext = tracked.fileName.substringAfterLast('.', "").lowercase()
            FileTypeSquareBadge(ext = ext, mimeType = tracked.mimeType, isFolder = false)

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = tracked.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(tracked.provider.displayName)
                        if (tracked.remotePathDisplay.isNotBlank()) {
                            append(" / ")
                            append(tracked.remotePathDisplay)
                        }
                        append(" • ")
                        append(FileUtils.formatBytes(tracked.fileSizeBytes))
                        append(" • เปิดล่าสุด ")
                        append(formatTimestamp(tracked.lastOpenedAt))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!tracked.lastError.isNullOrBlank() && tracked.syncStatus == SyncStatus.ERROR) {
                    Text(
                        text = tracked.lastError,
                        style = MaterialTheme.typography.labelSmall,
                        color = SyncErrorRose,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            SyncStatusChip(
                status = tracked.syncStatus,
                onClick = if (tracked.syncStatus == SyncStatus.CONFLICT) onOpenConflict else null
            )

            if (tracked.syncStatus == SyncStatus.CONFLICT) {
                Button(
                    onClick = onOpenConflict,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = SyncConflictAmberDark),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("จัดการ Conflict", style = MaterialTheme.typography.labelMedium)
                }
            } else {
                IconButton(onClick = onForceSync) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = "Force Sync",
                        tint = RoyalBlue
                    )
                }
            }

            IconButton(onClick = onTogglePin) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = if (tracked.isPinned) "ยกเลิกปักหมุด" else "ปักหมุด Offline",
                    tint = if (tracked.isPinned) RoyalBlue else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun FileBadgeIcon(
    item: CloudItem,
    containerSize: Dp = 40.dp,
    iconSize: Dp = 22.dp
) {
    FileTypeSquareBadge(
        ext = item.extension,
        mimeType = item.mimeType,
        isFolder = item.isFolder,
        containerSize = containerSize,
        iconSize = iconSize
    )
}

@Composable
private fun FileTypeSquareBadge(
    ext: String,
    mimeType: String,
    isFolder: Boolean,
    containerSize: Dp = 40.dp,
    iconSize: Dp = 22.dp
) {
    val (bg, icon) = when {
        isFolder -> BadgeFolderAmber to Icons.Rounded.Folder
        mimeType == CloudItem.GOOGLE_DOC_MIME -> BadgeGoogleDocBlue to Icons.Rounded.Description
        mimeType == CloudItem.GOOGLE_SHEET_MIME -> BadgeGoogleSheetGreen to Icons.Rounded.TableChart
        mimeType == CloudItem.GOOGLE_SLIDE_MIME -> BadgeGoogleSlideAmber to Icons.Rounded.Slideshow
        ext in setOf("docx", "doc", "wps", "rtf") -> BadgeWordBlue to Icons.Rounded.Description
        ext in setOf("xlsx", "xls", "et", "csv") -> BadgeExcelGreen to Icons.Rounded.TableChart
        ext in setOf("pptx", "ppt", "dps") -> BadgePptOrange to Icons.Rounded.Slideshow
        ext == "pdf" -> BadgePdfRed to Icons.Rounded.PictureAsPdf
        else -> BadgeGenericSlate to Icons.Rounded.InsertDriveFile
    }

    val corner = (containerSize.value * 0.25f).dp.coerceIn(7.dp, 14.dp)
    Box(
        modifier = Modifier
            .size(containerSize)
            .clip(RoundedCornerShape(corner))
            .background(bg.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = bg,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
private fun SyncStatusChip(
    status: SyncStatus,
    onClick: (() -> Unit)? = null
) {
    val (bg, fg, icon, label) = when (status) {
        SyncStatus.SYNCED -> Quad(SyncSyncedEmeraldSoft, Color(0xFF065F46), Icons.Rounded.CheckCircle, "Synced")
        SyncStatus.PENDING_UPLOAD -> Quad(SyncUploadingSkySoft, Color(0xFF0369A1), Icons.Rounded.CloudQueue, "รอซิงค์")
        SyncStatus.UPLOADING -> Quad(SyncUploadingSkySoft, SyncUploadingSky, Icons.Rounded.CloudSync, "กำลังอัปโหลด")
        SyncStatus.CONFLICT -> Quad(SyncConflictAmberSoft, Color(0xFF92400E), Icons.Rounded.WarningAmber, "Conflict")
        SyncStatus.ERROR -> Quad(SyncErrorRoseSoft, Color(0xFF991B1B), Icons.Rounded.CloudOff, "ผิดพลาด")
    }

    Surface(
        modifier = if (onClick != null) Modifier.clip(RoundedCornerShape(999.dp)).clickable(onClick = onClick) else Modifier,
        shape = RoundedCornerShape(999.dp),
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = fg, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun NoAccountEmptyState(onAddAccount: (CloudProviderType) -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cloud,
                        contentDescription = null,
                        tint = RoyalBlue,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Text(
                    text = "ยังไม่ได้เชื่อมต่อบัญชี Cloud",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "เชื่อมต่อ OneDrive หรือ Google Drive เพื่อเปิด แก้ไข และ Auto-Sync ไฟล์กับ WPS Office PC",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { onAddAccount(CloudProviderType.ONEDRIVE) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = OneDriveBlue)
                    ) {
                        Text("เพิ่มบัญชี OneDrive")
                    }
                    Button(
                        onClick = { onAddAccount(CloudProviderType.GOOGLE_DRIVE) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = GoogleDriveGreen)
                    ) {
                        Text("เพิ่มบัญชี Google Drive")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyListPlaceholder(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(48.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AddAccountProviderDialog(
    onDismiss: () -> Unit,
    onSelectProvider: (CloudProviderType) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("เลือกผู้ให้บริการ Cloud") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ProviderOptionCard(
                    title = "Microsoft OneDrive",
                    subtitle = "รองรับไฟล์ Word, Excel, PowerPoint, PDF ผ่าน Graph API",
                    badgeText = "OD",
                    accentColor = OneDriveBlue,
                    softColor = OneDriveBlueSoft,
                    onClick = { onSelectProvider(CloudProviderType.ONEDRIVE) }
                )
                ProviderOptionCard(
                    title = "Google Drive",
                    subtitle = "รองรับไฟล์ Office/PDF และ Export Google Docs เปิดใน WPS",
                    badgeText = "GD",
                    accentColor = GoogleDriveGreen,
                    softColor = GoogleDriveSoft,
                    onClick = { onSelectProvider(CloudProviderType.GOOGLE_DRIVE) }
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ปิด")
            }
        }
    )
}

@Composable
private fun ProviderOptionCard(
    title: String,
    subtitle: String,
    badgeText: String,
    accentColor: Color,
    softColor: Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(softColor),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CreateNewFileDialog(
    onDismiss: () -> Unit,
    onCreate: (NewDocumentType, String) -> Unit
) {
    var selectedType by remember { mutableStateOf(NewDocumentType.WORD) }
    var fileName by remember { mutableStateOf("เอกสารใหม่") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("สร้างไฟล์ใหม่บน Cloud") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("ชื่อไฟล์ (ไม่ต้องใส่นามสกุล)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NewDocumentType.entries.forEach { docType ->
                        val isSelected = selectedType == docType
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedType = docType },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) RoyalBlue else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { selectedType = docType }
                                )
                                Text(
                                    text = docType.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(selectedType, fileName.ifBlank { "เอกสารใหม่" }) },
                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
            ) {
                Text("สร้างและเปิดใน WPS")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ยกเลิก")
            }
        }
    )
}

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember { mutableStateOf(initialValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(value.trim()) },
                enabled = value.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ยกเลิก")
            }
        }
    )
}

@Composable
private fun ConflictResolutionDialog(
    prompt: ConflictPrompt,
    onResolve: (ConflictResolutionChoice) -> Unit,
    onDismiss: () -> Unit
) {
    val tracked = prompt.trackedFile
    val remote = prompt.remoteItem

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = SyncConflictAmberDark,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = "ตรวจพบ Conflict: ไฟล์ถูกแก้จากเครื่องอื่น",
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "ไฟล์ \"${tracked.fileName}\" บน ${tracked.provider.displayName} มีการเปลี่ยนแปลงตั้งแต่เปิดใช้งานล่าสุด โปรดเลือกวิธีจัดการ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("เวอร์ชันบน MatePad", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = "${FileUtils.formatBytes(tracked.fileSizeBytes)} • ${formatTimestamp(tracked.lastOpenedAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (remote != null) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("เวอร์ชันบน Cloud", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = "${FileUtils.formatBytes(remote.sizeBytes)} • ${formatTimestamp(remote.modifiedTimeMillis)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onResolve(ConflictResolutionChoice.SAFE_COPY) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
                    ) {
                        Text("บันทึกแยกเป็นไฟล์ใหม่ (แนะนำ • ปลอดภัยสุด)")
                    }
                    OutlinedButton(
                        onClick = { onResolve(ConflictResolutionChoice.OVERWRITE_CLOUD) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SyncConflictAmberDark)
                    ) {
                        Text("เขียนทับไฟล์บน Cloud ด้วยเวอร์ชัน MatePad", color = SyncConflictAmberDark)
                    }
                    OutlinedButton(
                        onClick = { onResolve(ConflictResolutionChoice.DOWNLOAD_REMOTE) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("ยกเลิกการแก้และโหลดเวอร์ชัน Cloud")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ตัดสินใจภายหลัง")
            }
        }
    )
}

private fun formatTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    return SimpleDateFormat("dd MMM HH:mm", Locale.forLanguageTag("th-TH")).format(Date(millis))
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
