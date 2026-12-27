package th.gigabeat.wpscloudbridge.ui.browser

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.AppContainer
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator
import th.gigabeat.wpscloudbridge.util.PreviewKind
import th.gigabeat.wpscloudbridge.util.QuickPreviewHelper
import th.gigabeat.wpscloudbridge.util.SourcePathFormatter

internal class BrowserFileDetails(
    private val container: AppContainer,
    private val scope: CoroutineScope,
    private val currentState: () -> BrowserUiState,
    private val sourcePathFor: (CloudItem) -> String,
    private val modals: MutableStateFlow<ModalStates>
) {
    private var propertiesJob: Job? = null
    private var previewJob: Job? = null

    fun openQuickPreview(
        item: CloudItem,
        tracked: TrackedFileEntity? = null,
        isShortcut: Boolean = false
    ) {
        val kind = QuickPreviewHelper.detectKind(item)
        previewJob?.cancel()
        val state = currentState()
        val account = if (isShortcut && tracked != null) {
            state.accounts.firstOrNull { it.id == tracked.accountId }
        } else {
            state.ownerOf(item)
        }
        val provider = account?.provider ?: tracked?.provider ?: return
        val accountId = account?.id ?: tracked?.accountId ?: return
        val effectiveTracked = tracked ?: if (!item.isFolder && provider.isCloud) {
            state.trackedFiles.firstOrNull { it.accountId == accountId && it.remoteFileId == item.id }
        } else null
        val canOpenInWps = !item.isFolder && item.isSupportedOfficeOrPdf

        if (kind == PreviewKind.INFO_CARD || item.isFolder) {
            modals.value = modals.value.copy(
                quickPreviewState = QuickPreviewState(
                    item = item,
                    tracked = effectiveTracked,
                    isShortcut = isShortcut,
                    kind = PreviewKind.INFO_CARD,
                    isLoading = false,
                    canOpenInWps = canOpenInWps
                )
            )
            return
        }

        modals.value = modals.value.copy(
            quickPreviewState = QuickPreviewState(
                item = item,
                tracked = effectiveTracked,
                isShortcut = isShortcut,
                kind = kind,
                isLoading = true,
                canOpenInWps = canOpenInWps
            )
        )

        val sourcePath = if (isShortcut) effectiveTracked?.remotePathDisplay.orEmpty() else sourcePathFor(item)
        previewJob = scope.launch {
            try {
                val prepared = container.syncCoordinator.prepareQuickPreview(
                    accountId = accountId,
                    provider = provider,
                    item = item,
                    tracked = effectiveTracked,
                    requestedKind = kind,
                    sourcePathDisplay = sourcePath,
                    onProgress = { read, total ->
                        val frac = if (total > 0L) (read.toFloat() / total).coerceIn(0f, 1f) else null
                        modals.value = modals.value.let { m ->
                            m.copy(quickPreviewState = m.quickPreviewState?.copy(downloadProgress = frac))
                        }
                    }
                )
                ensureActive()
                modals.value = modals.value.let { m ->
                    val updated = when (prepared) {
                        is SyncCoordinator.PreparedPreview.LocalFile -> m.quickPreviewState?.copy(
                            isLoading = false,
                            kind = prepared.resolvedKind,
                            localFile = prepared.file,
                            streamUrl = null,
                            streamHeaders = emptyMap(),
                            isCloudConvertedPdf = prepared.isCloudConvertedPdf,
                            errorMessage = null
                        )
                        is SyncCoordinator.PreparedPreview.MediaStream -> m.quickPreviewState?.copy(
                            isLoading = false,
                            kind = prepared.resolvedKind,
                            localFile = null,
                            streamUrl = prepared.url,
                            streamHeaders = prepared.headers,
                            isCloudConvertedPdf = false,
                            errorMessage = null
                        )
                        SyncCoordinator.PreparedPreview.InfoOnly -> m.quickPreviewState?.copy(
                            isLoading = false,
                            kind = PreviewKind.INFO_CARD,
                            localFile = null,
                            streamUrl = null,
                            streamHeaders = emptyMap(),
                            isCloudConvertedPdf = false,
                            errorMessage = null
                        )
                    }
                    m.copy(quickPreviewState = updated)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                ensureActive()
                modals.value = modals.value.let { m ->
                    m.copy(
                        quickPreviewState = m.quickPreviewState?.copy(
                            isLoading = false,
                            errorMessage = e.message ?: container.appString(R.string.preview_failed)
                        )
                    )
                }
            }
        }
    }

    fun retryQuickPreview() {
        val current = modals.value.quickPreviewState ?: return
        openQuickPreview(current.item, current.tracked, current.isShortcut)
    }

    fun dismissQuickPreview() {
        previewJob?.cancel()
        previewJob = null
        modals.value = modals.value.copy(quickPreviewState = null)
    }

    fun openProperties(
        item: CloudItem,
        tracked: TrackedFileEntity? = null,
        isShortcut: Boolean = false
    ) {
        propertiesJob?.cancel()
        val state = currentState()
        val account = if (isShortcut && tracked != null) {
            state.accounts.firstOrNull { it.id == tracked.accountId }
        } else {
            state.ownerOf(item)
        }
        val provider = account?.provider ?: tracked?.provider ?: return
        val accountId = account?.id ?: tracked?.accountId
        val accountEmail = when {
            provider == CloudProviderType.LOCAL_STORAGE -> container.appString(R.string.internal_storage)
            !account?.email.isNullOrBlank() -> account!!.email
            else -> ""
        }
        val effectiveTracked = tracked ?: if (!item.isFolder && accountId != null && provider.isCloud) {
            state.trackedFiles.firstOrNull { it.accountId == accountId && it.remoteFileId == item.id }
        } else null

        val isLocal = provider == CloudProviderType.LOCAL_STORAGE
        val localAbsolutePath = if (isLocal) item.id else null
        val localPermissions = if (isLocal) container.localStorageProvider.queryLocalPermissions(item.id) else null
        val locationDisplay = when {
            isLocal -> {
                val relParent = item.pathDisplay.substringBeforeLast('/', "")
                relParent.ifEmpty { "/" }
            }
            isShortcut && effectiveTracked != null -> {
                SourcePathFormatter.normalizeFolderPath(effectiveTracked.remotePathDisplay, effectiveTracked.fileName)
                    .ifEmpty { container.appString(R.string.my_files) }
            }
            else -> {
                sourcePathFor(item)
                    .ifBlank { SourcePathFormatter.normalizeFolderPath(item.pathDisplay, item.name) }
                    .ifEmpty { container.appString(R.string.my_files) }
            }
        }
        val fullPathToCopy = when {
            isLocal -> item.id
            locationDisplay == container.appString(R.string.my_files) -> item.name
            else -> "$locationDisplay / ${item.name}"
        }
        val cacheFile = effectiveTracked?.localPath?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }
        val cacheExists = cacheFile?.exists() == true
        val cacheSize = if (cacheExists) cacheFile!!.length() else 0L
        val isPinnedFolder = item.isFolder && accountId != null &&
            state.pinnedFolders.any { it.accountId == accountId && it.folderId == item.id }

        val needsMetadataFetch = account != null && !state.isTrashScope
        val needsFolderStats = item.isFolder && account != null && !state.isTrashScope &&
            (provider == CloudProviderType.LOCAL_STORAGE || provider == CloudProviderType.GOOGLE_DRIVE)


        modals.value = modals.value.copy(
            propertiesState = ItemPropertiesState(
                item = item,
                provider = provider,
                accountEmail = accountEmail,
                locationDisplay = locationDisplay,
                fullPathToCopy = fullPathToCopy,
                tracked = effectiveTracked,
                isPinnedFolder = isPinnedFolder,
                isLoadingMetadata = needsMetadataFetch,
                isLoadingFolderStats = needsFolderStats,
                localPermissions = localPermissions,
                localAbsolutePath = localAbsolutePath,
                localCacheExists = cacheExists,
                localCacheSizeBytes = cacheSize,
                snapshotCount = 0
            )
        )

        propertiesJob = scope.launch {
            if (effectiveTracked != null) {
                val count = withContext(Dispatchers.IO) { container.syncCoordinator.listSnapshots(effectiveTracked.localKey).size }
                val current = modals.value
                modals.value = current.copy(propertiesState = current.propertiesState?.copy(snapshotCount = count))
            }
            if (account == null || (!needsMetadataFetch && !needsFolderStats)) return@launch
            val cloudProvider = container.providerFor(provider)
            if (needsMetadataFetch) {
                val fresh = runCatching { cloudProvider.getMetadata(account.id, item.id) }.getOrNull()
                ensureActive()
                modals.value = modals.value.let { m ->
                    m.copy(
                        propertiesState = m.propertiesState?.let { current ->
                            val merged = if (fresh != null) {
                                fresh.copy(
                                    pathDisplay = fresh.pathDisplay.ifBlank { current.item.pathDisplay },
                                    sharedBy = fresh.sharedBy ?: current.item.sharedBy,
                                    isSharedWithMe = fresh.isSharedWithMe || current.item.isSharedWithMe
                                )
                            } else current.item
                            current.copy(item = merged, isLoadingMetadata = false)
                        }
                    )
                }
            }
            if (needsFolderStats) {
                val stats = runCatching { cloudProvider.computeFolderStats(account.id, item.id) }.getOrNull()
                ensureActive()
                modals.value = modals.value.let { m ->
                    m.copy(
                        propertiesState = m.propertiesState?.copy(
                            folderStats = stats,
                            isLoadingFolderStats = false
                        )
                    )
                }
            }
        }
    }

    fun dismissProperties() {
        propertiesJob?.cancel()
        propertiesJob = null
        modals.value = modals.value.copy(propertiesState = null)
    }
}
