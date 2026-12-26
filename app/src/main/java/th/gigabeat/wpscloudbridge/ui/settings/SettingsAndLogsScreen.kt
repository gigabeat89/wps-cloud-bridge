package th.gigabeat.wpscloudbridge.ui.settings

import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import th.gigabeat.wpscloudbridge.AppLanguage
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.auth.OAuthClientConfig
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.sync.CacheManager
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator.LinkDuplicateResolution
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator.LinkLocalOutcome
import th.gigabeat.wpscloudbridge.ui.browser.AddAccountProviderDialog
import th.gigabeat.wpscloudbridge.ui.onboarding.AccessList
import th.gigabeat.wpscloudbridge.ui.onboarding.AccessOption
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File

private enum class SettingsSection(val title: Int, val icon: ImageVector) {
    GENERAL(R.string.settings_general, Icons.Outlined.Palette),
    ACCOUNTS(R.string.settings_accounts, Icons.Outlined.AccountCircle),
    SYNC(R.string.settings_sync, Icons.Outlined.CloudSync),
    STORAGE(R.string.local_storage, Icons.Outlined.Storage),
    ACCESS(R.string.permissions, Icons.Outlined.VerifiedUser),
    ABOUT(R.string.settings_about, Icons.Outlined.Info)
}

