package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils

@Composable
internal fun AddAccountProviderDialog(onDismiss: () -> Unit, onSelectProvider: (CloudProviderType) -> Unit) {
    AlertDialog(onDismiss, title = { Text(stringResource(R.string.add_cloud_account)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CloudProviderType.entries.forEach { provider ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).clickable { onSelectProvider(provider) }.padding(17.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    ProviderIcon(provider)
                    Text(provider.displayName, Modifier.weight(1f).padding(start = 14.dp), style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.Outlined.ChevronRight, null)
                }
            }
        }
    }, confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
internal fun CreateNewFileDialog(type: NewDocumentType, onDismiss: () -> Unit, onCreate: (NewDocumentType, String) -> Unit) {
    val defaultName = stringResource(R.string.new_document)
    var name by rememberSaveable { mutableStateOf(defaultName) }
    AlertDialog(onDismiss, icon = { Paper(type.extension, large = true) }, title = { Text(stringResource(R.string.create_type, type.label)) },
        text = {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.file_name)) }, suffix = { Text(".${type.extension}") })
        }, confirmButton = {
            Button({ onCreate(type, name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.create_and_open)) }
        }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
internal fun TextInputDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by rememberSaveable { mutableStateOf(initialValue) }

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
                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = Color.White)
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
internal fun ConflictResolutionDialog(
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
                tint = warningColor,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = stringResource(R.string.choose_file_version),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.version_conflict, tracked.fileName, tracked.provider.displayName),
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
                            Text(stringResource(R.string.matepad_version), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = "${FileUtils.formatBytes(tracked.fileSizeBytes)} • ${formatTimestamp(tracked.lastOpenedAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (remote != null) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.cloud_version), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = Color.White)
                    ) {
                        Text(stringResource(R.string.keep_both))
                    }
                    OutlinedButton(
                        onClick = { onResolve(ConflictResolutionChoice.OVERWRITE_CLOUD) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, warningColor)
                    ) {
                        Text(stringResource(R.string.overwrite_remote), color = warningColor)
                    }
                    OutlinedButton(
                        onClick = { onResolve(ConflictResolutionChoice.DOWNLOAD_REMOTE) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.discard_local))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.decide_later))
            }
        }
    )
}

@Composable
internal fun SelectionActionBar(
    selectedCount: Int,
    allSelected: Boolean,
    onClear: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp, bottom = 12.dp),
        shape = RoundedCornerShape(18.dp),
        color = c.primaryContainer.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, c.primary.copy(alpha = 0.25f))
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
            val compact = maxWidth < 600.dp
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = onClear) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.clear_selection), tint = c.onPrimaryContainer)
                }
                Text(
                    text = stringResource(R.string.selected_count, selectedCount),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (compact) {
                    IconButton(onClick = onToggleSelectAll) {
                        Icon(
                            if (allSelected) Icons.Outlined.Deselect else Icons.Outlined.SelectAll,
                            stringResource(if (allSelected) R.string.deselect_all else R.string.select_all),
                            tint = c.onPrimaryContainer
                        )
                    }
                    IconButton(onClick = onCut) {
                        Icon(Icons.Outlined.ContentCut, stringResource(R.string.move), tint = c.onPrimaryContainer)
                    }
                    IconButton(onClick = onCopy) {
                        Icon(Icons.Outlined.ContentCopy, stringResource(R.string.copy), tint = c.onPrimaryContainer)
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.trash), tint = c.error)
                    }
                } else {
                    TextButton(onClick = onToggleSelectAll) {
                        Icon(
                            if (allSelected) Icons.Outlined.Deselect else Icons.Outlined.SelectAll,
                            null,
                            Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (allSelected) R.string.deselect_all else R.string.select_all))
                    }
                    FilledTonalButton(onClick = onCut, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                        Icon(Icons.Outlined.ContentCut, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.move))
                    }
                    FilledTonalButton(onClick = onCopy, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.copy))
                    }
                    FilledTonalButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = c.errorContainer,
                            contentColor = c.onErrorContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.trash))
                    }
                }
            }
        }
    }
}

@Composable
internal fun ClipboardFloatingBar(
    clipboard: FileClipboard,
    canPaste: Boolean,
    isBusy: Boolean,
    onPaste: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .widthIn(max = 640.dp)
            .fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = c.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, c.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (clipboard.mode == ClipboardMode.MOVE) Icons.Outlined.ContentCut else Icons.Outlined.ContentCopy,
                contentDescription = null,
                tint = c.primary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        if (clipboard.mode == ClipboardMode.MOVE) R.string.clipboard_move_summary
                        else R.string.clipboard_copy_summary,
                        clipboard.items.size
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.clipboard_from_provider, clipboard.sourceProvider.displayName),
                    style = MaterialTheme.typography.labelSmall,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = onPaste,
                enabled = canPaste && !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = Color.White),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Outlined.ContentPaste, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.paste_here))
            }
            IconButton(onClick = onCancel, enabled = !isBusy) {
                Icon(Icons.Outlined.Close, stringResource(R.string.cancel), tint = c.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun TransferMinimizedBanner(
    state: TransferState,
    onExpand: () -> Unit,
    onCancel: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val title = when (state.operation) {
        TransferOperation.MOVE -> stringResource(R.string.transfer_moving_title, state.completedItems, state.totalItems)
        TransferOperation.COPY -> stringResource(R.string.transfer_copying_title, state.completedItems, state.totalItems)
        TransferOperation.DELETE -> stringResource(R.string.transfer_deleting_title, state.completedItems, state.totalItems)
        null -> stringResource(R.string.transfer_in_progress)
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable { onExpand() },
        shape = RoundedCornerShape(14.dp),
        color = c.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, c.primary.copy(alpha = 0.3f))
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = c.onPrimaryContainer)
                    val subtitle = listOf(state.phaseLabel, state.currentItemName).filter { it.isNotBlank() }.joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                TextButton(onClick = onExpand) { Text(stringResource(R.string.transfer_show)) }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel), color = c.error) }
            }
            Spacer(Modifier.height(6.dp))
            val fraction = computeOverallProgress(state)
            if (fraction != null) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
