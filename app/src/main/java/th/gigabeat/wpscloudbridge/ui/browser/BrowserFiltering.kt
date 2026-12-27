package th.gigabeat.wpscloudbridge.ui.browser

import java.io.File
import th.gigabeat.wpscloudbridge.domain.model.Breadcrumb
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.FileOrder
import th.gigabeat.wpscloudbridge.domain.model.FileSortField
import th.gigabeat.wpscloudbridge.domain.model.SortRule

internal fun computeFilteredItems(
    items: List<CloudItem>,
    typeFilter: FileTypeFilter,
    groupFolders: Boolean,
    order: FileOrder,
    folderOrder: FileOrder,
    pinnedIds: Set<String>
): List<CloudItem> {
    val filtered = items.filter { typeFilter.matches(it) }
    val main = order.comparator()
    if (!groupFolders) {
        return filtered.sortedWith { a, b ->
            val aPinned = a.isFolder && a.selectionKey in pinnedIds
            val bPinned = b.isFolder && b.selectionKey in pinnedIds
            if (aPinned != bPinned) if (aPinned) -1 else 1 else main.compare(a, b)
        }
    }
    val folders = folderOrder.comparator()
    return filtered.sortedWith { a, b ->
        when {
            a.isFolder != b.isFolder -> if (a.isFolder) -1 else 1
            a.isFolder -> {
                val aPinned = a.selectionKey in pinnedIds
                val bPinned = b.selectionKey in pinnedIds
                if (aPinned != bPinned) if (aPinned) -1 else 1 else folders.compare(a, b)
            }
            else -> main.compare(a, b)
        }
    }
}

internal fun FileOrder.comparator(): Comparator<CloudItem> {
    val order = rules.map { it.comparator() }.reduce { first, next -> first.then(next) }
    // Break ties by name only after all explicitly selected levels have run.
    if (rules.any { it.field == FileSortField.NAME }) return order
    return order.then(SortRule(FileSortField.NAME, rules.last().ascending).comparator())
}

private fun SortRule.comparator(): Comparator<CloudItem> {
    val primary: Comparator<CloudItem> = when (field) {
        FileSortField.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        FileSortField.MODIFIED -> compareBy { it.modifiedTimeMillis }
        FileSortField.SIZE -> compareBy { it.sizeBytes }
        FileSortField.TYPE -> compareBy<CloudItem> { it.isFolder }.thenBy(String.CASE_INSENSITIVE_ORDER) {
            resolveFileTypeLabel(it.extension, it.mimeType, it.isFolder)
        }
    }
    return if (ascending) primary else primary.reversed()
}

internal fun localBreadcrumbs(root: File, folder: File, home: Breadcrumb): List<Breadcrumb> {
    val ancestors = generateSequence(folder) { it.parentFile }.takeWhile { it != root }.toList()
    return listOf(home) + ancestors.asReversed().map { Breadcrumb(it.absolutePath, it.name) }
}
