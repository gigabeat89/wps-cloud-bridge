package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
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
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.sync.LocalVersionSnapshot
import th.gigabeat.wpscloudbridge.sync.SnapshotReason
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils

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
