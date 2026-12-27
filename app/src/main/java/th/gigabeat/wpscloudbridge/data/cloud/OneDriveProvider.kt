package th.gigabeat.wpscloudbridge.data.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.cloud.CloudProvider
import th.gigabeat.wpscloudbridge.domain.cloud.CloudStreamSpec
import th.gigabeat.wpscloudbridge.domain.model.CloudAccountProfile
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.UploadResult
import java.io.File
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Locale

class OneDriveProvider(
    private val httpClient: OkHttpClient,
    private val accessTokenProvider: suspend (accountId: String) -> String,
    private val baseUrl: String = "https://graph.microsoft.com/v1.0",
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val trashStore: OneDriveTrashStore? = null,
    private val onUnauthorized: (suspend (accountId: String) -> Unit)? = null
) : CloudProvider {

    override val type: CloudProviderType = CloudProviderType.ONEDRIVE

    private val normalizedBaseUrl: String = baseUrl.trimEnd('/')
    private val rootFolderIdCache = ConcurrentHashMap<String, String>()
    private val requestJson: Json = Json(from = json) {
        encodeDefaults = true
        explicitNulls = false
    }

    override suspend fun getAccountProfile(accountId: String): CloudAccountProfile =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val user = executeJsonGet<GraphUserDto>("$normalizedBaseUrl/me", token, accountId)
            val drive = executeJsonGet<GraphDriveDto>("$normalizedBaseUrl/me/drive", token, accountId)

            val email = user.mail?.takeIf { it.isNotBlank() } ?: user.userPrincipalName.orEmpty()
            val displayName = user.displayName?.takeIf { it.isNotBlank() } ?: email

            CloudAccountProfile(
                remoteAccountId = user.id.ifBlank { accountId },
                email = email,
                displayName = displayName,
                avatarUrl = null,
                quotaUsedBytes = drive.quota?.used ?: 0L,
                quotaTotalBytes = drive.quota?.total ?: 0L
            )
        }

    override suspend fun listChildren(accountId: String, folderId: String?): List<CloudItem> =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val ref = folderId?.takeIf { it.isNotBlank() }?.let { parseItemRef(it) }
            val initialUrl = if (ref == null) {
                "$normalizedBaseUrl/me/drive/root/children?$THUMBNAILS_EXPAND_QUERY"
            } else {
                "${itemBaseUrl(ref)}/children?$THUMBNAILS_EXPAND_QUERY"
            }
            fetchPagedItems(
                initialUrl,
                token,
                accountId = accountId,
                forcedRemoteDriveId = ref?.driveId,
                isRootListing = (ref == null)
            )
        }

    override suspend fun listSharedWithMe(accountId: String): List<CloudItem> =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            fetchPagedItems("$normalizedBaseUrl/me/drive/sharedWithMe", token, accountId = accountId, sharedWithMe = true)
        }

    override suspend fun searchFiles(accountId: String, query: String, folderId: String?): List<CloudItem> =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val escaped = query.replace("'", "''")
            val encoded = encodePathSegment(escaped)
            val ref = folderId?.takeIf { it.isNotBlank() }?.let { parseItemRef(it) }
            val initialUrl = if (ref == null) {
                "$normalizedBaseUrl/me/drive/root/search(q='$encoded')"
            } else {
                "${itemBaseUrl(ref)}/search(q='$encoded')"
            }
            fetchPagedItems(
                initialUrl,
                token,
                accountId = accountId,
                forcedRemoteDriveId = ref?.driveId,
                isRootListing = (ref == null)
            )
        }

    override suspend fun getMetadata(accountId: String, fileId: String): CloudItem =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val ref = parseItemRef(fileId)
            val dto = executeJsonGet<GraphDriveItemDto>(itemBaseUrl(ref), token, accountId)
            dto.toCloudItem(forcedRemoteDriveId = ref.driveId)
        }

    override suspend fun downloadFile(
        accountId: String,
        fileId: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val ref = parseItemRef(fileId)
        val itemUrl = itemBaseUrl(ref)
        val parentDir = destFile.parentFile
        if (parentDir != null && !parentDir.exists()) {
            parentDir.mkdirs()
        }

        val tempFile = File.createTempFile(".bridge_download_", ".tmp", destFile.absoluteFile.parentFile)
        val request = Request.Builder()
            .url("$itemUrl/content")
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val err = response.body?.string().orEmpty()
                    throw IOException("OneDrive download failed (HTTP ${response.code}): $err")
                }
                val body = response.body ?: throw IOException("Empty response body from OneDrive download")
                val totalBytes = body.contentLength().coerceAtLeast(0L)
                var bytesReadTotal = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            bytesReadTotal += read
                            onProgress(bytesReadTotal, totalBytes)
                        }
                        output.flush()
                    }
                }
            }

            FileUtils.commitReplacement(tempFile, destFile)
        } catch (e: Throwable) {
            tempFile.delete()
            throw e
        }

        val dto = executeJsonGet<GraphDriveItemDto>(itemUrl, token, accountId)
        dto.toCloudItem(forcedRemoteDriveId = ref.driveId)
    }

    override suspend fun downloadPreviewPdf(
        accountId: String,
        fileId: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val ref = parseItemRef(fileId)
        val itemUrl = itemBaseUrl(ref)
        destFile.parentFile?.let { if (!it.exists()) it.mkdirs() }

        val tempFile = File.createTempFile(".bridge_pdf_preview_", ".tmp", destFile.absoluteFile.parentFile)
        val request = Request.Builder()
            .url("$itemUrl/content?format=pdf")
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext false
                val body = response.body ?: return@withContext false
                val totalBytes = body.contentLength().coerceAtLeast(0L)
                var bytesReadTotal = 0L
                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            bytesReadTotal += read
                            onProgress(bytesReadTotal, totalBytes)
                        }
                        output.flush()
                    }
                }
            }
            if (!th.gigabeat.wpscloudbridge.util.QuickPreviewHelper.isPdfFile(tempFile)) {
                tempFile.delete()
                return@withContext false
            }
            FileUtils.commitReplacement(tempFile, destFile)
            true
        } catch (_: Throwable) {
            tempFile.delete()
            false
        }
    }

    override suspend fun getDirectStreamSpec(
        accountId: String,
        fileId: String
    ): CloudStreamSpec? = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val ref = parseItemRef(fileId)
        val itemUrl = itemBaseUrl(ref)
        val directUrl = runCatching {
            executeJsonGet<GraphDriveItemDto>(itemUrl, token, accountId).downloadUrl
        }.getOrNull()?.takeIf { it.isNotBlank() }
        if (directUrl != null) {
            CloudStreamSpec(url = directUrl)
        } else {
            CloudStreamSpec(
                url = "$itemUrl/content",
                headers = mapOf("Authorization" to "Bearer $token")
            )
        }
    }

    override suspend fun uploadUpdate(
        accountId: String,
        item: TrackedFileEntity,
        sourceFile: File,
        forceOverwrite: Boolean
    ): UploadResult = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val fileLength = sourceFile.length()
        val ref = parseItemRef(item.remoteFileId)
        val itemUrl = itemBaseUrl(ref)

        if (fileLength <= SIMPLE_UPLOAD_MAX_BYTES) {
            val mediaType = item.mimeType.ifBlank { DEFAULT_MIME_TYPE }.toMediaType()
            val requestBuilder = Request.Builder()
                .url("$itemUrl/content")
                .header("Authorization", "Bearer $token")
                .put(sourceFile.asRequestBody(mediaType))

            if (!forceOverwrite && !item.remoteEtag.isNullOrBlank()) {
                requestBuilder.header("If-Match", item.remoteEtag)
            }

            return@withContext try {
                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    when {
                        response.code == 412 || response.code == 409 || response.code == 423 -> {
                            val remote = runCatching {
                                executeJsonGet<GraphDriveItemDto>(
                                    itemUrl,
                                    token
                                ).toCloudItem(forcedRemoteDriveId = ref.driveId)
                            }.getOrElse {
                                item.toFallbackCloudItem()
                            }
                            UploadResult.Conflict(remote, isLocked = response.code == 423)
                        }
                        response.code == 429 || response.code in 500..599 -> {
                            val err = response.body?.string().orEmpty()
                            UploadResult.RetryableError(
                                IOException("OneDrive upload failed (HTTP ${response.code}): $err")
                            )
                        }
                        response.isSuccessful -> {
                            val bodyText = response.body?.string().orEmpty()
                            val dto = json.decodeFromString<GraphDriveItemDto>(bodyText)
                            UploadResult.Success(dto.toCloudItem(forcedRemoteDriveId = ref.driveId))
                        }
                        else -> {
                            val err = response.body?.string().orEmpty()
                            throw OneDriveApiException(
                                response.code,
                                "OneDrive upload failed (HTTP ${response.code}): $err"
                            )
                        }
                    }
                }
            } catch (e: IOException) {
                UploadResult.RetryableError(e)
            }
        }

        // Resumable upload for files > 4 MiB
        if (!forceOverwrite && !item.remoteEtag.isNullOrBlank()) {
            val remote = try {
                executeJsonGet<GraphDriveItemDto>(
                    itemUrl,
                    token
                ).toCloudItem(forcedRemoteDriveId = ref.driveId)
            } catch (e: IOException) {
                return@withContext UploadResult.RetryableError(e)
            }
            if (remote.eTag != null && remote.eTag != item.remoteEtag) {
                return@withContext UploadResult.Conflict(remote)
            }
        }

        val sessionUrl = "$itemUrl/createUploadSession"
        uploadViaSession(
            sessionUrl,
            token,
            sourceFile,
            forcedRemoteDriveId = ref.driveId,
            conflictMetadataUrl = itemUrl,
            fallbackConflictItem = item.toFallbackCloudItem()
        )
    }

    override suspend fun uploadNewFile(
        accountId: String,
        parentFolderId: String?,
        fileName: String,
        mimeType: String,
        sourceFile: File,
        onProgress: (bytesWritten: Long, totalBytes: Long) -> Unit
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val encodedName = encodePathSegment(fileName)
        val parentRef = parentFolderId?.takeIf { it.isNotBlank() }?.let { parseItemRef(it) }
        val itemPathPrefix = if (parentRef == null) {
            "$normalizedBaseUrl/me/drive/root:/$encodedName:"
        } else {
            "${itemBaseUrl(parentRef)}:/$encodedName:"
        }

        if (sourceFile.length() <= SIMPLE_UPLOAD_MAX_BYTES) {
            val mediaType = mimeType.ifBlank { DEFAULT_MIME_TYPE }.toMediaType()
            val request = Request.Builder()
                .url("$itemPathPrefix/content")
                .header("Authorization", "Bearer $token")
                .put(sourceFile.asProgressRequestBody(mediaType, onProgress))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("OneDrive uploadNewFile failed (HTTP ${response.code}): $bodyText")
                }
                return@withContext json.decodeFromString<GraphDriveItemDto>(bodyText)
                    .toCloudItem(forcedRemoteDriveId = parentRef?.driveId)
            }
        }

        when (val result = uploadViaSession("$itemPathPrefix/createUploadSession", token, sourceFile, onProgress, forcedRemoteDriveId = parentRef?.driveId)) {
            is UploadResult.Success -> result.updatedItem
            is UploadResult.Conflict -> throw IOException("Upload conflict for new file: ${result.remoteItem.name}")
            is UploadResult.RetryableError -> throw result.cause
        }
    }

    override suspend fun replaceFileContent(
        accountId: String,
        fileId: String,
        mimeType: String,
        sourceFile: File,
        onProgress: (bytesWritten: Long, totalBytes: Long) -> Unit
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val ref = parseItemRef(fileId)
        val itemUrl = itemBaseUrl(ref)
        if (sourceFile.length() <= SIMPLE_UPLOAD_MAX_BYTES) {
            val mediaType = mimeType.ifBlank { DEFAULT_MIME_TYPE }.toMediaType()
            val request = Request.Builder()
                .url("$itemUrl/content")
                .header("Authorization", "Bearer $token")
                .put(sourceFile.asProgressRequestBody(mediaType, onProgress))
                .build()
            httpClient.newCall(request).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("OneDrive replaceFileContent failed (HTTP ${response.code}): $bodyText")
                }
                return@withContext json.decodeFromString<GraphDriveItemDto>(bodyText)
                    .toCloudItem(forcedRemoteDriveId = ref.driveId)
            }
        }
        when (val result = uploadViaSession(
            "$itemUrl/createUploadSession",
            token,
            sourceFile,
            onProgress,
            forcedRemoteDriveId = ref.driveId
        )) {
            is UploadResult.Success -> result.updatedItem
            is UploadResult.Conflict -> throw IOException("Upload conflict replacing file: ${result.remoteItem.name}")
            is UploadResult.RetryableError -> throw result.cause
        }
    }

    override suspend fun createFolder(
        accountId: String,
        parentFolderId: String?,
        folderName: String
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val parentRef = parentFolderId?.takeIf { it.isNotBlank() }?.let { parseItemRef(it) }
        val url = if (parentRef == null) {
            "$normalizedBaseUrl/me/drive/root/children"
        } else {
            "${itemBaseUrl(parentRef)}/children"
        }
        val payload = requestJson.encodeToString(GraphCreateFolderRequest(name = folderName))
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("OneDrive createFolder failed (HTTP ${response.code}): $bodyText")
            }
            json.decodeFromString<GraphDriveItemDto>(bodyText)
                .toCloudItem(forcedRemoteDriveId = parentRef?.driveId)
        }
    }

    override suspend fun renameItem(
        accountId: String,
        fileId: String,
        newName: String
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val ref = parseItemRef(fileId)
        val payload = requestJson.encodeToString(GraphRenameRequest(name = newName))
        val request = Request.Builder()
            .url(itemBaseUrl(ref))
            .header("Authorization", "Bearer $token")
            .patch(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("OneDrive renameItem failed (HTTP ${response.code}): $bodyText")
            }
            json.decodeFromString<GraphDriveItemDto>(bodyText)
                .toCloudItem(forcedRemoteDriveId = ref.driveId)
        }
    }

    override suspend fun moveItem(
        accountId: String,
        fileId: String,
        targetParentId: String?,
        currentParentId: String?,
        newName: String?
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val ref = parseItemRef(fileId)
        val destRef = targetParentId?.takeIf { it.isNotBlank() }?.let { parseItemRef(it) }
        val parentReference = if (destRef?.driveId != null) {
            GraphParentReferenceDto(id = destRef.itemId, driveId = destRef.driveId)
        } else {
            GraphParentReferenceDto(id = resolveTargetParentId(accountId, destRef?.itemId, token))
        }
        val payload = requestJson.encodeToString(
            GraphMoveRequest(
                parentReference = parentReference,
                name = newName?.takeIf { it.isNotBlank() }
            )
        )
        val request = Request.Builder()
            .url(itemBaseUrl(ref))
            .header("Authorization", "Bearer $token")
            .patch(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("OneDrive moveItem failed (HTTP ${response.code}): $bodyText")
            }
            json.decodeFromString<GraphDriveItemDto>(bodyText)
                .toCloudItem(forcedRemoteDriveId = destRef?.driveId ?: ref.driveId)
        }
    }

    override suspend fun copyFile(
        accountId: String,
        fileId: String,
        targetParentId: String?,
        newName: String?
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val ref = parseItemRef(fileId)
        val destRef = targetParentId?.takeIf { it.isNotBlank() }?.let { parseItemRef(it) }
        val destParentId = destRef?.itemId ?: resolveTargetParentId(accountId, null, token)
        val parentReference = if (destRef?.driveId != null) {
            GraphParentReferenceDto(id = destParentId, driveId = destRef.driveId)
        } else {
            GraphParentReferenceDto(id = destParentId)
        }
        val payload = requestJson.encodeToString(
            GraphCopyRequest(
                parentReference = parentReference,
                name = newName?.takeIf { it.isNotBlank() }
            )
        )
        val request = Request.Builder()
            .url("${itemBaseUrl(ref)}/copy")
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        var monitorUrl: String? = null
        var immediateItem: CloudItem? = null
        httpClient.newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty()
            when {
                response.code == 202 -> {
                    monitorUrl = response.header("Location")?.takeIf { it.isNotBlank() }
                        ?: throw IOException("OneDrive copy accepted without monitor Location header")
                }
                response.isSuccessful && bodyText.isNotBlank() -> {
                    immediateItem = json.decodeFromString<GraphDriveItemDto>(bodyText)
                        .toCloudItem(forcedRemoteDriveId = destRef?.driveId)
                }
                else -> {
                    throw IOException("OneDrive copyFile failed (HTTP ${response.code}): $bodyText")
                }
            }
        }

        if (immediateItem != null) return@withContext immediateItem!!

        val pollUrl = monitorUrl!!
        repeat(COPY_MONITOR_MAX_ATTEMPTS) {
            coroutineContext.ensureActive()
            val pollRequest = Request.Builder().url(pollUrl).get().build()
            val monitor = httpClient.newCall(pollRequest).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("OneDrive copy monitor failed (HTTP ${response.code}): $bodyText")
                }
                json.decodeFromString<GraphCopyMonitorDto>(bodyText)
            }
            when (monitor.status.lowercase(Locale.ROOT)) {
                "completed" -> {
                    val createdId = monitor.resourceId?.takeIf { it.isNotBlank() }
                    val lookupId = if (createdId != null && destRef?.driveId != null) {
                        encodeRemoteItemId(destRef.driveId, createdId)
                    } else createdId
                    return@withContext if (lookupId != null) {
                        getMetadata(accountId, lookupId)
                    } else {
                        CloudItem(
                            id = "",
                            name = newName.orEmpty(),
                            mimeType = DEFAULT_MIME_TYPE,
                            isFolder = false,
                            parentId = targetParentId ?: destParentId
                        )
                    }
                }
                "failed" -> {
                    val reason = monitor.error?.message ?: monitor.error?.code ?: "Unknown error"
                    throw IOException("OneDrive copy failed: $reason")
                }
                else -> delay(COPY_MONITOR_POLL_MS)
            }
        }
        throw IOException("OneDrive copy timed out waiting for completion")
    }

    private suspend fun resolveTargetParentId(accountId: String, targetParentId: String?, token: String): String {
        if (!targetParentId.isNullOrBlank()) return targetParentId
        rootFolderIdCache[accountId]?.let { return it }
        val root = executeJsonGet<GraphDriveItemDto>("$normalizedBaseUrl/me/drive/root", token, accountId)
        val rootId = root.id.takeIf { it.isNotBlank() }
            ?: throw IOException("OneDrive root folder ID missing")
        rootFolderIdCache[accountId] = rootId
        return rootId
    }

    override suspend fun moveToTrash(accountId: String, fileId: String) =
        moveToTrashIfUnchanged(accountId, fileId, null)

    override suspend fun moveToTrashIfUnchanged(accountId: String, fileId: String, expectedETag: String?) {
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val request = Request.Builder()
                .url(itemBaseUrl(parseItemRef(fileId)))
                .header("Authorization", "Bearer $token")
                .apply { if (!expectedETag.isNullOrBlank()) header("If-Match", expectedETag) }
                .delete()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.code == 412) throw IOException("Source changed")
                if (response.code != 204 && response.code != 200) {
                    val err = response.body?.string().orEmpty()
                    throw IOException("OneDrive moveToTrash failed (HTTP ${response.code}): $err")
                }
            }
        }
    }

    override suspend fun listTrash(accountId: String): List<CloudItem> =
        withContext(Dispatchers.IO) {
            trashStore?.listTrashed(accountId).orEmpty()
        }

    override suspend fun restoreFromTrash(accountId: String, fileId: String): CloudItem =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val ref = parseItemRef(fileId)
            val request = Request.Builder()
                .url("${itemBaseUrl(ref)}/restore")
                .header("Authorization", "Bearer $token")
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val restored = httpClient.newCall(request).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    if (response.code == 404) {
                        trashStore?.removeEntry(accountId, fileId)
                    }
                    throw IOException("OneDrive restore failed (HTTP ${response.code}): $bodyText")
                }
                json.decodeFromString<GraphDriveItemDto>(bodyText)
                    .toCloudItem(forcedRemoteDriveId = ref.driveId)
            }
            trashStore?.removeEntry(accountId, fileId)
            restored
        }

    override suspend fun deletePermanently(accountId: String, fileId: String) {
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val ref = parseItemRef(fileId)
            val request = Request.Builder()
                .url("${itemBaseUrl(ref)}/permanentDelete")
                .header("Authorization", "Bearer $token")
                .post("".toRequestBody(null))
                .build()

            httpClient.newCall(request).execute().use { response ->
                when {
                    response.code == 204 || response.code == 200 || response.code == 404 -> {
                        trashStore?.removeEntry(accountId, fileId)
                    }
                    else -> {
                        val err = response.body?.string().orEmpty()
                        throw IOException("OneDrive permanentDelete failed (HTTP ${response.code}): $err")
                    }
                }
            }
        }
    }

    override suspend fun createShareLink(accountId: String, fileId: String): String =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val payload = requestJson.encodeToString(GraphCreateLinkRequest(type = "view", scope = "anonymous"))
            val request = Request.Builder()
                .url("${itemBaseUrl(parseItemRef(fileId))}/createLink")
                .header("Authorization", "Bearer $token")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("OneDrive createShareLink failed (HTTP ${response.code}): $bodyText")
                }
                val dto = json.decodeFromString<GraphShareLinkResponseDto>(bodyText)
                dto.link?.webUrl?.takeIf { it.isNotBlank() }
                    ?: throw IOException("OneDrive createShareLink response missing link.webUrl")
            }
        }

    private suspend fun uploadViaSession(
        createSessionUrl: String,
        token: String,
        sourceFile: File,
        onProgress: (bytesWritten: Long, totalBytes: Long) -> Unit = { _, _ -> },
        forcedRemoteDriveId: String? = null,
        conflictMetadataUrl: String? = null,
        fallbackConflictItem: CloudItem? = null
    ): UploadResult {
        suspend fun resolveConflictResult(isLocked: Boolean): UploadResult.Conflict {
            val remote = if (conflictMetadataUrl != null) {
                runCatching {
                    executeJsonGet<GraphDriveItemDto>(conflictMetadataUrl, token)
                        .toCloudItem(forcedRemoteDriveId = forcedRemoteDriveId)
                }.getOrElse {
                    fallbackConflictItem ?: CloudItem("", sourceFile.name, DEFAULT_MIME_TYPE, false, sourceFile.length())
                }
            } else {
                fallbackConflictItem ?: CloudItem("", sourceFile.name, DEFAULT_MIME_TYPE, false, sourceFile.length())
            }
            return UploadResult.Conflict(remote, isLocked = isLocked)
        }

        val uploadUrl = try {
            val sessionBody = requestJson.encodeToString(GraphCreateUploadSessionRequest())
            val sessionRequest = Request.Builder()
                .url(createSessionUrl)
                .header("Authorization", "Bearer $token")
                .post(sessionBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(sessionRequest).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                when {
                    response.code == 412 || response.code == 409 || response.code == 423 -> {
                        return resolveConflictResult(isLocked = response.code == 423)
                    }
                    response.code == 429 || response.code in 500..599 -> {
                        return UploadResult.RetryableError(
                            IOException("OneDrive createUploadSession failed (HTTP ${response.code}): $bodyText")
                        )
                    }
                    !response.isSuccessful -> {
                        throw OneDriveApiException(
                            response.code,
                            "OneDrive createUploadSession failed (HTTP ${response.code}): $bodyText"
                        )
                    }
                    else -> {
                        val dto = json.decodeFromString<GraphUploadSessionResponseDto>(bodyText)
                        dto.uploadUrl.takeIf { it.isNotBlank() }
                            ?: throw IOException("OneDrive createUploadSession response missing uploadUrl")
                    }
                }
            }
        } catch (e: IOException) {
            return UploadResult.RetryableError(e)
        }

        val totalSize = sourceFile.length()
        val buffer = ByteArray(UPLOAD_CHUNK_SIZE_BYTES)

        return try {
            FileInputStream(sourceFile).use { input ->
                var offset = 0L
                var finalItem: GraphDriveItemDto? = null

                while (offset < totalSize) {
                    val read = readChunkFully(input, buffer)
                    if (read <= 0) break

                    val end = offset + read - 1
                    val chunkRequest = Request.Builder()
                        .url(uploadUrl)
                        .header("Content-Range", "bytes $offset-$end/$totalSize")
                        .put(buffer.toRequestBody(OCTET_STREAM_MEDIA_TYPE, 0, read))
                        .build()

                    httpClient.newCall(chunkRequest).execute().use { response ->
                        val bodyText = response.body?.string().orEmpty()
                        when {
                            response.code == 202 -> {
                                // Intermediate chunk accepted
                            }
                            response.code == 200 || response.code == 201 -> {
                                finalItem = json.decodeFromString<GraphDriveItemDto>(bodyText)
                            }
                            response.code == 412 || response.code == 409 || response.code == 423 -> {
                                return resolveConflictResult(isLocked = response.code == 423)
                            }
                            response.code == 429 || response.code in 500..599 -> {
                                return UploadResult.RetryableError(
                                    IOException("OneDrive chunk upload failed (HTTP ${response.code}): $bodyText")
                                )
                            }
                            else -> {
                                throw OneDriveApiException(
                                    response.code,
                                    "OneDrive chunk upload failed (HTTP ${response.code}): $bodyText"
                                )
                            }
                        }
                    }

                    offset += read
                    onProgress(offset, totalSize)
                }

                val item = finalItem
                    ?: throw IOException("OneDrive resumable upload finished without returning DriveItem metadata")
                UploadResult.Success(item.toCloudItem(forcedRemoteDriveId = forcedRemoteDriveId))
            }
        } catch (e: IOException) {
            UploadResult.RetryableError(e)
        }
    }

    private fun readChunkFully(input: FileInputStream, buffer: ByteArray): Int {
        var totalRead = 0
        while (totalRead < buffer.size) {
            val read = input.read(buffer, totalRead, buffer.size - totalRead)
            if (read == -1) break
            totalRead += read
        }
        return totalRead
    }

    private suspend fun fetchPagedItems(
        initialUrl: String,
        token: String,
        accountId: String? = null,
        forcedRemoteDriveId: String? = null,
        sharedWithMe: Boolean = false,
        isRootListing: Boolean = false
    ): List<CloudItem> {
        val items = mutableListOf<CloudItem>()
        val visited = mutableSetOf<String>()
        var nextUrl: String? = initialUrl

        while (!nextUrl.isNullOrBlank() && visited.add(nextUrl)) {
            val page = executeJsonGet<GraphDriveItemListDto>(nextUrl, token, accountId)
            for (dto in page.value) {
                if (sharedWithMe) {
                    // A partial remote reference must never be treated as a My files ID.
                    val remote = dto.remoteItem ?: continue
                    if (dto.deleted != null || remote.id.isBlank() || remote.parentReference?.driveId.isNullOrBlank()) continue
                }
                items += dto.toCloudItem(forcedRemoteDriveId, sharedWithMe, isRootListing)
            }
            nextUrl = page.nextLink
        }

        val results = if (sharedWithMe) items.distinctBy { it.id } else items
        return results.sortedWith(
            compareBy<CloudItem>({ !it.isFolder }, { it.name.lowercase(Locale.ROOT) })
        )
    }

    private suspend inline fun <reified T> executeJsonGet(
        url: String,
        token: String,
        accountId: String? = null
    ): T {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                if (response.code == 401 && accountId != null) {
                    onUnauthorized?.invoke(accountId)
                }
                throw IOException("OneDrive GET failed (HTTP ${response.code}): $bodyText")
            }
            return json.decodeFromString<T>(bodyText)
        }
    }

    private fun GraphDriveItemDto.toCloudItem(
        forcedRemoteDriveId: String? = null,
        sharedWithMe: Boolean = false,
        isRootListing: Boolean = false
    ): CloudItem {
        val remote = remoteItem
        val remoteDriveId = remote?.parentReference?.driveId?.takeIf { it.isNotBlank() }
            ?: forcedRemoteDriveId?.takeIf { it.isNotBlank() }
        val rawId = remote?.id?.takeIf { it.isNotBlank() } ?: id
        val effectiveId = if (remoteDriveId != null) encodeRemoteItemId(remoteDriveId, rawId) else rawId
        val effectiveName = remote?.name?.takeIf { it.isNotBlank() } ?: name
        val effectiveFolder = remote?.folder ?: folder
        val effectiveFile = remote?.file ?: file
        val isFolderItem = effectiveFolder != null
        val resolvedMimeType = if (isFolderItem) {
            FOLDER_MIME_TYPE
        } else {
            effectiveFile?.mimeType?.takeIf { it.isNotBlank() } ?: DEFAULT_MIME_TYPE
        }
        val effectiveParentRef = remote?.parentReference ?: parentReference
        val effectiveParentId = effectiveParentRef?.id?.takeIf { it.isNotBlank() }?.let { pid ->
            if (remoteDriveId != null) encodeRemoteItemId(remoteDriveId, pid) else pid
        }
        val effectiveSize = if (remote != null && remote.size > 0L) remote.size else size
        val effectiveCreated = remote?.createdDateTime ?: createdDateTime
        val effectiveModified = remote?.lastModifiedDateTime ?: lastModifiedDateTime
        val effectiveEtag = remote?.eTag ?: eTag
        val effectiveWebUrl = remote?.webUrl ?: webUrl
        val ownerIdentity = formatGraphIdentity(remote?.shared?.owner ?: shared?.owner)
        val createdByIdentity = formatGraphIdentity(remote?.createdBy ?: createdBy)
        val lastModifiedByIdentity = formatGraphIdentity(remote?.lastModifiedBy ?: lastModifiedBy)
        val sharedItem = sharedWithMe || remote != null || remoteDriveId != null
        val sharedByLabel = if (sharedItem) ownerIdentity else null
        val hashes = effectiveFile?.hashes
        val effectiveThumbnails = (remote?.thumbnails ?: thumbnails)?.firstOrNull()
        val resolvedThumbnailUrl = effectiveThumbnails?.medium?.url?.takeIf { it.isNotBlank() }
            ?: effectiveThumbnails?.small?.url?.takeIf { it.isNotBlank() }
        val isRootChild = isRootListing ||
            parentReference?.path?.trimEnd('/')?.endsWith("/root:", ignoreCase = true) == true ||
            (parentReference?.path.isNullOrBlank() && forcedRemoteDriveId == null)
        val isVaultItem = (remote?.specialFolder ?: specialFolder)?.name?.contains("vault", ignoreCase = true) == true ||
            vault != null ||
            remote?.vault != null ||
            (isFolderItem && isRootChild && isKnownVaultFolderName(effectiveName))
        return CloudItem(
            id = effectiveId,
            name = effectiveName,
            mimeType = resolvedMimeType,
            isFolder = isFolderItem,
            sizeBytes = effectiveSize,
            modifiedTimeMillis = parseIsoTimestamp(effectiveModified),
            createdTimeMillis = parseIsoTimestamp(effectiveCreated),
            parentId = effectiveParentId,
            pathDisplay = buildPathDisplay(effectiveParentRef?.path, effectiveName),
            eTag = effectiveEtag,
            sha256Checksum = hashes?.sha256Hash?.takeIf { it.isNotBlank() },
            sha1Checksum = hashes?.sha1Hash?.takeIf { it.isNotBlank() },
            quickXorHash = hashes?.quickXorHash?.takeIf { it.isNotBlank() },
            webViewLink = effectiveWebUrl,
            isTrashed = deleted != null,
            sharedBy = sharedByLabel,
            isSharedWithMe = sharedItem,
            owner = ownerIdentity,
            createdBy = createdByIdentity,
            lastModifiedBy = lastModifiedByIdentity,
            childCount = effectiveFolder?.childCount,
            thumbnailUrl = resolvedThumbnailUrl,
            isVault = isVaultItem
        )
    }

    private fun formatGraphIdentity(identitySet: GraphIdentitySetDto?): String? {
        val user = identitySet?.user ?: return null
        val name = user.displayName?.takeIf { it.isNotBlank() }
        val email = user.email?.takeIf { it.isNotBlank() }
        return when {
            name != null && email != null && !name.equals(email, ignoreCase = true) -> "$name ($email)"
            name != null -> name
            email != null -> email
            else -> null
        }
    }

    internal data class OneDriveItemRef(val driveId: String?, val itemId: String)

    internal fun parseItemRef(rawId: String): OneDriveItemRef {
        if (!rawId.startsWith(REMOTE_ITEM_PREFIX)) return OneDriveItemRef(null, rawId)
        val remainder = rawId.removePrefix(REMOTE_ITEM_PREFIX)
        val sep = remainder.indexOf(REMOTE_ITEM_SEP)
        if (sep <= 0 || sep >= remainder.lastIndex) return OneDriveItemRef(null, rawId)
        val driveId = remainder.substring(0, sep)
        val itemId = remainder.substring(sep + 1)
        return OneDriveItemRef(driveId = driveId, itemId = itemId)
    }

    private fun itemBaseUrl(ref: OneDriveItemRef): String =
        if (ref.driveId != null) {
            "$normalizedBaseUrl/drives/${encodePathSegment(ref.driveId)}/items/${encodePathSegment(ref.itemId)}"
        } else {
            "$normalizedBaseUrl/me/drive/items/${encodePathSegment(ref.itemId)}"
        }

    private fun TrackedFileEntity.toFallbackCloudItem(): CloudItem = CloudItem(
        id = remoteFileId,
        name = fileName,
        mimeType = mimeType,
        isFolder = false,
        sizeBytes = fileSizeBytes,
        modifiedTimeMillis = remoteModifiedAt,
        parentId = parentRemoteId,
        pathDisplay = remotePathDisplay,
        eTag = remoteEtag
    )

    private fun buildPathDisplay(parentPath: String?, name: String): String {
        if (parentPath.isNullOrBlank()) return name
        val afterRoot = when {
            parentPath.contains("root:", ignoreCase = true) ->
                parentPath.substringAfter("root:", missingDelimiterValue = parentPath)
            else -> parentPath
        }.trimEnd('/')
        val decodedParent = decodeGraphPath(afterRoot)
        return if (decodedParent.isEmpty()) "/$name" else "$decodedParent/$name"
    }

    internal fun decodeGraphPath(rawPath: String): String {
        if (rawPath.isEmpty()) return ""
        return rawPath.split('/').joinToString("/") { segment ->
            if (segment.isEmpty() || !segment.contains('%')) segment
            else runCatching {
                URLDecoder.decode(segment.replace("+", "%2B"), StandardCharsets.UTF_8.name())
            }.getOrDefault(segment)
        }
    }

    internal fun encodePathSegment(segment: String): String =
        URLEncoder.encode(segment, StandardCharsets.UTF_8.name()).replace("+", "%20")

    internal fun parseIsoTimestamp(value: String?): Long {
        if (value.isNullOrBlank()) return 0L
        return runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0L)
    }

    companion object {
        const val SIMPLE_UPLOAD_MAX_BYTES: Long = 4L * 1024L * 1024L
        const val UPLOAD_CHUNK_SIZE_BYTES: Int = 327680 * 10 // 3,276,800 bytes (multiple of 320 KiB)
        private const val REMOTE_ITEM_PREFIX = "~od~"
        private const val REMOTE_ITEM_SEP = "~"
        private const val COPY_MONITOR_MAX_ATTEMPTS: Int = 180
        private const val COPY_MONITOR_POLL_MS: Long = 500L
        private const val DOWNLOAD_BUFFER_SIZE: Int = 8 * 1024
        private const val FOLDER_MIME_TYPE = "inode/directory"
        private const val DEFAULT_MIME_TYPE = "application/octet-stream"
        internal const val THUMBNAILS_EXPAND_QUERY = "\$expand=thumbnails(\$select=small,medium)"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val OCTET_STREAM_MEDIA_TYPE = DEFAULT_MIME_TYPE.toMediaType()

        internal fun encodeRemoteItemId(driveId: String, itemId: String): String =
            "$REMOTE_ITEM_PREFIX$driveId$REMOTE_ITEM_SEP$itemId"

        internal fun isKnownVaultFolderName(name: String): Boolean {
            val normalized = name.trim().lowercase(Locale.ROOT)
            return normalized == "personal vault" ||
                normalized == "personalvault" ||
                normalized == "vault" ||
                normalized == "ที่เก็บส่วนตัว" ||
                normalized == "ที่เก็บส่วนบุคคล" ||
                normalized == "ที่เก็บข้อมูลส่วนบุคคล" ||
                normalized.contains("personal vault") ||
                normalized.contains("ที่เก็บนิรภัย") ||
                normalized.contains("ห้องนิรภัย") ||
                normalized.contains("ตู้นิรภัย")
        }
    }
}

class OneDriveApiException(val code: Int, message: String) : Exception(message)
