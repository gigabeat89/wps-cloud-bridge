package th.gigabeat.wpscloudbridge.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.appString
import th.gigabeat.wpscloudbridge.data.local.SettingsRepository
import th.gigabeat.wpscloudbridge.data.local.db.AccountDao
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncAction
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogDao
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileDao
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.cloud.CloudProvider
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.ConflictResolutionChoice
import th.gigabeat.wpscloudbridge.domain.model.NewDocumentType
import th.gigabeat.wpscloudbridge.domain.model.UploadResult
import th.gigabeat.wpscloudbridge.util.FileUtils
import th.gigabeat.wpscloudbridge.wps.TemplateProvider
import th.gigabeat.wpscloudbridge.wps.WpsLauncher
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SyncCoordinator(
    private val context: Context,
    private val accountDao: AccountDao,
    private val trackedFileDao: TrackedFileDao,
    private val syncLogDao: SyncLogDao,
    private val cacheManager: CacheManager,
    private val templateProvider: TemplateProvider,
    private val wpsLauncher: WpsLauncher,
    private val settingsRepository: SettingsRepository,
    private val providerByType: (CloudProviderType) -> CloudProvider
) {
    sealed class OpenOutcome {
        data class OpenedInWps(val trackedFile: TrackedFileEntity, val mode: String) : OpenOutcome()
        data class OpenedGoogleDoc(val item: CloudItem) : OpenOutcome()
        data class NeedsConflictResolution(val trackedFile: TrackedFileEntity, val remoteItem: CloudItem) : OpenOutcome()
        data class Error(val message: String, val cause: Throwable? = null) : OpenOutcome()
    }

    enum class UploadOutcome {
        Uploaded,
        SkippedUnchanged,
        ConflictDetected,
        RetryLater,
        Failed,
        NotFound
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeUploads = AtomicInteger(0)
    private val fileUploadMutex = Mutex()

    @Volatile
    private var currentDebounceMs: Long = 2500L

    private val _activeTrackedFileKey = MutableStateFlow<String?>(null)
    val activeTrackedFileKey: StateFlow<String?> = _activeTrackedFileKey.asStateFlow()

    val trackedFilesFlow: Flow<List<TrackedFileEntity>> = trackedFileDao.observeAll()
    val attentionFilesFlow: Flow<List<TrackedFileEntity>> = trackedFileDao.observeAttentionNeeded()
    val recentLogsFlow: Flow<List<SyncLogEntity>> = syncLogDao.observeRecent(100)

    private val conflictResolver = ConflictResolver(
        trackedFileDao = trackedFileDao,
        syncLogDao = syncLogDao,
        cacheManager = cacheManager,
        messages = SyncMessages { id, args -> context.appString(id, *args) },
        providerFor = { providerByType(it.provider) }
    )

    private val eventProcessor = DebouncedFileEventProcessor(
        scope = scope,
        debounceMillisProvider = { currentDebounceMs },
        onFileStable = { file -> handleLocalFileSaved(file) }
    )

    private val fileObserver = RecursiveFileObserver(
        rootDir = cacheManager.ensureCacheRootExists(),
        processor = eventProcessor
    )

    init {
        scope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                currentDebounceMs = settings.debounceMillis
            }
        }
    }

    fun ensureWatcherRunning() {
        cacheManager.ensureCacheRootExists()
        fileObserver.start()
    }

    fun stopWatcher() {
        fileObserver.stop()
    }

    suspend fun runScheduledCleanup() {
        val settings = settingsRepository.settingsFlow.first()
        cacheManager.runLruCleanup(
            maxAgeDays = settings.cacheMaxAgeDays,
            maxSizeBytes = settings.cacheMaxSizeMb.toLong() * 1024L * 1024L
        )
    }

    suspend fun openCloudFile(accountId: String, item: CloudItem): OpenOutcome {
        if (item.isGoogleNativeDoc) {
            return when (val res = wpsLauncher.openGoogleNativeDoc(item)) {
                is WpsLauncher.LaunchResult.Success -> OpenOutcome.OpenedGoogleDoc(item)
                is WpsLauncher.LaunchResult.Failure -> OpenOutcome.Error(res.message, res.cause)
            }
        }

        val account = accountDao.getById(accountId)
            ?: return OpenOutcome.Error(context.appString(R.string.missing_account))
        val provider = providerByType(account.provider)
        val localKey = TrackedFileEntity.keyOf(accountId, item.id)
        val existing = trackedFileDao.getByKey(localKey)
        val localFile = cacheManager.localFileFor(accountId, item.id, item.name)

        // Check if local cached file has pending edits or conflict
        if (existing != null && localFile.exists()) {
            val localHash = FileUtils.sha256(localFile)
            val localDirty = existing.lastSyncedSha256.isNotBlank() && localHash != existing.lastSyncedSha256
            if (existing.syncStatus == SyncStatus.CONFLICT) {
                val remoteMeta = runCatching { provider.getMetadata(accountId, item.id) }.getOrDefault(item)
                return OpenOutcome.NeedsConflictResolution(existing, remoteMeta)
            }
            val remoteSame = isRemoteUnchanged(existing, item)
            if (remoteSame || localDirty) {
                if (localDirty && !remoteSame) {
                    trackedFileDao.updateStatus(localKey, SyncStatus.CONFLICT, context.appString(R.string.both_changed))
                    return OpenOutcome.NeedsConflictResolution(
                        existing.copy(syncStatus = SyncStatus.CONFLICT),
                        item
                    )
                }
                return launchAndTrack(existing.copy(lastOpenedAt = System.currentTimeMillis()), localFile)
            }
        }

        // Download fresh copy
        return try {
            localFile.parentFile?.mkdirs()
            val meta = provider.downloadFile(accountId, item.id, localFile)
            val hash = FileUtils.sha256(localFile)
            val now = System.currentTimeMillis()
            val tracked = TrackedFileEntity(
                localKey = localKey,
                accountId = accountId,
                provider = account.provider,
                remoteFileId = meta.id,
                parentRemoteId = meta.parentId ?: item.parentId,
                remotePathDisplay = meta.pathDisplay.ifBlank { item.pathDisplay },
                fileName = meta.name,
                mimeType = meta.mimeType.ifBlank { FileUtils.mimeTypeForFileName(meta.name) },
                localPath = localFile.absolutePath,
                remoteEtag = meta.eTag,
                remoteRevisionId = meta.headRevisionId,
                remoteMd5 = meta.md5Checksum,
                remoteModifiedAt = meta.modifiedTimeMillis,
                lastSyncedSha256 = hash,
                fileSizeBytes = localFile.length(),
                syncStatus = SyncStatus.SYNCED,
                lastError = null,
                isPinned = existing?.isPinned ?: false,
                lastOpenedAt = now,
                lastSyncedAt = now
            )
            trackedFileDao.upsert(tracked)
            logAction(accountId, meta.id, meta.name, SyncAction.DOWNLOAD, context.appString(R.string.downloaded), true)
            launchAndTrack(tracked, localFile)
        } catch (e: Exception) {
            logAction(accountId, item.id, item.name, SyncAction.ERROR, context.appString(R.string.download_failed, e.message.orEmpty()), false)
            OpenOutcome.Error(context.appString(R.string.download_file_error, e.message.orEmpty()), e)
        }
    }

    suspend fun exportGoogleDocAndOpenInWps(accountId: String, item: CloudItem): OpenOutcome {
        val target = item.exportTarget
            ?: return OpenOutcome.Error(context.appString(R.string.no_office_export))
        val account = accountDao.getById(accountId)
            ?: return OpenOutcome.Error(context.appString(R.string.missing_google_account))
        val provider = providerByType(account.provider)

        return try {
            val exportName = "${FileUtils.sanitizeFileName(item.name)}.${target.extension}"
            val tempDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val tempExport = File(tempDir, exportName)
            provider.exportGoogleDocToOffice(accountId, item.id, target.mimeType, tempExport)

            val created = provider.uploadNewFile(
                accountId = accountId,
                parentFolderId = item.parentId,
                fileName = exportName,
                mimeType = target.mimeType,
                sourceFile = tempExport
            )

            val localFile = cacheManager.localFileFor(accountId, created.id, created.name)
            localFile.parentFile?.mkdirs()
            tempExport.copyTo(localFile, overwrite = true)
            tempExport.delete()

            val hash = FileUtils.sha256(localFile)
            val now = System.currentTimeMillis()
            val tracked = TrackedFileEntity(
                localKey = TrackedFileEntity.keyOf(accountId, created.id),
                accountId = accountId,
                provider = account.provider,
                remoteFileId = created.id,
                parentRemoteId = created.parentId ?: item.parentId,
                remotePathDisplay = created.pathDisplay.ifBlank { item.pathDisplay },
                fileName = created.name,
                mimeType = target.mimeType,
                localPath = localFile.absolutePath,
                remoteEtag = created.eTag,
                remoteRevisionId = created.headRevisionId,
                remoteMd5 = created.md5Checksum,
                remoteModifiedAt = created.modifiedTimeMillis,
                lastSyncedSha256 = hash,
                fileSizeBytes = localFile.length(),
                syncStatus = SyncStatus.SYNCED,
                lastOpenedAt = now,
                lastSyncedAt = now
            )
            trackedFileDao.upsert(tracked)
            logAction(accountId, created.id, created.name, SyncAction.EXPORT, context.appString(R.string.exported, item.name), true)
            launchAndTrack(tracked, localFile)
        } catch (e: Exception) {
            logAction(accountId, item.id, item.name, SyncAction.ERROR, context.appString(R.string.export_error, e.message.orEmpty()), false)
            OpenOutcome.Error(context.appString(R.string.office_export_error, e.message.orEmpty()), e)
        }
    }

    suspend fun createNewCloudFile(
        accountId: String,
        parentFolderId: String?,
        docType: NewDocumentType,
        rawName: String
    ): OpenOutcome {
        val account = accountDao.getById(accountId)
            ?: return OpenOutcome.Error(context.appString(R.string.missing_account))
        val provider = providerByType(account.provider)
        val cleanBase = FileUtils.sanitizeFileName(rawName.trim())
        val finalName = if (cleanBase.endsWith(".${docType.extension}", ignoreCase = true)) {
            cleanBase
        } else {
            "$cleanBase.${docType.extension}"
        }

        return try {
            val tempFile = File(File(context.cacheDir, "new_docs").apply { mkdirs() }, finalName)
            templateProvider.copyTemplateTo(docType, tempFile)
            val created = provider.uploadNewFile(
                accountId = accountId,
                parentFolderId = parentFolderId,
                fileName = finalName,
                mimeType = docType.mimeType,
                sourceFile = tempFile
            )
            val localFile = cacheManager.localFileFor(accountId, created.id, created.name)
            localFile.parentFile?.mkdirs()
            tempFile.copyTo(localFile, overwrite = true)
            tempFile.delete()

            val hash = FileUtils.sha256(localFile)
            val now = System.currentTimeMillis()
            val tracked = TrackedFileEntity(
                localKey = TrackedFileEntity.keyOf(accountId, created.id),
                accountId = accountId,
                provider = account.provider,
                remoteFileId = created.id,
                parentRemoteId = created.parentId ?: parentFolderId,
                remotePathDisplay = created.pathDisplay,
                fileName = created.name,
                mimeType = docType.mimeType,
                localPath = localFile.absolutePath,
                remoteEtag = created.eTag,
                remoteRevisionId = created.headRevisionId,
                remoteMd5 = created.md5Checksum,
                remoteModifiedAt = created.modifiedTimeMillis,
                lastSyncedSha256 = hash,
                fileSizeBytes = localFile.length(),
                syncStatus = SyncStatus.SYNCED,
                lastOpenedAt = now,
                lastSyncedAt = now
            )
            trackedFileDao.upsert(tracked)
            logAction(accountId, created.id, created.name, SyncAction.CREATE, context.appString(R.string.created_cloud), true)
            launchAndTrack(tracked, localFile)
        } catch (e: Exception) {
            logAction(accountId, null, finalName, SyncAction.ERROR, context.appString(R.string.create_failed, e.message.orEmpty()), false)
            OpenOutcome.Error(context.appString(R.string.new_file_error, e.message.orEmpty()), e)
        }
    }

    suspend fun linkLocalFileToCloud(
        localSourceFile: File,
        accountId: String,
        parentFolderId: String? = null
    ): OpenOutcome {
        if (!localSourceFile.exists() || !localSourceFile.isFile) {
            return OpenOutcome.Error(context.appString(R.string.missing_local))
        }
        val account = accountDao.getById(accountId)
            ?: return OpenOutcome.Error(context.appString(R.string.missing_destination))
        val provider = providerByType(account.provider)
        val mimeType = FileUtils.mimeTypeForFileName(localSourceFile.name)

        return try {
            val created = provider.uploadNewFile(
                accountId = accountId,
                parentFolderId = parentFolderId,
                fileName = localSourceFile.name,
                mimeType = mimeType,
                sourceFile = localSourceFile
            )
            val cacheFile = cacheManager.localFileFor(accountId, created.id, created.name)
            cacheFile.parentFile?.mkdirs()
            localSourceFile.copyTo(cacheFile, overwrite = true)
            val hash = FileUtils.sha256(cacheFile)
            val now = System.currentTimeMillis()
            val tracked = TrackedFileEntity(
                localKey = TrackedFileEntity.keyOf(accountId, created.id),
                accountId = accountId,
                provider = account.provider,
                remoteFileId = created.id,
                parentRemoteId = created.parentId ?: parentFolderId,
                remotePathDisplay = created.pathDisplay,
                fileName = created.name,
                mimeType = mimeType,
                localPath = cacheFile.absolutePath,
                remoteEtag = created.eTag,
                remoteRevisionId = created.headRevisionId,
                remoteMd5 = created.md5Checksum,
                remoteModifiedAt = created.modifiedTimeMillis,
                lastSyncedSha256 = hash,
                fileSizeBytes = cacheFile.length(),
                syncStatus = SyncStatus.SYNCED,
                lastOpenedAt = now,
                lastSyncedAt = now
            )
            trackedFileDao.upsert(tracked)
            logAction(accountId, created.id, created.name, SyncAction.LINK_LOCAL, context.appString(R.string.linked_local, account.provider.displayName), true)
            launchAndTrack(tracked, cacheFile)
        } catch (e: Exception) {
            logAction(accountId, null, localSourceFile.name, SyncAction.ERROR, context.appString(R.string.link_failed, e.message.orEmpty()), false)
            OpenOutcome.Error(context.appString(R.string.cloud_link_failed, e.message.orEmpty()), e)
        }
    }

    suspend fun handleLocalFileSaved(file: File) {
        val tracked = trackedFileDao.getByLocalPath(file.absolutePath) ?: return
        val newHash = FileUtils.sha256(file)
        if (newHash.isEmpty() || newHash == tracked.lastSyncedSha256) return
        if (tracked.syncStatus == SyncStatus.CONFLICT) return

        trackedFileDao.updateStatus(tracked.localKey, SyncStatus.PENDING_UPLOAD, null)
        enqueueUpload(tracked.localKey, forceOverwrite = false)
    }

    fun forceSync(localKey: String) {
        scope.launch {
            val tracked = trackedFileDao.getByKey(localKey) ?: return@launch
            trackedFileDao.updateStatus(localKey, SyncStatus.PENDING_UPLOAD, null)
            enqueueUpload(localKey, forceOverwrite = false)
        }
    }

    fun enqueueUpload(localKey: String, forceOverwrite: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<SyncUploadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(
                workDataOf(
                    SyncUploadWorker.KEY_LOCAL_KEY to localKey,
                    SyncUploadWorker.KEY_FORCE_OVERWRITE to forceOverwrite
                )
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            "upload_$localKey",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    suspend fun performUploadNow(localKey: String, forceOverwrite: Boolean = false): UploadOutcome {
        return fileUploadMutex.withLock {
            val tracked = trackedFileDao.getByKey(localKey) ?: return@withLock UploadOutcome.NotFound
            val file = File(tracked.localPath)
            if (!file.exists()) return@withLock UploadOutcome.NotFound

            val currentHash = FileUtils.sha256(file)
            if (!forceOverwrite && currentHash == tracked.lastSyncedSha256 && tracked.syncStatus != SyncStatus.PENDING_UPLOAD) {
                return@withLock UploadOutcome.SkippedUnchanged
            }

            if (activeUploads.incrementAndGet() == 1) {
                SyncForegroundService.start(context, context.appString(R.string.syncing_file, tracked.fileName))
            }

            trackedFileDao.updateStatus(localKey, SyncStatus.UPLOADING, null)
            try {
                val provider = providerByType(tracked.provider)
                when (val result = provider.uploadUpdate(tracked.accountId, tracked, file, forceOverwrite)) {
                    is UploadResult.Success -> {
                        val now = System.currentTimeMillis()
                        val updated = tracked.copy(
                            remoteEtag = result.updatedItem.eTag,
                            remoteRevisionId = result.updatedItem.headRevisionId,
                            remoteMd5 = result.updatedItem.md5Checksum,
                            remoteModifiedAt = result.updatedItem.modifiedTimeMillis,
                            lastSyncedSha256 = currentHash,
                            fileSizeBytes = file.length(),
                            syncStatus = SyncStatus.SYNCED,
                            lastError = null,
                            lastSyncedAt = now
                        )
                        trackedFileDao.upsert(updated)
                        logAction(tracked.accountId, tracked.remoteFileId, tracked.fileName, SyncAction.UPLOAD, context.appString(R.string.sync_success, tracked.provider.displayName), true)
                        UploadOutcome.Uploaded
                    }
                    is UploadResult.Conflict -> {
                        trackedFileDao.updateStatus(localKey, SyncStatus.CONFLICT, context.appString(R.string.other_device))
                        logAction(tracked.accountId, tracked.remoteFileId, tracked.fileName, SyncAction.CONFLICT, context.appString(R.string.remote_conflict), false)
                        UploadOutcome.ConflictDetected
                    }
                    is UploadResult.RetryableError -> {
                        trackedFileDao.updateStatus(localKey, SyncStatus.PENDING_UPLOAD, result.message)
                        logAction(tracked.accountId, tracked.remoteFileId, tracked.fileName, SyncAction.ERROR, context.appString(R.string.retry_pending, result.message), false)
                        UploadOutcome.RetryLater
                    }
                }
            } catch (e: Exception) {
                trackedFileDao.updateStatus(localKey, SyncStatus.ERROR, e.message)
                logAction(tracked.accountId, tracked.remoteFileId, tracked.fileName, SyncAction.ERROR, context.appString(R.string.upload_error, e.message.orEmpty()), false)
                UploadOutcome.Failed
            } finally {
                if (activeUploads.decrementAndGet() <= 0) {
                    activeUploads.set(0)
                    SyncForegroundService.stop(context)
                }
            }
        }
    }

    suspend fun resolveConflict(localKey: String, choice: ConflictResolutionChoice): ConflictResolver.ResolutionOutcome {
        val entity = trackedFileDao.getByKey(localKey)
            ?: return ConflictResolver.ResolutionOutcome.Failed(context.appString(R.string.missing_conflict))
        val outcome = conflictResolver.resolve(entity, choice)
        when (outcome) {
            is ConflictResolver.ResolutionOutcome.ResolvedAsSafeCopy -> {
                launchAndTrack(outcome.newTrackedFile, File(outcome.newTrackedFile.localPath))
            }
            is ConflictResolver.ResolutionOutcome.DownloadedRemote -> {
                launchAndTrack(outcome.updated, File(outcome.updated.localPath))
            }
            else -> Unit
        }
        return outcome
    }

    suspend fun togglePin(localKey: String) {
        val entity = trackedFileDao.getByKey(localKey) ?: return
        trackedFileDao.setPinned(localKey, !entity.isPinned)
    }

    private suspend fun launchAndTrack(tracked: TrackedFileEntity, localFile: File): OpenOutcome {
        ensureWatcherRunning()
        fileObserver.ensureWatching(localFile)
        trackedFileDao.upsert(tracked)
        _activeTrackedFileKey.value = tracked.localKey

        return when (val launch = wpsLauncher.openInWps(localFile, tracked.mimeType)) {
            is WpsLauncher.LaunchResult.Success -> OpenOutcome.OpenedInWps(tracked, launch.mode)
            is WpsLauncher.LaunchResult.Failure -> OpenOutcome.Error(launch.message, launch.cause)
        }
    }

    private fun isRemoteUnchanged(existing: TrackedFileEntity, remote: CloudItem): Boolean {
        return when {
            existing.remoteEtag != null && remote.eTag != null -> existing.remoteEtag == remote.eTag
            existing.remoteRevisionId != null && remote.headRevisionId != null -> existing.remoteRevisionId == remote.headRevisionId
            existing.remoteMd5 != null && remote.md5Checksum != null -> existing.remoteMd5 == remote.md5Checksum
            existing.remoteModifiedAt > 0L && remote.modifiedTimeMillis > 0L -> existing.remoteModifiedAt == remote.modifiedTimeMillis
            else -> false
        }
    }

    private suspend fun logAction(
        accountId: String,
        remoteFileId: String?,
        fileName: String,
        action: SyncAction,
        message: String,
        success: Boolean
    ) {
        syncLogDao.insert(
            SyncLogEntity(
                accountId = accountId,
                remoteFileId = remoteFileId,
                fileName = fileName,
                action = action,
                message = message,
                success = success
            )
        )
    }
}
