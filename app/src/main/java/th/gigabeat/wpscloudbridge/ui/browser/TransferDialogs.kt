package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils

@Composable
internal fun SelectionActionBar(
    selectedCount: Int,
    allSelected: Boolean,
    isLocal: Boolean = false,
    isTrash: Boolean = false,
    allowMutate: Boolean = true,
    canMakeOffline: Boolean = false,
    onClear: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onMakeOffline: () -> Unit = {},
    onRestore: () -> Unit = {},
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val deleteLabel = stringResource(if (isLocal || isTrash) R.string.delete_permanently else R.string.trash)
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
                    if (isTrash) {
                        IconButton(onClick = onRestore) {
                            Icon(Icons.Outlined.RestoreFromTrash, stringResource(R.string.trash_restore), tint = c.onPrimaryContainer)
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Outlined.DeleteForever, deleteLabel, tint = c.error)
                        }
                    } else {
                        if (canMakeOffline) {
                            IconButton(onClick = onMakeOffline) {
                                Icon(Icons.Outlined.CloudDone, stringResource(R.string.make_offline), tint = c.onPrimaryContainer)
                            }
                        }
                        if (allowMutate) {
                            IconButton(onClick = onCut) {
                                Icon(Icons.Outlined.ContentCut, stringResource(R.string.move), tint = c.onPrimaryContainer)
                            }
                        }
                        IconButton(onClick = onCopy) {
                            Icon(Icons.Outlined.ContentCopy, stringResource(R.string.copy), tint = c.onPrimaryContainer)
                        }
                        if (allowMutate) {
                            IconButton(onClick = onDelete) {
                                Icon(Icons.Outlined.DeleteOutline, deleteLabel, tint = c.error)
                            }
                        }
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
                    if (isTrash) {
                        FilledTonalButton(onClick = onRestore, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                            Icon(Icons.Outlined.RestoreFromTrash, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.trash_restore))
                        }
                        FilledTonalButton(
                            onClick = onDelete,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = c.errorContainer,
                                contentColor = c.onErrorContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Outlined.DeleteForever, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(deleteLabel)
                        }
                    } else {
                        if (canMakeOffline) {
                            FilledTonalButton(onClick = onMakeOffline, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                                Icon(Icons.Outlined.CloudDone, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.make_offline_short))
                            }
                        }
                        if (allowMutate) {
                            FilledTonalButton(onClick = onCut, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                                Icon(Icons.Outlined.ContentCut, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.move))
                            }
                        }
                        FilledTonalButton(onClick = onCopy, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.copy))
                        }
                        if (allowMutate) {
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
                                Text(deleteLabel)
                            }
                        }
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
                    text = stringResource(R.string.clipboard_from_provider, clipboard.sources.singleOrNull()?.provider?.localizedDisplayName() ?: stringResource(R.string.multiple_accounts)),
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
internal fun IncomingShareFloatingBar(
    batch: IncomingShareBatch,
    destinationLabel: String,
    canUpload: Boolean,
    isLocal: Boolean,
    isBusy: Boolean,
    onUpload: () -> Unit,
    onUploadAndOpen: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = MaterialTheme.colorScheme
    val single = batch.singleOpenableFile
    val headline = if (single != null) {
        stringResource(R.string.share_upload_single_summary, single.displayName)
    } else {
        stringResource(R.string.share_upload_multi_summary, batch.files.size)
    }
    val sizeText = FileUtils.formatBytes(batch.totalBytes)
    val subtitle = if (canUpload) {
        stringResource(
            if (isLocal) R.string.share_save_to_dest else R.string.share_upload_to_dest,
            destinationLabel,
            sizeText
        )
    } else {
        stringResource(R.string.share_pick_folder_hint, sizeText)
    }
    Surface(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .widthIn(max = 760.dp)
            .fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = c.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, c.primary.copy(alpha = 0.35f))
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            val compact = maxWidth < 540.dp
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudUpload,
                        contentDescription = null,
                        tint = c.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = c.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!compact) {
                        if (single != null) {
                            FilledTonalButton(
                                onClick = onUploadAndOpen,
                                enabled = canUpload && !isBusy,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(stringResource(if (isLocal) R.string.save_and_open else R.string.upload_and_open))
                            }
                        }
                        Button(
                            onClick = onUpload,
                            enabled = canUpload && !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Outlined.CloudUpload, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (isLocal) R.string.save_here else R.string.upload_here))
                        }
                    }
                    IconButton(onClick = onCancel, enabled = !isBusy) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.cancel), tint = c.onSurfaceVariant)
                    }
                }
                if (compact) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        if (single != null) {
                            FilledTonalButton(
                                onClick = onUploadAndOpen,
                                enabled = canUpload && !isBusy,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(stringResource(if (isLocal) R.string.save_and_open else R.string.upload_and_open))
                            }
                        }
                        Button(
                            onClick = onUpload,
                            enabled = canUpload && !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Outlined.CloudUpload, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (isLocal) R.string.save_here else R.string.upload_here))
                        }
                    }
                }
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
        TransferOperation.UPLOAD -> stringResource(R.string.transfer_uploading_title, state.completedItems, state.totalItems)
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
        TransferOperation.UPLOAD -> stringResource(R.string.transfer_uploading_title, state.completedItems, state.totalItems)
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
                    TransferOperation.UPLOAD -> Icons.Outlined.CloudUpload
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
                        label = {
                            Text(
                                stringResource(
                                    if (state.involvesLocal) R.string.transfer_local_cloud_badge
                                    else R.string.transfer_cross_cloud_badge
                                )
                            )
                        },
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
