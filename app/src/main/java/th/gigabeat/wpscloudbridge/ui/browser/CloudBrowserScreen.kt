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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import th.gigabeat.wpscloudbridge.R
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
    onSetOrder: (FileOrder) -> Unit,
    onSetFolderOrder: (FileOrder) -> Unit,
    onGroupFolders: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onItemClick: (CloudItem) -> Unit,
    onTrackedFileClick: (TrackedFileEntity) -> Unit,
    onExportGoogleDoc: (CloudItem) -> Unit,
    onCreateNewFile: (NewDocumentType, String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameItem: (CloudItem, String) -> Unit,
    onMoveToTrash: (CloudItem) -> Unit,
    onMoveItemsToTrash: (List<CloudItem>) -> Unit,
    onToggleSelectItem: (CloudItem) -> Unit,
    onToggleSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onCutItems: (List<CloudItem>) -> Unit,
    onCopyItems: (List<CloudItem>) -> Unit,
    onClearClipboard: () -> Unit,
    onPasteClipboard: () -> Unit,
    onResolveGoogleNativeChoice: (GoogleNativeCrossCloudChoice?) -> Unit,
    onResolveDuplicateChoice: (DuplicateResolution?, Boolean) -> Unit,
    onSetTransferMinimized: (Boolean) -> Unit,
    onCancelTransfer: () -> Unit,
    onShareLink: (CloudItem) -> Unit,
    onTogglePinItem: (CloudItem) -> Unit,
    onTogglePinFolder: (CloudItem) -> Unit,
    onTogglePinCurrentFolder: () -> Unit,
    onOpenPinnedFolder: (PinnedFolder) -> Unit,
    onUnpinFolder: (PinnedFolder) -> Unit,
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
    var trashTargets by remember { mutableStateOf<List<CloudItem>>(emptyList()) }
    var removeAccountTarget by remember { mutableStateOf<AccountEntity?>(null) }

    val scope = rememberCoroutineScope()
    var pinned by rememberSaveable { mutableStateOf(true) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val cloud = state.sidebarFilter == SidebarFilter.CLOUD_FILES
    val close = { if (drawer.isOpen) scope.launch { drawer.close() }; Unit }
    BackHandler(enabled = !drawer.isOpen && (state.isSelectionMode || !cloud || state.breadcrumbs.size > 1 || state.searchQuery.isNotBlank())) {
        when {
            state.isSelectionMode -> onClearSelection()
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
            openPinned = { close(); onOpenPinnedFolder(it) },
            unpinFolder = onUnpinFolder,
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
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize().padding(horizontal = when {
                        this@BoxWithConstraints.maxWidth > 1250.dp -> 44.dp
                        this@BoxWithConstraints.maxWidth >= 700.dp -> 28.dp
                        else -> 14.dp
                    })) {
                        if (state.isSelectionMode) {
                            val visibleIds = state.filteredItems.map { it.id }
                            val allSelected = visibleIds.isNotEmpty() && visibleIds.all { it in state.selectedItemIds }
                            SelectionActionBar(
                                selectedCount = state.selectedItemIds.size,
                                allSelected = allSelected,
                                onClear = onClearSelection,
                                onToggleSelectAll = onToggleSelectAll,
                                onCut = { onCutItems(state.selectedItems) },
                                onCopy = { onCopyItems(state.selectedItems) },
                                onDelete = { trashTargets = state.selectedItems }
                            )
                        } else {
                            BrowserHeader(state, toggle = {
                                if (large) pinned = !pinned else scope.launch { drawer.open() }
                            }, { onSelectSidebarFilter(SidebarFilter.CLOUD_FILES) }, onNavigateBreadcrumb, onSearchQueryChange, onSubmitSearch, onRefresh, onSelectViewMode,
                                folder = { showCreateFolderDialog = true }, create = { newType = it },
                                togglePinCurrent = onTogglePinCurrentFolder)
                        }
                        if (state.transferState.isRunning && state.transferState.isMinimized) {
                            TransferMinimizedBanner(
                                state = state.transferState,
                                onExpand = { onSetTransferMinimized(false) },
                                onCancel = onCancelTransfer
                            )
                        }
                        if (state.isLoading || state.isWorking) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (state.isWorking) state.workingMessage?.let {
                            Text(it, Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.primary)
                        }
                        state.errorMessage?.let {
                            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(it, Modifier.weight(1f).heightIn(max = 100.dp).verticalScroll(rememberScrollState()),
                                    color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                                TextButton(onRefresh) { Text(stringResource(R.string.retry)) }
                            }
                        }
                        if (state.accounts.isEmpty() && cloud) {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                BridgeMark(84.dp)
                                Text(stringResource(R.string.connect_cloud), Modifier.padding(top = 20.dp), style = MaterialTheme.typography.headlineMedium)
                                Text(stringResource(R.string.connect_description), Modifier.padding(top = 6.dp, bottom = 20.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                CloudProviderType.entries.forEach { provider ->
                                    OutlinedButton({ onAddAccount(provider) }, Modifier.width(263.dp).padding(vertical = 4.dp).heightIn(min = 52.dp)) {
                                        ProviderIcon(provider)
                                        Text(stringResource(R.string.connect_provider, provider.displayName), Modifier.padding(start = 12.dp))
                                    }
                                }
                            }
                        } else {
                            BrowserFiles(state, onSelectTypeFilter, onSetOrder, onSetFolderOrder, onGroupFolders, onSelectViewMode,
                                FileActions(
                                    open = onItemClick,
                                    openTracked = onTrackedFileClick,
                                    export = onExportGoogleDoc,
                                    pin = onTogglePinItem,
                                    pinFolder = onTogglePinFolder,
                                    pinTracked = onTogglePinTracked,
                                    sync = onForceSync,
                                    conflict = onOpenConflict,
                                    share = onShareLink,
                                    rename = { renameTarget = it },
                                    cut = { onCutItems(listOf(it)) },
                                    copy = { onCopyItems(listOf(it)) },
                                    trash = { trashTargets = listOf(it) },
                                    toggleSelect = onToggleSelectItem
                                )
                            )
                        }
                    }
                    state.clipboard?.let { clip ->
                        if (!state.isSelectionMode) {
                            ClipboardFloatingBar(
                                clipboard = clip,
                                canPaste = cloud && state.selectedAccount != null,
                                isBusy = state.transferState.isRunning,
                                onPaste = onPasteClipboard,
                                onCancel = onClearClipboard,
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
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
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                onRenameItem(target, newName)
            }
        )
    }

    if (trashTargets.isNotEmpty()) {
        val targets = trashTargets
        AlertDialog(
            onDismissRequest = { trashTargets = emptyList() },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(stringResource(R.string.trash_title)) },
            text = {
                Text(
                    if (targets.size == 1) stringResource(R.string.trash_confirmation, targets.first().name)
                    else stringResource(R.string.trash_multi_confirmation, targets.size)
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
                    Text(stringResource(R.string.trash))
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
}
