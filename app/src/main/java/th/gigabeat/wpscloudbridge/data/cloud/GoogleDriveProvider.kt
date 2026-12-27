package th.gigabeat.wpscloudbridge.data.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import th.gigabeat.wpscloudbridge.domain.cloud.SearchPage
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.cloud.CloudProvider
import th.gigabeat.wpscloudbridge.domain.cloud.CloudStreamSpec
import th.gigabeat.wpscloudbridge.domain.model.CloudAccountProfile
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.FolderStats
import th.gigabeat.wpscloudbridge.domain.model.UploadResult
import java.io.File
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import java.util.ArrayDeque

class GoogleDriveApiException(
    val code: Int,
    override val message: String
) : IOException("Google Drive API error ($code): $message")

class GoogleDriveProvider(
    private val httpClient: OkHttpClient,
    private val accessTokenProvider: suspend (accountId: String) -> String,
    private val baseUrl: String = "https://www.googleapis.com/drive/v3",
    private val uploadBaseUrl: String = "https://www.googleapis.com/upload/drive/v3",
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val onUnauthorized: (suspend (accountId: String) -> Unit)? = null
) : CloudProvider {

    override val type: CloudProviderType = CloudProviderType.GOOGLE_DRIVE

    private val requestJson: Json = Json(from = json) {
        explicitNulls = false
    }

    override suspend fun getAccountProfile(accountId: String): CloudAccountProfile =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val url = "${baseUrl.trimEnd('/')}/about".toHttpUrl().newBuilder()
                .addQueryParameter("fields", "user,storageQuota")
                .build()

            val request = newAuthorizedRequest(token, url).get().build()
            val body = executeForBodyString(request, accountId)
            val response = json.decodeFromString<DriveAboutResponse>(body)
            val user = response.user
            val quota = response.storageQuota
            val email = user?.emailAddress.orEmpty()

            CloudAccountProfile(
                remoteAccountId = email.takeIf { it.isNotBlank() } ?: user?.permissionId.orEmpty(),
                email = email,
                displayName = user?.displayName?.takeIf { it.isNotBlank() } ?: email,
                avatarUrl = user?.photoLink,
                quotaUsedBytes = quota?.usage?.toLongOrNull() ?: 0L,
                quotaTotalBytes = quota?.limit?.toLongOrNull() ?: 0L
            )
        }

    override suspend fun listChildren(accountId: String, folderId: String?): List<CloudItem> =
        withContext(Dispatchers.IO) {
            val targetFolder = folderId ?: "root"
            val query = "'${escapeDriveQuery(targetFolder)}' in parents and trashed = false"
            listFilesByQuery(accountId, query)
        }

    override suspend fun listSharedWithMe(accountId: String): List<CloudItem> =
        withContext(Dispatchers.IO) {
            listFilesByQuery(accountId, "sharedWithMe = true and trashed = false", sharedWithMe = true)
        }

    override suspend fun searchFiles(accountId: String, query: String, folderId: String?): List<CloudItem> =
        searchWithStatus(accountId, query, folderId).items

    override suspend fun searchWithStatus(accountId: String, query: String, folderId: String?): SearchPage =
        withContext(Dispatchers.IO) {
            val driveQuery = "name contains '${escapeDriveQuery(query)}' and trashed = false"
            val results = listFilesByQuery(accountId, driveQuery)
            val root = folderId?.takeIf { it.isNotBlank() } ?: return@withContext SearchPage(results)
            val parents = results.mapNotNullTo(mutableSetOf()) { it.parentId }
            val visited = mutableSetOf(root)
            parents.remove(root)
            val truncated = parents.isNotEmpty() && collectDescendantFolderIds(accountId, root, visited, parents)
            SearchPage(results.filter { it.parentId in visited }, truncated)
        }

    // Stop once every matching parent is accounted for, even in a deep tree.
    private suspend fun collectDescendantFolderIds(
        accountId: String,
        rootFolderId: String,
        visited: MutableSet<String>,
        pendingParents: MutableSet<String>
    ): Boolean {
        val token = accessTokenProvider(accountId)
        var frontier = listOf(rootFolderId)
        val maxFolders = 2000
        val batchSize = 20

        while (frontier.isNotEmpty()) {
            coroutineContext.ensureActive()
            val nextFrontier = mutableListOf<String>()
            for (batch in frontier.chunked(batchSize)) {
                coroutineContext.ensureActive()
                val parentClause = batch.joinToString(" or ") { "'${escapeDriveQuery(it)}' in parents" }
                val q = "($parentClause) and mimeType = '${CloudItem.GOOGLE_FOLDER_MIME}' and trashed = false"
                var pageToken: String? = null
                do {
                    val urlBuilder = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
                        .addQueryParameter("q", q)
                        .addQueryParameter("fields", "nextPageToken,files(id)")
                        .addQueryParameter("pageSize", "1000")
                        .addQueryParameter("supportsAllDrives", "true")
                        .addQueryParameter("includeItemsFromAllDrives", "true")
                    if (!pageToken.isNullOrBlank()) {
                        urlBuilder.addQueryParameter("pageToken", pageToken)
                    }
                    val request = newAuthorizedRequest(token, urlBuilder.build()).get().build()
                    val body = executeForBodyString(request, accountId)
                    val page = json.decodeFromString<DriveFolderIds>(body)
                    for (folder in page.files) {
                        if (folder.id.isNotBlank() && visited.add(folder.id)) {
                            nextFrontier.add(folder.id)
                            pendingParents.remove(folder.id)
                            if (pendingParents.isEmpty()) return false
                            if (visited.size >= maxFolders) return true
                        }
                    }
                    pageToken = page.nextPageToken
                } while (!pageToken.isNullOrBlank())
            }
            frontier = nextFrontier
        }
        return false
    }

    override suspend fun getMetadata(accountId: String, fileId: String): CloudItem =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val url = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
                .addPathSegment(fileId)
                .addQueryParameter("fields", FILE_FIELDS)
                .addQueryParameter("supportsAllDrives", "true")
                .build()

            val request = newAuthorizedRequest(token, url).get().build()
            val body = executeForBodyString(request, accountId)
            json.decodeFromString<DriveFileDto>(body).toCloudItem()
        }

    override suspend fun computeFolderStats(accountId: String, folderId: String): FolderStats =
        withContext(Dispatchers.IO) {
            var fileCount = 0
            var folderCount = 0
            var totalBytes = 0L
            var isPartial = false
            val visitedFolders = mutableSetOf(folderId)
            val queue = ArrayDeque<String>()
            queue.add(folderId)

            while (queue.isNotEmpty()) {
                coroutineContext.ensureActive()
                if (visitedFolders.size > MAX_STATS_FOLDERS || (fileCount + folderCount) >= MAX_STATS_ENTRIES) {
                    isPartial = true
                    break
                }
                val currentId = queue.removeFirst()
                val children = listChildren(accountId, currentId)
                for (child in children) {
                    if (child.isFolder) {
                        folderCount++
                        if (visitedFolders.size < MAX_STATS_FOLDERS && visitedFolders.add(child.id)) {
                            queue.addLast(child.id)
                        } else if (child.id !in visitedFolders) {
                            isPartial = true
                        }
                    } else {
                        fileCount++
                        totalBytes += child.sizeBytes.coerceAtLeast(0L)
                    }
                    if ((fileCount + folderCount) >= MAX_STATS_ENTRIES) {
                        isPartial = true
                        break
                    }
                }
            }
            FolderStats(
                fileCount = fileCount,
                folderCount = folderCount,
                totalBytes = totalBytes,
                isPartial = isPartial
            )
        }

    override suspend fun downloadFile(
        accountId: String,
        fileId: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val url = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addPathSegment(fileId)
            .addQueryParameter("alt", "media")
            .addQueryParameter("supportsAllDrives", "true")
            .build()

        val request = newAuthorizedRequest(token, url).get().build()
        httpClient.newCall(request).execute().use { response ->
            ensureSuccessful(response, accountId)
            streamResponseToFile(response, destFile, onProgress)
        }
        getMetadata(accountId, fileId)
    }

    override suspend fun getDirectStreamSpec(
        accountId: String,
        fileId: String
    ): CloudStreamSpec = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val url = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addPathSegment(fileId)
            .addQueryParameter("alt", "media")
            .addQueryParameter("supportsAllDrives", "true")
            .build()
            .toString()
        CloudStreamSpec(
            url = url,
            headers = mapOf("Authorization" to "Bearer $token")
        )
    }

    override suspend fun uploadUpdate(
        accountId: String,
        item: TrackedFileEntity,
        sourceFile: File,
        forceOverwrite: Boolean
    ): UploadResult = withContext(Dispatchers.IO) {
        try {
            if (!forceOverwrite) {
                val remote = getMetadata(accountId, item.remoteFileId)
                if (hasConflict(remote, item)) {
                    return@withContext UploadResult.Conflict(remote)
                }
            }

            val token = accessTokenProvider(accountId)
            val sessionUrl = "${uploadBaseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
                .addPathSegment(item.remoteFileId)
                .addQueryParameter("uploadType", "resumable")
                .addQueryParameter("fields", FILE_FIELDS)
                .addQueryParameter("supportsAllDrives", "true")
                .build()

            val contentType = item.mimeType.ifBlank { DEFAULT_OCTET_STREAM }
            val initRequest = newAuthorizedRequest(token, sessionUrl)
                .header("X-Upload-Content-Type", contentType)
                .header("X-Upload-Content-Length", sourceFile.length().toString())
                .patch("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val uploadLocation = httpClient.newCall(initRequest).execute().use { response ->
                ensureSuccessful(response, accountId)
                response.header("Location")
                    ?.takeIf { it.isNotBlank() }
                    ?: throw IOException("Missing Location header for Google Drive resumable upload")
            }

            val fileMediaType = contentType.toMediaTypeOrNull() ?: OCTET_STREAM_MEDIA_TYPE
            val putRequest = newAuthorizedRequest(token, uploadLocation)
                .put(sourceFile.asRequestBody(fileMediaType))
                .build()

            val updatedBody = executeForBodyString(putRequest, accountId)
            val updated = json.decodeFromString<DriveFileDto>(updatedBody).toCloudItem()
            UploadResult.Success(updated)
        } catch (e: GoogleDriveApiException) {
            if (e.code == 429 || e.code in 500..599) {
                UploadResult.RetryableError(e, e.message)
            } else {
                throw e
            }
        } catch (e: IOException) {
            UploadResult.RetryableError(e, e.message ?: "Upload failed")
        }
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
        val sessionUrl = "${uploadBaseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addQueryParameter("uploadType", "resumable")
            .addQueryParameter("fields", FILE_FIELDS)
            .addQueryParameter("supportsAllDrives", "true")
            .build()

        val parents = when (parentFolderId) {
            null -> listOf("root")
            "" -> null
            else -> listOf(parentFolderId)
        }
        val metadataJson = json.encodeToString(
            DriveCreateFileMetadataRequest(
                name = fileName,
                mimeType = mimeType,
                parents = parents
            )
        )

        val contentType = mimeType.ifBlank { DEFAULT_OCTET_STREAM }
        val initRequest = newAuthorizedRequest(token, sessionUrl)
            .header("X-Upload-Content-Type", contentType)
            .header("X-Upload-Content-Length", sourceFile.length().toString())
            .post(metadataJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val uploadLocation = httpClient.newCall(initRequest).execute().use { response ->
            ensureSuccessful(response, accountId)
            response.header("Location")
                ?.takeIf { it.isNotBlank() }
                ?: throw IOException("Missing Location header for Google Drive resumable upload")
        }

        val fileMediaType = contentType.toMediaTypeOrNull() ?: OCTET_STREAM_MEDIA_TYPE
        val putRequest = newAuthorizedRequest(token, uploadLocation)
            .put(sourceFile.asProgressRequestBody(fileMediaType, onProgress))
            .build()

        val body = executeForBodyString(putRequest, accountId)
        json.decodeFromString<DriveFileDto>(body).toCloudItem()
    }

    override suspend fun replaceFileContent(
        accountId: String,
        fileId: String,
        mimeType: String,
        sourceFile: File,
        onProgress: (bytesWritten: Long, totalBytes: Long) -> Unit
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val sessionUrl = "${uploadBaseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addPathSegment(fileId)
            .addQueryParameter("uploadType", "resumable")
            .addQueryParameter("fields", FILE_FIELDS)
            .addQueryParameter("supportsAllDrives", "true")
            .build()

        val contentType = mimeType.ifBlank { DEFAULT_OCTET_STREAM }
        val initRequest = newAuthorizedRequest(token, sessionUrl)
            .header("X-Upload-Content-Type", contentType)
            .header("X-Upload-Content-Length", sourceFile.length().toString())
            .patch("{}".toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val uploadLocation = httpClient.newCall(initRequest).execute().use { response ->
            ensureSuccessful(response, accountId)
            response.header("Location")
                ?.takeIf { it.isNotBlank() }
                ?: throw IOException("Missing Location header for Google Drive resumable upload")
        }

        val fileMediaType = contentType.toMediaTypeOrNull() ?: OCTET_STREAM_MEDIA_TYPE
        val putRequest = newAuthorizedRequest(token, uploadLocation)
            .put(sourceFile.asProgressRequestBody(fileMediaType, onProgress))
            .build()

        val body = executeForBodyString(putRequest, accountId)
        json.decodeFromString<DriveFileDto>(body).toCloudItem()
    }

    override suspend fun createFolder(
        accountId: String,
        parentFolderId: String?,
        folderName: String
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val url = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addQueryParameter("fields", FILE_FIELDS)
            .addQueryParameter("supportsAllDrives", "true")
            .build()

        val payload = json.encodeToString(
            DriveCreateFileMetadataRequest(
                name = folderName,
                mimeType = CloudItem.GOOGLE_FOLDER_MIME,
                parents = listOf(parentFolderId ?: "root")
            )
        )
        val request = newAuthorizedRequest(token, url)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val body = executeForBodyString(request, accountId)
        json.decodeFromString<DriveFileDto>(body).toCloudItem()
    }

    override suspend fun renameItem(
        accountId: String,
        fileId: String,
        newName: String
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val url = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addPathSegment(fileId)
            .addQueryParameter("fields", FILE_FIELDS)
            .addQueryParameter("supportsAllDrives", "true")
            .build()

        val payload = json.encodeToString(DriveRenameRequest(name = newName))
        val request = newAuthorizedRequest(token, url)
            .patch(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val body = executeForBodyString(request, accountId)
        json.decodeFromString<DriveFileDto>(body).toCloudItem()
    }

    override suspend fun moveItem(
        accountId: String,
        fileId: String,
        targetParentId: String?,
        currentParentId: String?,
        newName: String?
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val destParent = targetParentId?.takeIf { it.isNotBlank() } ?: "root"
        val oldParent = currentParentId?.takeIf { it.isNotBlank() } ?: getMetadata(accountId, fileId).parentId
        val urlBuilder = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addPathSegment(fileId)
            .addQueryParameter("fields", FILE_FIELDS)
            .addQueryParameter("supportsAllDrives", "true")
        if (oldParent != destParent) {
            urlBuilder.addQueryParameter("addParents", destParent)
            if (!oldParent.isNullOrBlank()) {
                urlBuilder.addQueryParameter("removeParents", oldParent)
            }
        }
        val payload = if (!newName.isNullOrBlank()) {
            json.encodeToString(DriveRenameRequest(name = newName))
        } else {
            "{}"
        }
        val request = newAuthorizedRequest(token, urlBuilder.build())
            .patch(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val body = executeForBodyString(request, accountId)
        json.decodeFromString<DriveFileDto>(body).toCloudItem()
    }

    override suspend fun copyFile(
        accountId: String,
        fileId: String,
        targetParentId: String?,
        newName: String?
    ): CloudItem = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val url = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addPathSegment(fileId)
            .addPathSegment("copy")
            .addQueryParameter("fields", FILE_FIELDS)
            .addQueryParameter("supportsAllDrives", "true")
            .build()
        val destParent = targetParentId?.takeIf { it.isNotBlank() } ?: "root"
        val payload = requestJson.encodeToString(
            DriveCopyFileRequest(
                name = newName?.takeIf { it.isNotBlank() },
                parents = listOf(destParent)
            )
        )
        val request = newAuthorizedRequest(token, url)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val body = executeForBodyString(request, accountId)
        json.decodeFromString<DriveFileDto>(body).toCloudItem()
    }

    override suspend fun moveToTrash(accountId: String, fileId: String) =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val url = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
                .addPathSegment(fileId)
                .addQueryParameter("supportsAllDrives", "true")
                .build()

            val payload = json.encodeToString(DriveTrashRequest(trashed = true))
            val request = newAuthorizedRequest(token, url)
                .patch(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(request).execute().use { response ->
                ensureSuccessful(response, accountId)
            }
        }

    override suspend fun listTrash(accountId: String): List<CloudItem> =
        withContext(Dispatchers.IO) {
            listFilesByQuery(accountId, "trashed = true")
        }

    override suspend fun restoreFromTrash(accountId: String, fileId: String): CloudItem =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val url = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
                .addPathSegment(fileId)
                .addQueryParameter("fields", FILE_FIELDS)
                .addQueryParameter("supportsAllDrives", "true")
                .build()

            val payload = json.encodeToString(DriveTrashRequest(trashed = false))
            val request = newAuthorizedRequest(token, url)
                .patch(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val body = executeForBodyString(request, accountId)
            json.decodeFromString<DriveFileDto>(body).toCloudItem()
        }

    override suspend fun deletePermanently(accountId: String, fileId: String) =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val url = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
                .addPathSegment(fileId)
                .addQueryParameter("supportsAllDrives", "true")
                .build()

            val request = newAuthorizedRequest(token, url)
                .delete()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.code != 404) {
                    ensureSuccessful(response, accountId)
                }
            }
        }

    override suspend fun createShareLink(accountId: String, fileId: String): String =
        withContext(Dispatchers.IO) {
            val token = accessTokenProvider(accountId)
            val url = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
                .addPathSegment(fileId)
                .addPathSegment("permissions")
                .addQueryParameter("supportsAllDrives", "true")
                .build()

            val payload = json.encodeToString(
                DrivePermissionRequest(type = "anyone", role = "reader")
            )
            val request = newAuthorizedRequest(token, url)
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(request).execute().use { response ->
                ensureSuccessful(response, accountId)
            }

            val metadata = getMetadata(accountId, fileId)
            metadata.webViewLink?.takeIf { it.isNotBlank() }
                ?: "https://drive.google.com/file/d/$fileId/view"
        }

    override suspend fun exportGoogleDocToOffice(
        accountId: String,
        fileId: String,
        targetMimeType: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Long = withContext(Dispatchers.IO) {
        val token = accessTokenProvider(accountId)
        val url = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addPathSegment(fileId)
            .addPathSegment("export")
            .addQueryParameter("mimeType", targetMimeType)
            .build()

        val request = newAuthorizedRequest(token, url).get().build()
        httpClient.newCall(request).execute().use { response ->
            ensureSuccessful(response, accountId)
            streamResponseToFile(response, destFile, onProgress)
        }
    }

    private suspend fun listFilesByQuery(
        accountId: String,
        query: String,
        sharedWithMe: Boolean = false
    ): List<CloudItem> {
        val token = accessTokenProvider(accountId)
        val items = mutableListOf<CloudItem>()
        var pageToken: String? = null

        do {
            val urlBuilder = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("fields", "nextPageToken,files($FILE_FIELDS)")
                .addQueryParameter("pageSize", PAGE_SIZE.toString())
                .addQueryParameter("supportsAllDrives", "true")
                .addQueryParameter("includeItemsFromAllDrives", "true")
            if (!pageToken.isNullOrBlank()) {
                urlBuilder.addQueryParameter("pageToken", pageToken)
            }

            val request = newAuthorizedRequest(token, urlBuilder.build()).get().build()
            val body = executeForBodyString(request, accountId)
            val page = json.decodeFromString<DriveFileListResponse>(body)
            items.addAll(page.files.map { it.toCloudItem(sharedWithMe = sharedWithMe) })
            pageToken = page.nextPageToken
        } while (!pageToken.isNullOrBlank())

        val deduped = LinkedHashMap<String, CloudItem>(items.size)
        for (item in items) {
            deduped.putIfAbsent(item.id, item)
        }

        return deduped.values.sortedWith(
            compareBy<CloudItem> { !it.isFolder }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        )
    }

    private fun hasConflict(remote: CloudItem, local: TrackedFileEntity): Boolean {
        val hasRevisionPair = remote.headRevisionId != null && local.remoteRevisionId != null
        val hasMd5Pair = remote.md5Checksum != null && local.remoteMd5 != null
        if (hasRevisionPair && remote.headRevisionId != local.remoteRevisionId) {
            return true
        }
        if (hasMd5Pair && remote.md5Checksum != local.remoteMd5) {
            return true
        }
        if (!hasRevisionPair && !hasMd5Pair &&
            local.remoteModifiedAt > 0L &&
            remote.modifiedTimeMillis > local.remoteModifiedAt
        ) {
            return true
        }
        return false
    }

    private fun newAuthorizedRequest(token: String, url: HttpUrl): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")

    private fun newAuthorizedRequest(token: String, url: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")

    private suspend fun executeForBodyString(request: Request, accountId: String): String =
        httpClient.newCall(request).execute().use { response ->
            ensureSuccessful(response, accountId)
            response.body?.string().orEmpty()
        }

    private suspend fun ensureSuccessful(response: Response, accountId: String) {
        if (!response.isSuccessful) {
            val errorBody = response.body?.string().orEmpty()
            val detail = errorBody.ifBlank { response.message }
            if (response.code == 401) {
                onUnauthorized?.invoke(accountId)
            }
            throw GoogleDriveApiException(response.code, detail)
        }
    }

    private fun streamResponseToFile(
        response: Response,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Long {
        val body = response.body ?: throw IOException("Empty response body from Google Drive")
        val parentDir = destFile.parentFile
        if (parentDir != null && !parentDir.exists()) {
            parentDir.mkdirs()
        }
        val tempFile = File.createTempFile(".bridge_download_", ".tmp", destFile.absoluteFile.parentFile)
        val totalBytes = body.contentLength()
        var bytesRead = 0L

        try {
            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        bytesRead += read
                        onProgress(bytesRead, totalBytes)
                    }
                    output.flush()
                }
            }
            FileUtils.commitReplacement(tempFile, destFile)
            return bytesRead
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    private fun DriveFileDto.toCloudItem(sharedWithMe: Boolean = false): CloudItem {
        val resolvedId = if (mimeType == CloudItem.GOOGLE_SHORTCUT_MIME && !shortcutDetails?.targetId.isNullOrBlank()) {
            shortcutDetails!!.targetId!!
        } else {
            id
        }
        val resolvedMime = if (mimeType == CloudItem.GOOGLE_SHORTCUT_MIME && !shortcutDetails?.targetMimeType.isNullOrBlank()) {
            shortcutDetails!!.targetMimeType!!
        } else {
            mimeType
        }
        val firstOwner = owners?.firstOrNull()
        val ownerFormatted = formatDriveUser(firstOwner)
        val sharedByLabel = if (sharedWithMe) {
            firstOwner?.displayName?.takeIf { it.isNotBlank() } ?: firstOwner?.emailAddress?.takeIf { it.isNotBlank() }
        } else null
        return CloudItem(
            id = resolvedId,
            name = name,
            mimeType = resolvedMime,
            isFolder = resolvedMime == CloudItem.GOOGLE_FOLDER_MIME,
            sizeBytes = size?.toLongOrNull() ?: 0L,
            modifiedTimeMillis = parseModifiedTime(modifiedTime),
            createdTimeMillis = parseModifiedTime(createdTime),
            parentId = parents?.firstOrNull(),
            headRevisionId = headRevisionId,
            md5Checksum = md5Checksum,
            webViewLink = webViewLink,
            isTrashed = trashed,
            sharedBy = sharedByLabel,
            isSharedWithMe = sharedWithMe,
            owner = ownerFormatted,
            lastModifiedBy = formatDriveUser(lastModifyingUser),
            thumbnailUrl = thumbnailLink?.takeIf { it.isNotBlank() }
        )
    }

    private fun formatDriveUser(user: DriveOwnerDto?): String? {
        if (user == null) return null
        val name = user.displayName?.takeIf { it.isNotBlank() }
        val email = user.emailAddress?.takeIf { it.isNotBlank() }
        return when {
            name != null && email != null && !name.equals(email, ignoreCase = true) -> "$name ($email)"
            name != null -> name
            email != null -> email
            else -> null
        }
    }

    private fun parseModifiedTime(value: String?): Long {
        if (value.isNullOrBlank()) return 0L
        return try {
            Instant.parse(value).toEpochMilli()
        } catch (_: Exception) {
            0L
        }
    }

    companion object {
        const val FILE_FIELDS =
            "id,name,mimeType,size,createdTime,modifiedTime,parents,headRevisionId,md5Checksum,webViewLink,trashed,owners(displayName,emailAddress),lastModifyingUser(displayName,emailAddress),shortcutDetails(targetId,targetMimeType),thumbnailLink"
        private const val PAGE_SIZE = 200
        private const val MAX_STATS_FOLDERS = 40
        private const val MAX_STATS_ENTRIES = 2000
        private const val DEFAULT_OCTET_STREAM = "application/octet-stream"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val OCTET_STREAM_MEDIA_TYPE = DEFAULT_OCTET_STREAM.toMediaType()

        fun escapeDriveQuery(raw: String): String =
            raw.replace("\\", "\\\\").replace("'", "\\'")
    }
}
