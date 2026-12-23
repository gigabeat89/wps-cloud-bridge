package th.gigabeat.wpscloudbridge.util

import th.gigabeat.wpscloudbridge.domain.model.Breadcrumb

object SourcePathFormatter {

    /**
     * Builds a clean folder path from the current browser breadcrumbs (excluding the account root
     * label for My files, while keeping "Shared with me" when browsing shared items).
     * Returns an empty string for the account root folder.
     */
    fun fromBreadcrumbs(
        breadcrumbs: List<Breadcrumb>,
        sharedRootBreadcrumbId: String
    ): String {
        if (breadcrumbs.isEmpty()) return ""
        val isShared = breadcrumbs.first().id == sharedRootBreadcrumbId
        val segments = if (isShared) {
            breadcrumbs.map { it.name.trim() }
        } else {
            breadcrumbs.drop(1).map { it.name.trim() }
        }.filter { it.isNotEmpty() }
        return segments.joinToString(" / ")
    }

    /**
     * Normalizes stored remotePathDisplay values (including legacy OneDrive paths like
     * "/Work/Reports/Budget.xlsx" or "/drive/root:/Work/Budget.xlsx") into a clean folder-only
     * display path like "Work / Reports". Returns empty string when the file is at root.
     */
    fun normalizeFolderPath(rawPathDisplay: String, fileName: String): String {
        val trimmed = rawPathDisplay.trim()
        if (trimmed.isEmpty()) return ""

        val afterRoot = trimmed
            .substringAfter("/drive/root:", missingDelimiterValue = trimmed)
            .trim()
            .trim('/')
        if (afterRoot.isEmpty()) return ""

        val rawSegments = afterRoot.split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (rawSegments.isEmpty()) return ""

        val folderSegments = if (
            fileName.isNotBlank() &&
            rawSegments.last().equals(fileName.trim(), ignoreCase = true)
        ) {
            rawSegments.dropLast(1)
        } else {
            rawSegments
        }

        return folderSegments.joinToString(" / ")
    }

    /**
     * Formats the full source location shown under each file in Available offline / Recent /
     * Pending sync, e.g. "OneDrive · Work / Reports" or "Google Drive · My files".
     */
    fun formatSourceLocation(
        providerLabel: String,
        accountEmail: String?,
        includeAccountEmail: Boolean,
        rawPathDisplay: String,
        fileName: String,
        rootLabel: String
    ): String {
        val accountPart = if (includeAccountEmail && !accountEmail.isNullOrBlank()) {
            "$providerLabel ($accountEmail)"
        } else {
            providerLabel
        }
        val folderPart = normalizeFolderPath(rawPathDisplay, fileName).ifEmpty { rootLabel }
        return "$accountPart · $folderPart"
    }

    /**
     * Extracts the leaf folder name from a stored path display for breadcrumb reconstruction when
     * jumping to a file's source folder.
     */
    fun leafFolderName(rawPathDisplay: String, fileName: String): String? {
        val normalized = normalizeFolderPath(rawPathDisplay, fileName)
        if (normalized.isEmpty()) return null
        return normalized.split('/').map { it.trim() }.lastOrNull { it.isNotEmpty() }
    }
}
