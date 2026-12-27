package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.DefaultOpenBehavior
import th.gigabeat.wpscloudbridge.util.QuickPreviewHelper

@Composable
internal fun FileMenu(
    entry: BrowserEntry,
    actions: FileActions,
    isLocal: Boolean = false,
    isSharedRoot: Boolean = false,
    isTrash: Boolean = false,
    floating: Boolean = false,
    onOpenMenu: (() -> Unit)? = null
) {
    var open by remember(entry.key) { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    Box {
        FileHint(stringResource(R.string.more_options)) {
            IconButton({ onOpenMenu?.invoke(); open = true }) {
                val icon = if (floating) Modifier.size(30.dp)
                    .background(c.surface, CircleShape)
                    .border(1.dp, c.outlineVariant.copy(alpha = .55f), CircleShape)
                    .padding(5.dp)
                else Modifier.size(22.dp)
                Icon(Icons.Outlined.MoreHoriz, stringResource(R.string.more_options), icon, c.onSurfaceVariant)
            }
        }
        FilePopup(open, { open = false }) {
            FileMenuContent(entry, actions, isLocal, isSharedRoot, isTrash) { open = false }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileHint(label: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
        content = content
    )
}

@Composable
internal fun FilePopup(
    expanded: Boolean, onDismissRequest: () -> Unit, offset: DpOffset = DpOffset.Zero,
    content: @Composable ColumnScope.() -> Unit
) {
    // Keep the popup composed across dismissals for DropdownMenu's scale and fade transition.
    DropdownMenu(expanded, onDismissRequest, offset = offset,
        modifier = Modifier.widthIn(min = 232.dp, max = 332.dp),
        shape = RoundedCornerShape(16.dp), containerColor = MaterialTheme.colorScheme.surface,
        shadowElevation = 10.dp, content = content)
}

@Composable
internal fun FileMenuContent(
    entry: BrowserEntry,
    actions: FileActions,
    isLocal: Boolean,
    isSharedRoot: Boolean,
    isTrash: Boolean,
    onDismiss: () -> Unit
) {
    val folder = entry.item.isFolder
    val c = MaterialTheme.colorScheme
    val file = entry.item
    val tracked = entry.tracked
    val keyboard = LocalConfiguration.current.keyboard == Configuration.KEYBOARD_QWERTY
    @Composable fun action(text: String, icon: ImageVector, danger: Boolean = false, shortcut: String? = null, run: () -> Unit) {
        val tint = if (danger) c.error else c.onSurface
        DropdownMenuItem({ Text(text, color = tint) }, { onDismiss(); run() },
            contentPadding = PaddingValues(horizontal = 18.dp),
            leadingIcon = { Icon(icon, null, Modifier.size(21.dp), tint) },
            trailingIcon = if (keyboard && shortcut != null) {
                { Text(shortcut, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant) }
            } else null)
    }
    if (isTrash) {
        action(stringResource(R.string.trash_restore), Icons.Outlined.RestoreFromTrash) {
            actions.restoreTrash(file)
        }
        action(stringResource(R.string.copy_path), Icons.Outlined.FolderCopy) { actions.copyPath(entry) }
        action(stringResource(R.string.properties), Icons.Outlined.Info, shortcut = "Alt+Enter") { actions.properties(entry) }
        HorizontalDivider()
        action(stringResource(R.string.delete_permanently), Icons.Outlined.DeleteForever, true, "Del") {
            actions.deletePermanently(file)
        }
        return
    }
    if (file.isVault) {
        action(stringResource(R.string.copy_path), Icons.Outlined.FolderCopy) { actions.copyPath(entry) }
        HorizontalDivider()
        action(stringResource(R.string.properties), Icons.Outlined.Info, shortcut = "Alt+Enter") { actions.properties(entry) }
        return
    }
    if (folder && !entry.shortcut) {
        action(if (entry.pinned) stringResource(R.string.unpin) else stringResource(R.string.pin_folder), Icons.Outlined.PushPin) {
            actions.pinFolder(file)
        }
    }
    if (!folder) {
        when (QuickPreviewHelper.defaultOpenBehavior(file)) {
            DefaultOpenBehavior.GOOGLE_DOCS -> {
                action(stringResource(R.string.open_docs), Icons.AutoMirrored.Outlined.OpenInNew) {
                    entry.openWith(actions)
                }
                action(stringResource(R.string.quick_preview), Icons.Outlined.Visibility) {
                    actions.preview(entry)
                }
            }
            DefaultOpenBehavior.WPS_PC -> {
                action(stringResource(R.string.open_wps), Icons.AutoMirrored.Outlined.OpenInNew) {
                    entry.openWith(actions)
                }
                action(stringResource(R.string.quick_preview), Icons.Outlined.Visibility) {
                    actions.preview(entry)
                }
            }
            DefaultOpenBehavior.QUICK_PREVIEW -> {
                action(stringResource(R.string.quick_preview), Icons.Outlined.Visibility) {
                    actions.preview(entry)
                }
            }
            DefaultOpenBehavior.SYSTEM_APP -> {
                action(stringResource(R.string.open_file), Icons.AutoMirrored.Outlined.OpenInNew) {
                    entry.openWith(actions)
                }
                action(stringResource(R.string.quick_preview), Icons.Outlined.Visibility) {
                    actions.preview(entry)
                }
            }
        }
        if (!file.isGoogleNativeDoc) {
            action(stringResource(R.string.open_with), Icons.Outlined.Apps) {
                if (entry.shortcut) actions.openTrackedWith(tracked!!) else actions.openWith(file)
            }
        }
        if (!isLocal) {
            if (file.isGoogleNativeDoc && !entry.shortcut)
                action(stringResource(R.string.export_wps), Icons.Outlined.SaveAs) { actions.export(file) }
            if (entry.shortcut && tracked != null) {
                action(stringResource(R.string.open_source_folder), Icons.Outlined.FolderOpen) {
                    actions.openSourceFolder(tracked)
                }
            }
            if (!file.isGoogleNativeDoc) {
                val keptOffline = tracked?.isPinned == true
                DropdownMenuItem(
                    text = { Text(stringResource(if (keptOffline) R.string.remove_offline else R.string.make_offline)) },
                    onClick = {
                        onDismiss()
                        if (entry.shortcut) actions.pinTracked(tracked!!) else actions.pin(file)
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (keptOffline) Icons.Filled.CloudDone else Icons.Outlined.CloudDone,
                            contentDescription = null,
                            tint = if (keptOffline) c.primary else c.onSurface
                        )
                    }
                )
            }
            if (tracked != null) {
                action(stringResource(R.string.version_history), Icons.Outlined.History) {
                    actions.versionHistory(tracked)
                }
            }
            if (tracked?.syncStatus == SyncStatus.CONFLICT)
                action(stringResource(R.string.choose_version), Icons.Outlined.WarningAmber) { actions.conflict(tracked) }
            else if (tracked != null) action(stringResource(R.string.sync_now), Icons.Outlined.Sync) { actions.sync(tracked) }
        }
    }
    val clearableTracked = if (!folder && !isLocal && tracked != null) {
        val hasLocalCache = remember(tracked.localKey, tracked.localPath, tracked.lastOpenedAt) {
            java.io.File(tracked.localPath).let { it.exists() && it.isFile }
        }
        if (hasLocalCache) tracked else null
    } else null
    if (!entry.shortcut) {
        HorizontalDivider()
        if (!isSharedRoot) {
            action(stringResource(R.string.move), Icons.Outlined.ContentCut, shortcut = "Ctrl+X") { actions.cut(file) }
        }
        action(stringResource(R.string.copy), Icons.Outlined.ContentCopy, shortcut = "Ctrl+C") { actions.copy(file) }
        action(stringResource(R.string.copy_path), Icons.Outlined.FolderCopy) { actions.copyPath(entry) }
        if (isLocal) {
            if (!folder) {
                action(stringResource(R.string.share_file), Icons.Outlined.Share) { actions.share(file) }
            }
        } else {
            action(stringResource(R.string.share_link), Icons.Outlined.Link) { actions.share(file) }
        }
        if (!isSharedRoot) {
            action(stringResource(R.string.rename), Icons.Outlined.DriveFileRenameOutline, shortcut = "F2") { actions.rename(file) }
        }
    }
    if (clearableTracked != null) {
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(stringResource(R.string.clear_cache), color = cacheActionColor) },
            onClick = { onDismiss(); actions.clearCache(clearableTracked) },
            leadingIcon = { Icon(Icons.Outlined.CleaningServices, null, tint = cacheActionColor) }
        )
    }
    HorizontalDivider()
    if (entry.shortcut) {
        action(stringResource(R.string.copy_path), Icons.Outlined.FolderCopy) { actions.copyPath(entry) }
    }
    action(stringResource(R.string.properties), Icons.Outlined.Info, shortcut = "Alt+Enter") { actions.properties(entry) }
    if (!entry.shortcut && !isSharedRoot) {
        HorizontalDivider()
        action(stringResource(if (isLocal) R.string.delete_permanently else R.string.trash),
            Icons.Outlined.DeleteOutline, true, "Del") { actions.trash(file) }
    }
}
