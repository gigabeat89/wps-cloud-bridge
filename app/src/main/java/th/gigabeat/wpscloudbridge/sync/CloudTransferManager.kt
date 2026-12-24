package th.gigabeat.wpscloudbridge.sync

import android.content.Context
import android.util.Log
import th.gigabeat.wpscloudbridge.util.DiagLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.util.FileUtils
import th.gigabeat.wpscloudbridge.appString
import th.gigabeat.wpscloudbridge.data.cloud.OneDriveTrashStore
import th.gigabeat.wpscloudbridge.data.local.SettingsRepository
import th.gigabeat.wpscloudbridge.data.local.LocalStorageProvider
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileDao
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.cloud.CloudProvider
import th.gigabeat.wpscloudbridge.domain.model.Breadcrumb
import th.gigabeat.wpscloudbridge.domain.model.ClipboardItem
import th.gigabeat.wpscloudbridge.domain.model.ClipboardMode
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.DuplicatePrompt
import th.gigabeat.wpscloudbridge.domain.model.DuplicateResolution
import th.gigabeat.wpscloudbridge.domain.model.FileClipboard
import th.gigabeat.wpscloudbridge.domain.model.GoogleNativeCrossCloudChoice
import th.gigabeat.wpscloudbridge.domain.model.GoogleNativePrompt
import th.gigabeat.wpscloudbridge.domain.model.IncomingShareBatch
import th.gigabeat.wpscloudbridge.domain.model.TransferOperation
import th.gigabeat.wpscloudbridge.domain.model.TransferState
import th.gigabeat.wpscloudbridge.domain.model.TransferSummary
import th.gigabeat.wpscloudbridge.domain.model.exportedOfficeName
import th.gigabeat.wpscloudbridge.domain.model.generateUniqueName
import th.gigabeat.wpscloudbridge.domain.model.isGoogleUnsupportedNative
import th.gigabeat.wpscloudbridge.domain.model.isSelfOrDescendantDestination
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.coroutineContext

