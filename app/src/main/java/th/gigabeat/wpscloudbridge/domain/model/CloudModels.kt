package th.gigabeat.wpscloudbridge.domain.model

import kotlinx.serialization.Serializable
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType

data class CloudAccountProfile(
    val remoteAccountId: String,
    val email: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val quotaUsedBytes: Long = 0L,
    val quotaTotalBytes: Long = 0L
)

data class CloudItem(
    val id: String,
    val name: String,
    val mimeType: String,
    val isFolder: Boolean,
    val sizeBytes: Long = 0L,
    val modifiedTimeMillis: Long = 0L,
    val createdTimeMillis: Long = 0L,
    val parentId: String? = null,
    val pathDisplay: String = "",
    val eTag: String? = null,
    val headRevisionId: String? = null,
    val md5Checksum: String? = null,
    val sha256Checksum: String? = null,
    val sha1Checksum: String? = null,
    val quickXorHash: String? = null,
    val webViewLink: String? = null,
    val isTrashed: Boolean = false,
    val sharedBy: String? = null,
    val isSharedWithMe: Boolean = false,
    val owner: String? = null,
    val createdBy: String? = null,
    val lastModifiedBy: String? = null,
    val childCount: Int? = null,
    val thumbnailUrl: String? = null,
    val isVault: Boolean = false,
    val accountId: String? = null
) {
    val selectionKey: String
        get() = if (accountId == null) id else "$accountId|$id"

    val extension: String
        get() = name.substringAfterLast('.', "").lowercase()

    val isGoogleNativeDoc: Boolean
        get() = mimeType == GOOGLE_DOC_MIME ||
            mimeType == GOOGLE_SHEET_MIME ||
            mimeType == GOOGLE_SLIDE_MIME

    val isSupportedOfficeOrPdf: Boolean
        get() = !isFolder && isWpsDocument(name, mimeType)

    val exportTarget: ExportTarget?
        get() = when (mimeType) {
            GOOGLE_DOC_MIME -> ExportTarget(
                mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                extension = "docx"
            )
            GOOGLE_SHEET_MIME -> ExportTarget(
                mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                extension = "xlsx"
            )
            GOOGLE_SLIDE_MIME -> ExportTarget(
                mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                extension = "pptx"
            )
            else -> null
        }

    companion object {
        const val GOOGLE_DOC_MIME = "application/vnd.google-apps.document"
        const val GOOGLE_SHEET_MIME = "application/vnd.google-apps.spreadsheet"
        const val GOOGLE_SLIDE_MIME = "application/vnd.google-apps.presentation"
        const val GOOGLE_FOLDER_MIME = "application/vnd.google-apps.folder"
        const val GOOGLE_SHORTCUT_MIME = "application/vnd.google-apps.shortcut"

        val SUPPORTED_OFFICE_EXTENSIONS = setOf(
            "docx", "doc", "docm", "dotx", "dot", "wps", "wpt", "rtf",
            "xlsx", "xls", "xlsm", "xltx", "xlt", "et",
            "pptx", "ppt", "pptm", "potx", "ppsx", "pps", "dps",
            "pdf"
        )

        val SUPPORTED_OFFICE_MIMES = setOf(
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.template",
            "application/vnd.ms-word.document.macroenabled.12",
            "application/wps",
            "application/rtf",
            "text/rtf",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.template",
            "application/vnd.ms-excel.sheet.macroenabled.12",
            "application/et",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.openxmlformats-officedocument.presentationml.template",
            "application/vnd.openxmlformats-officedocument.presentationml.slideshow",
            "application/vnd.ms-powerpoint.presentation.macroenabled.12",
            "application/dps",
            "application/pdf"
        )

        fun isWpsDocument(fileName: String, mimeType: String = ""): Boolean {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            val mime = mimeType.lowercase()
            return ext in SUPPORTED_OFFICE_EXTENSIONS || mime in SUPPORTED_OFFICE_MIMES
        }
    }
}

data class ExportTarget(
    val mimeType: String,
    val extension: String
)

enum class NewDocumentType(
    val label: String,
    val extension: String,
    val mimeType: String,
    val fallbackAssetName: String
) {
    WORD(
        label = "Word (.docx)",
        extension = "docx",
        mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        fallbackAssetName = "templates/blank.docx"
    ),
    EXCEL(
        label = "Excel (.xlsx)",
        extension = "xlsx",
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        fallbackAssetName = "templates/blank.xlsx"
    ),
    POWERPOINT(
        label = "PowerPoint (.pptx)",
        extension = "pptx",
        mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        fallbackAssetName = "templates/blank.pptx"
    )
}

enum class ConflictResolutionChoice {
    SAFE_COPY,
    OVERWRITE_CLOUD,
    DOWNLOAD_REMOTE
}

sealed class UploadResult {
    data class Success(val updatedItem: CloudItem) : UploadResult()
    data class Conflict(val remoteItem: CloudItem, val isLocked: Boolean = false) : UploadResult()
    data class RetryableError(val cause: Throwable, val message: String = cause.message ?: "Upload failed") : UploadResult()
}

@Serializable
data class Breadcrumb(
    val id: String?,
    val name: String
)

@Serializable
data class PinnedFolder(
    val accountId: String,
    val folderId: String,
    val name: String,
    val breadcrumbs: List<Breadcrumb> = emptyList(),
    val pinnedAt: Long = 0L
) {
    val key: String get() = keyOf(accountId, folderId)

    companion object {
        fun keyOf(accountId: String, folderId: String): String = "$accountId|$folderId"
    }
}

data class FolderStats(
    val fileCount: Int,
    val folderCount: Int,
    val totalBytes: Long,
    val isPartial: Boolean = false
)

data class AccountSummary(
    val id: String,
    val provider: CloudProviderType,
    val email: String,
    val displayName: String
)
