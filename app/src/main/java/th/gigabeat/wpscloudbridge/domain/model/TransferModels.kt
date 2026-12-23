package th.gigabeat.wpscloudbridge.domain.model

import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import java.io.File
import java.util.Locale

enum class ClipboardMode {
    MOVE,
    COPY
}

enum class TransferOperation {
    MOVE,
    COPY,
    DELETE,
    UPLOAD
}

data class StagedShareFile(
    val file: File,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long
) {
    val extension: String
        get() = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)

    val isSupportedOfficeOrPdf: Boolean
        get() = CloudItem.isWpsDocument(displayName, mimeType)
}

data class IncomingShareBatch(
    val sessionId: String,
    val sessionDir: File,
    val files: List<StagedShareFile>
) {
    val totalBytes: Long
        get() = files.sumOf { it.sizeBytes }

    val singleOpenableFile: StagedShareFile?
        get() = files.singleOrNull()
}

enum class DuplicateResolution {
    OVERWRITE,
    KEEP_BOTH,
    SKIP
}

enum class GoogleNativeCrossCloudChoice {
    EXPORT_TO_OFFICE,
    SKIP
}

data class ClipboardItem(
    val item: CloudItem,
    val sourceParentId: String?
)

data class FileClipboard(
    val mode: ClipboardMode,
    val sourceAccountId: String,
    val sourceProvider: CloudProviderType,
    val sourceFolderId: String?,
    val items: List<ClipboardItem>
) {
    val itemIds: Set<String>
        get() = items.mapTo(mutableSetOf()) { it.item.id }
}

data class DuplicatePrompt(
    val itemName: String,
    val isFolder: Boolean,
    val existingItem: CloudItem,
    val remainingCount: Int
)

data class GoogleNativePrompt(
    val mode: ClipboardMode,
    val count: Int,
    val sampleNames: List<String>,
    val targetProviderName: String
)

data class TransferState(
    val isRunning: Boolean = false,
    val operation: TransferOperation? = null,
    val isCrossCloud: Boolean = false,
    val involvesLocal: Boolean = false,
    val currentItemName: String = "",
    val phaseLabel: String = "",
    val completedItems: Int = 0,
    val totalItems: Int = 0,
    val currentItemProgress: Float? = null,
    val isMinimized: Boolean = false,
    val duplicatePrompt: DuplicatePrompt? = null,
    val googleNativePrompt: GoogleNativePrompt? = null
)

data class TransferSummary(
    val operation: TransferOperation,
    val succeeded: Int,
    val skipped: Int,
    val failed: Int,
    val cancelled: Boolean,
    val firstError: String? = null,
    val destAccountId: String? = null,
    val destFolderId: String? = null,
    val clearClipboard: Boolean = false,
    val clearIncomingShare: Boolean = false,
    val openAfterUpload: Boolean = false,
    val uploadedItems: List<CloudItem> = emptyList(),
    val isLocalAccount: Boolean = false
)

internal fun generateUniqueName(
    baseName: String,
    isFolder: Boolean,
    existingLowerNames: Set<String>
): String {
    if (baseName.lowercase(Locale.ROOT) !in existingLowerNames) return baseName
    val dotIndex = if (isFolder) -1 else baseName.lastIndexOf('.')
    val hasExtension = dotIndex > 0 && dotIndex < baseName.lastIndex
    val stem = if (hasExtension) baseName.substring(0, dotIndex) else baseName
    val ext = if (hasExtension) baseName.substring(dotIndex) else ""
    var counter = 1
    while (true) {
        val candidate = "$stem ($counter)$ext"
        if (candidate.lowercase(Locale.ROOT) !in existingLowerNames) return candidate
        counter++
    }
}

internal fun exportedOfficeName(name: String, extension: String): String {
    val cleanExt = extension.trimStart('.')
    return if (name.endsWith(".$cleanExt", ignoreCase = true)) name else "$name.$cleanExt"
}

internal fun isSelfOrDescendantDestination(
    folderId: String,
    destFolderId: String?,
    destBreadcrumbs: List<Breadcrumb>
): Boolean {
    if (destFolderId == folderId) return true
    if (destFolderId != null && folderId.startsWith("/") && destFolderId.startsWith("$folderId/")) {
        return true
    }
    return destBreadcrumbs.any { it.id == folderId }
}

internal fun isGoogleUnsupportedNative(item: CloudItem): Boolean =
    !item.isFolder &&
        item.mimeType.startsWith("application/vnd.google-apps.") &&
        item.exportTarget == null
