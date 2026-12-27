package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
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