@Composable
fun SettingsAndLogsScreen(
    state: SettingsUiState,
    openStorageSignal: Int = 0,
    options: List<AccessOption>,
    battery: () -> Unit,
    onTheme: (Boolean?) -> Unit,
    language: AppLanguage,
    onLanguage: (AppLanguage) -> Unit,
    onFloatingPillEnabledChange: (Boolean) -> Unit = {},
    onBack: () -> Unit,
    onAddAccount: (CloudProviderType) -> Unit,
    onReauthenticateAccount: (AccountEntity) -> Unit = {},
    onRenameAccount: (AccountEntity, String) -> Unit = { _, _ -> },
    onRemoveAccount: (AccountEntity) -> Unit = {},
    onReorderAccounts: (List<String>) -> Unit = {},
    onDebounceSecondsChange: (Float) -> Unit,
    onCacheMaxAgeDaysChange: (Int) -> Unit,
    onCacheMaxSizeMbChange: (Int) -> Unit,
    onLocalScanPathChange: (String) -> Unit = {},
    onLocalScanIncludeSubfoldersChange: (Boolean) -> Unit = {},
    onResetLocalScanPath: () -> Unit = {},
    onRefreshLocalScanFiles: () -> Unit = {},
    onListCloudFolders: (AccountEntity, String?, (Result<List<CloudItem>>) -> Unit) -> Unit = { _, _, cb -> cb(Result.success(emptyList())) },
    onLinkLocalFile: (File, AccountEntity, String?, String, Boolean, LinkDuplicateResolution, (LinkLocalOutcome) -> Unit) -> Unit = { _, _, _, _, _, _, _ -> },
    onClearCacheNow: () -> Unit,
    onClearAllOfflineFiles: () -> Unit,
    onRetryUpload: (TrackedFileEntity) -> Unit,
    onResolveConflict: (TrackedFileEntity) -> Unit = {},
    onSaveCustomOAuthClientIds: (String, String) -> Unit,
    onResetCustomOAuthClientIds: () -> Unit,
    onCopyText: (String, String) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val context = LocalContext.current
    val prefs = state.settings
    var clear by rememberSaveable { mutableStateOf(false) }
    var clearOfflineFull by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var historyExpanded by rememberSaveable { mutableStateOf(false) }
    var editScanPath by rememberSaveable { mutableStateOf(false) }
    var showAddAccountDialog by rememberSaveable { mutableStateOf(false) }
    var renameTargetAccount by remember { mutableStateOf<AccountEntity?>(null) }
    var removeTargetAccount by remember { mutableStateOf<AccountEntity?>(null) }
    var linkTargetFile by remember { mutableStateOf<File?>(null) }
    var openInWpsErrorFileName by remember { mutableStateOf<String?>(null) }
    val cloudAccounts = remember(state.accounts) { state.accounts.filter { it.provider.isCloud } }
    val haptic = LocalHapticFeedback.current
    var orderedAccounts by remember { mutableStateOf(state.accounts) }
    var draggingAccountId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val accountItemHeights = remember { mutableStateMapOf<String, Int>() }
    LaunchedEffect(state.accounts, draggingAccountId) {
        if (draggingAccountId == null) {
            orderedAccounts = state.accounts
        }
    }
    val resolvedAccountLabels = remember(orderedAccounts) { AccountLabels.resolveAll(orderedAccounts) }
    val scanDir = remember(prefs.localScanPath) { CacheManager.resolveLocalScanDir(prefs.localScanPath) }
    val scanPathDisplay = remember(scanDir) { CacheManager.formatLocalScanPathDisplay(scanDir) }
    val isDefaultScanPath = prefs.localScanPath.isBlank()
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        val resolvedPath = CacheManager.parseTreeDocumentIdToPath(docId)
        if (resolvedPath != null) {
            if (CacheManager.isBlockedCacheScanPath(java.io.File(resolvedPath))) {
                Toast.makeText(context, R.string.local_scan_path_cache_blocked, Toast.LENGTH_LONG).show()
            } else {
                onLocalScanPathChange(resolvedPath)
            }
        } else {
            Toast.makeText(context, R.string.local_scan_path_invalid, Toast.LENGTH_LONG).show()
        }
    }
    val logs = state.logs
    var section by rememberSaveable { mutableStateOf(SettingsSection.GENERAL) }
    var lastHandledStorageSignal by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(openStorageSignal) {
        if (openStorageSignal > lastHandledStorageSignal) {
            lastHandledStorageSignal = openStorageSignal
            section = SettingsSection.STORAGE
        }
    }
    var localFilesPage by rememberSaveable(prefs.localScanPath, prefs.localScanIncludeSubfolders) {
        mutableStateOf(0)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .background(c.background),
        contentAlignment = Alignment.TopCenter
    ) {
        val wide = maxWidth >= 940.dp
        fun show(group: SettingsSection) = !wide || section == group
        Column(
            modifier = Modifier
                .widthIn(max = if (wide) 1190.dp else 780.dp)
                .fillMaxSize()
                .padding(horizontal = 18.dp)
        ) {
            Row(
                modifier = Modifier.padding(top = 18.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = c.surface,
                    border = BorderStroke(1.dp, c.outlineVariant)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.go_back),
                            tint = c.onSurface
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.settings),
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .semantics { heading() },
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.onSurface
                )
            }

            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                if (wide) {
                    Column(Modifier.width(290.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        SettingsSection.entries.forEach { option ->
                            val active = section == option
                            Surface(selected = active, onClick = { section = option },
                                color = if (active) c.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                                shape = RoundedCornerShape(15.dp)) {
                                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    Icon(option.icon, null, tint = c.primary)
                                    Text(stringResource(option.title), style = t.titleMedium,
                                        color = if (active) c.onPrimaryContainer else c.onSurface)
                                }
                            }
                        }
                    }
                }
                LazyColumn(
                    state = key(wide, section) { androidx.compose.foundation.lazy.rememberLazyListState() },
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 36.dp)
                ) {
                    if (show(SettingsSection.GENERAL)) item(key = "appearance_language") {
                        PenDockAppearanceLanguageCard(
                            darkTheme = prefs.darkTheme,
                            onTheme = onTheme,
                            language = language,
                            onLanguage = onLanguage
                        )
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.GENERAL)) item(key = "floating_pill_toggle") {
                        Group(stringResource(R.string.floating_pill_setting_title), Icons.Outlined.Layers) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onFloatingPillEnabledChange(!prefs.floatingPillEnabled) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.floating_pill_setting_title), style = t.titleSmall)
                                    Text(
                                        stringResource(R.string.floating_pill_setting_desc),
                                        style = t.bodySmall,
                                        color = c.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = prefs.floatingPillEnabled,
                                    onCheckedChange = onFloatingPillEnabledChange
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.SYNC)) item(key = "auto_sync") {
                        Group(stringResource(R.string.auto_sync), Icons.Outlined.CloudSync) {
                            val delayOptions = listOf(1.0f, 1.5f, 2.0f, 2.5f, 3.0f, 3.5f, 4.0f, 4.5f, 5.0f)
                            val currentDelay = delayOptions.minByOrNull { kotlin.math.abs(it - (prefs.debounceMillis / 1000f)) } ?: 2.0f
                            SettingDropdownRow(
                                title = stringResource(R.string.save_delay),
                                options = delayOptions,
                                selected = currentDelay,
                                onSelect = onDebounceSecondsChange,
                                label = { sec -> stringResource(R.string.seconds, formatDebounceSeconds(sec)) }
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(stringResource(R.string.save_hint), style = t.bodySmall, color = c.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.STORAGE)) item(key = "local_storage") {
                        Group(stringResource(R.string.local_storage), Icons.Outlined.Storage) {
                            val ageOptions = listOf(1, 3, 7, 14, 30, 60, 90)
                            val sizeOptions = listOf(100, 250, 500, 1024, 2048, 5000)
                            SettingDropdownRow(
                                title = stringResource(R.string.cache_age),
                                options = ageOptions,
                                selected = prefs.cacheMaxAgeDays,
                                onSelect = onCacheMaxAgeDaysChange,
                                label = { days ->
                                    if (days == 1) stringResource(R.string.day_one)
                                    else stringResource(R.string.days, days)
                                }
                            )
                            Spacer(Modifier.height(12.dp))
                            SettingDropdownRow(
                                title = stringResource(R.string.cache_size),
                                options = sizeOptions,
                                selected = prefs.cacheMaxSizeMb,
                                onSelect = onCacheMaxSizeMbChange,
                                label = { mb -> formatCacheSizeOption(mb) }
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.cache_used, FileUtils.formatBytes(state.cacheSizeBytes)),
                                    Modifier.weight(1f),
                                    color = c.onSurfaceVariant,
                                    style = t.bodySmall
                                )
                                TextButton({ clear = true }) { Text(stringResource(R.string.clear_cache)) }
                            }
                            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outlineVariant)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.offline), style = t.titleSmall)
                                    val offlineSummary = when {
                                        state.offlineCount == 0 -> stringResource(R.string.settings_offline_empty)
                                        state.offlineUnsyncedCount > 0 -> stringResource(
                                            R.string.settings_offline_summary_unsynced,
                                            state.offlineCount,
                                            FileUtils.formatBytes(state.offlineSizeBytes),
                                            state.offlineUnsyncedCount
                                        )
                                        else -> stringResource(
                                            R.string.settings_offline_summary,
                                            state.offlineCount,
                                            FileUtils.formatBytes(state.offlineSizeBytes)
                                        )
                                    }
                                    Text(
                                        offlineSummary,
                                        color = if (state.offlineUnsyncedCount > 0) warningColor else c.onSurfaceVariant,
                                        style = t.bodySmall
                                    )
                                }
                                TextButton(
                                    onClick = { clearOfflineFull = true },
                                    enabled = state.offlineCount > 0
                                ) {
                                    Text(
                                        stringResource(R.string.clear_offline_full),
                                        color = if (state.offlineCount > 0) c.error else c.onSurfaceVariant.copy(alpha = 0.5f)
                                    )
                                }
                            }
                            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outlineVariant)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Text(stringResource(R.string.local_scan_folder), style = t.titleSmall)
                                        Text(
                                            scanPathDisplay,
                                            color = c.primary,
                                            style = t.bodyMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .padding(vertical = 2.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { editScanPath = true }
                                                .padding(vertical = 2.dp, horizontal = 2.dp)
                                        )
                                        Text(
                                            stringResource(R.string.local_scan_folder_hint),
                                            color = c.onSurfaceVariant,
                                            style = t.bodySmall
                                        )
                                    }
                                    if (!isDefaultScanPath) {
                                        TextButton(onClick = onResetLocalScanPath) {
                                            Text(stringResource(R.string.reset_default))
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { folderPicker.launch(null) }) {
                                        Icon(
                                            imageVector = Icons.Outlined.FolderOpen,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.choose_folder))
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            stringResource(R.string.local_scan_include_subfolders),
                                            style = t.bodyMedium
                                        )
                                        Text(
                                            stringResource(R.string.local_scan_include_subfolders_hint),
                                            color = c.onSurfaceVariant,
                                            style = t.bodySmall
                                        )
                                    }
                                    Switch(
                                        checked = prefs.localScanIncludeSubfolders,
                                        onCheckedChange = onLocalScanIncludeSubfoldersChange
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.STORAGE)) item(key = "link_local_files") {
                        Group(stringResource(R.string.link_local), Icons.Outlined.CloudUpload) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    scanPathDisplay,
                                    style = t.bodySmall,
                                    color = c.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        localFilesPage = 0
                                        onRefreshLocalScanFiles()
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.Refresh,
                                        contentDescription = stringResource(R.string.refresh),
                                        tint = c.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            when {
                                cloudAccounts.isEmpty() -> {
                                    Text(
                                        stringResource(R.string.connect_first),
                                        style = t.bodySmall,
                                        color = c.error
                                    )
                                }
                                state.localScanFiles.isEmpty() -> {
                                    Text(
                                        stringResource(R.string.no_local_files, scanPathDisplay),
                                        style = t.bodySmall,
                                        color = c.onSurfaceVariant
                                    )
                                }
                                else -> {
                                    val pageSize = 10
                                    val totalCount = state.localScanFiles.size
                                    val maxPage = ((totalCount - 1).coerceAtLeast(0)) / pageSize
                                    val clampedPage = localFilesPage.coerceIn(0, maxPage)
                                    val pageStart = clampedPage * pageSize
                                    val pageFiles = state.localScanFiles.drop(pageStart).take(pageSize)
                                    val scanPrefix = scanPathDisplay.trimEnd('/')

                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        pageFiles.forEach { file ->
                                            fun handleLinkClick() {
                                                if (!file.exists() || !file.isFile) {
                                                    Toast.makeText(context, R.string.transfer_missing_file, Toast.LENGTH_SHORT).show()
                                                    onRefreshLocalScanFiles()
                                                } else if (CacheManager.isLocalFileOpenInWps(file)) {
                                                    openInWpsErrorFileName = file.name
                                                } else {
                                                    linkTargetFile = file
                                                }
                                            }
                                            val parentDir = file.parentFile
                                            val fullFolderPath = if (parentDir != null) {
                                                CacheManager.formatLocalScanPathDisplay(parentDir)
                                            } else {
                                                scanPathDisplay
                                            }
                                            val relativeSubPath = when {
                                                fullFolderPath == scanPathDisplay -> ""
                                                scanPrefix.isNotEmpty() && fullFolderPath.startsWith("$scanPrefix/") ->
                                                    fullFolderPath.removePrefix("$scanPrefix/")
                                                else -> fullFolderPath
                                            }
                                            val subtitle = if (relativeSubPath.isNotEmpty()) {
                                                "$relativeSubPath • ${FileUtils.formatBytes(file.length())}"
                                            } else {
                                                FileUtils.formatBytes(file.length())
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .clickable { handleLinkClick() }
                                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        file.name,
                                                        style = t.titleSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        subtitle,
                                                        style = t.bodySmall,
                                                        color = c.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                FilledTonalButton(
                                                    onClick = { handleLinkClick() },
                                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                                                ) {
                                                    Text(stringResource(R.string.link))
                                                }
                                            }
                                        }
                                        if (totalCount > pageSize) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                FilledTonalButton(
                                                    onClick = { localFilesPage = (clampedPage - 1).coerceAtLeast(0) },
                                                    enabled = clampedPage > 0,
                                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                                                ) {
                                                    Text("‹")
                                                }
                                                Text(
                                                    "${pageStart + 1}–${pageStart + pageFiles.size} / $totalCount",
                                                    style = t.labelLarge,
                                                    color = c.onSurfaceVariant
                                                )
                                                FilledTonalButton(
                                                    onClick = { localFilesPage = (clampedPage + 1).coerceAtMost(maxPage) },
                                                    enabled = clampedPage < maxPage,
                                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                                                ) {
                                                    Text("›")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.ACCESS)) item(key = "permissions") {
                        Group(stringResource(R.string.permissions), Icons.Outlined.VerifiedUser) {
                            AccessList(options, battery)
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.SYNC)) item(key = "sync_queue") {
                        Group(stringResource(R.string.sync_queue), Icons.Outlined.Sync) {
                            if (state.pendingQueue.isEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.CheckCircle, null, tint = c.onSecondaryContainer)
                                    Text(stringResource(R.string.nothing_pending), Modifier.padding(start = 10.dp), color = c.onSurfaceVariant)
                                }
                            }
                            state.pendingQueue.forEach { file ->
                                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(file.fileName, style = t.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        val status = when (file.syncStatus) {
                                            SyncStatus.CONFLICT -> file.lastError?.takeIf { it.isNotBlank() }
                                                ?: stringResource(R.string.resolve_hint)
                                            SyncStatus.ERROR -> file.lastError ?: stringResource(R.string.sync_failed)
                                            SyncStatus.UPLOADING -> stringResource(R.string.uploading)
                                            else -> file.lastError?.takeIf { it.isNotBlank() }
                                                ?: stringResource(R.string.waiting_upload)
                                        }
                                        val fileAccountLabel = resolvedAccountLabels[file.accountId] ?: file.provider.displayName
                                        Text(
                                            "$fileAccountLabel · ${FileUtils.formatBytes(file.fileSizeBytes)} · $status",
                                            style = t.bodySmall,
                                            color = if (file.syncStatus == SyncStatus.CONFLICT) warningColor else c.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (file.syncStatus == SyncStatus.CONFLICT) {
                                        TextButton({ onResolveConflict(file) }) {
                                            Text(stringResource(R.string.choose_version), color = warningColor)
                                        }
                                    } else {
                                        TextButton({ onRetryUpload(file) }) { Text(stringResource(R.string.retry)) }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.ACCOUNTS)) item(key = "accounts") {
                        Group(stringResource(R.string.accounts), Icons.Outlined.AccountCircle) {
                            orderedAccounts.forEachIndexed { index, account ->
                                key(account.id) {
                                    val accountLabel = resolvedAccountLabels[account.id] ?: account.provider.displayName
                                    val isDragging = draggingAccountId == account.id
                                    var options by remember { mutableStateOf(false) }
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onSizeChanged { accountItemHeights[account.id] = it.height }
                                            .zIndex(if (isDragging) 1f else 0f)
                                            .graphicsLayer {
                                                translationY = if (isDragging) dragOffsetY else 0f
                                                if (isDragging) {
                                                    scaleX = 1.015f
                                                    scaleY = 1.015f
                                                    shadowElevation = 10f
                                                }
                                            }
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (isDragging) c.surfaceVariant.copy(alpha = 0.92f) else Color.Transparent)
                                    ) {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .pointerInput(account.id) {
                                                        detectDragGesturesAfterLongPress(
                                                            onDragStart = {
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                draggingAccountId = account.id
                                                                dragOffsetY = 0f
                                                            },
                                                            onDrag = { change, dragAmount ->
                                                                change.consume()
                                                                dragOffsetY += dragAmount.y
                                                                val currentIdx = orderedAccounts.indexOfFirst { it.id == account.id }
                                                                if (currentIdx != -1) {
                                                                    val currentH = (accountItemHeights[account.id] ?: 120).toFloat()
                                                                    if (dragOffsetY > currentH * 0.5f && currentIdx < orderedAccounts.lastIndex) {
                                                                        val nextId = orderedAccounts[currentIdx + 1].id
                                                                        val nextH = (accountItemHeights[nextId] ?: currentH.toInt()).toFloat()
                                                                        orderedAccounts = orderedAccounts.toMutableList().apply {
                                                                            add(currentIdx + 1, removeAt(currentIdx))
                                                                        }
                                                                        dragOffsetY -= nextH
                                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                    } else if (dragOffsetY < -currentH * 0.5f && currentIdx > 0) {
                                                                        val prevId = orderedAccounts[currentIdx - 1].id
                                                                        val prevH = (accountItemHeights[prevId] ?: currentH.toInt()).toFloat()
                                                                        orderedAccounts = orderedAccounts.toMutableList().apply {
                                                                            add(currentIdx - 1, removeAt(currentIdx))
                                                                        }
                                                                        dragOffsetY += prevH
                                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                    }
                                                                }
                                                            },
                                                            onDragEnd = {
                                                                val finalIds = orderedAccounts.map { it.id }
                                                                draggingAccountId = null
                                                                dragOffsetY = 0f
                                                                onReorderAccounts(finalIds)
                                                            },
                                                            onDragCancel = {
                                                                draggingAccountId = null
                                                                dragOffsetY = 0f
                                                                orderedAccounts = state.accounts
                                                            }
                                                        )
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Menu,
                                                    contentDescription = stringResource(R.string.reorder_account),
                                                    tint = if (isDragging) c.primary else c.onSurfaceVariant,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            ProviderIcon(account.provider)
                                            Column(Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        accountLabel,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                        style = t.titleSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    GoogleTokenExpiryBadge(
                                                        provider = account.provider,
                                                        expiresAtMillis = state.refreshTokenExpiresAt[account.id],
                                                        isMarkedExpired = account.id in state.expiredAccountIds
                                                    )
                                                }
                                                Text(account.email, color = c.onSurfaceVariant, style = t.bodySmall)
                                            }
                                            Box {
                                                IconButton(onClick = { options = true }) {
                                                    Icon(
                                                        Icons.Outlined.MoreHoriz,
                                                        contentDescription = stringResource(R.string.manage_account),
                                                        tint = c.onSurfaceVariant,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                val showReauthenticate = state.refreshTokenExpiresAt.containsKey(account.id) ||
                                                    account.id in state.expiredAccountIds
                                                DropdownMenu(expanded = options, onDismissRequest = { options = false }) {
                                                    if (showReauthenticate) {
                                                        DropdownMenuItem(
                                                            text = { Text(stringResource(R.string.reauthenticate)) },
                                                            onClick = {
                                                                options = false
                                                                onReauthenticateAccount(account)
                                                            },
                                                            leadingIcon = { Icon(Icons.Outlined.Refresh, null) }
                                                        )
                                                    }
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.rename)) },
                                                        onClick = {
                                                            options = false
                                                            renameTargetAccount = account
                                                        },
                                                        leadingIcon = { Icon(Icons.Outlined.Edit, null) }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.remove_account), color = c.error) },
                                                        onClick = {
                                                            options = false
                                                            removeTargetAccount = account
                                                        },
                                                        leadingIcon = { Icon(Icons.Outlined.PersonRemove, null, tint = c.error) }
                                                    )
                                                }
                                            }
                                        }
                                        if (!isDragging && index < orderedAccounts.lastIndex) {
                                            HorizontalDivider()
                                        }
                                    }
                                }
                            }
                            if (orderedAccounts.isNotEmpty()) {
                                HorizontalDivider()
                            }
                            TextButton(
                                onClick = { showAddAccountDialog = true },
                                modifier = Modifier.padding(top = 4.dp)
                            ) {
                                Icon(Icons.Outlined.AddCircleOutline, null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.add_account))
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.ACCOUNTS)) item(key = "oauth") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(17.dp),
                            color = c.surface,
                            border = BorderStroke(1.dp, c.outlineVariant)
                        ) {
                            Column {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { advanced = !advanced }
                                        .padding(18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(Icons.Outlined.Key, null, tint = c.primary)
                                    Text(stringResource(R.string.advanced_oauth), Modifier.weight(1f), style = t.titleMedium)
                                    Icon(
                                        if (advanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        stringResource(if (advanced) R.string.collapse_section else R.string.expand_section)
                                    )
                                }
                                if (advanced) state.oauthConfig?.let {
                                    OAuthOptions(it, onSaveCustomOAuthClientIds, onCopyText)
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.SYNC)) item(key = "sync_history_box") {
                        val historyTitle = stringResource(R.string.sync_history)
                        PenDockCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { historyExpanded = !historyExpanded }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Outlined.History, null, tint = c.primary)
                                Text(historyTitle, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                if (logs.isNotEmpty()) {
                                    Text(
                                        stringResource(R.string.sync_history_count, logs.size),
                                        style = t.bodySmall,
                                        color = c.onSurfaceVariant
                                    )
                                    IconButton(
                                        onClick = {
                                            val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US)
                                            val dump = logs.joinToString("\n") { log ->
                                                "[${fmt.format(Date(log.timestamp))}] [${log.action.name}] ${log.fileName}: ${log.message}"
                                            }
                                            onCopyText(historyTitle, dump)
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.ContentCopy,
                                            contentDescription = stringResource(R.string.copy_label, historyTitle),
                                            tint = c.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Icon(
                                    if (historyExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    stringResource(if (historyExpanded) R.string.collapse_section else R.string.expand_section)
                                )
                            }
                            if (historyExpanded) {
                                Spacer(Modifier.height(12.dp))
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 400.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    color = c.surfaceVariant.copy(alpha = 0.35f),
                                    border = BorderStroke(1.dp, c.outlineVariant)
                                ) {
                                    if (logs.isEmpty()) {
                                        Text(
                                            stringResource(R.string.empty_history),
                                            modifier = Modifier.padding(14.dp),
                                            color = c.onSurfaceVariant,
                                            style = t.bodyMedium
                                        )
                                    } else {
                                        val fmt = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.US) }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .verticalScroll(rememberScrollState())
                                                .padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            logs.forEach { log ->
                                                val lineColor = when {
                                                    log.action == SyncAction.CONFLICT -> warningColor
                                                    !log.success || log.action == SyncAction.ERROR -> c.error
                                                    else -> c.onSurfaceVariant
                                                }
                                                Text(
                                                    text = "[${fmt.format(Date(log.timestamp))}] ${log.fileName}: ${log.message}",
                                                    style = t.bodySmall,
                                                    color = lineColor
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (!wide) item(key = "terms_spacer") { Spacer(Modifier.height(14.dp)) }
                    if (show(SettingsSection.ABOUT)) item(key = "about") {
                        PenDockAboutCard()
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.ABOUT)) item(key = "terms") {
                        PenDockTermsCard()
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.ABOUT)) item(key = "diagnostics") {
                        PenDockDiagnosticsCard(state = state)
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.ABOUT)) item(key = "support") {
                        PenDockSupportCard()
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.ABOUT)) item(key = "contact") {
                        PenDockContactCard()
                    }
                }
            }
        }
    }

    if (clear) AlertDialog(
        { clear = false },
        title = { Text(stringResource(R.string.clear_title)) },
        text = { Text(stringResource(R.string.clear_message)) },
        confirmButton = {
            TextButton({ clear = false; onClearCacheNow() }) {
                Text(stringResource(R.string.clear_cache), color = c.error)
            }
        },
        dismissButton = { TextButton({ clear = false }) { Text(stringResource(R.string.cancel)) } }
    )
    if (clearOfflineFull) {
        val offlineSize = FileUtils.formatBytes(state.offlineSizeBytes)
        AlertDialog(
            onDismissRequest = { clearOfflineFull = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = c.error
                )
            },
            title = { Text(stringResource(R.string.clear_offline_full_title)) },
            text = {
                Text(
                    if (state.offlineUnsyncedCount > 0) {
                        stringResource(
                            R.string.clear_offline_full_message_unsynced,
                            state.offlineCount,
                            offlineSize,
                            state.offlineUnsyncedCount
                        )
                    } else {
                        stringResource(
                            R.string.clear_offline_full_message,
                            state.offlineCount,
                            offlineSize
                        )
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        clearOfflineFull = false
                        onClearAllOfflineFiles()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.error)
                ) {
                    Text(stringResource(R.string.clear_offline_full_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { clearOfflineFull = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    if (showAddAccountDialog) {
        AddAccountProviderDialog(
            onDismiss = { showAddAccountDialog = false },
            onSelectProvider = { provider ->
                showAddAccountDialog = false
                onAddAccount(provider)
            }
        )
    }
    if (editScanPath) {
        var pathDraft by rememberSaveable(prefs.localScanPath) {
            mutableStateOf(scanPathDisplay.trimEnd('/'))
        }
        val isBlockedCache = remember(pathDraft) {
            CacheManager.isBlockedCacheScanPath(CacheManager.resolveLocalScanDir(pathDraft))
        }
        AlertDialog(
            onDismissRequest = { editScanPath = false },
            title = { Text(stringResource(R.string.local_scan_path_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.local_scan_path_dialog_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = pathDraft,
                        onValueChange = { pathDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = isBlockedCache,
                        label = { Text(stringResource(R.string.local_scan_folder)) },
                        supportingText = if (isBlockedCache) {
                            { Text(stringResource(R.string.local_scan_path_cache_blocked), color = c.error) }
                        } else null
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isBlockedCache,
                    onClick = {
                        editScanPath = false
                        onLocalScanPathChange(pathDraft)
                    }
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editScanPath = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    renameTargetAccount?.let { target ->
        val currentLabel = resolvedAccountLabels[target.id] ?: target.provider.displayName
        var nameDraft by remember(target.id) { mutableStateOf(currentLabel) }
        val validation = remember(nameDraft, state.accounts, target.id) {
            AccountLabels.validateRename(target.id, nameDraft, state.accounts)
        }
        val errorText = when (validation) {
            AccountLabels.RenameValidation.Empty -> stringResource(R.string.cloud_account_name_empty)
            AccountLabels.RenameValidation.Duplicate -> stringResource(R.string.cloud_account_name_duplicate)
            is AccountLabels.RenameValidation.Valid -> null
        }
        AlertDialog(
            onDismissRequest = { renameTargetAccount = null },
            title = { Text(stringResource(R.string.rename_cloud_account)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        target.email,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = errorText != null,
                        label = { Text(stringResource(R.string.cloud_account_name_hint)) },
                        supportingText = errorText?.let { msg ->
                            { Text(msg, color = c.error) }
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = validation is AccountLabels.RenameValidation.Valid,
                    onClick = {
                        onRenameAccount(target, nameDraft)
                        renameTargetAccount = null
                    }
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTargetAccount = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    removeTargetAccount?.let { acc ->
        AlertDialog(
            onDismissRequest = { removeTargetAccount = null },
            title = { Text(stringResource(R.string.remove_title)) },
            text = {
                Text(stringResource(R.string.remove_confirmation, acc.email, acc.provider.displayName))
            },
            confirmButton = {
                Button(
                    onClick = {
                        removeTargetAccount = null
                        onRemoveAccount(acc)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.error)
                ) {
                    Text(stringResource(R.string.remove_account))
                }
            },
            dismissButton = {
                TextButton(onClick = { removeTargetAccount = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    openInWpsErrorFileName?.let { fileName ->
        SettingsFileOpenInWpsDialog(
            fileName = fileName,
            onDismiss = { openInWpsErrorFileName = null }
        )
    }
    linkTargetFile?.let { file ->
        SettingsLinkLocalFileDialog(
            file = file,
            cloudAccounts = cloudAccounts,
            resolvedLabels = resolvedAccountLabels,
            onListFolders = onListCloudFolders,
            onLinkLocalFile = onLinkLocalFile,
            onDismiss = { linkTargetFile = null }
        )
    }
}

@Composable
private fun Group(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    PenDockCard {
        Row(Modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Text(title, Modifier.padding(start = 12.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        content()
    }
}

@Composable
private fun <T> SettingDropdownRow(
    title: String,
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    var expanded by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(title, Modifier.weight(1f), style = t.titleSmall)
        Box {
            Surface(
                onClick = { expanded = true },
                shape = RoundedCornerShape(12.dp),
                color = c.surface,
                border = BorderStroke(1.dp, c.outlineVariant)
            ) {
                Row(
                    Modifier.padding(start = 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(label(selected), style = t.bodyMedium, color = c.onSurface)
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = c.onSurfaceVariant
                    )
                }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    val isSelected = option == selected
                    DropdownMenuItem(
                        text = {
                            Text(
                                label(option),
                                color = if (isSelected) c.primary else c.onSurface
                            )
                        },
                        onClick = {
                            expanded = false
                            onSelect(option)
                        },
                        trailingIcon = if (isSelected) {
                            { Icon(Icons.Outlined.Check, null, tint = c.primary, modifier = Modifier.size(18.dp)) }
                        } else null
                    )
                }
            }
        }
    }
}

private fun formatDebounceSeconds(seconds: Float): String {
    val rounded = kotlin.math.round(seconds * 10f) / 10f
    return if (rounded % 1f == 0f) rounded.toInt().toString() else String.format(Locale.US, "%.1f", rounded)
}

private fun formatCacheSizeOption(mb: Int): String = when {
    mb >= 1024 && mb % 1024 == 0 -> "${mb / 1024} GB"
    mb >= 1000 && mb % 1000 == 0 -> "${mb / 1000} GB"
    else -> "$mb MB"
}

@Composable
private fun OAuthOptions(cfg: OAuthClientConfig, save: (String, String) -> Unit, copy: (String, String) -> Unit) {
    var google by rememberSaveable(cfg.googleClientId) { mutableStateOf(if (cfg.isGoogleCustom) cfg.googleClientId else "") }
    var drive by rememberSaveable(cfg.oneDriveClientId) { mutableStateOf(if (cfg.isOneDriveCustom) cfg.oneDriveClientId else "") }
    val hideOneDrive = cfg.isOneDriveBuiltIn
    Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!hideOneDrive) {
            Text(
                stringResource(R.string.oauth_hint),
                style = MaterialTheme.typography.bodySmall
            )
        }
        OutlinedTextField(google, { google = it }, Modifier.fillMaxWidth(), label = { Text("Google Client ID") }, singleLine = true)
        if (!hideOneDrive) {
            OutlinedTextField(drive, { drive = it }, Modifier.fillMaxWidth(), label = { Text("OneDrive Client ID") }, singleLine = true)
        }
        Button({ save(google, if (hideOneDrive) "" else drive) }) { Text(stringResource(R.string.save)) }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            stringResource(if (hideOneDrive) R.string.registration_details_google_only else R.string.registration_details),
            style = MaterialTheme.typography.titleSmall
        )
        val details = buildList {
            add(stringResource(R.string.package_name_label) to cfg.packageName)
            add(stringResource(R.string.signing_label) to cfg.signingSha1)
            if (!hideOneDrive) add("OneDrive Redirect URI" to cfg.oneDriveRedirectUri)
        }
        details.forEach { (title, value) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.labelMedium)
                    Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton({ copy(title, value) }) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.copy_label, title), tint = MaterialTheme.colorScheme.primary) }
            }
        }
    }
}
