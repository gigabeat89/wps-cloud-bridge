package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.SourcePathFormatter

@Stable
internal class FileActions(
    val open: (CloudItem) -> Unit,
    val openTracked: (TrackedFileEntity) -> Unit,
    val openWith: (CloudItem) -> Unit,
    val openTrackedWith: (TrackedFileEntity) -> Unit,
    val preview: (BrowserEntry) -> Unit,
    val versionHistory: (TrackedFileEntity) -> Unit,
    val export: (CloudItem) -> Unit,
    val pin: (CloudItem) -> Unit,
    val pinFolder: (CloudItem) -> Unit,
    val pinTracked: (TrackedFileEntity) -> Unit,
    val openSourceFolder: (TrackedFileEntity) -> Unit,
    val sync: (TrackedFileEntity) -> Unit,
    val conflict: (TrackedFileEntity) -> Unit,
    val clearCache: (TrackedFileEntity) -> Unit,
    val share: (CloudItem) -> Unit,
    val copyPath: (BrowserEntry) -> Unit,
    val rename: (CloudItem) -> Unit,
    val cut: (CloudItem) -> Unit,
    val copy: (CloudItem) -> Unit,
    val trash: (CloudItem) -> Unit,
    val restoreTrash: (CloudItem) -> Unit,
    val deletePermanently: (CloudItem) -> Unit,
    val openExternalUrl: (String) -> Unit,
    val properties: (BrowserEntry) -> Unit,
    val toggleSelect: (CloudItem) -> Unit,
    val modifierSelect: (CloudItem, Boolean, Boolean) -> Unit
)

@Immutable
internal data class BrowserEntry(
    val item: CloudItem,
    val tracked: TrackedFileEntity?,
    val shortcut: Boolean = false,
    val pinned: Boolean = false
) {
    val key get() = when {
        shortcut -> tracked!!.localKey
        else -> item.selectionKey
    }
    val isPinned get() = pinned || tracked?.isPinned == true
}

internal fun BrowserUiState.browserEntries(): List<BrowserEntry> {
    if (sidebarFilter == SidebarFilter.CLOUD_FILES) {
        val pinnedIds = pinnedFolders.mapTo(mutableSetOf()) { it.accountId to it.folderId }
        val trackedByAccountAndId = if (searchResults) {
            trackedFiles.associateBy { "${it.accountId}|${it.remoteFileId}" }
        } else null
        return filteredItems.map { item ->
            val tracked = if (trackedByAccountAndId != null && item.accountId != null) {
                trackedByAccountAndId["${item.accountId}|${item.id}"]
            } else {
                trackedByRemoteId[item.id]
            }
            BrowserEntry(item, tracked, pinned = item.isFolder && ((item.accountId ?: selectedAccountId) to item.id) in pinnedIds)
        }
    }
    val files = when (sidebarFilter) {
        SidebarFilter.PINNED_OFFLINE -> trackedFiles.filter { it.isPinned }
        SidebarFilter.PENDING_SYNC -> trackedFiles.filter { it.syncStatus != SyncStatus.SYNCED }
        else -> trackedFiles
    }
    val accountsById = accounts.associateBy { it.id }
    val resolvedAccountLabels = AccountLabels.resolveAll(accounts)
    val query = searchQuery.trim()
    return files
        .map {
            BrowserEntry(
                CloudItem(
                    id = it.remoteFileId,
                    name = it.fileName,
                    mimeType = it.mimeType,
                    isFolder = false,
                    sizeBytes = it.fileSizeBytes,
                    modifiedTimeMillis = if (sidebarFilter == SidebarFilter.RECENT_OPENED) it.recentActivityAt else it.lastOpenedAt,
                    parentId = it.parentRemoteId,
                    pathDisplay = it.remotePathDisplay
                ),
                it,
                true
            )
        }
        .filter { entry ->
            val item = entry.item
            if (!typeFilter.matches(item)) return@filter false
            if (query.isEmpty()) return@filter true
            val tracked = entry.tracked ?: return@filter false
            val folderPath = SourcePathFormatter.normalizeFolderPath(tracked.remotePathDisplay, tracked.fileName)
            val accountEmail = accountsById[tracked.accountId]?.email.orEmpty()
            val customLabel = resolvedAccountLabels[tracked.accountId].orEmpty()
            tracked.fileName.contains(query, ignoreCase = true) ||
                folderPath.contains(query, ignoreCase = true) ||
                customLabel.contains(query, ignoreCase = true) ||
                tracked.provider.displayName.contains(query, ignoreCase = true) ||
                accountEmail.contains(query, ignoreCase = true)
        }
        .let { list ->
            if (sidebarFilter == SidebarFilter.RECENT_OPENED) {
                list.sortedWith(
                    compareByDescending<BrowserEntry> { it.tracked?.isActiveSyncState == true }
                        .thenByDescending { it.tracked?.recentActivityAt ?: it.item.modifiedTimeMillis }
                        .thenBy { it.item.name.lowercase() }
                )
            } else {
                list.sortedWith(compareBy(order.comparator()) { it.item })
            }
        }
}
