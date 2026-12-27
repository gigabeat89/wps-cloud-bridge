package th.gigabeat.wpscloudbridge.data.cloud

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class GraphUserDto(
    val id: String = "",
    val displayName: String? = null,
    val mail: String? = null,
    val userPrincipalName: String? = null
)

@Serializable
data class GraphDriveDto(
    val id: String = "",
    val quota: GraphQuotaDto? = null
)

@Serializable
data class GraphQuotaDto(
    val used: Long = 0L,
    val total: Long = 0L
)

@Serializable
data class GraphDriveItemListDto(
    val value: List<GraphDriveItemDto> = emptyList(),
    @SerialName("@odata.nextLink") val nextLink: String? = null
)

@Serializable
data class GraphDriveItemDto(
    val id: String = "",
    val name: String = "",
    val size: Long = 0L,
    val eTag: String? = null,
    val cTag: String? = null,
    val createdDateTime: String? = null,
    val lastModifiedDateTime: String? = null,
    val createdBy: GraphIdentitySetDto? = null,
    val lastModifiedBy: GraphIdentitySetDto? = null,
    val webUrl: String? = null,
    val folder: GraphFolderFacetDto? = null,
    val file: GraphFileFacetDto? = null,
    val parentReference: GraphParentReferenceDto? = null,
    val deleted: GraphDeletedFacetDto? = null,
    val remoteItem: GraphRemoteItemDto? = null,
    val shared: GraphSharedFacetDto? = null,
    val specialFolder: GraphSpecialFolderFacetDto? = null,
    val vault: JsonElement? = null,
    val thumbnails: List<GraphThumbnailSetDto>? = null,
    @SerialName("@microsoft.graph.downloadUrl") val downloadUrl: String? = null
)

@Serializable
data class GraphRemoteItemDto(
    val id: String = "",
    val name: String? = null,
    val size: Long = 0L,
    val eTag: String? = null,
    val createdDateTime: String? = null,
    val lastModifiedDateTime: String? = null,
    val createdBy: GraphIdentitySetDto? = null,
    val lastModifiedBy: GraphIdentitySetDto? = null,
    val webUrl: String? = null,
    val folder: GraphFolderFacetDto? = null,
    val file: GraphFileFacetDto? = null,
    val parentReference: GraphParentReferenceDto? = null,
    val shared: GraphSharedFacetDto? = null,
    val specialFolder: GraphSpecialFolderFacetDto? = null,
    val vault: JsonElement? = null,
    val thumbnails: List<GraphThumbnailSetDto>? = null
)

@Serializable
data class GraphSpecialFolderFacetDto(
    val name: String? = null
)

@Serializable
data class GraphThumbnailSetDto(
    val small: GraphThumbnailDto? = null,
    val medium: GraphThumbnailDto? = null
)

@Serializable
data class GraphThumbnailDto(
    val url: String? = null,
    val width: Int? = null,
    val height: Int? = null
)

@Serializable
data class GraphSharedFacetDto(
    val owner: GraphIdentitySetDto? = null
)

@Serializable
data class GraphIdentitySetDto(
    val user: GraphIdentityDto? = null
)

@Serializable
data class GraphIdentityDto(
    val displayName: String? = null,
    val email: String? = null
)

@Serializable
data class GraphFolderFacetDto(
    val childCount: Int? = null
)

@Serializable
data class GraphFileFacetDto(
    val mimeType: String? = null,
    val hashes: GraphHashesDto? = null
)

@Serializable
data class GraphHashesDto(
    val quickXorHash: String? = null,
    val sha256Hash: String? = null,
    val sha1Hash: String? = null
)

@Serializable
data class GraphParentReferenceDto(
    val id: String? = null,
    val path: String? = null,
    val driveId: String? = null
)

@Serializable
data class GraphDeletedFacetDto(
    val state: String? = null
)

@Serializable
data class GraphCreateFolderRequest(
    val name: String,
    val folder: GraphFolderFacetDto = GraphFolderFacetDto(),
    @SerialName("@microsoft.graph.conflictBehavior") val conflictBehavior: String = "rename"
)

@Serializable
data class GraphRenameRequest(
    val name: String
)

@Serializable
data class GraphMoveRequest(
    val parentReference: GraphParentReferenceDto,
    val name: String? = null
)

@Serializable
data class GraphCopyRequest(
    val parentReference: GraphParentReferenceDto,
    val name: String? = null
)

@Serializable
data class GraphCopyMonitorErrorDto(
    val code: String? = null,
    val message: String? = null
)

@Serializable
data class GraphCopyMonitorDto(
    val status: String = "",
    val percentageComplete: Double? = null,
    val resourceId: String? = null,
    val error: GraphCopyMonitorErrorDto? = null
)

@Serializable
data class GraphCreateLinkRequest(
    val type: String = "view",
    val scope: String = "anonymous"
)

@Serializable
data class GraphShareLinkResponseDto(
    val id: String? = null,
    val link: GraphShareLinkDto? = null
)

@Serializable
data class GraphShareLinkDto(
    val webUrl: String? = null,
    val type: String? = null,
    val scope: String? = null
)

@Serializable
data class GraphCreateUploadSessionRequest(
    val item: GraphUploadSessionItemProperties = GraphUploadSessionItemProperties()
)

@Serializable
data class GraphUploadSessionItemProperties(
    @SerialName("@microsoft.graph.conflictBehavior") val conflictBehavior: String = "replace"
)

@Serializable
data class GraphUploadSessionResponseDto(
    val uploadUrl: String = "",
    val expirationDateTime: String? = null
)
