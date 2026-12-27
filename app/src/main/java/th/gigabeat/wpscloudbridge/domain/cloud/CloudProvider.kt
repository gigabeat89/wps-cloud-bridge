package th.gigabeat.wpscloudbridge.domain.cloud

import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.CloudAccountProfile
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.FolderStats
import th.gigabeat.wpscloudbridge.domain.model.UploadResult
import java.io.File

data class CloudStreamSpec(
    val url: String,
    val headers: Map<String, String> = emptyMap()
)

data class SearchPage(val items: List<CloudItem>, val truncated: Boolean = false)

interface CloudProvider {
    val type: CloudProviderType

    suspend fun getAccountProfile(accountId: String): CloudAccountProfile

    suspend fun listChildren(accountId: String, folderId: String?): List<CloudItem>

    suspend fun listSharedWithMe(accountId: String): List<CloudItem> = emptyList()

    suspend fun searchFiles(accountId: String, query: String, folderId: String? = null): List<CloudItem>

    suspend fun searchWithStatus(accountId: String, query: String, folderId: String?): SearchPage =
        SearchPage(searchFiles(accountId, query, folderId))

    suspend fun getMetadata(accountId: String, fileId: String): CloudItem

    suspend fun computeFolderStats(accountId: String, folderId: String): FolderStats? = null

    suspend fun downloadFile(
        accountId: String,
        fileId: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): CloudItem

    suspend fun uploadUpdate(
        accountId: String,
        item: TrackedFileEntity,
        sourceFile: File,
        forceOverwrite: Boolean = false
    ): UploadResult

    suspend fun uploadNewFile(
        accountId: String,
        parentFolderId: String?,
        fileName: String,
        mimeType: String,
        sourceFile: File,
        onProgress: (bytesWritten: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): CloudItem

    suspend fun replaceFileContent(
        accountId: String,
        fileId: String,
        mimeType: String,
        sourceFile: File,
        onProgress: (bytesWritten: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): CloudItem {
        throw UnsupportedOperationException("replaceFileContent not supported by $type")
    }

    suspend fun createFolder(
        accountId: String,
        parentFolderId: String?,
        folderName: String
    ): CloudItem

    suspend fun renameItem(
        accountId: String,
        fileId: String,
        newName: String
    ): CloudItem

    suspend fun moveItem(
        accountId: String,
        fileId: String,
        targetParentId: String?,
        currentParentId: String? = null,
        newName: String? = null
    ): CloudItem {
        throw UnsupportedOperationException("moveItem not supported by $type")
    }

    suspend fun copyFile(
        accountId: String,
        fileId: String,
        targetParentId: String?,
        newName: String? = null
    ): CloudItem {
        throw UnsupportedOperationException("copyFile not supported by $type")
    }

    suspend fun moveToTrash(accountId: String, fileId: String)

    suspend fun moveToTrashIfUnchanged(accountId: String, fileId: String, expectedETag: String?) {
        moveToTrash(accountId, fileId)
    }

    suspend fun listTrash(accountId: String): List<CloudItem> = emptyList()

    suspend fun restoreFromTrash(accountId: String, fileId: String): CloudItem {
        throw UnsupportedOperationException("restoreFromTrash not supported by $type")
    }

    suspend fun deletePermanently(accountId: String, fileId: String) {
        throw UnsupportedOperationException("deletePermanently not supported by $type")
    }

    suspend fun createShareLink(accountId: String, fileId: String): String

    suspend fun exportGoogleDocToOffice(
        accountId: String,
        fileId: String,
        targetMimeType: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Long {
        throw UnsupportedOperationException("Export is only supported for Google Drive native files")
    }

    suspend fun downloadPreviewPdf(
        accountId: String,
        fileId: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Boolean = false

    suspend fun getDirectStreamSpec(
        accountId: String,
        fileId: String
    ): CloudStreamSpec? = null
}
