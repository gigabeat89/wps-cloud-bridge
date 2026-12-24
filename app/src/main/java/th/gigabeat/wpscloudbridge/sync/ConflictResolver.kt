package th.gigabeat.wpscloudbridge.sync

import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.SyncAction
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogDao
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileDao
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.cloud.CloudProvider
import th.gigabeat.wpscloudbridge.domain.model.ConflictResolutionChoice
import th.gigabeat.wpscloudbridge.domain.model.UploadResult
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File

fun interface SyncMessages {
    fun get(@androidx.annotation.StringRes id: Int, vararg args: Any): String
}

class ConflictResolver(
    private val trackedFileDao: TrackedFileDao,
    private val syncLogDao: SyncLogDao,
    private val cacheManager: CacheManager,
    private val messages: SyncMessages,
    private val providerFor: (TrackedFileEntity) -> CloudProvider
) {
    sealed class ResolutionOutcome {
        data class ResolvedAsSafeCopy(val newTrackedFile: TrackedFileEntity) : ResolutionOutcome()
        data class OverwrittenCloud(val updated: TrackedFileEntity) : ResolutionOutcome()
        data class DownloadedRemote(val updated: TrackedFileEntity) : ResolutionOutcome()
        data class StillConflicting(val message: String) : ResolutionOutcome()
        data class Failed(val message: String, val cause: Throwable? = null) : ResolutionOutcome()
    }

    suspend fun resolve(
        entity: TrackedFileEntity,
        choice: ConflictResolutionChoice,
        nowMillis: Long = System.currentTimeMillis()
    ): ResolutionOutcome {
        val provider = providerFor(entity)
        val localFile = File(entity.localPath)
        return when (choice) {
            ConflictResolutionChoice.SAFE_COPY -> resolveSafeCopy(provider, entity, localFile, nowMillis)
            ConflictResolutionChoice.OVERWRITE_CLOUD -> resolveOverwrite(provider, entity, localFile, nowMillis)
            ConflictResolutionChoice.DOWNLOAD_REMOTE -> resolveDownloadRemote(provider, entity, localFile, nowMillis)
        }
    }

    private suspend fun resolveSafeCopy(
        provider: CloudProvider,
        entity: TrackedFileEntity,
        localFile: File,
        nowMillis: Long
    ): ResolutionOutcome {
        if (!localFile.exists()) {
            return ResolutionOutcome.Failed(messages.get(R.string.no_file_to_copy))
        }
        return try {
            val copyName = FileUtils.buildSafeCopyName(entity.fileName, nowMillis)
            val created = provider.uploadNewFile(
                accountId = entity.accountId,
                parentFolderId = entity.parentRemoteId,
                fileName = copyName,
                mimeType = entity.mimeType,
                sourceFile = localFile
            )
            val newLocalFile = cacheManager.localFileFor(entity.accountId, created.id, created.name)
            newLocalFile.parentFile?.mkdirs()
            localFile.copyTo(newLocalFile, overwrite = true)
            val newHash = FileUtils.sha256(newLocalFile)

            val newEntity = TrackedFileEntity(
                localKey = TrackedFileEntity.keyOf(entity.accountId, created.id),
                accountId = entity.accountId,
                provider = entity.provider,
                remoteFileId = created.id,
                parentRemoteId = created.parentId ?: entity.parentRemoteId,
                remotePathDisplay = created.pathDisplay.ifBlank { entity.remotePathDisplay },
                fileName = created.name,
                mimeType = created.mimeType,
                localPath = newLocalFile.absolutePath,
                remoteEtag = created.eTag,
                remoteRevisionId = created.headRevisionId,
                remoteMd5 = created.md5Checksum,
                remoteModifiedAt = created.modifiedTimeMillis,
                lastSyncedSha256 = newHash,
                fileSizeBytes = newLocalFile.length(),
                syncStatus = SyncStatus.SYNCED,
                lastError = null,
                isPinned = entity.isPinned,
                lastOpenedAt = nowMillis,
                lastSyncedAt = nowMillis
            )
            trackedFileDao.upsert(newEntity)

            // Mark original conflicted entry as resolved and remove stale local copy so reopening fetches latest cloud version
            if (localFile.absolutePath != newLocalFile.absolutePath && localFile.exists()) {
                localFile.delete()
            }
            trackedFileDao.updateStatus(entity.localKey, SyncStatus.SYNCED, null)
            syncLogDao.insert(
                SyncLogEntity(
                    accountId = entity.accountId,
                    remoteFileId = created.id,
                    fileName = created.name,
                    action = SyncAction.CONFLICT,
                    message = messages.get(R.string.copy_saved, entity.fileName),
                    timestamp = nowMillis,
                    success = true
                )
            )
            ResolutionOutcome.ResolvedAsSafeCopy(newEntity)
        } catch (e: Exception) {
            ResolutionOutcome.Failed(messages.get(R.string.copy_failed, e.message.orEmpty()), e)
        }
    }

    private suspend fun resolveOverwrite(
        provider: CloudProvider,
        entity: TrackedFileEntity,
        localFile: File,
        nowMillis: Long
    ): ResolutionOutcome {
        if (!localFile.exists()) {
            return ResolutionOutcome.Failed(messages.get(R.string.no_file_to_replace))
        }
        return when (val result = provider.uploadUpdate(entity.accountId, entity, localFile, forceOverwrite = true)) {
            is UploadResult.Success -> {
                val updated = entity.copy(
                    remoteEtag = result.updatedItem.eTag,
                    remoteRevisionId = result.updatedItem.headRevisionId,
                    remoteMd5 = result.updatedItem.md5Checksum,
                    remoteModifiedAt = result.updatedItem.modifiedTimeMillis,
                    lastSyncedSha256 = FileUtils.sha256(localFile),
                    fileSizeBytes = localFile.length(),
                    syncStatus = SyncStatus.SYNCED,
                    lastError = null,
                    lastSyncedAt = nowMillis
                )
                trackedFileDao.upsert(updated)
                syncLogDao.insert(
                    SyncLogEntity(
                        accountId = entity.accountId,
                        remoteFileId = entity.remoteFileId,
                        fileName = entity.fileName,
                        action = SyncAction.UPLOAD,
                        message = messages.get(R.string.remote_replaced),
                        timestamp = nowMillis,
                        success = true
                    )
                )
                ResolutionOutcome.OverwrittenCloud(updated)
            }
            is UploadResult.Conflict -> ResolutionOutcome.StillConflicting(
                messages.get(
                    if (result.isLocked) R.string.remote_locked_overwrite_hint else R.string.remote_still_changing
                )
            )
            is UploadResult.RetryableError -> ResolutionOutcome.Failed(result.message, result.cause)
        }
    }

    private suspend fun resolveDownloadRemote(
        provider: CloudProvider,
        entity: TrackedFileEntity,
        localFile: File,
        nowMillis: Long
    ): ResolutionOutcome {
        return try {
            localFile.parentFile?.mkdirs()
            val tmpFile = File(localFile.parentFile, ".dl_${System.currentTimeMillis()}_${localFile.name}")
            val meta = provider.downloadFile(entity.accountId, entity.remoteFileId, tmpFile)
            if (localFile.exists()) localFile.delete()
            tmpFile.renameTo(localFile)
            val hash = FileUtils.sha256(localFile)
            val updated = entity.copy(
                remoteEtag = meta.eTag,
                remoteRevisionId = meta.headRevisionId,
                remoteMd5 = meta.md5Checksum,
                remoteModifiedAt = meta.modifiedTimeMillis,
                lastSyncedSha256 = hash,
                fileSizeBytes = localFile.length(),
                syncStatus = SyncStatus.SYNCED,
                lastError = null,
                lastOpenedAt = nowMillis,
                lastSyncedAt = nowMillis
            )
            trackedFileDao.upsert(updated)
            syncLogDao.insert(
                SyncLogEntity(
                    accountId = entity.accountId,
                    remoteFileId = entity.remoteFileId,
                    fileName = entity.fileName,
                    action = SyncAction.DOWNLOAD,
                    message = messages.get(R.string.local_replaced),
                    timestamp = nowMillis,
                    success = true
                )
            )
            ResolutionOutcome.DownloadedRemote(updated)
        } catch (e: Exception) {
            ResolutionOutcome.Failed(messages.get(R.string.remote_download_error, e.message.orEmpty()), e)
        }
    }
}
