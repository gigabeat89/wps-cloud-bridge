package th.gigabeat.wpscloudbridge.sync

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.appString
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileDao
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.cloud.CloudProvider
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator.PreparedPreview
import th.gigabeat.wpscloudbridge.util.FileUtils
import th.gigabeat.wpscloudbridge.util.PreviewKind
import th.gigabeat.wpscloudbridge.util.QuickPreviewHelper

internal class PreviewLoader(
    private val context: Context,
    private val trackedFileDao: TrackedFileDao,
    private val cacheManager: CacheManager,
    private val providerByType: (CloudProviderType) -> CloudProvider,
    private val runScheduledCleanup: suspend () -> Unit
) {
    suspend fun prepareQuickPreview(
        accountId: String,
        provider: CloudProviderType,
        item: CloudItem,
        tracked: TrackedFileEntity?,
        requestedKind: PreviewKind,
        sourcePathDisplay: String = "",
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): PreparedPreview {
        val helper = QuickPreviewHelper
        if (requestedKind == PreviewKind.INFO_CARD || item.isFolder) {
            return PreparedPreview.InfoOnly
        }

        if (requestedKind == PreviewKind.VIDEO ||
            requestedKind == PreviewKind.AUDIO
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

        if (requestedKind == PreviewKind.OFFICE) {
            val previewDir = File(context.cacheDir, "quick_preview").apply { mkdirs() }
            val keyHash = TrackedFileEntity.keyOf(accountId, item.id).hashCode().toUInt().toString(16)
            val stamp = item.modifiedTimeMillis.coerceAtLeast(0L)
            val pdfDest = File(previewDir, "${keyHash}_${stamp}.pdf")

            if (item.isGoogleNativeDoc && provider == CloudProviderType.GOOGLE_DRIVE) {
                if (helper.isPdfFile(pdfDest)) {
                    return PreparedPreview.LocalFile(
                        file = pdfDest,
                        resolvedKind = PreviewKind.PDF,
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
                        resolvedKind = PreviewKind.PDF,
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
                            resolvedKind = PreviewKind.PDF,
                            isCloudConvertedPdf = true
                        )
                    }
                    val converted = runCatching {
                        providerByType(provider).downloadPreviewPdf(accountId, item.id, pdfDest, onProgress)
                    }.getOrDefault(false)
                    if (converted && helper.isPdfFile(pdfDest)) {
                        return PreparedPreview.LocalFile(
                            file = pdfDest,
                            resolvedKind = PreviewKind.PDF,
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
                    resolvedKind = PreviewKind.OFFICE,
                    isCloudConvertedPdf = false
                )
            }
            return PreparedPreview.InfoOnly
        }

        val file = prepareLocalFileForPreview(accountId, provider, item, tracked, sourcePathDisplay, onProgress)
        return PreparedPreview.LocalFile(file, requestedKind)
    }

    private suspend fun prepareLocalFileForPreview(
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
}
