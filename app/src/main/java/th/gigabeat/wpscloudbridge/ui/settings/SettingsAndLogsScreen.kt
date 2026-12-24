package th.gigabeat.wpscloudbridge.ui.settings

import androidx.compose.foundation.*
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import th.gigabeat.wpscloudbridge.AppLanguage
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.auth.OAuthClientConfig
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.onboarding.AccessList
import th.gigabeat.wpscloudbridge.ui.onboarding.AccessOption
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils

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
    options: List<AccessOption>,
    battery: () -> Unit,
    onTheme: (Boolean?) -> Unit,
    language: AppLanguage,
    onLanguage: (AppLanguage) -> Unit,
    onBack: () -> Unit,
    onSelectAccount: (AccountEntity) -> Unit,
    onAddAccount: (CloudProviderType) -> Unit,
    onDebounceSecondsChange: (Float) -> Unit,
    onCacheMaxAgeDaysChange: (Int) -> Unit,
    onCacheMaxSizeMbChange: (Int) -> Unit,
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
    val prefs = state.settings
    var clear by rememberSaveable { mutableStateOf(false) }
    var clearOfflineFull by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var historyExpanded by rememberSaveable { mutableStateOf(false) }
    val logs = state.logs
    var section by rememberSaveable { mutableStateOf(SettingsSection.GENERAL) }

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
                                        Text(
                                            "${file.provider.displayName} · ${FileUtils.formatBytes(file.fileSizeBytes)} · $status",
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
                            state.accounts.forEach { account ->
                                Row(Modifier.fillMaxWidth().clickable { onSelectAccount(account) }
                                    .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    ProviderIcon(account.provider)
                                    Column(Modifier.weight(1f)) {
                                        Text(account.provider.displayName, style = t.titleSmall)
                                        Text(account.email, color = c.onSurfaceVariant, style = t.bodySmall)
                                    }
                                    Icon(Icons.Outlined.ChevronRight, null)
                                }
                                HorizontalDivider()
                            }
                            CloudProviderType.cloudProviders.forEach { provider ->
                                TextButton({ onAddAccount(provider) }) {
                                    Icon(Icons.Outlined.Add, null)
                                    Text(stringResource(R.string.connect_provider, provider.displayName))
                                }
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
                                    Text(
                                        if (state.oauthConfig?.isGoogleCustom == true || state.oauthConfig?.isOneDriveCustom == true)
                                            stringResource(R.string.custom) else stringResource(R.string.default_value),
                                        style = t.bodySmall,
                                        color = c.onSurfaceVariant
                                    )
                                    Icon(
                                        if (advanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        stringResource(if (advanced) R.string.collapse_section else R.string.expand_section)
                                    )
                                }
                                if (advanced) state.oauthConfig?.let {
                                    OAuthOptions(it, onSaveCustomOAuthClientIds, onResetCustomOAuthClientIds, onCopyText)
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (show(SettingsSection.SYNC)) item(key = "sync_history_header") {
                        val headerShape = if (historyExpanded && logs.isNotEmpty()) {
                            RoundedCornerShape(topStart = 17.dp, topEnd = 17.dp)
                        } else {
                            RoundedCornerShape(17.dp)
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = headerShape,
                            color = c.surface,
                            border = BorderStroke(1.dp, c.outlineVariant)
                        ) {
                            Column {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { historyExpanded = !historyExpanded }
                                        .padding(18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(Icons.Outlined.History, null, tint = c.primary)
                                    Text(stringResource(R.string.sync_history), Modifier.weight(1f), style = t.titleMedium)
                                    if (logs.isNotEmpty()) {
                                        Text(
                                            stringResource(R.string.sync_history_count, logs.size),
                                            style = t.bodySmall,
                                            color = c.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        if (historyExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        stringResource(if (historyExpanded) R.string.collapse_section else R.string.expand_section)
                                    )
                                }
                                if (historyExpanded && logs.isEmpty()) {
                                    Text(
                                        stringResource(R.string.empty_history),
                                        Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                                        color = c.onSurfaceVariant,
                                        style = t.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                    if (show(SettingsSection.SYNC) && historyExpanded && logs.isNotEmpty()) {
                        itemsIndexed(logs, key = { _, it -> "log_${it.id}" }) { index, log ->
                            val isLast = index == logs.lastIndex
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = if (isLast) RoundedCornerShape(bottomStart = 17.dp, bottomEnd = 17.dp) else RoundedCornerShape(0.dp),
                                color = c.surface,
                                border = BorderStroke(1.dp, c.outlineVariant)
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    val color = when {
                                        log.action == SyncAction.CONFLICT -> warningColor
                                        !log.success || log.action == SyncAction.ERROR -> c.error
                                        else -> c.onSecondaryContainer
                                    }
                                    Icon(if (log.success) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, null, tint = color)
                                    Column(Modifier.weight(1f)) {
                                        Text(log.fileName, style = t.titleSmall)
                                        Text(log.message, style = t.bodySmall, color = c.onSurfaceVariant)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            stringResource(
                                                when (log.action) {
                                                    SyncAction.DOWNLOAD -> R.string.log_download
                                                    SyncAction.UPLOAD -> R.string.log_upload
                                                    SyncAction.CREATE -> R.string.create
                                                    SyncAction.EXPORT -> R.string.log_export
                                                    SyncAction.LINK_LOCAL -> R.string.link
                                                    SyncAction.CONFLICT -> R.string.log_conflict
                                                    SyncAction.RENAME -> R.string.rename
                                                    SyncAction.TRASH -> R.string.trash
                                                    SyncAction.ERROR -> R.string.log_error
                                                }
                                            ),
                                            style = t.labelSmall,
                                            color = color
                                        )
                                        Text(
                                            SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date(log.timestamp)),
                                            style = t.labelSmall,
                                            color = c.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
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
private fun OAuthOptions(cfg: OAuthClientConfig, save: (String, String) -> Unit, reset: () -> Unit, copy: (String, String) -> Unit) {
    var google by rememberSaveable(cfg.googleClientId) { mutableStateOf(if (cfg.isGoogleCustom) cfg.googleClientId else "") }
    var drive by rememberSaveable(cfg.oneDriveClientId) { mutableStateOf(if (cfg.isOneDriveCustom) cfg.oneDriveClientId else "") }
    var confirm by remember { mutableStateOf(false) }
    val hideOneDrive = cfg.isOneDriveBuiltIn
    Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(if (hideOneDrive) R.string.oauth_hint_google_only else R.string.oauth_hint),
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(google, { google = it }, Modifier.fillMaxWidth(), label = { Text("Google Client ID") }, singleLine = true)
        if (!hideOneDrive) {
            OutlinedTextField(drive, { drive = it }, Modifier.fillMaxWidth(), label = { Text("OneDrive Client ID") }, singleLine = true)
        }
        Row {
            Button({ save(google, if (hideOneDrive) "" else drive) }) { Text(stringResource(R.string.save)) }
            TextButton({ confirm = true }) { Text(stringResource(R.string.restore_defaults)) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            stringResource(if (hideOneDrive) R.string.registration_details_google_only else R.string.registration_details),
            style = MaterialTheme.typography.titleSmall
        )
        val details = buildList {
            add(stringResource(R.string.package_name_label) to cfg.packageName)
            add(stringResource(R.string.signing_label) to cfg.signingSha1)
            add("Google Redirect URI" to cfg.googleRedirectUri)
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
    if (confirm) AlertDialog(
        { confirm = false },
        title = { Text(stringResource(R.string.reset_clients)) },
        text = { Text(stringResource(if (hideOneDrive) R.string.reset_message_google_only else R.string.reset_message)) },
        confirmButton = {
            TextButton({ confirm = false; google = ""; drive = ""; reset() }) {
                Text(stringResource(R.string.restore_defaults))
            }
        },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } }
    )
}
