package th.gigabeat.wpscloudbridge.data.cloud

import kotlinx.serialization.Serializable

@Serializable
data class DriveAboutResponse(
    val user: DriveUserDto? = null,
    val storageQuota: DriveStorageQuotaDto? = null
)

@Serializable
data class DriveUserDto(
    val displayName: String? = null,
    val emailAddress: String? = null,
    val photoLink: String? = null,
    val permissionId: String? = null
)

@Serializable
data class DriveStorageQuotaDto(
    val usage: String? = null,
    val limit: String? = null
)

@Serializable
internal data class DriveFolderIds(
    val nextPageToken: String? = null,
    val files: List<DriveFolderId> = emptyList()
)

@Serializable
internal data class DriveFolderId(val id: String)

@Serializable
data class DriveFileListResponse(
    val nextPageToken: String? = null,
    val files: List<DriveFileDto> = emptyList()
)

@Serializable
data class DriveOwnerDto(
    val displayName: String? = null,
    val emailAddress: String? = null
)

@Serializable
data class DriveShortcutDetailsDto(
    val targetId: String? = null,
    val targetMimeType: String? = null
)

@Serializable
data class DriveFileDto(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: String? = null,
    val createdTime: String? = null,
    val modifiedTime: String? = null,
    val parents: List<String>? = null,
    val headRevisionId: String? = null,
    val md5Checksum: String? = null,
    val webViewLink: String? = null,
    val trashed: Boolean = false,
    val owners: List<DriveOwnerDto>? = null,
    val lastModifyingUser: DriveOwnerDto? = null,
    val shortcutDetails: DriveShortcutDetailsDto? = null,
    val thumbnailLink: String? = null
)

@Serializable
data class DriveCreateFileMetadataRequest(
    val name: String,
    val mimeType: String,
    val parents: List<String>? = null
)

@Serializable
data class DriveRenameRequest(
    val name: String
)

@Serializable
data class DriveCopyFileRequest(
    val name: String? = null,
    val parents: List<String>? = null
)

@Serializable
data class DriveTrashRequest(
    val trashed: Boolean
)

@Serializable
data class DrivePermissionRequest(
    val type: String,
    val role: String
)
