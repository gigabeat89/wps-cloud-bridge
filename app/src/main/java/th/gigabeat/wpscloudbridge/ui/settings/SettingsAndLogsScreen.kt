package th.gigabeat.wpscloudbridge.ui.settings

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

@Composable
fun SettingsAndLogsScreen(
    state: SettingsUiState,
    options: List<AccessOption>,
    battery: () -> Unit,
    onTheme: (Boolean?) -> Unit,
    language: AppLanguage,
    onLanguage: (AppLanguage) -> Unit,
    onBack: () -> Unit,
    onDebounceSecondsChange: (Float) -> Unit,
    onCacheMaxAgeDaysChange: (Int) -> Unit,
    onCacheMaxSizeMbChange: (Int) -> Unit,
    onClearCacheNow: () -> Unit,
    onRetryUpload: (TrackedFileEntity) -> Unit,
    onSaveCustomOAuthClientIds: (String, String) -> Unit,
    onResetCustomOAuthClientIds: () -> Unit,
    onCopyText: (String, String) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val prefs = state.settings
    var delay by remember(prefs.debounceMillis) { mutableFloatStateOf(prefs.debounceMillis / 1000f) }
    var clear by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    val logs = state.logs
    val left: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Group(stringResource(R.string.appearance), Icons.Outlined.Contrast) {
                Segments(listOf(null, false, true), prefs.darkTheme, onTheme, Modifier.fillMaxWidth()) {
                    Text(when (it) { true -> stringResource(R.string.dark); false -> stringResource(R.string.light); null -> stringResource(R.string.system) }, style = t.labelLarge)
                }
            }
            Group(stringResource(R.string.language), Icons.Outlined.Language) {
                LanguagePicker(language, onLanguage)
            }
            Group(stringResource(R.string.auto_sync), Icons.Outlined.CloudSync) {
                Row {
                    Text(stringResource(R.string.save_delay), Modifier.weight(1f))
                    Text(stringResource(R.string.seconds, delay), color = c.primary, style = t.titleMedium)
                }
                Slider(value = delay, onValueChange = { delay = it },
                    onValueChangeFinished = { onDebounceSecondsChange(delay) }, valueRange = 1f..5f, steps = 7)
                Text(stringResource(R.string.save_hint), style = t.bodySmall, color = c.onSurfaceVariant)
            }
            Group(stringResource(R.string.local_storage), Icons.Outlined.Storage) {
                Text(stringResource(R.string.cache_age), style = t.titleSmall)
                Segments(listOf(3, 7, 14, 30), prefs.cacheMaxAgeDays, onCacheMaxAgeDaysChange,
                    Modifier.fillMaxWidth().padding(top = 9.dp, bottom = 17.dp)) { Text(stringResource(R.string.days, it), style = t.bodySmall) }
                Text(stringResource(R.string.cache_size), style = t.titleSmall)
                Segments(listOf(250, 500, 1024, 2048), prefs.cacheMaxSizeMb, onCacheMaxSizeMbChange,
                    Modifier.fillMaxWidth().padding(vertical = 10.dp)) { Text("$it", style = t.bodySmall) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.cache_used, FileUtils.formatBytes(state.cacheSizeBytes)), Modifier.weight(1f), color = c.onSurfaceVariant, style = t.bodySmall)
                    TextButton({ clear = true }) { Text(stringResource(R.string.clear_cache)) }
                }
            }
        }
    }
    val right: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Group(stringResource(R.string.permissions), Icons.Outlined.VerifiedUser) { AccessList(options, battery) }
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
                                SyncStatus.CONFLICT -> stringResource(R.string.resolve_hint)
                                SyncStatus.ERROR -> file.lastError ?: stringResource(R.string.sync_failed)
                                SyncStatus.UPLOADING -> stringResource(R.string.uploading)
                                else -> stringResource(R.string.waiting_upload)
                            }
                            Text("${file.provider.displayName} · ${FileUtils.formatBytes(file.fileSizeBytes)} · $status",
                                style = t.bodySmall, color = if (file.syncStatus == SyncStatus.CONFLICT) warningColor else c.onSurfaceVariant)
                        }
                        TextButton({ onRetryUpload(file) }) { Text(stringResource(R.string.retry)) }
                    }
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().imePadding().background(c.background), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 960.dp
        Column(Modifier.widthIn(max = if (wide) 1160.dp else 700.dp).fillMaxSize().padding(horizontal = if (wide) 30.dp else 14.dp)) {
            Row(Modifier.padding(vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.Outlined.ChevronLeft, stringResource(R.string.go_back), Modifier.size(32.dp), c.primary) }
                Text(stringResource(R.string.settings), Modifier.padding(start = 8.dp), style = t.headlineLarge)
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                item {
                    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Box(Modifier.weight(1f)) { left() }
                        Box(Modifier.weight(1f)) { right() }
                    } else {
                        left()
                        Spacer(Modifier.height(18.dp))
                        right()
                    }
                    Spacer(Modifier.height(18.dp))
                }
                item {
                    Surface(shape = RoundedCornerShape(20.dp)) {
                        Column {
                            Row(Modifier.fillMaxWidth().clickable { advanced = !advanced }.padding(21.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Outlined.Key, null, tint = c.primary)
                                Text(stringResource(R.string.advanced_oauth), Modifier.weight(1f), style = t.titleMedium)
                                if (wide) Text(if (state.oauthConfig?.isGoogleCustom == true || state.oauthConfig?.isOneDriveCustom == true)
                                    stringResource(R.string.custom) else stringResource(R.string.default_value), style = t.bodySmall, color = c.onSurfaceVariant)
                                Icon(if (advanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                            }
                            if (advanced) state.oauthConfig?.let {
                                OAuthOptions(it, onSaveCustomOAuthClientIds, onResetCustomOAuthClientIds, onCopyText)
                            }
                        }
                    }
                }
                item {
                    Text(stringResource(R.string.sync_history), Modifier.padding(top = 26.dp, bottom = 12.dp), style = t.headlineSmall)
                    if (logs.isEmpty()) Text(stringResource(R.string.empty_history), color = c.onSurfaceVariant)
                }
                items(logs, key = { it.id }) { log ->
                    Row(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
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
                            Text(stringResource(when (log.action) {
                                SyncAction.DOWNLOAD -> R.string.log_download
                                SyncAction.UPLOAD -> R.string.log_upload
                                SyncAction.CREATE -> R.string.create
                                SyncAction.EXPORT -> R.string.log_export
                                SyncAction.LINK_LOCAL -> R.string.link
                                SyncAction.CONFLICT -> R.string.log_conflict
                                SyncAction.RENAME -> R.string.rename
                                SyncAction.TRASH -> R.string.trash
                                SyncAction.ERROR -> R.string.log_error
                            }), style = t.labelSmall, color = color)
                            Text(SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date(log.timestamp)),
                                style = t.labelSmall, color = c.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    if (clear) AlertDialog({ clear = false }, title = { Text(stringResource(R.string.clear_title)) },
        text = { Text(stringResource(R.string.clear_message)) },
        confirmButton = { TextButton({ clear = false; onClearCacheNow() }) { Text(stringResource(R.string.clear_cache), color = c.error) } },
        dismissButton = { TextButton({ clear = false }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun Group(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(horizontal = 21.dp, vertical = 18.dp)) {
            Row(Modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Text(title, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

@Composable
private fun OAuthOptions(cfg: OAuthClientConfig, save: (String, String) -> Unit, reset: () -> Unit, copy: (String, String) -> Unit) {
    var google by rememberSaveable(cfg.googleClientId) { mutableStateOf(if (cfg.isGoogleCustom) cfg.googleClientId else "") }
    var drive by rememberSaveable(cfg.oneDriveClientId) { mutableStateOf(if (cfg.isOneDriveCustom) cfg.oneDriveClientId else "") }
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.oauth_hint), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(google, { google = it }, Modifier.fillMaxWidth(), label = { Text("Google Client ID") }, singleLine = true)
        OutlinedTextField(drive, { drive = it }, Modifier.fillMaxWidth(), label = { Text("OneDrive Client ID") }, singleLine = true)
        Row {
            Button({ save(google, drive) }) { Text(stringResource(R.string.save)) }
            TextButton({ confirm = true }) { Text(stringResource(R.string.restore_defaults)) }
        }
        HorizontalDivider()
        Text(stringResource(R.string.registration_details), style = MaterialTheme.typography.titleSmall)
        listOf(stringResource(R.string.package_name_label) to cfg.packageName, stringResource(R.string.signing_label) to cfg.signingSha1,
            "Google Redirect URI" to cfg.googleRedirectUri, "OneDrive Redirect URI" to cfg.oneDriveRedirectUri).forEach { (title, value) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.labelMedium)
                    Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton({ copy(title, value) }) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.copy_label, title), tint = MaterialTheme.colorScheme.primary) }
            }
        }
    }
    if (confirm) AlertDialog({ confirm = false }, title = { Text(stringResource(R.string.reset_clients)) },
        text = { Text(stringResource(R.string.reset_message)) },
        confirmButton = { TextButton({ confirm = false; google = ""; drive = ""; reset() }) { Text(stringResource(R.string.restore_defaults)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } })
}
