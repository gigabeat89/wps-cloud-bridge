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
import kotlinx.coroutines.withContext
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
import th.gigabeat.wpscloudbridge.data.local.LocalStorageProvider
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
import th.gigabeat.wpscloudbridge.domain.model.generateUniqueName
import th.gigabeat.wpscloudbridge.util.FileUtils
import th.gigabeat.wpscloudbridge.util.SourcePathFormatter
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
    private val providerByType: (CloudProviderType) -> CloudProvider,
    val snapshotManager: LocalVersionSnapshotManager = LocalVersionSnapshotManager(context)
) {
    enum class OpenTarget {
        DEFAULT,
        SYSTEM_APP,
        APP_CHOOSER
    }

    sealed class OpenOutcome {
        data class OpenedInWps(val trackedFile: TrackedFileEntity, val mode: String) : OpenOutcome()
        data class OpenedLocalInWps(val file: File, val mode: String) : OpenOutcome()
        data class OpenedExternal(val fileName: String) : OpenOutcome()
        data class OpenedGoogleDoc(val item: CloudItem) : OpenOutcome()
        data class NeedsConflictResolution(val trackedFile: TrackedFileEntity, val remoteItem: CloudItem) : OpenOutcome()
        data class Error(val message: String, val cause: Throwable? = null) : OpenOutcome()
    }

    enum class LinkDuplicateResolution {
        ASK,
        OVERWRITE,
        KEEP_BOTH
    }

    sealed class LinkLocalOutcome {
        data class Success(val openOutcome: OpenOutcome) : LinkLocalOutcome()
        data class DuplicateFound(
            val existingItem: CloudItem,
            val suggestedUniqueName: String
        ) : LinkLocalOutcome()
        data class Error(val message: String, val cause: Throwable? = null) : LinkLocalOutcome()
    }

    sealed class OfflineResult {
        data class Saved(val trackedFile: TrackedFileEntity, val alreadyLocal: Boolean) : OfflineResult()
        data class Error(val message: String, val cause: Throwable? = null) : OfflineResult()
    }

    sealed class RestoreSnapshotResult {
        data class Restored(val trackedFile: TrackedFileEntity, val openedOutcome: OpenOutcome? = null) : RestoreSnapshotResult()
        data class Error(val message: String) : RestoreSnapshotResult()
    }

    data class OfflineSyncSummary(
        val total: Int = 0,
        val downloaded: Int = 0,
        val uploaded: Int = 0,
        val upToDate: Int = 0,
        val conflicts: Int = 0,
        val failed: Int = 0
    )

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
    val recentLogsFlow: Flow<List<SyncLogEntity>> = syncLogDao.observeRecent(50)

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

    suspend fun clearEvictableCache() = withContext(Dispatchers.IO) {
        fileUploadMutex.withLock { cacheManager.clearEvictableCache(activeTrackedFileKey.value) }
    }

    suspend fun runScheduledCleanup() = withContext(Dispatchers.IO) {
        val settings = settingsRepository.settingsFlow.first()
        fileUploadMutex.withLock {
            cacheManager.runLruCleanup(
                activeKey = activeTrackedFileKey.value,
                maxAgeDays = settings.cacheMaxAgeDays,
                maxSizeBytes = settings.cacheMaxSizeMb.toLong() * 1024L * 1024L
            )
        }
    }

    suspend fun openCloudFile(
        accountId: String,
        item: CloudItem,
        target: OpenTarget = OpenTarget.DEFAULT,
        sourcePathDisplay: String = ""
    ): OpenOutcome {
        if (accountId == LocalStorageProvider.LOCAL_ACCOUNT_ID) {
            return openLocalStorageFile(item, target)
        }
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
        val resolvedSourcePath = resolveSourcePathDisplay(
            explicitPath = sourcePathDisplay,
            itemPath = item.pathDisplay,
            existingPath = existing?.remotePathDisplay.orEmpty(),
            fileName = item.name
        )

        // Check if local cached file has pending edits or conflict
        if (existing != null && localFile.exists()) {
            val localHash = withContext(Dispatchers.IO) { FileUtils.sha256(localFile) }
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
                return launchAndTrack(
                    existing.copy(
                        parentRemoteId = item.parentId ?: existing.parentRemoteId,
                        remotePathDisplay = resolvedSourcePath,
                        lastOpenedAt = System.currentTimeMillis()
                    ),
                    localFile,
                    target
                )
            }
        }

        // Download fresh copy
        return try {
            localFile.parentFile?.mkdirs()
            val meta = provider.downloadFile(accountId, item.id, localFile)
            val hash = withContext(Dispatchers.IO) { FileUtils.sha256(localFile) }
            val now = System.currentTimeMillis()
            val finalSourcePath = resolveSourcePathDisplay(
                explicitPath = sourcePathDisplay,
                itemPath = meta.pathDisplay.ifBlank { item.pathDisplay },
                existingPath = existing?.remotePathDisplay.orEmpty(),
                fileName = meta.name
            )
            val tracked = TrackedFileEntity(
                localKey = localKey,
                accountId = accountId,
                provider = account.provider,
                remoteFileId = meta.id,
                parentRemoteId = meta.parentId ?: item.parentId ?: existing?.parentRemoteId,
                remotePathDisplay = finalSourcePath,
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
            withContext(Dispatchers.IO) { snapshotManager.captureSnapshot(localKey, meta.name, localFile, SnapshotReason.DOWNLOADED, knownHash = hash) }
            logAction(accountId, meta.id, meta.name, SyncAction.DOWNLOAD, context.appString(R.string.downloaded), true)
            launchAndTrack(tracked, localFile, target)
        } catch (e: Exception) {
            // If offline and a local cached copy is already available, open it instead of failing.
            if (existing != null && localFile.exists()) {
                return launchAndTrack(
                    existing.copy(
                        remotePathDisplay = resolvedSourcePath,
                        lastOpenedAt = System.currentTimeMillis()
                    ),
                    localFile,
                    target
                )
            }
            logAction(accountId, item.id, item.name, SyncAction.ERROR, context.appString(R.string.download_failed, e.message.orEmpty()), false)
            OpenOutcome.Error(context.appString(R.string.download_file_error, e.message.orEmpty()), e)
        }
    }

    suspend fun openTrackedFile(
        tracked: TrackedFileEntity,
        target: OpenTarget = OpenTarget.DEFAULT
    ): OpenOutcome {
        val localFile = File(tracked.localPath)
        val fallbackItem = CloudItem(
            id = tracked.remoteFileId,
            name = tracked.fileName,
            mimeType = tracked.mimeType,
            isFolder = false,
            sizeBytes = tracked.fileSizeBytes,
            modifiedTimeMillis = tracked.remoteModifiedAt,
            parentId = tracked.parentRemoteId,
            pathDisplay = tracked.remotePathDisplay,
            eTag = tracked.remoteEtag,
            headRevisionId = tracked.remoteRevisionId,
            md5Checksum = tracked.remoteMd5
        )
        if (tracked.syncStatus == SyncStatus.CONFLICT) {
            val remoteMeta = runCatching {
                providerByType(tracked.provider).getMetadata(tracked.accountId, tracked.remoteFileId)
            }.getOrDefault(fallbackItem)
            return OpenOutcome.NeedsConflictResolution(tracked, remoteMeta)
        }
        if (localFile.exists() && localFile.isFile) {
            return launchAndTrack(
                tracked.copy(lastOpenedAt = System.currentTimeMillis()),
                localFile,
                target
            )
        }
        return openCloudFile(
            accountId = tracked.accountId,
            item = fallbackItem,
            target = target,
            sourcePathDisplay = tracked.remotePathDisplay
        )
    }

    suspend fun makeAvailableOffline(
        accountId: String,
        item: CloudItem,
        sourcePathDisplay: String = ""
    ): OfflineResult {
        if (item.isFolder || item.isGoogleNativeDoc) {
            return OfflineResult.Error(context.appString(R.string.offline_unsupported_item))
        }
        val account = accountDao.getById(accountId)
            ?: return OfflineResult.Error(context.appString(R.string.missing_account))
        val provider = providerByType(account.provider)
        val localKey = TrackedFileEntity.keyOf(accountId, item.id)
        val existing = trackedFileDao.getByKey(localKey)
        val localFile = cacheManager.localFileFor(accountId, item.id, item.name)
        val resolvedSourcePath = resolveSourcePathDisplay(
            explicitPath = sourcePathDisplay,
            itemPath = item.pathDisplay,
            existingPath = existing?.remotePathDisplay.orEmpty(),
            fileName = item.name
        )

        if (existing != null && localFile.exists()) {
            val localHash = withContext(Dispatchers.IO) { FileUtils.sha256(localFile) }
            val localDirty = existing.lastSyncedSha256.isNotBlank() && localHash != existing.lastSyncedSha256
            val remoteSame = isRemoteUnchanged(existing, item)
            if (remoteSame || localDirty || existing.syncStatus != SyncStatus.SYNCED) {
                val updated = existing.copy(
                    isPinned = true,
                    parentRemoteId = item.parentId ?: existing.parentRemoteId,
                    remotePathDisplay = resolvedSourcePath,
                    fileSizeBytes = localFile.length()
                )
                trackedFileDao.upsert(updated)
                return OfflineResult.Saved(updated, alreadyLocal = true)
            }
        }

        return try {
            localFile.parentFile?.mkdirs()
            val meta = provider.downloadFile(accountId, item.id, localFile)
            val hash = withContext(Dispatchers.IO) { FileUtils.sha256(localFile) }
            val now = System.currentTimeMillis()
            val finalSourcePath = resolveSourcePathDisplay(
                explicitPath = sourcePathDisplay,
                itemPath = meta.pathDisplay.ifBlank { item.pathDisplay },
                existingPath = existing?.remotePathDisplay.orEmpty(),
                fileName = meta.name
            )
            val tracked = TrackedFileEntity(
                localKey = localKey,
                accountId = accountId,
                provider = account.provider,
                remoteFileId = meta.id,
                parentRemoteId = meta.parentId ?: item.parentId ?: existing?.parentRemoteId,
                remotePathDisplay = finalSourcePath,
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
                isPinned = true,
                lastOpenedAt = existing?.lastOpenedAt ?: now,
                lastSyncedAt = now
            )
            trackedFileDao.upsert(tracked)
            withContext(Dispatchers.IO) { snapshotManager.captureSnapshot(localKey, meta.name, localFile, SnapshotReason.DOWNLOADED, knownHash = hash) }
            logAction(accountId, meta.id, meta.name, SyncAction.DOWNLOAD, context.appString(R.string.saved_offline_log), true)
            OfflineResult.Saved(tracked, alreadyLocal = false)
        } catch (e: Exception) {
            logAction(accountId, item.id, item.name, SyncAction.ERROR, context.appString(R.string.download_failed, e.message.orEmpty()), false)
            OfflineResult.Error(context.appString(R.string.download_file_error, e.message.orEmpty()), e)
        }
    }

    suspend fun removeFromOffline(localKey: String): Boolean {
        val entity = trackedFileDao.getByKey(localKey) ?: return false
        trackedFileDao.setPinned(localKey, false)
        return true
    }

    suspend fun clearSyncedOfflineFiles(): CacheManager.OfflineClearResult = fileUploadMutex.withLock {
        val result = withContext(Dispatchers.IO) { cacheManager.clearSyncedOfflineFiles(activeTrackedFileKey.value) }
        if (_activeTrackedFileKey.value in result.removedKeys) {
            _activeTrackedFileKey.value = null
        }
        result
    }

    suspend fun clearFileCache(
        localKey: String,
        force: Boolean = false
    ): CacheManager.SingleFileCacheClearResult {
        val workManager = WorkManager.getInstance(context)
        if (force) {
            workManager.cancelUniqueWork("upload_$localKey")
        }
        return fileUploadMutex.withLock {
            val result = cacheManager.clearFileCache(localKey, force = force)
            if (result is CacheManager.SingleFileCacheClearResult.Cleared) {
                workManager.cancelUniqueWork("upload_$localKey")
                if (_activeTrackedFileKey.value == localKey) {
                    _activeTrackedFileKey.value = null
                }
            }
            result
        }
    }

    suspend fun clearAllOfflineFiles(): CacheManager.OfflineClearResult {
        val pinnedKeys = trackedFileDao.getAll().filter { it.isPinned }.map { it.localKey }
        val workManager = WorkManager.getInstance(context)
        for (key in pinnedKeys) {
            workManager.cancelUniqueWork("upload_$key")
        }
        return fileUploadMutex.withLock {
            val result = cacheManager.clearAllOfflineFiles()
            for (key in result.removedKeys) {
                workManager.cancelUniqueWork("upload_$key")
            }
            if (_activeTrackedFileKey.value in result.removedKeys) {
                _activeTrackedFileKey.value = null
            }
            result
        }
    }

    suspend fun syncAllOfflineFiles(): OfflineSyncSummary {
        val offlineFiles = trackedFileDao.getAll().filter { it.isPinned }
        if (offlineFiles.isEmpty()) return OfflineSyncSummary()

        var downloaded = 0
        var uploaded = 0
        var upToDate = 0
        var conflicts = 0
        var failed = 0

        for (tracked in offlineFiles) {
            val localFile = File(tracked.localPath)
            val localExists = localFile.exists() && localFile.isFile
            val localHash = if (localExists) withContext(Dispatchers.IO) { FileUtils.sha256(localFile) } else ""
            val localDirty = localExists && tracked.lastSyncedSha256.isNotBlank() && localHash != tracked.lastSyncedSha256

            if (tracked.syncStatus == SyncStatus.CONFLICT) {
                conflicts++
                continue
            }

            if (localDirty || tracked.syncStatus == SyncStatus.PENDING_UPLOAD || tracked.syncStatus == SyncStatus.ERROR) {
                when (performUploadNow(tracked.localKey, forceOverwrite = false)) {
                    UploadOutcome.Uploaded -> uploaded++
                    UploadOutcome.SkippedUnchanged -> upToDate++
                    UploadOutcome.ConflictDetected -> conflicts++
                    UploadOutcome.RetryLater, UploadOutcome.Failed, UploadOutcome.NotFound -> failed++
                }
                continue
            }

            try {
                val provider = providerByType(tracked.provider)
                val remoteMeta = provider.getMetadata(tracked.accountId, tracked.remoteFileId)
                if (localExists && isRemoteUnchanged(tracked, remoteMeta)) {
                    val normalizedPath = resolveSourcePathDisplay(
                        explicitPath = "",
                        itemPath = remoteMeta.pathDisplay,
                        existingPath = tracked.remotePathDisplay,
                        fileName = remoteMeta.name
                    )
                    if (normalizedPath != tracked.remotePathDisplay) {
                        trackedFileDao.upsert(tracked.copy(remotePathDisplay = normalizedPath))
                    }
                    upToDate++
                } else {
                    localFile.parentFile?.mkdirs()
                    val meta = provider.downloadFile(tracked.accountId, tracked.remoteFileId, localFile)
                    val hash = withContext(Dispatchers.IO) { FileUtils.sha256(localFile) }
                    val now = System.currentTimeMillis()
                    val updated = tracked.copy(
                        parentRemoteId = meta.parentId ?: tracked.parentRemoteId,
                        remotePathDisplay = resolveSourcePathDisplay(
                            explicitPath = "",
                            itemPath = meta.pathDisplay,
                            existingPath = tracked.remotePathDisplay,
                            fileName = meta.name
                        ),
                        fileName = meta.name,
                        remoteEtag = meta.eTag,
                        remoteRevisionId = meta.headRevisionId,
                        remoteMd5 = meta.md5Checksum,
                        remoteModifiedAt = meta.modifiedTimeMillis,
                        lastSyncedSha256 = hash,
                        fileSizeBytes = localFile.length(),
                        syncStatus = SyncStatus.SYNCED,
                        lastError = null,
                        lastSyncedAt = now
                    )
                    trackedFileDao.upsert(updated)
                    withContext(Dispatchers.IO) { snapshotManager.captureSnapshot(tracked.localKey, meta.name, localFile, SnapshotReason.DOWNLOADED, knownHash = hash) }
                    logAction(tracked.accountId, meta.id, meta.name, SyncAction.DOWNLOAD, context.appString(R.string.saved_offline_log), true)
                    downloaded++
                }
            } catch (e: Exception) {
                logAction(tracked.accountId, tracked.remoteFileId, tracked.fileName, SyncAction.ERROR, context.appString(R.string.download_failed, e.message.orEmpty()), false)
                failed++
            }
        }

        return OfflineSyncSummary(
            total = offlineFiles.size,
            downloaded = downloaded,
            uploaded = uploaded,
            upToDate = upToDate,
            conflicts = conflicts,
            failed = failed
        )
    }

    suspend fun exportGoogleDocAndOpenInWps(
        accountId: String,
        item: CloudItem,
        sourcePathDisplay: String = ""
    ): OpenOutcome {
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
            withContext(Dispatchers.IO) { tempExport.copyTo(localFile, overwrite = true) }
            tempExport.delete()

            val hash = withContext(Dispatchers.IO) { FileUtils.sha256(localFile) }
            val now = System.currentTimeMillis()
            val tracked = TrackedFileEntity(
                localKey = TrackedFileEntity.keyOf(accountId, created.id),
                accountId = accountId,
                provider = account.provider,
                remoteFileId = created.id,
                parentRemoteId = created.parentId ?: item.parentId,
                remotePathDisplay = resolveSourcePathDisplay(
                    explicitPath = sourcePathDisplay,
                    itemPath = created.pathDisplay.ifBlank { item.pathDisplay },
                    existingPath = "",
                    fileName = created.name
                ),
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
            withContext(Dispatchers.IO) { snapshotManager.captureSnapshot(tracked.localKey, created.name, localFile, SnapshotReason.DOWNLOADED, knownHash = hash) }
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
        rawName: String,
        sourcePathDisplay: String = ""
    ): OpenOutcome {
        if (accountId == LocalStorageProvider.LOCAL_ACCOUNT_ID) {
            return createNewLocalFile(parentFolderId, docType, rawName)
        }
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
            withContext(Dispatchers.IO) { tempFile.copyTo(localFile, overwrite = true) }
            tempFile.delete()

            val hash = withContext(Dispatchers.IO) { FileUtils.sha256(localFile) }
            val now = System.currentTimeMillis()
            val tracked = TrackedFileEntity(
                localKey = TrackedFileEntity.keyOf(accountId, created.id),
                accountId = accountId,
                provider = account.provider,
                remoteFileId = created.id,
                parentRemoteId = created.parentId ?: parentFolderId,
                remotePathDisplay = resolveSourcePathDisplay(
                    explicitPath = sourcePathDisplay,
                    itemPath = created.pathDisplay,
                    existingPath = "",
                    fileName = created.name
                ),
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
            withContext(Dispatchers.IO) { snapshotManager.captureSnapshot(tracked.localKey, created.name, localFile, SnapshotReason.DOWNLOADED, knownHash = hash) }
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
        parentFolderId: String? = null,
        sourcePathDisplay: String = "",
        openAndDeleteLocal: Boolean = true,
        duplicateResolution: LinkDuplicateResolution = LinkDuplicateResolution.ASK
    ): LinkLocalOutcome {
        if (!localSourceFile.exists() || !localSourceFile.isFile) {
            return LinkLocalOutcome.Error(context.appString(R.string.missing_local))
        }
        val account = accountDao.getById(accountId)
            ?: return LinkLocalOutcome.Error(context.appString(R.string.missing_destination))
        val provider = providerByType(account.provider)
        val mimeType = FileUtils.mimeTypeForFileName(localSourceFile.name)

        return try {
            val existingChildren = provider.listChildren(accountId, parentFolderId)
            val existingFileNamesLower = existingChildren
                .filter { !it.isFolder }
                .map { it.name.lowercase() }
                .toSet()
            val duplicate = existingChildren.firstOrNull {
                !it.isFolder && it.name.equals(localSourceFile.name, ignoreCase = true)
            }

            val created = when {
                duplicate != null && duplicateResolution == LinkDuplicateResolution.ASK -> {
                    val suggested = generateUniqueName(
                        baseName = localSourceFile.name,
                        isFolder = false,
                        existingLowerNames = existingFileNamesLower
                    )
                    return LinkLocalOutcome.DuplicateFound(duplicate, suggested)
                }
                duplicate != null && duplicateResolution == LinkDuplicateResolution.OVERWRITE -> {
                    provider.replaceFileContent(
                        accountId = accountId,
                        fileId = duplicate.id,
                        mimeType = mimeType,
                        sourceFile = localSourceFile
                    )
                }
                duplicate != null && duplicateResolution == LinkDuplicateResolution.KEEP_BOTH -> {
                    val uniqueName = generateUniqueName(
                        baseName = localSourceFile.name,
                        isFolder = false,
                        existingLowerNames = existingFileNamesLower
                    )
                    provider.uploadNewFile(
                        accountId = accountId,
                        parentFolderId = parentFolderId,
                        fileName = uniqueName,
                        mimeType = mimeType,
                        sourceFile = localSourceFile
                    )
                }
                else -> {
                    provider.uploadNewFile(
                        accountId = accountId,
                        parentFolderId = parentFolderId,
                        fileName = localSourceFile.name,
                        mimeType = mimeType,
                        sourceFile = localSourceFile
                    )
                }
            }

            val effectivePathDisplay = if (sourcePathDisplay.endsWith(localSourceFile.name) && created.name != localSourceFile.name) {
                sourcePathDisplay.removeSuffix(localSourceFile.name) + created.name
            } else {
                sourcePathDisplay
            }
            val cacheFile = cacheManager.localFileFor(accountId, created.id, created.name)
            cacheFile.parentFile?.mkdirs()
            withContext(Dispatchers.IO) { localSourceFile.copyTo(cacheFile, overwrite = true) }
            val hash = withContext(Dispatchers.IO) { FileUtils.sha256(cacheFile) }
            val now = System.currentTimeMillis()
            val tracked = TrackedFileEntity(
                localKey = TrackedFileEntity.keyOf(accountId, created.id),
                accountId = accountId,
                provider = account.provider,
                remoteFileId = created.id,
                parentRemoteId = created.parentId ?: parentFolderId,
                remotePathDisplay = resolveSourcePathDisplay(
                    explicitPath = effectivePathDisplay,
                    itemPath = created.pathDisplay,
                    existingPath = "",
                    fileName = created.name
                ),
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
            withContext(Dispatchers.IO) { snapshotManager.captureSnapshot(tracked.localKey, created.name, cacheFile, SnapshotReason.DOWNLOADED, knownHash = hash) }
            if (openAndDeleteLocal) {
                val isSameFile = withContext(Dispatchers.IO) {
                    runCatching { localSourceFile.canonicalPath == cacheFile.canonicalPath }.getOrDefault(false)
                }
                val deletedLocal = if (!isSameFile) {
                    withContext(Dispatchers.IO) { runCatching { localSourceFile.delete() }.getOrDefault(false) }
                } else {
                    false
                }
                val logMessage = if (deletedLocal) {
                    context.appString(R.string.linked_local_deleted, account.provider.displayName)
                } else {
                    context.appString(R.string.linked_local, account.provider.displayName)
                }
                logAction(accountId, created.id, created.name, SyncAction.LINK_LOCAL, logMessage, true)
                LinkLocalOutcome.Success(launchAndTrack(tracked, cacheFile))
            } else {
                logAction(accountId, created.id, created.name, SyncAction.LINK_LOCAL, context.appString(R.string.linked_local, account.provider.displayName), true)
                LinkLocalOutcome.Success(OpenOutcome.OpenedInWps(tracked, "LINKED"))
            }
        } catch (e: Exception) {
            logAction(accountId, null, localSourceFile.name, SyncAction.ERROR, context.appString(R.string.link_failed, e.message.orEmpty()), false)
            LinkLocalOutcome.Error(context.appString(R.string.cloud_link_failed, e.message.orEmpty()), e)
        }
    }

    suspend fun handleLocalFileSaved(file: File) {
        val tracked = trackedFileDao.getByLocalPath(file.absolutePath) ?: return
        val newHash = withContext(Dispatchers.IO) { FileUtils.sha256(file) }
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

            val currentHash = withContext(Dispatchers.IO) { FileUtils.sha256(file) }
            if (!forceOverwrite && currentHash == tracked.lastSyncedSha256 && tracked.syncStatus != SyncStatus.PENDING_UPLOAD) {
                return@withLock UploadOutcome.SkippedUnchanged
            }

            if (activeUploads.incrementAndGet() == 1) {
                SyncForegroundService.start(context, context.appString(R.string.syncing_file, tracked.fileName))
            }

            try {
                // Preserve a local version snapshot before uploading changes to cloud
                withContext(Dispatchers.IO) { snapshotManager.captureSnapshot(localKey, tracked.fileName, file, SnapshotReason.BEFORE_UPLOAD, knownHash = currentHash) }

                trackedFileDao.updateStatus(localKey, SyncStatus.UPLOADING, null)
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
                        val reason = context.appString(
                            if (result.isLocked) R.string.remote_locked else R.string.other_device
                        )
                        val logMsg = context.appString(
                            if (result.isLocked) R.string.remote_locked_log else R.string.remote_conflict
                        )
                        trackedFileDao.updateStatus(localKey, SyncStatus.CONFLICT, reason)
                        logAction(tracked.accountId, tracked.remoteFileId, tracked.fileName, SyncAction.CONFLICT, logMsg, false)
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
        val outcome = withContext(Dispatchers.IO) { conflictResolver.resolve(entity, choice) }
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

    fun listSnapshots(localKey: String): List<LocalVersionSnapshot> =
        snapshotManager.listSnapshots(localKey)

    fun deleteSnapshot(localKey: String, snapshotId: String): Boolean =
        snapshotManager.deleteSnapshot(localKey, snapshotId)

    suspend fun restoreSnapshot(
        localKey: String,
        snapshotId: String,
        openInWpsAfter: Boolean = false
    ): RestoreSnapshotResult = fileUploadMutex.withLock {
        val tracked = trackedFileDao.getByKey(localKey)
            ?: return@withLock RestoreSnapshotResult.Error(context.appString(R.string.snapshot_file_missing))
        val targetFile = File(tracked.localPath)
        try {
            val restored = withContext(Dispatchers.IO) {
                snapshotManager.restoreFile(localKey, snapshotId, tracked.fileName, targetFile)
            }
            if (!restored) return@withLock RestoreSnapshotResult.Error(context.appString(R.string.snapshot_restore_failed))
            val restoredEntity = tracked.copy(
                fileSizeBytes = targetFile.length(),
                syncStatus = SyncStatus.PENDING_UPLOAD,
                lastError = null
            )
            trackedFileDao.upsert(restoredEntity)
            logAction(
                tracked.accountId,
                tracked.remoteFileId,
                tracked.fileName,
                SyncAction.UPLOAD,
                context.appString(R.string.snapshot_restored_log),
                true
            )
            enqueueUpload(localKey, forceOverwrite = false)
            val openOutcome = if (openInWpsAfter) {
                launchAndTrack(restoredEntity.copy(lastOpenedAt = System.currentTimeMillis()), targetFile)
            } else null
            RestoreSnapshotResult.Restored(restoredEntity, openOutcome)
        } catch (e: Exception) {
            RestoreSnapshotResult.Error(e.message ?: context.appString(R.string.snapshot_restore_failed))
        }
    }

    sealed interface PreparedPreview {
        data class LocalFile(
            val file: File,
            val resolvedKind: th.gigabeat.wpscloudbridge.util.PreviewKind,
            val isCloudConvertedPdf: Boolean = false
        ) : PreparedPreview

        data class MediaStream(
            val url: String,
            val headers: Map<String, String>,
            val resolvedKind: th.gigabeat.wpscloudbridge.util.PreviewKind
        ) : PreparedPreview

        data object InfoOnly : PreparedPreview
    }

    suspend fun prepareQuickPreview(
        accountId: String,
        provider: CloudProviderType,
        item: CloudItem,
        tracked: TrackedFileEntity?,
        requestedKind: th.gigabeat.wpscloudbridge.util.PreviewKind,
        sourcePathDisplay: String = "",
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): PreparedPreview {
        val helper = th.gigabeat.wpscloudbridge.util.QuickPreviewHelper
        if (requestedKind == th.gigabeat.wpscloudbridge.util.PreviewKind.INFO_CARD || item.isFolder) {
            return PreparedPreview.InfoOnly
        }

        if (requestedKind == th.gigabeat.wpscloudbridge.util.PreviewKind.VIDEO ||
            requestedKind == th.gigabeat.wpscloudbridge.util.PreviewKind.AUDIO
        ) {
            if (provider == CloudProviderType.LOCAL_STORAGE) {
                val file = File(item.id)
                if (!file.exists() || !file.isFile) {
                    throw java.io.IOException(context.appString(R.string.local_not_found, item.name))
                }
                return PreparedPreview.LocalFile(file, requestedKind)
            }
            val localTracked = tracked ?: trackedFileDao.getByKey(TrackedFileEntity.keyOf(accountId, item.id))
            if (localTracked != null) {
                val cached = File(localTracked.localPath)
                if (cached.isFile && (isRemoteUnchanged(localTracked, item) || localTracked.syncStatus != SyncStatus.SYNCED)) {
                    return PreparedPreview.LocalFile(cached, requestedKind)
                }
            }
            val streamSpec = runCatching { providerByType(provider).getDirectStreamSpec(accountId, item.id) }.getOrNull()
            if (streamSpec != null) {
                return PreparedPreview.MediaStream(streamSpec.url, streamSpec.headers, requestedKind)
            }
            val downloaded = prepareLocalFileForPreview(accountId, provider, item, tracked, sourcePathDisplay, onProgress)
            return PreparedPreview.LocalFile(downloaded, requestedKind)
        }

        if (requestedKind == th.gigabeat.wpscloudbridge.util.PreviewKind.OFFICE) {
            val previewDir = File(context.cacheDir, "quick_preview").apply { mkdirs() }
            val keyHash = TrackedFileEntity.keyOf(accountId, item.id).hashCode().toUInt().toString(16)
            val stamp = item.modifiedTimeMillis.coerceAtLeast(0L)
            val pdfDest = File(previewDir, "${keyHash}_${stamp}.pdf")

            if (item.isGoogleNativeDoc && provider == CloudProviderType.GOOGLE_DRIVE) {
                if (helper.isPdfFile(pdfDest)) {
                    return PreparedPreview.LocalFile(
                        file = pdfDest,
                        resolvedKind = th.gigabeat.wpscloudbridge.util.PreviewKind.PDF,
                        isCloudConvertedPdf = true
                    )
                }
                providerByType(provider).exportGoogleDocToOffice(
                    accountId = accountId,
                    fileId = item.id,
                    targetMimeType = "application/pdf",
                    destFile = pdfDest,
                    onProgress = onProgress
                )
                if (helper.isPdfFile(pdfDest)) {
                    return PreparedPreview.LocalFile(
                        file = pdfDest,
                        resolvedKind = th.gigabeat.wpscloudbridge.util.PreviewKind.PDF,
                        isCloudConvertedPdf = true
                    )
                }
                return PreparedPreview.InfoOnly
            }

            if (provider == CloudProviderType.ONEDRIVE) {
                val localTracked = tracked ?: trackedFileDao.getByKey(TrackedFileEntity.keyOf(accountId, item.id))
                val isLocallyModified = localTracked != null && localTracked.syncStatus != SyncStatus.SYNCED
                if (!isLocallyModified) {
                    if (helper.isPdfFile(pdfDest)) {
                        return PreparedPreview.LocalFile(
                            file = pdfDest,
                            resolvedKind = th.gigabeat.wpscloudbridge.util.PreviewKind.PDF,
                            isCloudConvertedPdf = true
                        )
                    }
                    val converted = runCatching {
                        providerByType(provider).downloadPreviewPdf(accountId, item.id, pdfDest, onProgress)
                    }.getOrDefault(false)
                    if (converted && helper.isPdfFile(pdfDest)) {
                        return PreparedPreview.LocalFile(
                            file = pdfDest,
                            resolvedKind = th.gigabeat.wpscloudbridge.util.PreviewKind.PDF,
                            isCloudConvertedPdf = true
                        )
                    }
                }
            }

            // Hybrid offline/local fallback: pure-Kotlin OOXML parser for .docx / .xlsx / .pptx
            if (helper.isOoxmlFile(item.name)) {
                val file = prepareLocalFileForPreview(accountId, provider, item, tracked, sourcePathDisplay, onProgress)
                return PreparedPreview.LocalFile(
                    file = file,
                    resolvedKind = th.gigabeat.wpscloudbridge.util.PreviewKind.OFFICE,
                    isCloudConvertedPdf = false
                )
            }
            return PreparedPreview.InfoOnly
        }

        val file = prepareLocalFileForPreview(accountId, provider, item, tracked, sourcePathDisplay, onProgress)
        return PreparedPreview.LocalFile(file, requestedKind)
    }

    suspend fun prepareLocalFileForPreview(
        accountId: String,
        provider: CloudProviderType,
        item: CloudItem,
        tracked: TrackedFileEntity?,
        sourcePathDisplay: String = "",
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File {
        if (provider == CloudProviderType.LOCAL_STORAGE) {
            val file = File(item.id)
            if (!file.exists() || !file.isFile) {
                throw java.io.IOException(context.appString(R.string.local_not_found, item.name))
            }
            return file
        }
        val localKey = TrackedFileEntity.keyOf(accountId, item.id)
        val localTracked = tracked ?: trackedFileDao.getByKey(localKey)
        if (localTracked != null) {
            val cached = File(localTracked.localPath)
            if (cached.isFile && (isRemoteUnchanged(localTracked, item) || localTracked.syncStatus != SyncStatus.SYNCED)) {
                trackedFileDao.touchOpened(localTracked.localKey)
                return cached
            }
        }
        val destFile = cacheManager.localFileFor(accountId, item.id, item.name)
        destFile.parentFile?.mkdirs()
        val meta = providerByType(provider).downloadFile(accountId, item.id, destFile, onProgress)
        val hash = withContext(Dispatchers.IO) { FileUtils.sha256(destFile) }
        val now = System.currentTimeMillis()
        val resolvedSourcePath = resolveSourcePathDisplay(
            explicitPath = sourcePathDisplay,
            itemPath = meta.pathDisplay.ifBlank { item.pathDisplay },
            existingPath = localTracked?.remotePathDisplay.orEmpty(),
            fileName = meta.name
        )
        val entity = TrackedFileEntity(
            localKey = localKey,
            accountId = accountId,
            provider = provider,
            remoteFileId = meta.id,
            parentRemoteId = meta.parentId ?: item.parentId ?: localTracked?.parentRemoteId,
            remotePathDisplay = resolvedSourcePath,
            fileName = meta.name,
            mimeType = meta.mimeType.ifBlank { FileUtils.mimeTypeForFileName(meta.name) },
            localPath = destFile.absolutePath,
            remoteEtag = meta.eTag,
            remoteRevisionId = meta.headRevisionId,
            remoteMd5 = meta.md5Checksum,
            remoteModifiedAt = meta.modifiedTimeMillis,
            lastSyncedSha256 = hash,
            fileSizeBytes = destFile.length(),
            syncStatus = SyncStatus.SYNCED,
            lastError = null,
            isPinned = localTracked?.isPinned ?: false,
            lastOpenedAt = now,
            lastSyncedAt = now
        )
        trackedFileDao.upsert(entity)
        runCatching { runScheduledCleanup() }
        return destFile
    }

    private suspend fun openLocalStorageFile(
        item: CloudItem,
        target: OpenTarget = OpenTarget.DEFAULT
    ): OpenOutcome {
        val localFile = File(item.id)
        if (!localFile.exists() || !localFile.isFile) {
            return OpenOutcome.Error(context.appString(R.string.local_not_found, item.name))
        }
        val mime = item.mimeType.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: FileUtils.mimeTypeForFileName(localFile.name)
        return when (target) {
            OpenTarget.APP_CHOOSER -> {
                when (val launch = wpsLauncher.openWithChooser(localFile, mime)) {
                    is WpsLauncher.LaunchResult.Success -> OpenOutcome.OpenedExternal(localFile.name)
                    is WpsLauncher.LaunchResult.Failure -> OpenOutcome.Error(launch.message, launch.cause)
                }
            }
            OpenTarget.SYSTEM_APP -> {
                when (val launch = wpsLauncher.openWithSystemApp(localFile, mime)) {
                    is WpsLauncher.LaunchResult.Success -> OpenOutcome.OpenedExternal(localFile.name)
                    is WpsLauncher.LaunchResult.Failure -> OpenOutcome.Error(launch.message, launch.cause)
                }
            }
            OpenTarget.DEFAULT -> {
                if (CloudItem.isWpsDocument(item.name, mime)) {
                    when (val launch = wpsLauncher.openInWps(localFile, mime)) {
                        is WpsLauncher.LaunchResult.Success -> OpenOutcome.OpenedLocalInWps(localFile, launch.mode)
                        is WpsLauncher.LaunchResult.Failure -> OpenOutcome.Error(launch.message, launch.cause)
                    }
                } else {
                    when (val launch = wpsLauncher.openWithSystemApp(localFile, mime)) {
                        is WpsLauncher.LaunchResult.Success -> OpenOutcome.OpenedExternal(localFile.name)
                        is WpsLauncher.LaunchResult.Failure -> OpenOutcome.Error(launch.message, launch.cause)
                    }
                }
            }
        }
    }

    private suspend fun createNewLocalFile(
        parentFolderId: String?,
        docType: NewDocumentType,
        rawName: String
    ): OpenOutcome {
        val provider = providerByType(CloudProviderType.LOCAL_STORAGE)
        val cleanBase = FileUtils.sanitizeFileName(rawName.trim())
        val finalName = if (cleanBase.endsWith(".${docType.extension}", ignoreCase = true)) {
            cleanBase
        } else {
            "$cleanBase.${docType.extension}"
        }
        val tempFile = File(File(context.cacheDir, "new_docs").apply { mkdirs() }, finalName)
        return try {
            val existingLower = provider.listChildren(LocalStorageProvider.LOCAL_ACCOUNT_ID, parentFolderId)
                .mapTo(mutableSetOf()) { it.name.lowercase(java.util.Locale.ROOT) }
            val uniqueName = generateUniqueName(finalName, isFolder = false, existingLowerNames = existingLower)
            templateProvider.copyTemplateTo(docType, tempFile)
            val created = provider.uploadNewFile(
                accountId = LocalStorageProvider.LOCAL_ACCOUNT_ID,
                parentFolderId = parentFolderId,
                fileName = uniqueName,
                mimeType = docType.mimeType,
                sourceFile = tempFile
            )
            tempFile.delete()
            val createdFile = File(created.id)
            when (val launch = wpsLauncher.openInWps(createdFile, docType.mimeType)) {
                is WpsLauncher.LaunchResult.Success -> OpenOutcome.OpenedLocalInWps(createdFile, launch.mode)
                is WpsLauncher.LaunchResult.Failure -> OpenOutcome.Error(launch.message, launch.cause)
            }
        } catch (e: Exception) {
            tempFile.delete()
            OpenOutcome.Error(context.appString(R.string.new_file_error, e.message.orEmpty()), e)
        }
    }

    private suspend fun launchAndTrack(
        tracked: TrackedFileEntity,
        localFile: File,
        target: OpenTarget = OpenTarget.DEFAULT
    ): OpenOutcome {
        ensureWatcherRunning()
        fileObserver.ensureWatching(localFile)
        trackedFileDao.upsert(tracked)

        val resolvedMime = tracked.mimeType.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: FileUtils.mimeTypeForFileName(localFile.name)
        val isWpsDoc = CloudItem.isWpsDocument(tracked.fileName, resolvedMime)
        if (isWpsDoc) {
            _activeTrackedFileKey.value = tracked.localKey
        }

        return when (target) {
            OpenTarget.APP_CHOOSER -> {
                when (val launch = wpsLauncher.openWithChooser(localFile, resolvedMime)) {
                    is WpsLauncher.LaunchResult.Success -> OpenOutcome.OpenedExternal(tracked.fileName)
                    is WpsLauncher.LaunchResult.Failure -> OpenOutcome.Error(launch.message, launch.cause)
                }
            }
            OpenTarget.SYSTEM_APP -> {
                when (val launch = wpsLauncher.openWithSystemApp(localFile, resolvedMime)) {
                    is WpsLauncher.LaunchResult.Success -> OpenOutcome.OpenedExternal(tracked.fileName)
                    is WpsLauncher.LaunchResult.Failure -> OpenOutcome.Error(launch.message, launch.cause)
                }
            }
            OpenTarget.DEFAULT -> {
                if (isWpsDoc) {
                    when (val launch = wpsLauncher.openInWps(localFile, resolvedMime)) {
                        is WpsLauncher.LaunchResult.Success -> OpenOutcome.OpenedInWps(tracked, launch.mode)
                        is WpsLauncher.LaunchResult.Failure -> OpenOutcome.Error(launch.message, launch.cause)
                    }
                } else {
                    when (val launch = wpsLauncher.openWithSystemApp(localFile, resolvedMime)) {
                        is WpsLauncher.LaunchResult.Success -> OpenOutcome.OpenedExternal(tracked.fileName)
                        is WpsLauncher.LaunchResult.Failure -> OpenOutcome.Error(launch.message, launch.cause)
                    }
                }
            }
        }
    }

    private fun resolveSourcePathDisplay(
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
