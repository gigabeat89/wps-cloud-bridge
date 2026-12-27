package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils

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
