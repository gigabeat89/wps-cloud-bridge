package th.gigabeat.wpscloudbridge.ui.browser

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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*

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
    onToggleFolderSort: (FileSortField) -> Unit,
    onGroupFolders: (Boolean) -> Unit,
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
    var showAddAccountDialog by rememberSaveable { mutableStateOf(false) }
    var newType by rememberSaveable { mutableStateOf<NewDocumentType?>(null) }
    var showCreateFolderDialog by rememberSaveable { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<CloudItem?>(null) }
    var trashTarget by remember { mutableStateOf<CloudItem?>(null) }
    var removeAccountTarget by remember { mutableStateOf<AccountEntity?>(null) }

    val scope = rememberCoroutineScope()
    var pinned by rememberSaveable { mutableStateOf(true) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val cloud = state.sidebarFilter == SidebarFilter.CLOUD_FILES
    val close = { if (drawer.isOpen) scope.launch { drawer.close() }; Unit }
    BackHandler(enabled = !drawer.isOpen && (!cloud || state.breadcrumbs.size > 1 || state.searchQuery.isNotBlank())) {
        when {
            !cloud -> onSelectSidebarFilter(SidebarFilter.CLOUD_FILES)
            state.searchQuery.isNotBlank() -> { onSearchQueryChange(""); onSubmitSearch() }
            else -> onNavigateBreadcrumb(state.breadcrumbs.lastIndex - 1)
        }
    }
    val sidebar: @Composable (Modifier) -> Unit = { modifier ->
        BrowserSidebar(state, modifier,
            select = { close(); onSelectAccount(it) },
            add = { close(); showAddAccountDialog = true },
            remove = { removeAccountTarget = it },
            navigate = { close(); onSelectSidebarFilter(it) },
            settings = { close(); onOpenSettings() })
    }
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val large = maxWidth >= 980.dp
        LaunchedEffect(large) { if (large && drawer.isOpen) drawer.close() }
        val sideWidth = (maxWidth * .215f).coerceIn(284.dp, 360.dp)
        ModalNavigationDrawer(
            drawerState = drawer, gesturesEnabled = !large,
            drawerContent = {
                if (!large) ModalDrawerSheet(drawerState = drawer, modifier = Modifier.width(310.dp),
                    windowInsets = WindowInsets(0)) { sidebar(Modifier.fillMaxWidth()) }
            }
        ) {
            Row(Modifier.fillMaxSize()) {
                if (large && pinned) {
                    sidebar(Modifier.width(sideWidth))
                    VerticalDivider()
                }
                Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = when {
                    this@BoxWithConstraints.maxWidth > 1250.dp -> 44.dp
                    this@BoxWithConstraints.maxWidth >= 700.dp -> 28.dp
                    else -> 14.dp
                })) {
                    BrowserHeader(state, toggle = {
                        if (large) pinned = !pinned else scope.launch { drawer.open() }
                    }, { onSelectSidebarFilter(SidebarFilter.CLOUD_FILES) }, onNavigateBreadcrumb, onSearchQueryChange, onSubmitSearch, onRefresh, onSelectViewMode,
                        folder = { showCreateFolderDialog = true }, create = { newType = it })
                    if (state.isLoading || state.isWorking) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (state.isWorking) state.workingMessage?.let {
                        Text(it, Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.primary)
                    }
                    state.errorMessage?.let {
                        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(it, Modifier.weight(1f).heightIn(max = 100.dp).verticalScroll(rememberScrollState()),
                                color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                            TextButton(onRefresh) { Text("ลองใหม่") }
                        }
                    }
                    if (state.accounts.isEmpty() && cloud) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            BridgeMark(84.dp)
                            Text("เชื่อมต่อคลาวด์ของคุณ", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.headlineMedium)
                            Text("เปิดเอกสารใน WPS แล้วซิงก์กลับไปยังบัญชีเดิม", Modifier.padding(top = 6.dp, bottom = 20.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                            CloudProviderType.entries.forEach { provider ->
                                OutlinedButton({ onAddAccount(provider) }, Modifier.width(263.dp).padding(vertical = 4.dp).heightIn(min = 52.dp)) {
                                    ProviderIcon(provider)
                                    Text("เชื่อมต่อ ${provider.displayName}", Modifier.padding(start = 12.dp))
                                }
                            }
                        }
                    } else {
                        BrowserFiles(state, onSelectTypeFilter, onToggleSort, onToggleFolderSort, onGroupFolders, onSelectViewMode,
                            FileActions(onItemClick, onTrackedFileClick, onExportGoogleDoc, onTogglePinItem,
                                onTogglePinTracked, onForceSync, onOpenConflict, onShareLink,
                                rename = { renameTarget = it }, trash = { trashTarget = it }))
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
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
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
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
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
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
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
