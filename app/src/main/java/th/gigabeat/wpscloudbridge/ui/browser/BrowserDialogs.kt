package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.sync.LocalVersionSnapshot
import th.gigabeat.wpscloudbridge.sync.SnapshotReason
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils

@Composable
internal fun AddAccountProviderDialog(onDismiss: () -> Unit, onSelectProvider: (CloudProviderType) -> Unit) {
    AlertDialog(onDismiss, title = { Text(stringResource(R.string.add_cloud_account)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CloudProviderType.cloudProviders.forEach { provider ->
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
    AlertDialog(onDismiss, icon = { Paper(type.extension, factor = FileViewMode.GRID.iconScale) }, title = { Text(stringResource(R.string.create_type, type.label)) },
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
    selectNameStem: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val initialSelection = remember(initialValue, selectNameStem) {
        if (selectNameStem) {
            val dotIdx = initialValue.lastIndexOf('.')
            val end = if (dotIdx > 0) dotIdx else initialValue.length
            TextRange(0, end)
        } else {
            TextRange(0, initialValue.length)
        }
    }
    var value by remember(initialValue, selectNameStem) {
        mutableStateOf(TextFieldValue(text = initialValue, selection = initialSelection))
    }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    val submit = {
        val trimmed = value.text.trim()
        if (trimmed.isNotBlank()) onConfirm(trimmed)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onPreviewKeyEvent { keyEvent ->
                        val isEnter = keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter
                        if (isEnter && keyEvent.type == KeyEventType.KeyDown && keyEvent.nativeKeyEvent.repeatCount == 0) {
                            submit()
                            true
                        } else false
                    },
                shape = RoundedCornerShape(12.dp)
            )
        },
        confirmButton = {
            Button(
                onClick = submit,
                enabled = value.text.isNotBlank(),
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
                if (!tracked.lastError.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = warningColor.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, warningColor.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = tracked.lastError,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = warningColor,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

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
                        Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.keep_both))
                    }
                    OutlinedButton(
                        onClick = { onResolve(ConflictResolutionChoice.OVERWRITE_CLOUD) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, warningColor)
                    ) {
                        Icon(Icons.Rounded.CloudUpload, null, modifier = Modifier.size(18.dp), tint = warningColor)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.overwrite_remote), color = warningColor)
                    }
                    OutlinedButton(
                        onClick = { onResolve(ConflictResolutionChoice.DOWNLOAD_REMOTE) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.CloudDownload, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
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
                                Icon(Icons.Outlined.StarOutline, stringResource(R.string.make_offline), tint = c.onPrimaryContainer)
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
                                Icon(Icons.Outlined.StarOutline, null, Modifier.size(18.dp))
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
                    text = stringResource(R.string.clipboard_from_provider, clipboard.sourceProvider.localizedDisplayName()),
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

@Composable
internal fun PropertiesDialog(
    state: ItemPropertiesState,
    onCopyText: (label: String, text: String) -> Unit,
    onOpenVersionHistory: ((TrackedFileEntity) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val item = state.item
    val tracked = state.tracked
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val isLocal = state.provider == CloudProviderType.LOCAL_STORAGE
    var showTechnical by remember(item.id) { mutableStateOf(false) }

    val typeLabel = when {
        item.isFolder -> stringResource(R.string.folder)
        item.isGoogleNativeDoc -> resolveFileTypeLabel(item.extension, item.mimeType, false)
        item.extension.isNotBlank() -> "${resolveFileTypeLabel(item.extension, item.mimeType, false)} (.${item.extension})"
        else -> stringResource(R.string.file)
    }

    val storageDisplay = when {
        isLocal -> state.provider.localizedDisplayName()
        state.accountEmail.isNotBlank() -> "${state.provider.localizedDisplayName()} · ${state.accountEmail}"
        else -> state.provider.localizedDisplayName()
    }

    val checksumEntry: Pair<String, String>? = when {
        !item.sha256Checksum.isNullOrBlank() -> "SHA-256" to item.sha256Checksum
        !item.md5Checksum.isNullOrBlank() -> "MD5" to item.md5Checksum
        !item.sha1Checksum.isNullOrBlank() -> "SHA-1" to item.sha1Checksum
        !item.quickXorHash.isNullOrBlank() -> "QuickXorHash" to item.quickXorHash
        !tracked?.lastSyncedSha256.isNullOrBlank() -> "SHA-256" to tracked!!.lastSyncedSha256
        else -> null
    }

    val hasTechnicalDetails = (!item.isFolder && item.mimeType.isNotBlank()) ||
        checksumEntry != null ||
        !item.headRevisionId.isNullOrBlank() ||
        !item.eTag.isNullOrBlank() ||
        (!isLocal && item.id.isNotBlank())

    val locationCopyLabel = stringResource(R.string.prop_location)
    val fullPathCopyLabel = stringResource(R.string.prop_full_path)
    val cachePathCopyLabel = stringResource(R.string.prop_local_cache)
    val linkCopyLabel = stringResource(R.string.prop_web_link)
    val idCopyLabel = stringResource(R.string.prop_item_id)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (item.isFolder) {
                    FolderArt(item.name, 42.dp, isVault = item.isVault)
                } else {
                    Paper(item.extension, item.mimeType)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = t.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = typeLabel,
                        style = t.labelMedium,
                        color = c.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. General
                PropertiesSectionCard(title = stringResource(R.string.prop_section_general)) {
                    PropertyRow(
                        label = stringResource(R.string.prop_type),
                        value = typeLabel
                    )
                    PropertyRow(
                        label = stringResource(R.string.prop_storage),
                        value = storageDisplay
                    )
                    PropertyRow(
                        label = stringResource(R.string.prop_location),
                        value = state.locationDisplay,
                        onCopy = { onCopyText(locationCopyLabel, state.fullPathToCopy) }
                    )
                    if (isLocal && !state.localAbsolutePath.isNullOrBlank()) {
                        PropertyRow(
                            label = stringResource(R.string.prop_full_path),
                            value = state.localAbsolutePath,
                            onCopy = { onCopyText(fullPathCopyLabel, state.localAbsolutePath) }
                        )
                    }
                    if (item.isFolder) {
                        val sizeText = when {
                            state.folderStats != null -> {
                                val base = FileUtils.formatBytes(state.folderStats.totalBytes)
                                if (state.folderStats.isPartial) "$base+" else base
                            }
                            state.provider == CloudProviderType.ONEDRIVE && item.sizeBytes > 0L -> {
                                FileUtils.formatBytes(item.sizeBytes)
                            }
                            else -> null
                        }
                        PropertyRow(
                            label = stringResource(R.string.prop_size),
                            value = sizeText ?: if (state.isLoadingFolderStats || state.isLoadingMetadata) {
                                stringResource(R.string.prop_calculating)
                            } else "—",
                            loading = sizeText == null && (state.isLoadingFolderStats || state.isLoadingMetadata)
                        )
                        val contentsText = when {
                            state.folderStats != null -> {
                                val base = stringResource(
                                    R.string.prop_folder_contents_value,
                                    state.folderStats.fileCount,
                                    state.folderStats.folderCount
                                )
                                if (state.folderStats.isPartial) "$base+" else base
                            }
                            item.childCount != null -> stringResource(R.string.prop_items_count, item.childCount)
                            else -> null
                        }
                        PropertyRow(
                            label = stringResource(R.string.prop_contents),
                            value = contentsText ?: if (state.isLoadingFolderStats || state.isLoadingMetadata) {
                                stringResource(R.string.prop_calculating)
                            } else "—",
                            loading = contentsText == null && (state.isLoadingFolderStats || state.isLoadingMetadata)
                        )
                    } else {
                        val sizeDisplay = when {
                            item.isGoogleNativeDoc -> stringResource(R.string.in_cloud)
                            item.sizeBytes > 0L -> {
                                val exactBytes = NumberFormat.getIntegerInstance().format(item.sizeBytes)
                                stringResource(
                                    R.string.prop_size_with_bytes,
                                    FileUtils.formatBytes(item.sizeBytes),
                                    exactBytes
                                )
                            }
                            else -> "0 B"
                        }
                        PropertyRow(
                            label = stringResource(R.string.prop_size),
                            value = sizeDisplay
                        )
                    }
                    if (isLocal && !state.localPermissions.isNullOrBlank()) {
                        PropertyRow(
                            label = stringResource(R.string.prop_permissions),
                            value = formatPermissionsLabel(state.localPermissions)
                        )
                    }
                }

                // 2. Dates & People
                val modifiedText = formatFullTimestamp(item.modifiedTimeMillis)
                val createdText = formatFullTimestamp(item.createdTimeMillis)
                val sharedBy = item.sharedBy?.takeIf { it.isNotBlank() }
                val owner = item.owner?.takeIf { it.isNotBlank() && !it.equals(sharedBy, ignoreCase = true) }
                val modifiedBy = item.lastModifiedBy?.takeIf { it.isNotBlank() }
                val createdBy = item.createdBy?.takeIf {
                    it.isNotBlank() && !it.equals(owner, ignoreCase = true) && !it.equals(sharedBy, ignoreCase = true)
                }
                if (modifiedText.isNotEmpty() || createdText.isNotEmpty() || sharedBy != null ||
                    owner != null || modifiedBy != null || createdBy != null || state.isLoadingMetadata
                ) {
                    PropertiesSectionCard(title = stringResource(R.string.prop_section_dates_people)) {
                        if (modifiedText.isNotEmpty()) {
                            PropertyRow(label = stringResource(R.string.prop_modified), value = modifiedText)
                        }
                        if (createdText.isNotEmpty()) {
                            PropertyRow(label = stringResource(R.string.prop_created), value = createdText)
                        } else if (state.isLoadingMetadata) {
                            PropertyRow(
                                label = stringResource(R.string.prop_created),
                                value = stringResource(R.string.prop_loading),
                                loading = true
                            )
                        }
                        if (sharedBy != null) {
                            PropertyRow(label = stringResource(R.string.prop_shared_by), value = sharedBy)
                        }
                        if (owner != null) {
                            PropertyRow(label = stringResource(R.string.prop_owner), value = owner)
                        }
                        if (modifiedBy != null) {
                            PropertyRow(label = stringResource(R.string.prop_modified_by), value = modifiedBy)
                        }
                        if (createdBy != null) {
                            PropertyRow(label = stringResource(R.string.prop_created_by), value = createdBy)
                        }
                    }
                }

                // 3. Sync & Offline
                if (!isLocal && (!item.isFolder || state.isPinnedFolder)) {
                    PropertiesSectionCard(title = stringResource(R.string.prop_section_sync)) {
                        if (item.isFolder) {
                            PropertyRow(
                                label = stringResource(R.string.pinned_folders),
                                value = stringResource(R.string.pinned)
                            )
                        } else {
                            val syncStatusLabel = when (tracked?.syncStatus) {
                                null -> stringResource(R.string.in_cloud)
                                SyncStatus.SYNCED -> stringResource(R.string.synced)
                                SyncStatus.PENDING_UPLOAD -> stringResource(R.string.pending_sync)
                                SyncStatus.UPLOADING -> stringResource(R.string.uploading)
                                SyncStatus.CONFLICT -> stringResource(R.string.choose_version)
                                SyncStatus.ERROR -> stringResource(R.string.sync_failed)
                            }
                            PropertyRow(label = stringResource(R.string.status), value = syncStatusLabel)
                            if (!item.isGoogleNativeDoc) {
                                PropertyRow(
                                    label = stringResource(R.string.offline),
                                    value = stringResource(
                                        if (tracked?.isPinned == true) R.string.prop_offline_yes
                                        else R.string.prop_offline_no
                                    )
                                )
                            }
                            if (tracked != null) {
                                val lastSynced = formatFullTimestamp(tracked.lastSyncedAt)
                                if (lastSynced.isNotEmpty()) {
                                    PropertyRow(label = stringResource(R.string.prop_last_synced), value = lastSynced)
                                }
                                val lastOpened = formatFullTimestamp(tracked.lastOpenedAt)
                                if (lastOpened.isNotEmpty()) {
                                    PropertyRow(label = stringResource(R.string.last_opened), value = lastOpened)
                                }
                                if (state.localCacheExists) {
                                    PropertyRow(
                                        label = stringResource(R.string.prop_local_cache),
                                        value = "${tracked.localPath} (${FileUtils.formatBytes(state.localCacheSizeBytes)})",
                                        onCopy = { onCopyText(cachePathCopyLabel, tracked.localPath) }
                                    )
                                }
                                if (!tracked.lastError.isNullOrBlank()) {
                                    PropertyRow(
                                        label = stringResource(R.string.prop_last_error),
                                        value = tracked.lastError,
                                        valueColor = c.error
                                    )
                                }
                                if (onOpenVersionHistory != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = stringResource(R.string.version_history),
                                            style = t.bodySmall,
                                            color = c.onSurfaceVariant
                                        )
                                        TextButton(
                                            onClick = { onOpenVersionHistory(tracked) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Icon(Icons.Outlined.History, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(R.string.snapshot_count_label, state.snapshotCount))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Collapsible Technical Details
                if (hasTechnicalDetails) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = c.surfaceVariant.copy(alpha = 0.42f),
                        border = BorderStroke(1.dp, c.outlineVariant.copy(alpha = 0.6f))
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showTechnical = !showTechnical }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.prop_section_technical),
                                    modifier = Modifier.weight(1f),
                                    style = t.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.primary
                                )
                                Icon(
                                    imageVector = if (showTechnical) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    contentDescription = stringResource(
                                        if (showTechnical) R.string.collapse_section else R.string.expand_section
                                    ),
                                    tint = c.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            if (showTechnical) {
                                HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.5f))
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (!item.isFolder && item.mimeType.isNotBlank()) {
                                        PropertyRow(label = stringResource(R.string.prop_mime_type), value = item.mimeType)
                                    }
                                    if (checksumEntry != null) {
                                        PropertyRow(
                                            label = checksumEntry.first,
                                            value = checksumEntry.second,
                                            onCopy = { onCopyText(checksumEntry.first, checksumEntry.second) }
                                        )
                                    }
                                    val revision = item.headRevisionId?.takeIf { it.isNotBlank() }
                                        ?: item.eTag?.takeIf { it.isNotBlank() }
                                    if (revision != null) {
                                        PropertyRow(label = stringResource(R.string.prop_revision), value = revision)
                                    }
                                    if (!isLocal && item.id.isNotBlank()) {
                                        PropertyRow(
                                            label = stringResource(R.string.prop_item_id),
                                            value = item.id,
                                            onCopy = { onCopyText(idCopyLabel, item.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
        dismissButton = if (!item.webViewLink.isNullOrBlank()) {
            {
                TextButton(onClick = { onCopyText(linkCopyLabel, item.webViewLink) }) {
                    Icon(Icons.Outlined.Link, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.prop_copy_link))
                }
            }
        } else null
    )
}

@Composable
private fun PropertiesSectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = c.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(1.dp, c.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = c.primary
            )
            content()
        }
    }
}

@Composable
private fun PropertyRow(
    label: String,
    value: String,
    loading: Boolean = false,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    onCopy: (() -> Unit)? = null
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = label,
            modifier = Modifier.width(108.dp),
            style = t.bodySmall,
            color = c.onSurfaceVariant
        )
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 1.8.dp
                )
            }
            Text(
                text = value,
                modifier = Modifier.weight(1f),
                style = t.bodySmall,
                color = valueColor,
                fontWeight = FontWeight.Medium
            )
            if (onCopy != null) {
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.copy_label, label),
                        modifier = Modifier.size(15.dp),
                        tint = c.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun formatPermissionsLabel(rwx: String): String {
    val parts = buildList {
        if (rwx.getOrNull(0) == 'r') add(stringResource(R.string.prop_perm_read))
        if (rwx.getOrNull(1) == 'w') add(stringResource(R.string.prop_perm_write))
    }
    val readable = parts.joinToString(" · ")
    return if (readable.isNotEmpty()) "$readable ($rwx)" else rwx
}

@Composable
internal fun VersionHistoryDialog(
    state: VersionHistoryState,
    onRestore: (snapshotId: String, openInWps: Boolean) -> Unit,
    onDelete: (snapshotId: String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val tracked = state.tracked

    AlertDialog(
        onDismissRequest = { if (!state.isRestoring) onDismiss() },
        icon = { Icon(Icons.Outlined.History, null, tint = c.primary, modifier = Modifier.size(28.dp)) },
        title = {
            Column {
                Text(stringResource(R.string.version_history))
                Text(
                    text = tracked.fileName,
                    style = t.bodySmall,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.snapshot_hint),
                    style = t.bodySmall,
                    color = c.onSurfaceVariant
                )
                if (state.isRestoring) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (state.snapshots.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = c.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.snapshot_empty),
                            modifier = Modifier.padding(16.dp),
                            style = t.bodySmall,
                            color = c.onSurfaceVariant
                        )
                    }
                } else {
                    state.snapshots.forEachIndexed { index, snap ->
                        SnapshotItemCard(
                            snapshot = snap,
                            isLatest = index == 0,
                            enabled = !state.isRestoring,
                            onRestore = { onRestore(snap.id, false) },
                            onRestoreAndOpen = { onRestore(snap.id, true) },
                            onDelete = { onDelete(snap.id) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !state.isRestoring) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

@Composable
private fun SnapshotItemCard(
    snapshot: LocalVersionSnapshot,
    isLatest: Boolean,
    enabled: Boolean,
    onRestore: () -> Unit,
    onRestoreAndOpen: () -> Unit,
    onDelete: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val reasonLabel = when (snapshot.reason) {
        SnapshotReason.DOWNLOADED -> stringResource(R.string.snapshot_reason_downloaded)
        SnapshotReason.BEFORE_UPLOAD -> stringResource(R.string.snapshot_reason_before_upload)
        SnapshotReason.BEFORE_RESTORE -> stringResource(R.string.snapshot_reason_before_restore)
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = c.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, c.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = reasonLabel,
                            style = t.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = c.primary
                        )
                        if (isLatest) {
                            Text(
                                text = stringResource(R.string.snapshot_latest_badge),
                                style = t.labelSmall,
                                color = c.onSecondaryContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(c.secondaryContainer)
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = "${formatFullTimestamp(snapshot.createdAtMillis)} · ${FileUtils.formatBytes(snapshot.sizeBytes)}",
                        style = t.bodySmall,
                        color = c.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDelete,
                    enabled = enabled,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.delete_permanently),
                        tint = c.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onRestore,
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Outlined.Restore, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.snapshot_restore), style = t.labelMedium)
                }
                OutlinedButton(
                    onClick = onRestoreAndOpen,
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.snapshot_restore_open), style = t.labelMedium)
                }
            }
        }
    }
}

@Composable
internal fun formatFullTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    return remember(millis, locale) { SimpleDateFormat("dd MMM yyyy, HH:mm:ss", locale).format(Date(millis)) }
}

private val cachedTimestampFormat = ThreadLocal<Pair<java.util.Locale, SimpleDateFormat>>()

@Composable
internal fun formatTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    return remember(millis, locale) {
        val existing = cachedTimestampFormat.get()
        val fmt = if (existing != null && existing.first == locale) {
            existing.second
        } else {
            SimpleDateFormat("dd MMM HH:mm", locale).also {
                cachedTimestampFormat.set(locale to it)
            }
        }
        fmt.format(Date(millis))
    }
}

@Composable
internal fun KeyboardShortcutsDialog(
    onDismiss: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Keyboard, null, tint = c.primary) },
        title = { Text(stringResource(R.string.shortcuts_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ShortcutSection(
                    title = stringResource(R.string.shortcuts_section_navigation),
                    rows = listOf(
                        "↑ ↓ ← →" to stringResource(R.string.shortcut_move_focus),
                        "Enter" to stringResource(R.string.shortcut_open_item),
                        "Backspace / Alt+←" to stringResource(R.string.shortcut_parent_folder),
                        stringResource(R.string.shortcut_key_type_letters) to stringResource(R.string.shortcut_type_ahead),
                        "Ctrl+F" to stringResource(R.string.shortcut_focus_search),
                        "Ctrl+R / F5" to stringResource(R.string.shortcut_refresh)
                    )
                )
                HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.6f))
                ShortcutSection(
                    title = stringResource(R.string.shortcuts_section_selection),
                    rows = listOf(
                        "Shift+Space" to stringResource(R.string.shortcut_toggle_select),
                        "Shift+↑ ↓ ← →" to stringResource(R.string.shortcut_extend_select),
                        "Ctrl+A" to stringResource(R.string.shortcut_select_all),
                        "Esc" to stringResource(R.string.shortcut_clear_escape)
                    )
                )
                HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.6f))
                ShortcutSection(
                    title = stringResource(R.string.shortcuts_section_actions),
                    rows = listOf(
                        "Alt+R / F2" to stringResource(R.string.shortcut_rename),
                        "Ctrl+C / X / V" to stringResource(R.string.shortcut_copy_cut_paste),
                        "Del / Ctrl+⌫" to stringResource(R.string.shortcut_delete),
                        "Alt+Enter" to stringResource(R.string.shortcut_properties)
                    )
                )
                HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.6f))
                ShortcutSection(
                    title = stringResource(R.string.shortcuts_section_preview),
                    rows = listOf(
                        "Space" to stringResource(R.string.shortcut_quick_preview),
                        "← / →" to stringResource(R.string.shortcut_preview_prev_next),
                        "Space / Esc" to stringResource(R.string.shortcut_preview_close),
                        "Ctrl+/ / ? / F1" to stringResource(R.string.shortcut_show_help)
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

@Composable
private fun ShortcutSection(
    title: String,
    rows: List<Pair<String, String>>
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = t.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = c.primary
        )
        rows.forEach { (keys, desc) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = c.surfaceVariant,
                    border = BorderStroke(1.dp, c.outlineVariant.copy(alpha = 0.8f))
                ) {
                    Text(
                        text = keys,
                        style = t.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = c.onSurface,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = desc,
                    style = t.bodySmall,
                    color = c.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
