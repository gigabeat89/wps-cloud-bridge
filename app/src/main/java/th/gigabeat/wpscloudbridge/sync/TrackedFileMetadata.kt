package th.gigabeat.wpscloudbridge.sync

import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.util.SourcePathFormatter

internal fun resolveSourcePathDisplay(
    explicitPath: String,
    itemPath: String,
    existingPath: String,
    fileName: String
): String {
    val explicit = SourcePathFormatter.normalizeFolderPath(explicitPath, fileName)
    if (explicit.isNotEmpty()) return explicit
    val fromItem = SourcePathFormatter.normalizeFolderPath(itemPath, fileName)
    if (fromItem.isNotEmpty()) return fromItem
    return SourcePathFormatter.normalizeFolderPath(existingPath, fileName)
}

internal fun isRemoteUnchanged(existing: TrackedFileEntity, remote: CloudItem): Boolean {
    return when {
        existing.remoteEtag != null && remote.eTag != null -> existing.remoteEtag == remote.eTag
        existing.remoteRevisionId != null && remote.headRevisionId != null -> existing.remoteRevisionId == remote.headRevisionId
        existing.remoteMd5 != null && remote.md5Checksum != null -> existing.remoteMd5 == remote.md5Checksum
        existing.remoteModifiedAt > 0L && remote.modifiedTimeMillis > 0L -> existing.remoteModifiedAt == remote.modifiedTimeMillis
        else -> false
    }
}
