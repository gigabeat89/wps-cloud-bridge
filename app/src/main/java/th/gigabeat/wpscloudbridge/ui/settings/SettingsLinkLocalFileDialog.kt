package th.gigabeat.wpscloudbridge.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.AccountLabels
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator.LinkDuplicateResolution
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator.LinkLocalOutcome
import java.io.File

@Composable
internal fun SettingsFileOpenInWpsDialog(
    fileName: String,
    onDismiss: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
        icon = {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = c.error,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                stringResource(R.string.link_file_open_dialog_title),
                style = t.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = c.errorContainer.copy(alpha = 0.25f),
                border = BorderStroke(1.5.dp, c.error)
            ) {
                Text(
                    stringResource(R.string.link_file_open_dialog_message, fileName),
                    modifier = Modifier.padding(12.dp),
                    style = t.bodyMedium,
                    color = c.onSurface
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
internal fun SettingsLinkLocalFileDialog(
    file: File,
    cloudAccounts: List<AccountEntity>,
    resolvedLabels: Map<String, String>,
    onListFolders: (AccountEntity, String?, (Result<List<CloudItem>>) -> Unit) -> Unit,
    onLinkLocalFile: (
        File,
        AccountEntity,
        String?,
        String,
        Boolean,
        LinkDuplicateResolution,
        (LinkLocalOutcome) -> Unit
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    if (cloudAccounts.isEmpty()) {
        onDismiss()
        return
    }

    var selectedAccount by remember(file.absolutePath) { mutableStateOf(cloudAccounts.first()) }
    val rootLabel = stringResource(R.string.link_root_folder)
    var folderStack by remember(selectedAccount.id) {
        mutableStateOf<List<Pair<String?, String>>>(listOf(null to rootLabel))
    }
    var folders by remember { mutableStateOf<List<CloudItem>>(emptyList()) }
    var isLoadingFolders by remember { mutableStateOf(true) }
    var folderError by remember { mutableStateOf<String?>(null) }
    var openAndDeleteLocal by remember(file.absolutePath) { mutableStateOf(true) }
    var isUploading by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var duplicatePrompt by remember { mutableStateOf<LinkLocalOutcome.DuplicateFound?>(null) }

    val currentFolderId = folderStack.lastOrNull()?.first
    val currentPathDisplay = remember(folderStack) {
        val segments = folderStack.drop(1).map { it.second }
        if (segments.isEmpty()) "/" else "/${segments.joinToString("/")}"
    }

    LaunchedEffect(selectedAccount.id, currentFolderId) {
        isLoadingFolders = true
        folderError = null
        folders = emptyList()
        onListFolders(selectedAccount, currentFolderId) { result ->
            isLoadingFolders = false
            result.onSuccess { list ->
                folders = list
            }.onFailure { err ->
                folderError = err.message ?: "Error"
            }
        }
    }

    fun submitLink(resolution: LinkDuplicateResolution) {
        if (isUploading) return
        isUploading = true
        uploadError = null
        onLinkLocalFile(
            file,
            selectedAccount,
            currentFolderId,
            currentPathDisplay,
            openAndDeleteLocal,
            resolution
        ) { outcome ->
            isUploading = false
            when (outcome) {
                is LinkLocalOutcome.Success -> onDismiss()
                is LinkLocalOutcome.DuplicateFound -> duplicatePrompt = outcome
                is LinkLocalOutcome.Error -> uploadError = outcome.message
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isUploading) onDismiss() },
        title = {
            Column {
                Text(stringResource(R.string.link_dialog_title), style = t.titleMedium, fontWeight = FontWeight.Bold)
                Text(file.name, style = t.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(stringResource(R.string.link_choose_account), style = t.labelMedium, color = c.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    cloudAccounts.forEach { acc ->
                        val label = resolvedLabels[acc.id] ?: AccountLabels.resolveFor(acc, cloudAccounts)
                        FilterChip(
                            selected = acc.id == selectedAccount.id,
                            onClick = {
                                if (!isUploading && acc.id != selectedAccount.id) {
                                    selectedAccount = acc
                                }
                            },
                            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.link_choose_folder),
                        style = t.labelMedium,
                        color = c.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (folderStack.size > 1) {
                        TextButton(
                            enabled = !isUploading,
                            onClick = { folderStack = folderStack.dropLast(1) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.link_folder_back))
                        }
                    }
                }

                Text(
                    "${resolvedLabels[selectedAccount.id] ?: selectedAccount.provider.displayName}$currentPathDisplay",
                    style = t.bodySmall,
                    color = c.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 210.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = c.surfaceVariant.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, c.outlineVariant)
                ) {
                    when {
                        isLoadingFolders -> {
                            Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text(stringResource(R.string.link_loading_folders), style = t.bodySmall)
                                }
                            }
                        }
                        folderError != null -> {
                            Text(
                                stringResource(R.string.link_folders_error, folderError.orEmpty()),
                                modifier = Modifier.padding(12.dp),
                                style = t.bodySmall,
                                color = c.error
                            )
                        }
                        folders.isEmpty() -> {
                            Text(
                                stringResource(R.string.link_no_subfolders),
                                modifier = Modifier.padding(12.dp),
                                style = t.bodySmall,
                                color = c.onSurfaceVariant
                            )
                        }
                        else -> {
                            Column(
                                modifier = Modifier
                                    .verticalScroll(rememberScrollState())
                                    .padding(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                folders.forEach { folder ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable(enabled = !isUploading) {
                                                folderStack = folderStack + (folder.id to folder.name)
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(Icons.Outlined.Folder, null, tint = c.primary, modifier = Modifier.size(18.dp))
                                        Text(
                                            folder.name,
                                            style = t.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !isUploading) { openAndDeleteLocal = !openAndDeleteLocal }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = openAndDeleteLocal,
                        onCheckedChange = { if (!isUploading) openAndDeleteLocal = it }
                    )
                    Text(
                        stringResource(R.string.link_open_and_delete_local),
                        style = t.bodySmall,
                        color = c.onSurface
                    )
                }

                if (uploadError != null) {
                    Text(uploadError.orEmpty(), style = t.bodySmall, color = c.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isUploading,
                onClick = { submitLink(LinkDuplicateResolution.ASK) }
            ) {
                if (isUploading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = c.onPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.linking_progress))
                } else {
                    Text(stringResource(R.string.link_here))
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !isUploading, onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )

    duplicatePrompt?.let { dup ->
        AlertDialog(
            onDismissRequest = { duplicatePrompt = null },
            title = { Text(stringResource(R.string.link_duplicate_title)) },
            text = {
                Text(stringResource(R.string.link_duplicate_message, file.name, dup.suggestedUniqueName))
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        duplicatePrompt = null
                        submitLink(LinkDuplicateResolution.KEEP_BOTH)
                    }) {
                        Text(stringResource(R.string.link_duplicate_keep_both, dup.suggestedUniqueName))
                    }
                    Button(
                        onClick = {
                            duplicatePrompt = null
                            submitLink(LinkDuplicateResolution.OVERWRITE)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = c.error)
                    ) {
                        Text(stringResource(R.string.link_duplicate_overwrite))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { duplicatePrompt = null }) {
                    Text(stringResource(R.string.link_duplicate_cancel))
                }
            }
        )
    }
}
