package th.gigabeat.wpscloudbridge.ui.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.AppLanguage
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.ui.theme.BridgeMark
import th.gigabeat.wpscloudbridge.ui.theme.LocalDark
import th.gigabeat.wpscloudbridge.util.DiagLog
import th.gigabeat.wpscloudbridge.util.UpdateChecker
import java.io.File
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private const val SUPPORT_EMAIL = "gigabeat.is@gmail.com"

@Composable
internal fun PenDockCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(17.dp),
        color = c.surface,
        border = BorderStroke(1.dp, c.outlineVariant)
    ) {
        Column(Modifier.padding(18.dp), content = content)
    }
}

@Composable
internal fun PenDockHeading(text: String) {
    Text(
        text = text,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.semantics { heading() }
    )
}

@Composable
internal fun PenDockActionButton(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    borderless: Boolean = false
) {
    val c = MaterialTheme.colorScheme
    val container = when {
        primary -> c.primary
        else -> c.surface
    }
    val contentColor = when {
        primary -> c.onPrimary
        else -> c.primary
    }
    val border = when {
        primary -> BorderStroke(1.dp, c.primary)
        borderless -> null
        else -> BorderStroke(1.dp, c.outlineVariant)
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (enabled) container else container.copy(alpha = 0.5f),
        contentColor = if (enabled) contentColor else contentColor.copy(alpha = 0.5f),
        border = border
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

internal fun Context.openSettingsLink(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.browser_unavailable, Toast.LENGTH_LONG).show()
    }
}

private enum class UpdateStatusKind { NONE, UP_TO_DATE, ERROR }

