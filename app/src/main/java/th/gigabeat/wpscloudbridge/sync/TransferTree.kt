package th.gigabeat.wpscloudbridge.sync

import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import th.gigabeat.wpscloudbridge.data.local.LocalStorageProvider
import th.gigabeat.wpscloudbridge.domain.cloud.CloudProvider
import th.gigabeat.wpscloudbridge.domain.model.ClipboardItem
import th.gigabeat.wpscloudbridge.domain.model.CloudItem

internal sealed class TransferNode(val item: CloudItem) {
    abstract val fileCount: Int

    class FileNode(item: CloudItem) : TransferNode(item) {
        override val fileCount: Int = 1
    }

    class FolderNode(
        item: CloudItem,
        val children: List<TransferNode>,
        override val fileCount: Int
    ) : TransferNode(item)
}

internal data class ScanResult(
    val nodes: List<TransferNode>,
    val totalFiles: Int,
    val googleNativeNames: List<String>
)

internal suspend fun CloudProvider.transferChildrenForCopy(accountId: String, id: String?) =
    if (this is LocalStorageProvider) transferChildren(id) else listChildren(accountId, id)

internal suspend fun scanTree(
    provider: CloudProvider,
    accountId: String,
    items: List<ClipboardItem>,
    localCopy: Boolean = false
): ScanResult {
    val nodes = mutableListOf<TransferNode>()
    val googleNativeNames = mutableListOf<String>()
    var totalFiles = 0

    suspend fun buildNode(item: CloudItem): TransferNode {
        coroutineContext.ensureActive()
        if (!item.isFolder) {
            totalFiles++
            if (item.isGoogleNativeDoc) {
                googleNativeNames += item.name
            }
            return TransferNode.FileNode(item)
        }
        val children = if (localCopy) provider.transferChildrenForCopy(accountId, item.id)
            else provider.listChildren(accountId, item.id)
        val childNodes = children.map { buildNode(it) }
        val subtreeFiles = childNodes.sumOf { it.fileCount }
        if (childNodes.isEmpty()) {
            totalFiles++ // count empty folder as 1 unit of work
        }
        return TransferNode.FolderNode(item, childNodes, subtreeFiles)
    }

    for (clip in items) {
        nodes += buildNode(clip.item)
    }
    return ScanResult(nodes, totalFiles, googleNativeNames)
}

internal suspend fun loadChildrenMap(
    provider: CloudProvider,
    accountId: String,
    folderId: String?
): MutableMap<String, CloudItem> = provider.transferChildrenForCopy(accountId, folderId)
    .associateByTo(mutableMapOf()) { it.name.lowercase(Locale.ROOT) }
