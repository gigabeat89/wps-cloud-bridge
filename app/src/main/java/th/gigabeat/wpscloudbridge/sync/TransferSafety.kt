package th.gigabeat.wpscloudbridge.sync

import java.io.File
import java.io.IOException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileDao
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.cloud.CloudProvider
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.util.FileUtils

internal fun CloudItem.sameTransferVersion(current: CloudItem): Boolean {
    val hasVersion = !eTag.isNullOrBlank() || !headRevisionId.isNullOrBlank() ||
        !md5Checksum.isNullOrBlank() || modifiedTimeMillis > 0L
    return hasVersion && id == current.id && !current.isTrashed &&
        eTag == current.eTag && headRevisionId == current.headRevisionId &&
        md5Checksum == current.md5Checksum && modifiedTimeMillis == current.modifiedTimeMillis &&
        sizeBytes == current.sizeBytes && name == current.name && parentId == current.parentId
}

internal suspend fun CloudProvider.trashUnchangedSource(accountId: String, before: CloudItem) {
    val current = getMetadata(accountId, before.id)
    if (!before.sameTransferVersion(current)) throw IOException("Source changed: ${before.name}")
    coroutineContext.ensureActive()
    moveToTrashIfUnchanged(accountId, before.id, before.eTag)
}

internal fun TrackedFileEntity.hasLocalEdits(): Boolean {
    if (isActiveSyncState) return true
    val file = File(localPath)
    return file.isFile && (lastSyncedSha256.isBlank() || FileUtils.sha256(file) != lastSyncedSha256)
}

internal suspend fun TrackedFileDao.requireCleanTransfer(
    provider: CloudProvider, accountId: String, item: CloudItem
) {
    fun blocked(name: String): Nothing = throw IOException("Pending sync: $name")
    if (!item.isFolder) {
        val tracked = if (provider.type.isCloud) getByKey(TrackedFileEntity.keyOf(accountId, item.id))
            else getByLocalPath(item.id)
        if (tracked?.hasLocalEdits() == true) blocked(item.name)
        return
    }

    if (!provider.type.isCloud) {
        val prefix = item.id.trimEnd('/') + "/"
        getAll().firstOrNull { it.localPath.startsWith(prefix) && it.hasLocalEdits() }?.let { blocked(it.fileName) }
        return
    }
    // Follow only parents of tracked files. Avoid scanning the entire remote folder.
    val visited = mutableSetOf<String>()
    for (tracked in getByAccount(accountId)) {
        if (!tracked.isActiveSyncState && tracked.parentRemoteId != item.id) continue
        if (!tracked.hasLocalEdits()) continue
        var parent = tracked.parentRemoteId
        while (parent != null && visited.add(parent)) {
            if (parent == item.id) blocked(tracked.fileName)
            parent = provider.getMetadata(accountId, parent).parentId
        }
    }
}