class CloudTransferManager(
    private val context: Context,
    private val trackedFileDao: TrackedFileDao,
    private val settingsRepository: SettingsRepository,
    private val providerByType: (CloudProviderType) -> CloudProvider,
    private val oneDriveTrashStore: OneDriveTrashStore? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(TransferState())
    val state: StateFlow<TransferState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<TransferSummary>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private var activeJob: Job? = null
    private var pendingGoogleNative: CompletableDeferred<GoogleNativeCrossCloudChoice?>? = null
    private var pendingDuplicate: CompletableDeferred<Pair<DuplicateResolution, Boolean>?>? = null
    private var lastNotificationUpdateMs: Long = 0L

    fun startPaste(
        clipboard: FileClipboard,
        destAccount: AccountEntity,
        destFolderId: String?,
        destBreadcrumbs: List<Breadcrumb>,
        clearClipboardOnComplete: Boolean = true
    ): Boolean {
        if (_state.value.isRunning || clipboard.items.isEmpty()) return false
        val op = if (clipboard.mode == ClipboardMode.MOVE) TransferOperation.MOVE else TransferOperation.COPY
        val isCrossAccount = clipboard.sourceAccountId != destAccount.id
        val involvesLocal = !clipboard.sourceProvider.isCloud || !destAccount.provider.isCloud

        activeJob = scope.launch {
            val stats = MutableStats()
            var applyAllResolution: DuplicateResolution? = null
            var clearClipboard = false
            val tempDir = File(context.cacheDir, "transfer_tmp/${UUID.randomUUID()}")
            try {
                updateProgress(
                    TransferState(
                        isRunning = true,
                        operation = op,
                        isCrossCloud = isCrossAccount,
                        involvesLocal = involvesLocal,
                        phaseLabel = context.appString(R.string.transfer_preparing),
                        totalItems = clipboard.items.size
                    ),
                    forceNotify = true
                )

                val sourceProvider = providerByType(clipboard.sourceProvider)
                val destProvider = providerByType(destAccount.provider)

                val duplicateResolver: suspend (String, Boolean, CloudItem, Int) -> DuplicateResolution = { name, isFolder, existing, remaining ->
                    applyAllResolution ?: run {
                        val decision = awaitDuplicateDecision(
                            DuplicatePrompt(
                                itemName = name,
                                isFolder = isFolder,
                                existingItem = existing,
                                remainingCount = remaining
                            )
                        ) ?: throw CancellationException("User cancelled transfer")
                        if (decision.second) {
                            applyAllResolution = decision.first
                        }
                        decision.first
                    }
                }

                if (isCrossAccount) {
                    val scanResult = scanTree(sourceProvider, clipboard.sourceAccountId, clipboard.items)
                    val googleNativeChoice = if (scanResult.googleNativeNames.isNotEmpty()) {
                        awaitGoogleNativeDecision(
                            GoogleNativePrompt(
                                mode = clipboard.mode,
                                count = scanResult.googleNativeNames.size,
                                sampleNames = scanResult.googleNativeNames.take(3),
                                targetProviderName = if (destAccount.provider == CloudProviderType.LOCAL_STORAGE) {
                            context.appString(R.string.local_storage)
                        } else {
                            destAccount.provider.displayName
                        }
                            )
                        ) ?: throw CancellationException("User cancelled transfer")
                    } else {
                        GoogleNativeCrossCloudChoice.EXPORT_TO_OFFICE
                    }

                    val totalWork = scanResult.totalFiles.coerceAtLeast(clipboard.items.size)
                    _state.update { it.copy(totalItems = totalWork, completedItems = 0) }
                    tempDir.mkdirs()

                    val destChildren = loadChildrenMap(destProvider, destAccount.id, destFolderId)
                    for (node in scanResult.nodes) {
                        coroutineContext.ensureActive()
                        transferCrossAccountNode(
                            node = node,
                            mode = clipboard.mode,
                            sourceProvider = sourceProvider,
                            sourceAccountId = clipboard.sourceAccountId,
                            destProvider = destProvider,
                            destAccountId = destAccount.id,
                            destFolderId = destFolderId,
                            destChildren = destChildren,
                            googleNativeChoice = googleNativeChoice,
                            tempDir = tempDir,
                            stats = stats,
                            resolveDuplicate = duplicateResolver
                        )
                    }
                    clearClipboard = clearClipboardOnComplete && clipboard.mode == ClipboardMode.MOVE && stats.failed == 0 && stats.skipped == 0
                } else if (clipboard.mode == ClipboardMode.MOVE) {
                    val destChildren = loadChildrenMap(destProvider, destAccount.id, destFolderId)
                    val total = clipboard.items.size
                    _state.update { it.copy(totalItems = total, completedItems = 0) }

                    clipboard.items.forEachIndexed { index, clipItem ->
                        coroutineContext.ensureActive()
                        val item = clipItem.item
                        val remaining = (total - index - 1).coerceAtLeast(0)
                        updateProgress(
                            _state.value.copy(
                                currentItemName = item.name,
                                phaseLabel = context.appString(R.string.transfer_moving),
                                completedItems = index,
                                totalItems = total,
                                currentItemProgress = null
                            ),
                            forceNotify = true
                        )
                        try {
                            if (item.isFolder && isSelfOrDescendantDestination(item.id, destFolderId, destBreadcrumbs)) {
                                stats.failed++
                                stats.recordError(context.appString(R.string.transfer_into_self_error, item.name))
                            } else if ((item.parentId ?: clipItem.sourceParentId) == destFolderId) {
                                stats.skipped++
                            } else {
                                moveSameAccountItem(
                                    provider = destProvider,
                                    accountId = destAccount.id,
                                    item = item,
                                    sourceParentId = item.parentId ?: clipItem.sourceParentId,
                                    destFolderId = destFolderId,
                                    destBreadcrumbs = destBreadcrumbs,
                                    destChildren = destChildren,
                                    remaining = remaining,
                                    stats = stats,
                                    resolveDuplicate = duplicateResolver
                                )
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            stats.failed++
                            stats.recordError(e.message ?: item.name)
                        }
                        _state.update { it.copy(completedItems = index + 1) }
                    }
                    clearClipboard = clearClipboardOnComplete && stats.failed == 0
                } else {
                    // Same-account COPY
                    val validItems = mutableListOf<ClipboardItem>()
                    for (clipItem in clipboard.items) {
                        if (clipItem.item.isFolder && isSelfOrDescendantDestination(clipItem.item.id, destFolderId, destBreadcrumbs)) {
                            stats.failed++
                            stats.recordError(context.appString(R.string.transfer_into_self_error, clipItem.item.name))
                        } else {
                            validItems += clipItem
                        }
                    }
                    if (validItems.isNotEmpty()) {
                        val scanResult = scanTree(sourceProvider, clipboard.sourceAccountId, validItems, localCopy = true)
                        val totalWork = scanResult.totalFiles.coerceAtLeast(validItems.size)
                        _state.update { it.copy(totalItems = totalWork, completedItems = 0) }
                        val destChildren = loadChildrenMap(destProvider, destAccount.id, destFolderId)
                        for (node in scanResult.nodes) {
                            coroutineContext.ensureActive()
                            copySameAccountNode(
                                node = node,
                                provider = destProvider,
                                accountId = destAccount.id,
                                destFolderId = destFolderId,
                                destChildren = destChildren,
                                stats = stats,
                                resolveDuplicate = duplicateResolver
                            )
                        }
                    }
                    clearClipboard = false
                }

                _events.emit(
                    TransferSummary(
                        operation = op,
                        succeeded = stats.succeeded,
                        skipped = stats.skipped,
                        failed = stats.failed,
                        cancelled = false,
                        firstError = stats.firstError,
                        destAccountId = destAccount.id,
                        destFolderId = destFolderId,
                        clearClipboard = clearClipboard,
                        isLocalAccount = !destAccount.provider.isCloud
                    )
                )
            } catch (_: CancellationException) {
                _events.emit(
                    TransferSummary(
                        operation = op,
                        succeeded = stats.succeeded,
                        skipped = stats.skipped,
                        failed = stats.failed,
                        cancelled = true,
                        firstError = stats.firstError,
                        destAccountId = destAccount.id,
                        destFolderId = destFolderId,
                        clearClipboard = false,
                        isLocalAccount = !destAccount.provider.isCloud
                    )
                )
            } catch (e: Exception) {
                stats.failed++
                stats.recordError(e.message)
                _events.emit(
                    TransferSummary(
                        operation = op,
                        succeeded = stats.succeeded,
                        skipped = stats.skipped,
                        failed = stats.failed,
                        cancelled = false,
                        firstError = stats.firstError,
                        destAccountId = destAccount.id,
                        destFolderId = destFolderId,
                        clearClipboard = false,
                        isLocalAccount = !destAccount.provider.isCloud
                    )
                )
            } finally {
                tempDir.deleteRecursively()
                clearPendingPrompts()
                _state.value = TransferState()
                TransferForegroundService.stop(context)
            }
        }
        return true
    }

    fun startDelete(account: AccountEntity, items: List<CloudItem>): Boolean {
        if (_state.value.isRunning || items.isEmpty()) return false
        activeJob = scope.launch {
            val stats = MutableStats()
            val provider = providerByType(account.provider)
            val total = items.size
            val isLocalAccount = !account.provider.isCloud
            try {
                updateProgress(
                    TransferState(
                        isRunning = true,
                        operation = TransferOperation.DELETE,
                        involvesLocal = isLocalAccount,
                        phaseLabel = context.appString(if (isLocalAccount) R.string.deleting_local else R.string.trashing),
                        totalItems = total
                    ),
                    forceNotify = true
                )
                items.forEachIndexed { index, item ->
                    coroutineContext.ensureActive()
                    updateProgress(
                        _state.value.copy(
                            currentItemName = item.name,
                            completedItems = index,
                            totalItems = total,
                            currentItemProgress = index.toFloat() / total.coerceAtLeast(1)
                        ),
                        forceNotify = true
                    )
                    try {
                        provider.moveToTrash(account.id, item.id)
                        if (account.provider == CloudProviderType.ONEDRIVE) {
                            oneDriveTrashStore?.recordTrashed(account.id, item)
                        }
                        cleanupTrashedLocalState(account.id, item)
                        stats.succeeded++
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        stats.failed++
                        stats.recordError(e.message ?: item.name)
                    }
                    _state.update { it.copy(completedItems = index + 1) }
                }
                _events.emit(
                    TransferSummary(
                        operation = TransferOperation.DELETE,
                        succeeded = stats.succeeded,
                        skipped = stats.skipped,
                        failed = stats.failed,
                        cancelled = false,
                        firstError = stats.firstError,
                        destAccountId = account.id,
                        isLocalAccount = isLocalAccount
                    )
                )
            } catch (_: CancellationException) {
                _events.emit(
                    TransferSummary(
                        operation = TransferOperation.DELETE,
                        succeeded = stats.succeeded,
                        skipped = stats.skipped,
                        failed = stats.failed,
                        cancelled = true,
                        firstError = stats.firstError,
                        destAccountId = account.id,
                        isLocalAccount = isLocalAccount
                    )
                )
            } finally {
                _state.value = TransferState()
                TransferForegroundService.stop(context)
            }
        }
        return true
    }

    fun startIncomingUpload(
        batch: IncomingShareBatch,
        destAccount: AccountEntity,
        destFolderId: String?,
        openAfterUpload: Boolean = false
    ): Boolean {
        if (_state.value.isRunning || batch.files.isEmpty()) return false
        activeJob = scope.launch {
            val stats = MutableStats()
            val uploadedItems = mutableListOf<CloudItem>()
            var applyAllResolution: DuplicateResolution? = null
            var clearIncoming = false
            val isLocalAccount = !destAccount.provider.isCloud
            val destProvider = providerByType(destAccount.provider)
            val total = batch.files.size
            try {
                updateProgress(
                    TransferState(
                        isRunning = true,
                        operation = TransferOperation.UPLOAD,
                        isCrossCloud = false,
                        involvesLocal = isLocalAccount,
                        phaseLabel = context.appString(R.string.transfer_preparing),
                        totalItems = total
                    ),
                    forceNotify = true
                )

                val destChildren = loadChildrenMap(destProvider, destAccount.id, destFolderId)
                val duplicateResolver: suspend (String, Boolean, CloudItem, Int) -> DuplicateResolution = { name, isFolder, existing, remaining ->
                    applyAllResolution ?: run {
                        val decision = awaitDuplicateDecision(
                            DuplicatePrompt(
                                itemName = name,
                                isFolder = isFolder,
                                existingItem = existing,
                                remainingCount = remaining
                            )
                        ) ?: throw CancellationException("User cancelled upload")
                        if (decision.second) {
                            applyAllResolution = decision.first
                        }
                        decision.first
                    }
                }

                batch.files.forEachIndexed { index, staged ->
                    coroutineContext.ensureActive()
                    val remaining = (total - index - 1).coerceAtLeast(0)
                    updateProgress(
                        _state.value.copy(
                            currentItemName = staged.displayName,
                            phaseLabel = context.appString(if (isLocalAccount) R.string.transfer_saving_local else R.string.transfer_uploading),
                            completedItems = index,
                            totalItems = total,
                            currentItemProgress = 0f
                        ),
                        forceNotify = true
                    )
                    try {
                        val existing = destChildren[staged.displayName.lowercase(Locale.ROOT)]
                        val resolution = if (existing != null) {
                            duplicateResolver(staged.displayName, false, existing, remaining)
                        } else null

                        val progressCallback: (Long, Long) -> Unit = { written, totalBytes ->
                            val frac = if (totalBytes > 0L) (written.toFloat() / totalBytes).coerceIn(0f, 1f) else null
                            updateProgress(
                                _state.value.copy(
                                    currentItemName = staged.displayName,
                                    phaseLabel = context.appString(if (isLocalAccount) R.string.transfer_saving_local else R.string.transfer_uploading),
                                    completedItems = index,
                                    totalItems = total,
                                    currentItemProgress = frac
                                )
                            )
                        }

                        val created: CloudItem? = when (resolution) {
                            DuplicateResolution.SKIP -> {
                                stats.skipped++
                                null
                            }
                            DuplicateResolution.OVERWRITE -> {
                                if (existing != null && !existing.isFolder) {
                                    destProvider.replaceFileContent(
                                        accountId = destAccount.id,
                                        fileId = existing.id,
                                        mimeType = staged.mimeType,
                                        sourceFile = staged.file,
                                        onProgress = progressCallback
                                    )
                                } else {
                                    val uniqueName = generateUniqueName(staged.displayName, false, destChildren.keys)
                                    destProvider.uploadNewFile(
                                        accountId = destAccount.id,
                                        parentFolderId = destFolderId,
                                        fileName = uniqueName,
                                        mimeType = staged.mimeType,
                                        sourceFile = staged.file,
                                        onProgress = progressCallback
                                    )
                                }
                            }
                            DuplicateResolution.KEEP_BOTH -> {
                                val uniqueName = generateUniqueName(staged.displayName, false, destChildren.keys)
                                destProvider.uploadNewFile(
                                    accountId = destAccount.id,
                                    parentFolderId = destFolderId,
                                    fileName = uniqueName,
                                    mimeType = staged.mimeType,
                                    sourceFile = staged.file,
                                    onProgress = progressCallback
                                )
                            }
                            null -> {
                                destProvider.uploadNewFile(
                                    accountId = destAccount.id,
                                    parentFolderId = destFolderId,
                                    fileName = staged.displayName,
                                    mimeType = staged.mimeType,
                                    sourceFile = staged.file,
                                    onProgress = progressCallback
                                )
                            }
                        }

                        if (created != null) {
                            destChildren[created.name.lowercase(Locale.ROOT)] = created
                            uploadedItems += created
                            stats.succeeded++
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        stats.failed++
                        stats.recordError(e.message ?: staged.displayName)
                    }
                    _state.update { it.copy(completedItems = index + 1, currentItemProgress = null) }
                }

                clearIncoming = stats.failed == 0
                if (clearIncoming) {
                    batch.sessionDir.deleteRecursively()
                }
                _events.emit(
                    TransferSummary(
                        operation = TransferOperation.UPLOAD,
                        succeeded = stats.succeeded,
                        skipped = stats.skipped,
                        failed = stats.failed,
                        cancelled = false,
                        firstError = stats.firstError,
                        destAccountId = destAccount.id,
                        destFolderId = destFolderId,
                        clearIncomingShare = clearIncoming,
                        openAfterUpload = openAfterUpload,
                        uploadedItems = uploadedItems.toList(),
                        isLocalAccount = isLocalAccount
                    )
                )
            } catch (_: CancellationException) {
                _events.emit(
                    TransferSummary(
                        operation = TransferOperation.UPLOAD,
                        succeeded = stats.succeeded,
                        skipped = stats.skipped,
                        failed = stats.failed,
                        cancelled = true,
                        firstError = stats.firstError,
                        destAccountId = destAccount.id,
                        destFolderId = destFolderId,
                        clearIncomingShare = false,
                        isLocalAccount = isLocalAccount
                    )
                )
            } catch (e: Exception) {
                stats.failed++
                stats.recordError(e.message)
                _events.emit(
                    TransferSummary(
                        operation = TransferOperation.UPLOAD,
                        succeeded = stats.succeeded,
                        skipped = stats.skipped,
                        failed = stats.failed,
                        cancelled = false,
                        firstError = stats.firstError,
                        destAccountId = destAccount.id,
                        destFolderId = destFolderId,
                        clearIncomingShare = false,
                        isLocalAccount = isLocalAccount
                    )
                )
            } finally {
                clearPendingPrompts()
                _state.value = TransferState()
                TransferForegroundService.stop(context)
            }
        }
        return true
    }

    fun resolveGoogleNativePrompt(choice: GoogleNativeCrossCloudChoice?) {
        val deferred = pendingGoogleNative
        pendingGoogleNative = null
        _state.update { it.copy(googleNativePrompt = null) }
        deferred?.complete(choice)
    }

    fun resolveDuplicatePrompt(resolution: DuplicateResolution?, applyToAll: Boolean) {
        val deferred = pendingDuplicate
        pendingDuplicate = null
        _state.update { it.copy(duplicatePrompt = null) }
        deferred?.complete(resolution?.let { it to applyToAll })
    }

    fun setMinimized(minimized: Boolean) {
        _state.update { it.copy(isMinimized = minimized) }
    }

    fun cancel() {
        clearPendingPrompts()
        activeJob?.cancel()
    }

    private fun clearPendingPrompts() {
        pendingGoogleNative?.complete(null)
        pendingGoogleNative = null
        pendingDuplicate?.complete(null)
        pendingDuplicate = null
    }

    private suspend fun awaitGoogleNativeDecision(prompt: GoogleNativePrompt): GoogleNativeCrossCloudChoice? {
        val deferred = CompletableDeferred<GoogleNativeCrossCloudChoice?>()
        pendingGoogleNative = deferred
        _state.update { it.copy(googleNativePrompt = prompt, isMinimized = false) }
        return deferred.await()
    }

    private suspend fun awaitDuplicateDecision(prompt: DuplicatePrompt): Pair<DuplicateResolution, Boolean>? {
        val deferred = CompletableDeferred<Pair<DuplicateResolution, Boolean>?>()
        pendingDuplicate = deferred
        _state.update { it.copy(duplicatePrompt = prompt, isMinimized = false) }
        return deferred.await()
    }

    private suspend fun CloudProvider.transferChildrenForCopy(accountId: String, id: String?) =
        if (this is LocalStorageProvider) transferChildren(id) else listChildren(accountId, id)

    private suspend fun CloudProvider.finishFolderMove(accountId: String, id: String) {
        if (this is LocalStorageProvider) removeEmptySource(id)
        else {
            if (listChildren(accountId, id).isNotEmpty()) throw java.io.IOException("Folder not empty")
            moveToTrash(accountId, id)
        }
    }

    private suspend fun overwriteFile(
        provider: CloudProvider, accountId: String, source: CloudItem, existing: CloudItem, move: Boolean
    ): CloudItem {
        if (provider is LocalStorageProvider) return provider.overwriteLocal(source.id, existing.id, move)
        // OneDrive can update the destination in place. Keep both originals until the upload commits.
        val temp = File.createTempFile("bridge_replace_", ".part", context.cacheDir)
        try {
            val meta = provider.downloadFile(accountId, source.id, temp)
            coroutineContext.ensureActive()
            val updated = provider.replaceFileContent(accountId, existing.id, source.mimeType, temp)
            if (move) {
                coroutineContext.ensureActive()
                val current = provider.getMetadata(accountId, source.id)
                if (current.eTag != meta.eTag || current.modifiedTimeMillis != meta.modifiedTimeMillis) {
                    throw java.io.IOException("Source changed: ${source.name}")
                }
                provider.moveToTrash(accountId, source.id)
                oneDriveTrashStore?.recordTrashed(accountId, source)
                cleanupTrashedLocalState(accountId, source)
            }
            return updated
        } finally {
            temp.delete()
        }
    }

    private suspend fun moveSameAccountItem(
        provider: CloudProvider,
        accountId: String,
        item: CloudItem,
        sourceParentId: String?,
        destFolderId: String?,
        destBreadcrumbs: List<Breadcrumb>,
        destChildren: MutableMap<String, CloudItem>,
        remaining: Int,
        stats: MutableStats,
        resolveDuplicate: suspend (String, Boolean, CloudItem, Int) -> DuplicateResolution
    ): Boolean {
        val existing = destChildren[item.name.lowercase(Locale.ROOT)]
        if (existing != null && existing.id != item.id) {
            when (resolveDuplicate(item.name, item.isFolder, existing, remaining)) {
                DuplicateResolution.SKIP -> {
                    stats.skipped++
                    return false
                }
                DuplicateResolution.KEEP_BOTH -> {
                    val unique = generateUniqueName(item.name, item.isFolder, destChildren.keys)
                    val moved = provider.moveItem(accountId, item.id, destFolderId, sourceParentId, unique)
                    destChildren[unique.lowercase(Locale.ROOT)] = moved
                    onSameAccountMoved(accountId, item, moved, destBreadcrumbs)
                    stats.succeeded++
                    return true
                }
                DuplicateResolution.OVERWRITE -> {
                    if (item.isFolder && existing.isFolder) {
                        val existingChildren = loadChildrenMap(provider, accountId, existing.id)
                        val sourceChildren = provider.transferChildrenForCopy(accountId, item.id)
                        val mergedCrumbs = destBreadcrumbs + Breadcrumb(existing.id, existing.name)
                        var allMoved = true
                        sourceChildren.forEachIndexed { idx, child ->
                            coroutineContext.ensureActive()
                            val childMoved = moveSameAccountItem(
                                provider = provider,
                                accountId = accountId,
                                item = child,
                                sourceParentId = item.id,
                                destFolderId = existing.id,
                                destBreadcrumbs = mergedCrumbs,
                                destChildren = existingChildren,
                                remaining = (sourceChildren.size - idx - 1).coerceAtLeast(0),
                                stats = stats,
                                resolveDuplicate = resolveDuplicate
                            )
                            if (!childMoved) allMoved = false
                        }
                        if (allMoved) {
                            provider.finishFolderMove(accountId, item.id)
                            if (provider.type == CloudProviderType.ONEDRIVE) {
                                oneDriveTrashStore?.recordTrashed(accountId, item)
                            }
                            cleanupTrashedLocalState(accountId, item)
                        }
                        return allMoved
                    } else if (!item.isFolder && !existing.isFolder) {
                        val moved = if (provider.type == CloudProviderType.GOOGLE_DRIVE) {
                            val result = provider.moveItem(accountId, item.id, destFolderId, sourceParentId, null)
                            provider.moveToTrash(accountId, existing.id)
                            cleanupTrashedLocalState(accountId, existing)
                            result
                        } else {
                            overwriteFile(provider, accountId, item, existing, move = true)
                        }
                        destChildren[item.name.lowercase(Locale.ROOT)] = moved
                        onSameAccountMoved(accountId, item, moved, destBreadcrumbs)
                        stats.succeeded++
                        return true
                    } else {
                        // Type mismatch (file vs folder): safely keep both instead of destroying a folder
                        val unique = generateUniqueName(item.name, item.isFolder, destChildren.keys)
                        val moved = provider.moveItem(accountId, item.id, destFolderId, sourceParentId, unique)
                        destChildren[unique.lowercase(Locale.ROOT)] = moved
                        onSameAccountMoved(accountId, item, moved, destBreadcrumbs)
                        stats.succeeded++
                        return true
                    }
                }
            }
        }
        val moved = provider.moveItem(accountId, item.id, destFolderId, sourceParentId, null)
        destChildren[item.name.lowercase(Locale.ROOT)] = moved
        onSameAccountMoved(accountId, item, moved, destBreadcrumbs)
        stats.succeeded++
        return true
    }

    private suspend fun copySameAccountNode(
        node: TransferNode,
        provider: CloudProvider,
        accountId: String,
        destFolderId: String?,
        destChildren: MutableMap<String, CloudItem>,
        stats: MutableStats,
        resolveDuplicate: suspend (String, Boolean, CloudItem, Int) -> DuplicateResolution
    ) {
        coroutineContext.ensureActive()
        val item = node.item
        val remaining = (_state.value.totalItems - _state.value.completedItems - 1).coerceAtLeast(0)
        if (!item.isFolder) {
            updateProgress(
                _state.value.copy(
                    currentItemName = item.name,
                    phaseLabel = context.appString(R.string.transfer_copying),
                    currentItemProgress = null
                )
            )
            try {
                val existing = destChildren[item.name.lowercase(Locale.ROOT)]
                if (existing != null) {
                    when (resolveDuplicate(item.name, false, existing, remaining)) {
                        DuplicateResolution.SKIP -> {
                            stats.skipped++
                            advanceCompleted(1)
                            return
                        }
                        DuplicateResolution.KEEP_BOTH -> {
                            val unique = generateUniqueName(item.name, false, destChildren.keys)
                            val copied = provider.copyFile(accountId, item.id, destFolderId, unique)
                            destChildren[unique.lowercase(Locale.ROOT)] = copied
                            stats.succeeded++
                            advanceCompleted(1)
                            return
                        }
                        DuplicateResolution.OVERWRITE -> {
                            if (existing.id == item.id) {
                                stats.succeeded++
                                advanceCompleted(1)
                                return
                            }
                            if (!existing.isFolder) {
                                val copied = if (provider.type == CloudProviderType.GOOGLE_DRIVE) {
                                    val result = provider.copyFile(accountId, item.id, destFolderId, item.name)
                                    provider.moveToTrash(accountId, existing.id)
                                    cleanupTrashedLocalState(accountId, existing)
                                    result
                                } else {
                                    overwriteFile(provider, accountId, item, existing, move = false)
                                }
                                destChildren[item.name.lowercase(Locale.ROOT)] = copied
                                stats.succeeded++
                                advanceCompleted(1)
                                return
                            } else {
                                val unique = generateUniqueName(item.name, false, destChildren.keys)
                                val copied = provider.copyFile(accountId, item.id, destFolderId, unique)
                                destChildren[unique.lowercase(Locale.ROOT)] = copied
                                stats.succeeded++
                                advanceCompleted(1)
                                return
                            }
                        }
                    }
                }
                val copied = provider.copyFile(accountId, item.id, destFolderId, null)
                destChildren[item.name.lowercase(Locale.ROOT)] = copied
                stats.succeeded++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                stats.failed++
                stats.recordError(e.message ?: item.name)
            }
            advanceCompleted(1)
            return
        }

        // Folder copy (recursive so duplicate handling + Google Drive folders work identically)
        val folderNode = node as TransferNode.FolderNode
        val existing = destChildren[item.name.lowercase(Locale.ROOT)]
        val targetFolder: CloudItem
        val targetChildren: MutableMap<String, CloudItem>
        try {
            if (existing != null) {
                when (resolveDuplicate(item.name, true, existing, remaining)) {
                    DuplicateResolution.SKIP -> {
                        val skippedFiles = folderNode.fileCount.coerceAtLeast(1)
                        stats.skipped += skippedFiles
                        advanceCompleted(skippedFiles)
                        return
                    }
                    DuplicateResolution.KEEP_BOTH -> {
                        val unique = generateUniqueName(item.name, true, destChildren.keys)
                        targetFolder = provider.createFolder(accountId, destFolderId, unique)
                        destChildren[unique.lowercase(Locale.ROOT)] = targetFolder
                        targetChildren = mutableMapOf()
                    }
                    DuplicateResolution.OVERWRITE -> {
                        if (existing.isFolder) {
                            targetFolder = existing
                            targetChildren = loadChildrenMap(provider, accountId, existing.id)
                        } else {
                            val unique = generateUniqueName(item.name, true, destChildren.keys)
                            targetFolder = provider.createFolder(accountId, destFolderId, unique)
                            destChildren[unique.lowercase(Locale.ROOT)] = targetFolder
                            targetChildren = mutableMapOf()
                        }
                    }
                }
            } else {
                targetFolder = provider.createFolder(accountId, destFolderId, item.name)
                destChildren[item.name.lowercase(Locale.ROOT)] = targetFolder
                targetChildren = mutableMapOf()
            }
            if (folderNode.children.isEmpty()) {
                stats.succeeded++
                advanceCompleted(1)
                return
            }
            for (child in folderNode.children) {
                copySameAccountNode(child, provider, accountId, targetFolder.id, targetChildren, stats, resolveDuplicate)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            stats.failed++
            stats.recordError(e.message ?: item.name)
            advanceCompleted(folderNode.fileCount.coerceAtLeast(1))
        }
    }

    /**
     * Returns true ONLY if this node (and every child inside it) transferred completely without skips or failures,
     * which gates trashing the source folder during Cross-Cloud Move.
     */
    private suspend fun transferCrossAccountNode(
        node: TransferNode,
        mode: ClipboardMode,
        sourceProvider: CloudProvider,
        sourceAccountId: String,
        destProvider: CloudProvider,
        destAccountId: String,
        destFolderId: String?,
        destChildren: MutableMap<String, CloudItem>,
        googleNativeChoice: GoogleNativeCrossCloudChoice,
        tempDir: File,
        stats: MutableStats,
        resolveDuplicate: suspend (String, Boolean, CloudItem, Int) -> DuplicateResolution
    ): Boolean {
        coroutineContext.ensureActive()
        val item = node.item
        val remaining = (_state.value.totalItems - _state.value.completedItems - 1).coerceAtLeast(0)

        if (!item.isFolder) {
            if (isGoogleUnsupportedNative(item)) {
                stats.skipped++
                advanceCompleted(1)
                return false
            }
            val exportTarget = if (item.isGoogleNativeDoc) item.exportTarget else null
            if (item.isGoogleNativeDoc && googleNativeChoice == GoogleNativeCrossCloudChoice.SKIP) {
                stats.skipped++
                advanceCompleted(1)
                return false
            }

            val baseTargetName = if (exportTarget != null) {
                exportedOfficeName(item.name, exportTarget.extension)
            } else {
                item.name
            }
            val targetMime = exportTarget?.mimeType ?: item.mimeType
            var finalName = baseTargetName
            var overwriteTargetId: String? = null

            val existing = destChildren[baseTargetName.lowercase(Locale.ROOT)]
            if (existing != null) {
                when (resolveDuplicate(baseTargetName, false, existing, remaining)) {
                    DuplicateResolution.SKIP -> {
                        stats.skipped++
                        advanceCompleted(1)
                        return false
                    }
                    DuplicateResolution.KEEP_BOTH -> {
                        finalName = generateUniqueName(baseTargetName, false, destChildren.keys)
                    }
                    DuplicateResolution.OVERWRITE -> {
                        if (!existing.isFolder) {
                            overwriteTargetId = existing.id
                        } else {
                            finalName = generateUniqueName(baseTargetName, false, destChildren.keys)
                        }
                    }
                }
            }

            val isDirectLocalSource = sourceProvider.type == CloudProviderType.LOCAL_STORAGE && exportTarget == null
            val isLocalDest = destProvider.type == CloudProviderType.LOCAL_STORAGE
            val tempFile = if (isDirectLocalSource) File(item.id) else File(tempDir, "${UUID.randomUUID()}.part")
            try {
                if (!isDirectLocalSource) {
                    updateProgress(
                        _state.value.copy(
                            currentItemName = finalName,
                            phaseLabel = context.appString(R.string.transfer_downloading),
                            currentItemProgress = 0f
                        ),
                        forceNotify = true
                    )
                    val downloadWeight = if (isLocalDest) 0.85f else 0.5f
                    val downloadProgress: (Long, Long) -> Unit = { read, total ->
                        val frac = if (total > 0L) (read.toFloat() / total).coerceIn(0f, 1f) * downloadWeight else null
                        updateProgress(_state.value.copy(currentItemProgress = frac))
                    }
                    if (exportTarget != null) {
                        sourceProvider.exportGoogleDocToOffice(
                            accountId = sourceAccountId,
                            fileId = item.id,
                            targetMimeType = exportTarget.mimeType,
                            destFile = tempFile,
                            onProgress = downloadProgress
                        )
                    } else {
                        sourceProvider.downloadFile(
                            accountId = sourceAccountId,
                            fileId = item.id,
                            destFile = tempFile,
                            onProgress = downloadProgress
                        )
                    }
                }

                coroutineContext.ensureActive()
                val uploadBase = when {
                    isDirectLocalSource -> 0f
                    isLocalDest -> 0.85f
                    else -> 0.5f
                }
                val uploadWeight = 1f - uploadBase
                updateProgress(
                    _state.value.copy(
                        currentItemName = finalName,
                        phaseLabel = context.appString(
                            if (isLocalDest) R.string.transfer_saving_local else R.string.transfer_uploading
                        ),
                        currentItemProgress = uploadBase
                    ),
                    forceNotify = true
                )
                val uploadProgress: (Long, Long) -> Unit = { written, total ->
                    val frac = if (total > 0L) uploadBase + (written.toFloat() / total).coerceIn(0f, 1f) * uploadWeight else null
                    updateProgress(_state.value.copy(currentItemProgress = frac))
                }
                val localHash = if (isDirectLocalSource && mode == ClipboardMode.MOVE) FileUtils.sha256(tempFile) else ""
                val uploaded = if (overwriteTargetId != null) {
                    destProvider.replaceFileContent(
                        accountId = destAccountId,
                        fileId = overwriteTargetId,
                        mimeType = targetMime,
                        sourceFile = tempFile,
                        onProgress = uploadProgress
                    )
                } else {
                    destProvider.uploadNewFile(
                        accountId = destAccountId,
                        parentFolderId = destFolderId,
                        fileName = finalName,
                        mimeType = targetMime,
                        sourceFile = tempFile,
                        onProgress = uploadProgress
                    )
                }
                destChildren[finalName.lowercase(Locale.ROOT)] = uploaded

                // Safe Cross-Cloud Move: trash source ONLY AFTER destination upload succeeds!
                if (mode == ClipboardMode.MOVE) {
                    coroutineContext.ensureActive()
                    if (sourceProvider is LocalStorageProvider) {
                        sourceProvider.finishFileMove(item, localHash)
                    } else {
                        sourceProvider.moveToTrash(sourceAccountId, item.id)
                    }
                    if (sourceProvider.type == CloudProviderType.ONEDRIVE) {
                        oneDriveTrashStore?.recordTrashed(sourceAccountId, item)
                    }
                    cleanupTrashedLocalState(sourceAccountId, item)
                }

                stats.succeeded++
                advanceCompleted(1)
                return true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                stats.failed++
                stats.recordError(e.message ?: item.name)
                advanceCompleted(1)
                return false
            } finally {
                if (!isDirectLocalSource) {
                    tempFile.delete()
                }
            }
        }

        // Cross-cloud folder node
        val folderNode = node as TransferNode.FolderNode
        val existing = destChildren[item.name.lowercase(Locale.ROOT)]
        val targetFolder: CloudItem
        val targetChildren: MutableMap<String, CloudItem>
        try {
            if (existing != null) {
                when (resolveDuplicate(item.name, true, existing, remaining)) {
                    DuplicateResolution.SKIP -> {
                        val skippedFiles = folderNode.fileCount.coerceAtLeast(1)
                        stats.skipped += skippedFiles
                        advanceCompleted(skippedFiles)
                        return false
                    }
                    DuplicateResolution.KEEP_BOTH -> {
                        val unique = generateUniqueName(item.name, true, destChildren.keys)
                        targetFolder = destProvider.createFolder(destAccountId, destFolderId, unique)
                        destChildren[unique.lowercase(Locale.ROOT)] = targetFolder
                        targetChildren = mutableMapOf()
                    }
                    DuplicateResolution.OVERWRITE -> {
                        if (existing.isFolder) {
                            targetFolder = existing
                            targetChildren = loadChildrenMap(destProvider, destAccountId, existing.id)
                        } else {
                            val unique = generateUniqueName(item.name, true, destChildren.keys)
                            targetFolder = destProvider.createFolder(destAccountId, destFolderId, unique)
                            destChildren[unique.lowercase(Locale.ROOT)] = targetFolder
                            targetChildren = mutableMapOf()
                        }
                    }
                }
            } else {
                targetFolder = destProvider.createFolder(destAccountId, destFolderId, item.name)
                destChildren[item.name.lowercase(Locale.ROOT)] = targetFolder
                targetChildren = mutableMapOf()
            }

            if (folderNode.children.isEmpty()) {
                if (mode == ClipboardMode.MOVE) {
                    sourceProvider.finishFolderMove(sourceAccountId, item.id)
                    if (sourceProvider.type == CloudProviderType.ONEDRIVE) {
                        oneDriveTrashStore?.recordTrashed(sourceAccountId, item)
                    }
                    cleanupTrashedLocalState(sourceAccountId, item)
                }
                stats.succeeded++
                advanceCompleted(1)
                return true
            }

            var allChildrenComplete = true
            for (child in folderNode.children) {
                val ok = transferCrossAccountNode(
                    node = child,
                    mode = mode,
                    sourceProvider = sourceProvider,
                    sourceAccountId = sourceAccountId,
                    destProvider = destProvider,
                    destAccountId = destAccountId,
                    destFolderId = targetFolder.id,
                    destChildren = targetChildren,
                    googleNativeChoice = googleNativeChoice,
                    tempDir = tempDir,
                    stats = stats,
                    resolveDuplicate = resolveDuplicate
                )
                if (!ok) allChildrenComplete = false
            }

            if (mode == ClipboardMode.MOVE && allChildrenComplete) {
                sourceProvider.finishFolderMove(sourceAccountId, item.id)
                if (sourceProvider.type == CloudProviderType.ONEDRIVE) {
                    oneDriveTrashStore?.recordTrashed(sourceAccountId, item)
                }
                cleanupTrashedLocalState(sourceAccountId, item)
            }
            return allChildrenComplete
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            stats.failed++
            stats.recordError(e.message ?: item.name)
            advanceCompleted(folderNode.fileCount.coerceAtLeast(1))
            return false
        }
    }

    private suspend fun scanTree(
        provider: CloudProvider,
        accountId: String,
        items: List<ClipboardItem>,
        localCopy: Boolean = false
    ): ScanResult {
        val nodes = mutableListOf<TransferNode>()
        val googleNativeNames = mutableListOf<String>()
        var totalFiles = 0

        suspend fun buildNode(item: CloudItem): TransferNode {
            coroutineContext.ensureActive()
            if (!item.isFolder) {
                totalFiles++
                if (item.isGoogleNativeDoc) {
                    googleNativeNames += item.name
                }
                return TransferNode.FileNode(item)
            }
            val children = if (localCopy) provider.transferChildrenForCopy(accountId, item.id)
                else provider.listChildren(accountId, item.id)
            val childNodes = children.map { buildNode(it) }
            val subtreeFiles = childNodes.sumOf { it.fileCount }
            if (childNodes.isEmpty()) {
                totalFiles++ // count empty folder as 1 unit of work
            }
            return TransferNode.FolderNode(item, childNodes, subtreeFiles)
        }

        for (clip in items) {
            nodes += buildNode(clip.item)
        }
        return ScanResult(nodes, totalFiles, googleNativeNames)
    }

    private suspend fun loadChildrenMap(
        provider: CloudProvider,
        accountId: String,
        folderId: String?
    ): MutableMap<String, CloudItem> = provider.transferChildrenForCopy(accountId, folderId)
        .associateByTo(mutableMapOf()) { it.name.lowercase(Locale.ROOT) }

    private suspend fun onSameAccountMoved(
        accountId: String,
        original: CloudItem,
        moved: CloudItem,
        destBreadcrumbs: List<Breadcrumb>
    ) {
        if (original.isFolder) {
            settingsRepository.movePinnedFolder(accountId, original.id, moved.name, destBreadcrumbs, moved.id)
        } else {
            val key = TrackedFileEntity.keyOf(accountId, original.id)
            val tracked = trackedFileDao.getByKey(key)
            if (tracked != null) {
                val pathDisplay = moved.pathDisplay.ifBlank {
                    (destBreadcrumbs.drop(1).map { it.name } + moved.name).joinToString("/", prefix = "/")
                }
                trackedFileDao.update(
                    tracked.copy(
                        fileName = moved.name,
                        parentRemoteId = moved.parentId ?: destBreadcrumbs.lastOrNull()?.id,
                        remotePathDisplay = pathDisplay
                    )
                )
            }
        }
    }

    private suspend fun cleanupTrashedLocalState(accountId: String, item: CloudItem) {
        if (item.isFolder) {
            settingsRepository.unpinFolder(accountId, item.id)
        } else {
            trackedFileDao.deleteByKey(TrackedFileEntity.keyOf(accountId, item.id))
        }
    }

    private fun advanceCompleted(delta: Int) {
        val next = _state.value.let { current ->
            current.copy(
                completedItems = (current.completedItems + delta).coerceAtMost(current.totalItems.coerceAtLeast(1)),
                currentItemProgress = null
            )
        }
        updateProgress(next, forceNotify = true)
    }

    private fun updateProgress(newState: TransferState, forceNotify: Boolean = false) {
        _state.value = newState
        val now = System.currentTimeMillis()
        if (!forceNotify && now - lastNotificationUpdateMs < 400L) return
        lastNotificationUpdateMs = now
        val opTitle = when (newState.operation) {
            TransferOperation.MOVE -> context.appString(R.string.transfer_moving_title, newState.completedItems, newState.totalItems)
            TransferOperation.COPY -> context.appString(R.string.transfer_copying_title, newState.completedItems, newState.totalItems)
            TransferOperation.DELETE -> context.appString(R.string.transfer_deleting_title, newState.completedItems, newState.totalItems)
            TransferOperation.UPLOAD -> context.appString(R.string.transfer_uploading_title, newState.completedItems, newState.totalItems)
            null -> context.appString(R.string.transfer_in_progress)
        }
        val overallPercent = if (newState.totalItems > 0) {
            val itemFraction = newState.currentItemProgress ?: 0f
            (((newState.completedItems + itemFraction) / newState.totalItems) * 100f).toInt().coerceIn(0, 100)
        } else -1
        val detail = listOf(newState.phaseLabel, newState.currentItemName)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        TransferForegroundService.startOrUpdate(context, opTitle, detail, overallPercent)
    }

    private sealed class TransferNode(val item: CloudItem) {
        abstract val fileCount: Int

        class FileNode(item: CloudItem) : TransferNode(item) {
            override val fileCount: Int = 1
        }

        class FolderNode(
            item: CloudItem,
            val children: List<TransferNode>,
            override val fileCount: Int
        ) : TransferNode(item)
    }

    private data class ScanResult(
        val nodes: List<TransferNode>,
        val totalFiles: Int,
        val googleNativeNames: List<String>
    )

    private class MutableStats {
        var succeeded: Int = 0
        var skipped: Int = 0
        var failed: Int = 0
        var firstError: String? = null

        fun recordError(message: String?) {
            if (!message.isNullOrBlank()) {
                runCatching {
                    Log.w("CloudTransfer", message)
                    DiagLog.log("TransferError", message)
                }
            }
            if (firstError == null && !message.isNullOrBlank()) {
                firstError = message
            }
        }
    }
}
