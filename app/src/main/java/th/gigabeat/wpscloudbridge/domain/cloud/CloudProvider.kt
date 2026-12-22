package th.gigabeat.wpscloudbridge.domain.cloud

import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.CloudAccountProfile
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.UploadResult
import java.io.File

interface CloudProvider {
    val type: CloudProviderType

    suspend fun getAccountProfile(accountId: String): CloudAccountProfile

    suspend fun listChildren(accountId: String, folderId: String?): List<CloudItem>

    suspend fun searchFiles(accountId: String, query: String): List<CloudItem>

    suspend fun getMetadata(accountId: String, fileId: String): CloudItem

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
        sourceFile: File
    ): CloudItem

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

    suspend fun moveToTrash(accountId: String, fileId: String)

    suspend fun createShareLink(accountId: String, fileId: String): String

    suspend fun exportGoogleDocToOffice(
        accountId: String,
        fileId: String,
        targetMimeType: String,
        destFile: File
    ): Long {
        throw UnsupportedOperationException("Export is only supported for Google Drive native files")
    }
}
