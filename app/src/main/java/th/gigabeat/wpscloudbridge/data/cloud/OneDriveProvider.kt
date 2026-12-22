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
import th.gigabeat.wpscloudbridge.domain.model.CloudAccountProfile
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.UploadResult
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Locale

class OneDriveProvider(
    private val httpClient: OkHttpClient,
    private val accessTokenProvider: suspend (accountId: String) -> String,
    private val baseUrl: String = "https://graph.microsoft.com/v1.0",
    private val json: Json = Json { ignoreUnknownKeys = true }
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
            val user = executeJsonGet<GraphUserDto>("$normalizedBaseUrl/me", token)
            val drive = executeJsonGet<GraphDriveDto>("$normalizedBaseUrl/me/drive", token)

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
            val initialUrl = if (folderId.isNullOrBlank()) {
                "$normalizedBaseUrl/me/drive/root/children"
            } else {
                "$normalizedBaseUrl/me/drive/items/${encodePathSegment(folderId)}/children"
            }
            fetchPagedItems(initialUrl, token)
        }

    override suspend fun searchFiles(accountId: String, query: String): List<CloudItem> =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val escaped = query.replace("'", "''")
            val encoded = encodePathSegment(escaped)
            val initialUrl = "$normalizedBaseUrl/me/drive/root/search(q='$encoded')"
            fetchPagedItems(initialUrl, token)
        }

    override suspend fun getMetadata(accountId: String, fileId: String): CloudItem =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val dto = executeJsonGet<GraphDriveItemDto>(
                "$normalizedBaseUrl/me/drive/items/${encodePathSegment(fileId)}",
                token
            )
            dto.toCloudItem()
        }

    override suspend fun downloadFile(
        accountId: String,
        fileId: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val parentDir = destFile.parentFile
        if (parentDir != null && !parentDir.exists()) {
            parentDir.mkdirs()
        }

        val tempFile = File(parentDir, "${destFile.name}.download.tmp")
        val request = Request.Builder()
            .url("$normalizedBaseUrl/me/drive/items/${encodePathSegment(fileId)}/content")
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

            if (destFile.exists() && !tempFile.renameTo(destFile)) {
                destFile.delete()
                if (!tempFile.renameTo(destFile)) {
                    tempFile.copyTo(destFile, overwrite = true)
                    tempFile.delete()
                }
            } else if (!destFile.exists()) {
                if (!tempFile.renameTo(destFile)) {
                    tempFile.copyTo(destFile, overwrite = true)
                    tempFile.delete()
                }
            }
        } catch (e: Throwable) {
            tempFile.delete()
            throw e
        }

        val dto = executeJsonGet<GraphDriveItemDto>(
            "$normalizedBaseUrl/me/drive/items/${encodePathSegment(fileId)}",
            token
        )
        dto.toCloudItem()
    }

    override suspend fun uploadUpdate(
        accountId: String,
        item: TrackedFileEntity,
        sourceFile: File,
        forceOverwrite: Boolean
    ): UploadResult = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val fileLength = sourceFile.length()
        val encodedId = encodePathSegment(item.remoteFileId)

        if (fileLength <= SIMPLE_UPLOAD_MAX_BYTES) {
            val mediaType = item.mimeType.ifBlank { DEFAULT_MIME_TYPE }.toMediaType()
            val requestBuilder = Request.Builder()
                .url("$normalizedBaseUrl/me/drive/items/$encodedId/content")
                .header("Authorization", "Bearer $token")
                .put(sourceFile.asRequestBody(mediaType))

            if (!forceOverwrite && !item.remoteEtag.isNullOrBlank()) {
                requestBuilder.header("If-Match", item.remoteEtag)
            }

            return@withContext try {
                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    when {
                        response.code == 412 -> {
                            val remote = runCatching {
                                executeJsonGet<GraphDriveItemDto>(
                                    "$normalizedBaseUrl/me/drive/items/$encodedId",
                                    token
                                ).toCloudItem()
                            }.getOrElse {
                                item.toFallbackCloudItem()
                            }
                            UploadResult.Conflict(remote)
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
                            UploadResult.Success(dto.toCloudItem())
                        }
                        else -> {
                            val err = response.body?.string().orEmpty()
                            throw IOException("OneDrive upload failed (HTTP ${response.code}): $err")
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
                    "$normalizedBaseUrl/me/drive/items/$encodedId",
                    token
                ).toCloudItem()
            } catch (e: IOException) {
                return@withContext UploadResult.RetryableError(e)
            }
            if (remote.eTag != null && remote.eTag != item.remoteEtag) {
                return@withContext UploadResult.Conflict(remote)
            }
        }

        val sessionUrl = "$normalizedBaseUrl/me/drive/items/$encodedId/createUploadSession"
        uploadViaSession(sessionUrl, token, sourceFile)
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
        val itemPathPrefix = if (parentFolderId.isNullOrBlank()) {
            "$normalizedBaseUrl/me/drive/root:/$encodedName:"
        } else {
            "$normalizedBaseUrl/me/drive/items/${encodePathSegment(parentFolderId)}:/$encodedName:"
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
                return@withContext json.decodeFromString<GraphDriveItemDto>(bodyText).toCloudItem()
            }
        }

        when (val result = uploadViaSession("$itemPathPrefix/createUploadSession", token, sourceFile, onProgress)) {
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
        val encodedId = encodePathSegment(fileId)
        if (sourceFile.length() <= SIMPLE_UPLOAD_MAX_BYTES) {
            val mediaType = mimeType.ifBlank { DEFAULT_MIME_TYPE }.toMediaType()
            val request = Request.Builder()
                .url("$normalizedBaseUrl/me/drive/items/$encodedId/content")
                .header("Authorization", "Bearer $token")
                .put(sourceFile.asProgressRequestBody(mediaType, onProgress))
                .build()
            httpClient.newCall(request).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("OneDrive replaceFileContent failed (HTTP ${response.code}): $bodyText")
                }
                return@withContext json.decodeFromString<GraphDriveItemDto>(bodyText).toCloudItem()
            }
        }
        when (val result = uploadViaSession(
            "$normalizedBaseUrl/me/drive/items/$encodedId/createUploadSession",
            token,
            sourceFile,
            onProgress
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
        val url = if (parentFolderId.isNullOrBlank()) {
            "$normalizedBaseUrl/me/drive/root/children"
        } else {
            "$normalizedBaseUrl/me/drive/items/${encodePathSegment(parentFolderId)}/children"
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
            json.decodeFromString<GraphDriveItemDto>(bodyText).toCloudItem()
        }
    }

    override suspend fun renameItem(
        accountId: String,
        fileId: String,
        newName: String
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val payload = requestJson.encodeToString(GraphRenameRequest(name = newName))
        val request = Request.Builder()
            .url("$normalizedBaseUrl/me/drive/items/${encodePathSegment(fileId)}")
            .header("Authorization", "Bearer $token")
            .patch(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("OneDrive renameItem failed (HTTP ${response.code}): $bodyText")
            }
            json.decodeFromString<GraphDriveItemDto>(bodyText).toCloudItem()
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
        val destParentId = resolveTargetParentId(accountId, targetParentId, token)
        val payload = requestJson.encodeToString(
            GraphMoveRequest(
                parentReference = GraphParentReferenceDto(id = destParentId),
                name = newName?.takeIf { it.isNotBlank() }
            )
        )
        val request = Request.Builder()
            .url("$normalizedBaseUrl/me/drive/items/${encodePathSegment(fileId)}")
            .header("Authorization", "Bearer $token")
            .patch(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("OneDrive moveItem failed (HTTP ${response.code}): $bodyText")
            }
            json.decodeFromString<GraphDriveItemDto>(bodyText).toCloudItem()
        }
    }

    override suspend fun copyFile(
        accountId: String,
        fileId: String,
        targetParentId: String?,
        newName: String?
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val destParentId = resolveTargetParentId(accountId, targetParentId, token)
        val payload = requestJson.encodeToString(
            GraphCopyRequest(
                parentReference = GraphParentReferenceDto(id = destParentId),
                name = newName?.takeIf { it.isNotBlank() }
            )
        )
        val request = Request.Builder()
            .url("$normalizedBaseUrl/me/drive/items/${encodePathSegment(fileId)}/copy")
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
                    immediateItem = json.decodeFromString<GraphDriveItemDto>(bodyText).toCloudItem()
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
                    return@withContext if (createdId != null) {
                        getMetadata(accountId, createdId)
                    } else {
                        CloudItem(
                            id = "",
                            name = newName.orEmpty(),
                            mimeType = DEFAULT_MIME_TYPE,
                            isFolder = false,
                            parentId = destParentId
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

    private fun resolveTargetParentId(accountId: String, targetParentId: String?, token: String): String {
        if (!targetParentId.isNullOrBlank()) return targetParentId
        rootFolderIdCache[accountId]?.let { return it }
        val root = executeJsonGet<GraphDriveItemDto>("$normalizedBaseUrl/me/drive/root", token)
        val rootId = root.id.takeIf { it.isNotBlank() }
            ?: throw IOException("OneDrive root folder ID missing")
        rootFolderIdCache[accountId] = rootId
        return rootId
    }

    override suspend fun moveToTrash(accountId: String, fileId: String) {
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val request = Request.Builder()
                .url("$normalizedBaseUrl/me/drive/items/${encodePathSegment(fileId)}")
                .header("Authorization", "Bearer $token")
                .delete()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.code != 204 && response.code != 200) {
                    val err = response.body?.string().orEmpty()
                    throw IOException("OneDrive moveToTrash failed (HTTP ${response.code}): $err")
                }
            }
        }
    }

    override suspend fun createShareLink(accountId: String, fileId: String): String =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val payload = requestJson.encodeToString(GraphCreateLinkRequest(type = "view", scope = "anonymous"))
            val request = Request.Builder()
                .url("$normalizedBaseUrl/me/drive/items/${encodePathSegment(fileId)}/createLink")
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

    private fun uploadViaSession(
        createSessionUrl: String,
        token: String,
        sourceFile: File,
        onProgress: (bytesWritten: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): UploadResult {
        val uploadUrl = try {
            val sessionBody = requestJson.encodeToString(GraphCreateUploadSessionRequest())
            val sessionRequest = Request.Builder()
                .url(createSessionUrl)
                .header("Authorization", "Bearer $token")
                .post(sessionBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(sessionRequest).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (response.code == 429 || response.code in 500..599) {
                    return UploadResult.RetryableError(
                        IOException("OneDrive createUploadSession failed (HTTP ${response.code}): $bodyText")
                    )
                }
                if (!response.isSuccessful) {
                    throw IOException("OneDrive createUploadSession failed (HTTP ${response.code}): $bodyText")
                }
                val dto = json.decodeFromString<GraphUploadSessionResponseDto>(bodyText)
                dto.uploadUrl.takeIf { it.isNotBlank() }
                    ?: throw IOException("OneDrive createUploadSession response missing uploadUrl")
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
                            response.code == 429 || response.code in 500..599 -> {
                                return UploadResult.RetryableError(
                                    IOException("OneDrive chunk upload failed (HTTP ${response.code}): $bodyText")
                                )
                            }
                            else -> {
                                throw IOException("OneDrive chunk upload failed (HTTP ${response.code}): $bodyText")
                            }
                        }
                    }

                    offset += read
                    onProgress(offset, totalSize)
                }

                val item = finalItem
                    ?: throw IOException("OneDrive resumable upload finished without returning DriveItem metadata")
                UploadResult.Success(item.toCloudItem())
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

    private fun fetchPagedItems(initialUrl: String, token: String): List<CloudItem> {
        val items = mutableListOf<CloudItem>()
        val visited = mutableSetOf<String>()
        var nextUrl: String? = initialUrl

        while (!nextUrl.isNullOrBlank() && visited.add(nextUrl)) {
            val page = executeJsonGet<GraphDriveItemListDto>(nextUrl, token)
            items.addAll(page.value.map { it.toCloudItem() })
            nextUrl = page.nextLink
        }

        return items.sortedWith(
            compareBy<CloudItem>({ !it.isFolder }, { it.name.lowercase(Locale.ROOT) })
        )
    }

    private inline fun <reified T> executeJsonGet(url: String, token: String): T {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("OneDrive GET failed (HTTP ${response.code}): $bodyText")
            }
            return json.decodeFromString<T>(bodyText)
        }
    }

    private fun GraphDriveItemDto.toCloudItem(): CloudItem {
        val isFolderItem = folder != null
        val resolvedMimeType = if (isFolderItem) {
            FOLDER_MIME_TYPE
        } else {
            file?.mimeType?.takeIf { it.isNotBlank() } ?: DEFAULT_MIME_TYPE
        }
        return CloudItem(
            id = id,
            name = name,
            mimeType = resolvedMimeType,
            isFolder = isFolderItem,
            sizeBytes = size,
            modifiedTimeMillis = parseIsoTimestamp(lastModifiedDateTime),
            parentId = parentReference?.id,
            pathDisplay = buildPathDisplay(parentReference?.path, name),
            eTag = eTag,
            webViewLink = webUrl,
            isTrashed = deleted != null
        )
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
        val stripped = parentPath.substringAfter("/drive/root:", missingDelimiterValue = parentPath)
            .trimEnd('/')
        return if (stripped.isEmpty()) "/$name" else "$stripped/$name"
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
        private const val COPY_MONITOR_MAX_ATTEMPTS: Int = 180
        private const val COPY_MONITOR_POLL_MS: Long = 500L
        private const val DOWNLOAD_BUFFER_SIZE: Int = 8 * 1024
        private const val FOLDER_MIME_TYPE = "inode/directory"
        private const val DEFAULT_MIME_TYPE = "application/octet-stream"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val OCTET_STREAM_MEDIA_TYPE = DEFAULT_MIME_TYPE.toMediaType()
    }
}