internal fun TransferProgressDialog(
    state: TransferState,
    onMinimize: () -> Unit,
    onCancel: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val title = when (state.operation) {
        TransferOperation.MOVE -> stringResource(R.string.transfer_moving_title, state.completedItems, state.totalItems)
        TransferOperation.COPY -> stringResource(R.string.transfer_copying_title, state.completedItems, state.totalItems)
        TransferOperation.DELETE -> stringResource(R.string.transfer_deleting_title, state.completedItems, state.totalItems)
        null -> stringResource(R.string.transfer_in_progress)
    }
    val fraction = computeOverallProgress(state)
    AlertDialog(
        onDismissRequest = onMinimize,
        icon = {
            Icon(
                imageVector = when (state.operation) {
                    TransferOperation.MOVE -> Icons.Outlined.ContentCut
                    TransferOperation.COPY -> Icons.Outlined.ContentCopy
                    TransferOperation.DELETE -> Icons.Outlined.DeleteOutline
                    null -> Icons.Outlined.CloudSync
                },
                contentDescription = null,
                tint = c.primary
            )
        },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.isCrossCloud) {
                    AssistChip(
                        onClick = {},
                        enabled = false,
                        label = { Text(stringResource(R.string.transfer_cross_cloud_badge)) },
                        leadingIcon = { Icon(Icons.Outlined.CloudSync, null, Modifier.size(16.dp)) }
                    )
                }
                if (state.currentItemName.isNotBlank()) {
                    Text(
                        text = state.currentItemName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(state.phaseLabel, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    if (fraction != null) {
                        Text("${(fraction * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = c.primary)
                    }
                }
                if (fraction != null) {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onMinimize) {
                Text(stringResource(R.string.transfer_hide))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel), color = c.error)
            }
        }
    )
}

@Composable
internal fun DuplicateResolutionDialog(
    prompt: DuplicatePrompt,
    onResolve: (DuplicateResolution, Boolean) -> Unit,
    onCancel: () -> Unit
) {
    var applyToAll by remember(prompt) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(Icons.Rounded.WarningAmber, null, tint = warningColor, modifier = Modifier.size(28.dp))
        },
        title = { Text(stringResource(R.string.duplicate_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(
                        if (prompt.isFolder) R.string.duplicate_folder_message else R.string.duplicate_file_message,
                        prompt.itemName
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (prompt.remainingCount > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { applyToAll = !applyToAll }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = applyToAll, onCheckedChange = { applyToAll = it })
                        Text(
                            text = stringResource(R.string.duplicate_apply_all, prompt.remainingCount),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onResolve(DuplicateResolution.KEEP_BOTH, applyToAll) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = Color.White)
                    ) {
                        Text(stringResource(R.string.duplicate_keep_both))
                    }
                    OutlinedButton(
                        onClick = { onResolve(DuplicateResolution.OVERWRITE, applyToAll) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, warningColor)
                    ) {
                        Text(
                            stringResource(if (prompt.isFolder) R.string.duplicate_merge_folder else R.string.duplicate_overwrite),
                            color = warningColor
                        )
                    }
                    OutlinedButton(
                        onClick = { onResolve(DuplicateResolution.SKIP, applyToAll) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.duplicate_skip))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
internal fun GoogleNativeCrossCloudDialog(
    prompt: GoogleNativePrompt,
    onChoice: (GoogleNativeCrossCloudChoice) -> Unit,
    onCancel: () -> Unit
) {
    val samples = prompt.sampleNames.joinToString(", ") + if (prompt.count > prompt.sampleNames.size) ", …" else ""
    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(Icons.Outlined.SaveAs, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        },
        title = { Text(stringResource(R.string.google_native_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(
                        if (prompt.mode == ClipboardMode.MOVE) R.string.google_native_move_message
                        else R.string.google_native_copy_message,
                        prompt.count,
                        samples,
                        prompt.targetProviderName
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onChoice(GoogleNativeCrossCloudChoice.EXPORT_TO_OFFICE) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = Color.White)
                    ) {
                        Text(stringResource(R.string.google_native_export))
                    }
                    OutlinedButton(
                        onClick = { onChoice(GoogleNativeCrossCloudChoice.SKIP) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.google_native_skip))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

private fun computeOverallProgress(state: TransferState): Float? {
    if (state.totalItems <= 0) return null
    val itemFrac = state.currentItemProgress ?: 0f
    return ((state.completedItems + itemFrac) / state.totalItems).coerceIn(0f, 1f)
}

@Composable
internal fun formatTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    return remember(millis, locale) { SimpleDateFormat("dd MMM HH:mm", locale).format(Date(millis)) }
}