@Composable
internal fun PenDockAboutCard() {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val isDark = LocalDark.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val installedVersion = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")
    }

    var checking by remember { mutableStateOf(false) }
    var statusKind by remember { mutableStateOf(UpdateStatusKind.NONE) }
    var statusText by remember { mutableStateOf("") }
    var availableRelease by remember { mutableStateOf<UpdateChecker.Release?>(null) }

    var downloadingRelease by remember { mutableStateOf<UpdateChecker.Release?>(null) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var downloadStatusText by remember { mutableStateOf("") }
    var activeDownloadCancel by remember { mutableStateOf<AtomicBoolean?>(null) }

    var pendingInstallApk by remember { mutableStateOf<File?>(null) }
    var showInstallPermissionDialog by remember { mutableStateOf(false) }

    fun launchApkInstall(apkFile: File?) {
        if (apkFile == null || !apkFile.isFile) return
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            pendingInstallApk = apkFile
            showInstallPermissionDialog = true
            return
        }
        pendingInstallApk = null
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val install = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(install)
        } catch (err: Exception) {
            Log.w("WPSCloudBridge", "Failed to start APK installer", err)
            Toast.makeText(context, R.string.update_install_failed, Toast.LENGTH_LONG).show()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val apk = pendingInstallApk
                if (apk != null && apk.isFile &&
                    (Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls())
                ) {
                    pendingInstallApk = null
                    showInstallPermissionDialog = false
                    launchApkInstall(apk)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            activeDownloadCancel?.set(true)
        }
    }

    fun startApkDownload(release: UpdateChecker.Release) {
        activeDownloadCancel?.set(true)
        val cancelled = AtomicBoolean(false)
        activeDownloadCancel = cancelled
        downloadingRelease = release
        downloadProgress = null
        downloadStatusText = context.getString(R.string.update_downloading_starting)

        scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    UpdateChecker.downloadApk(
                        context = context,
                        release = release,
                        currentVersion = installedVersion,
                        cancelled = cancelled
                    ) { done, total ->
                        val text = if (total > 0L) {
                            val pct = ((done * 100L) / total).coerceIn(0L, 100L).toInt()
                            String.format(Locale.US, "%d%%  (%.1f / %.1f MB)", pct, done / 1048576.0, total / 1048576.0)
                        } else {
                            String.format(Locale.US, "%.1f MB", done / 1048576.0)
                        }
                        val progress = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                        scope.launch(Dispatchers.Main) {
                            if (!cancelled.get()) {
                                downloadProgress = progress
                                downloadStatusText = text
                            }
                        }
                    }
                }
                downloadingRelease = null
                if (!cancelled.get()) {
                    launchApkInstall(apk)
                }
            } catch (err: Exception) {
                Log.w("WPSCloudBridge", "APK download failed", err)
                downloadingRelease = null
                if (!cancelled.get()) {
                    statusKind = UpdateStatusKind.ERROR
                    statusText = context.getString(R.string.update_download_failed)
                    Toast.makeText(context, R.string.update_download_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun checkForUpdates() {
        if (checking) return
        checking = true
        statusKind = UpdateStatusKind.NONE
        statusText = ""
        DiagLog.log("Update", "Checking latest release (installed=$installedVersion)")
        scope.launch {
            try {
                val latest = withContext(Dispatchers.IO) {
                    UpdateChecker.fetchLatest(installedVersion)
                }
                checking = false
                if (UpdateChecker.isNewer(latest.version, installedVersion)) {
                    DiagLog.log("Update", "Update available: ${latest.version}")
                    availableRelease = latest
                } else {
                    DiagLog.log("Update", "Up to date ($installedVersion)")
                    statusKind = UpdateStatusKind.UP_TO_DATE
                    statusText = context.getString(
                        R.string.update_up_to_date,
                        installedVersion.ifEmpty { latest.version }
                    )
                }
            } catch (err: Exception) {
                Log.w("WPSCloudBridge", "Update check failed", err)
                DiagLog.log("Update", "Check failed: ${err.message}")
                checking = false
                statusKind = UpdateStatusKind.ERROR
                statusText = context.getString(R.string.update_check_failed)
            }
        }
    }

    PenDockCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BridgeMark(56.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    text = stringResource(R.string.app_name),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.onSurface
                )
                if (installedVersion.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.app_version, installedVersion),
                        fontSize = 13.sp,
                        color = c.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.app_description),
            fontSize = 14.sp,
            color = c.onSurfaceVariant
        )
        if (statusKind != UpdateStatusKind.NONE && statusText.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            val statusColor = when (statusKind) {
                UpdateStatusKind.UP_TO_DATE -> if (isDark) Color(0xFFA0E1C8) else Color(0xFF1B624E)
                UpdateStatusKind.ERROR -> if (isDark) Color(0xFFFF9EAA) else Color(0xFFAD293C)
                UpdateStatusKind.NONE -> c.onSurfaceVariant
            }
            Text(
                text = statusText,
                fontSize = 13.sp,
                color = statusColor
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PenDockActionButton(
                label = stringResource(if (checking) R.string.checking_updates else R.string.check_updates),
                primary = false,
                enabled = !checking,
                onClick = ::checkForUpdates
            )
        }
    }

    availableRelease?.let { release ->
        val current = installedVersion.ifEmpty { "—" }
        val message = buildString {
            append(stringResource(R.string.update_available_summary, current, release.version))
            if (release.notes.isNotEmpty()) {
                append("\n\n")
                append(release.notes)
            }
        }
        AlertDialog(
            onDismissRequest = { availableRelease = null },
            title = { Text(stringResource(R.string.update_available_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(message, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                if (release.apkUrl != null) {
                    TextButton(onClick = {
                        availableRelease = null
                        startApkDownload(release)
                    }) {
                        Text(stringResource(R.string.update_install_apk))
                    }
                } else {
                    TextButton(onClick = {
                        availableRelease = null
                        context.openSettingsLink(release.pageUrl)
                    }) {
                        Text(stringResource(R.string.update_open_github))
                    }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (release.apkUrl != null) {
                        TextButton(onClick = {
                            availableRelease = null
                            context.openSettingsLink(release.pageUrl)
                        }) {
                            Text(stringResource(R.string.update_open_github))
                        }
                    }
                    TextButton(onClick = { availableRelease = null }) {
                        Text(stringResource(R.string.close))
                    }
                }
            }
        )
    }

    downloadingRelease?.let { release ->
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text(stringResource(R.string.update_downloading_title, release.version)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val progress = downloadProgress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text(
                        text = downloadStatusText,
                        fontSize = 13.sp,
                        color = c.onSurfaceVariant
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = {
                    activeDownloadCancel?.set(true)
                    downloadingRelease = null
                }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showInstallPermissionDialog) {
        AlertDialog(
            onDismissRequest = {
                showInstallPermissionDialog = false
                pendingInstallApk = null
            },
            title = { Text(stringResource(R.string.update_install_permission_title)) },
            text = { Text(stringResource(R.string.update_install_permission_detail)) },
            confirmButton = {
                TextButton(onClick = {
                    showInstallPermissionDialog = false
                    try {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    } catch (_: ActivityNotFoundException) {
                        pendingInstallApk = null
                        Toast.makeText(context, R.string.update_install_failed, Toast.LENGTH_LONG).show()
                    }
                }) {
                    Text(stringResource(R.string.update_install_permission_action))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showInstallPermissionDialog = false
                    pendingInstallApk = null
                }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }
}

@Composable
internal fun PenDockAppearanceLanguageCard(
    darkTheme: Boolean?,
    onTheme: (Boolean?) -> Unit,
    language: AppLanguage,
    onLanguage: (AppLanguage) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val dropdownWidth = if (screenWidthDp < 400) 140.dp else 190.dp

    PenDockCard {
        Text(stringResource(R.string.theme), style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(null, false, true).forEach { mode ->
                val active = darkTheme == mode
                Surface(selected = active, onClick = { onTheme(mode) }, modifier = Modifier.weight(1f),
                    color = if (active) c.primaryContainer else c.surfaceVariant,
                    shape = RoundedCornerShape(15.dp),
                    border = BorderStroke(if (active) 2.dp else 1.dp, if (active) c.primary else c.outlineVariant)) {
                    Column(Modifier.padding(9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(Modifier.widthIn(max = 144.dp).fillMaxWidth().height(60.dp).clip(RoundedCornerShape(8.dp))) {
                            val panels = if (mode == null) listOf(false, true) else listOf(mode)
                            panels.forEach { dark ->
                                val paper = if (dark) Color(0xFF202734) else Color.White
                                val ink = if (dark) Color.White else Color(0xFF243450)
                                Column(Modifier.weight(1f).fillMaxHeight().background(paper).padding(7.dp),
                                    verticalArrangement = Arrangement.SpaceEvenly) {
                                    Box(Modifier.fillMaxWidth(.54f).height(6.dp).background(Color(0xFF388BFF), RoundedCornerShape(3.dp)))
                                    repeat(3) {
                                        Box(Modifier.fillMaxWidth().height(4.dp).background(ink.copy(alpha = .21f), RoundedCornerShape(2.dp)))
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(when (mode) {
                            null -> R.string.system
                            false -> R.string.light
                            true -> R.string.dark
                        }), style = MaterialTheme.typography.labelMedium, color = if (active) c.onPrimaryContainer else c.onSurface)
                    }
                }
            }
        }
        HorizontalDivider(color = c.outlineVariant, thickness = 1.dp)
        PenDockDropdownRow(
            title = stringResource(R.string.language),
            options = listOf(AppLanguage.SYSTEM, AppLanguage.THAI, AppLanguage.ENGLISH),
            selected = language,
            dropdownWidth = dropdownWidth,
            onSelect = onLanguage,
            label = { lang ->
                when (lang) {
                    AppLanguage.SYSTEM -> stringResource(R.string.system)
                    AppLanguage.THAI -> "ภาษาไทย"
                    AppLanguage.ENGLISH -> "English"
                }
            }
        )
    }
}

@Composable
private fun <T> PenDockDropdownRow(
    title: String,
    options: List<T>,
    selected: T,
    dropdownWidth: androidx.compose.ui.unit.Dp,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String
) {
    val c = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 57.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = c.onSurface,
            modifier = Modifier.weight(1f)
        )
        Box {
            Surface(
                onClick = { expanded = true },
                modifier = Modifier
                    .width(dropdownWidth)
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                color = c.surface,
                border = BorderStroke(1.dp, c.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = label(selected),
                        fontSize = 15.sp,
                        color = c.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = c.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.width(dropdownWidth)
            ) {
                options.forEach { option ->
                    val isSelected = option == selected
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = label(option),
                                color = if (isSelected) c.primary else c.onSurface,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            expanded = false
                            if (option != selected) onSelect(option)
                        },
                        trailingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = c.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        } else null
                    )
                }
            }
        }
    }
}

@Composable
internal fun PenDockTermsCard() {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    var licenseText by remember { mutableStateOf<String?>(null) }

    PenDockCard {
        PenDockHeading(stringResource(R.string.terms_title))
        PenDockTermItem(stringResource(R.string.terms_use), stringResource(R.string.terms_use_detail))
        PenDockTermItem(stringResource(R.string.terms_license), stringResource(R.string.terms_license_detail))
        PenDockTermItem(stringResource(R.string.terms_compatibility), stringResource(R.string.terms_compatibility_detail))
        PenDockTermItem(stringResource(R.string.terms_data), stringResource(R.string.terms_data_detail))
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.terms_contact_detail),
            fontSize = 14.sp,
            color = c.onSurfaceVariant
        )
        Spacer(Modifier.height(9.dp))
        PenDockActionButton(
            label = stringResource(R.string.license_action),
            primary = false,
            borderless = true,
            onClick = {
                val loaded = runCatching {
                    InputStreamReader(
                        context.resources.openRawResource(R.raw.wps_cloud_bridge_license),
                        StandardCharsets.UTF_8
                    ).use { it.readText().trim() }
                }.getOrNull()
                if (loaded.isNullOrEmpty()) {
                    Toast.makeText(context, R.string.license_unavailable, Toast.LENGTH_LONG).show()
                } else {
                    licenseText = loaded
                }
            }
        )
    }

    licenseText?.let { body ->
        AlertDialog(
            onDismissRequest = { licenseText = null },
            title = { Text(stringResource(R.string.license_action)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(body, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                TextButton(onClick = { licenseText = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }
}

@Composable
private fun PenDockTermItem(title: String, detail: String) {
    val c = MaterialTheme.colorScheme
    Spacer(Modifier.height(14.dp))
    Text(
        text = title,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        color = c.onSurface
    )
    Spacer(Modifier.height(3.dp))
    Text(
        text = detail,
        fontSize = 14.sp,
        color = c.onSurfaceVariant
    )
}

@Composable
internal fun PenDockDiagnosticsCard(state: SettingsUiState) {
    val c = MaterialTheme.colorScheme
    var showDialog by remember { mutableStateOf(false) }

    PenDockCard {
        PenDockHeading(stringResource(R.string.diag_title))
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.diag_detail),
            fontSize = 13.sp,
            color = c.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        PenDockActionButton(
            label = stringResource(R.string.diag_open),
            primary = false,
            onClick = { showDialog = true }
        )
    }

    if (showDialog) {
        PenDockDiagnosticsDialog(
            state = state,
            onDismiss = { showDialog = false }
        )
    }
}

@Composable
private fun PenDockDiagnosticsDialog(
    state: SettingsUiState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val isDark = LocalDark.current
    val probeEvents = remember { mutableStateListOf<String>() }
    var lastDetected by remember { mutableStateOf<String?>(null) }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }
    val focusRequester = remember { FocusRequester() }

    val snapshot = remember(
        state.settings,
        state.accountProviders,
        state.allTrackedFiles,
        state.logs,
        state.cacheSizeBytes
    ) {
        DiagLog.Snapshot(
            settings = state.settings,
            accountProviders = state.accountProviders,
            trackedFiles = state.allTrackedFiles,
            recentSyncLogs = state.logs,
            cacheSizeBytes = state.cacheSizeBytes
        )
    }

    val report = remember(snapshot, probeEvents.size) {
        DiagLog.buildReport(context, snapshot, probeEvents.toList())
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val config = LocalConfiguration.current
        val maxW = minOf(560, (config.screenWidthDp - 32).coerceAtLeast(280)).dp
        val maxH = minOf(620, (config.screenHeightDp * 4 / 5).coerceAtLeast(360)).dp

        Surface(
            modifier = Modifier
                .width(maxW)
                .height(maxH)
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { keyEvent ->
                    val native = keyEvent.nativeKeyEvent
                    if (native.action == KeyEvent.ACTION_DOWN && native.keyCode != KeyEvent.KEYCODE_BACK) {
                        val summary = "KeyEvent code=${native.keyCode} (${KeyEvent.keyCodeToString(native.keyCode)})"
                        val stamp = "${timeFmt.format(Date())} $summary"
                        probeEvents.add(stamp)
                        if (probeEvents.size > 30) probeEvents.removeAt(0)
                        lastDetected = summary
                        true
                    } else {
                        false
                    }
                },
            shape = RoundedCornerShape(18.dp),
            color = c.background,
            border = BorderStroke(1.dp, c.outlineVariant)
        ) {
            Column(Modifier.fillMaxSize().padding(18.dp)) {
                Text(
                    text = stringResource(R.string.diag_title),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.onSurface
                )
                Spacer(Modifier.height(10.dp))
                val detected = lastDetected
                val bannerTextColor = if (detected != null) {
                    if (isDark) Color(0xFFA0E1C8) else Color(0xFF1B624E)
                } else c.primary
                val bannerBgColor = if (detected != null) {
                    if (isDark) Color(0xFF23443E) else Color(0xFFE2F1E9)
                } else c.primaryContainer.copy(alpha = 0.65f)
                val bannerBorderColor = bannerTextColor
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(bannerBgColor)
                        .border(1.dp, bannerBorderColor, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = if (detected != null) {
                            stringResource(R.string.diag_probe_detected, detected)
                        } else {
                            stringResource(R.string.diag_probe_waiting)
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = bannerTextColor
                    )
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface)
                        .border(1.dp, c.outlineVariant, RoundedCornerShape(12.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = report,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontFamily = FontFamily.Monospace,
                            color = c.onSurface
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PenDockActionButton(
                        label = stringResource(R.string.diag_copy),
                        primary = false,
                        onClick = {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText("WPS Cloud Bridge Diagnostics", report))
                                Toast.makeText(context, R.string.diag_copied, Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                    PenDockActionButton(
                        label = stringResource(R.string.diag_share),
                        primary = false,
                        onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
                                putExtra(Intent.EXTRA_SUBJECT, "WPS Cloud Bridge Diagnostics (${Build.MODEL})")
                                putExtra(Intent.EXTRA_TEXT, report)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(send, context.getString(R.string.diag_share)))
                            }
                        }
                    )
                    PenDockActionButton(
                        label = stringResource(R.string.diag_email),
                        primary = true,
                        onClick = {
                            val subject = "WPS Cloud Bridge Diagnostics (${Build.MODEL})"
                            val mailUri = Uri.parse(
                                "mailto:$SUPPORT_EMAIL?subject=${Uri.encode(subject)}&body=${Uri.encode(report)}"
                            )
                            try {
                                context.startActivity(Intent(Intent.ACTION_SENDTO, mailUri))
                            } catch (_: ActivityNotFoundException) {
                                val fallback = Intent(Intent.ACTION_SEND).apply {
                                    type = "message/rfc822"
                                    putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
                                    putExtra(Intent.EXTRA_SUBJECT, subject)
                                    putExtra(Intent.EXTRA_TEXT, report)
                                }
                                try {
                                    context.startActivity(Intent.createChooser(fallback, context.getString(R.string.diag_email)))
                                } catch (_: ActivityNotFoundException) {
                                    Toast.makeText(context, R.string.email_unavailable, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    )
                    PenDockActionButton(
                        label = stringResource(R.string.close),
                        primary = false,
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

@Composable
internal fun PenDockContactCard() {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme

    PenDockCard {
        PenDockHeading(stringResource(R.string.contact_developer))
        Spacer(Modifier.height(5.dp))
        Text(
            text = stringResource(R.string.contact_detail),
            fontSize = 14.sp,
            color = c.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        SelectionContainer {
            Text(
                text = SUPPORT_EMAIL,
                fontSize = 14.sp,
                color = c.primary
            )
        }
        Spacer(Modifier.height(10.dp))
        PenDockActionButton(
            label = stringResource(R.string.contact_email),
            primary = true,
            onClick = {
                val mail = Uri.parse("mailto:$SUPPORT_EMAIL?subject=${Uri.encode("WPS Cloud Bridge")}")
                try {
                    context.startActivity(Intent(Intent.ACTION_SENDTO, mail))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.email_unavailable, Toast.LENGTH_LONG).show()
                }
            }
        )
    }
}
