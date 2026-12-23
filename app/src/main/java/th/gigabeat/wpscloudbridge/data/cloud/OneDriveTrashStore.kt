package th.gigabeat.wpscloudbridge.data.cloud

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import java.io.File

@Serializable
data class OneDriveTrashedRecord(
    val accountId: String,
    val itemId: String,
    val name: String,
    val mimeType: String,
    val isFolder: Boolean,
    val sizeBytes: Long = 0L,
    val parentId: String? = null,
    val pathDisplay: String = "",
    val webViewLink: String? = null,
    val trashedAtMillis: Long = System.currentTimeMillis()
)

/**
 * Microsoft Graph v1.0 does not expose a list endpoint for consumer OneDrive Recycle Bin,
 * while POST /me/drive/items/{id}/restore IS supported for OneDrive Personal.
 * This lightweight journal remembers items deleted through this app (for up to 30 days)
 * so they can be viewed and restored directly in-app.
 */
class OneDriveTrashStore(
    private val storeFile: File
) {
    constructor(context: Context) : this(File(context.filesDir, "onedrive_trash_journal.json"))

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun recordTrashed(
        accountId: String,
        item: CloudItem,
        nowMillis: Long = System.currentTimeMillis()
    ) = synchronized(lock) {
        val pruned = readPrunedLocked(nowMillis)
            .filterNot { it.accountId == accountId && it.itemId == item.id }
        val entry = OneDriveTrashedRecord(
            accountId = accountId,
            itemId = item.id,
            name = item.name,
            mimeType = item.mimeType,
            isFolder = item.isFolder,
            sizeBytes = item.sizeBytes,
            parentId = item.parentId,
            pathDisplay = item.pathDisplay,
            webViewLink = item.webViewLink,
            trashedAtMillis = nowMillis
        )
        writeLocked((listOf(entry) + pruned).take(MAX_RECORDS))
    }

    fun listTrashed(accountId: String, nowMillis: Long = System.currentTimeMillis()): List<CloudItem> =
        synchronized(lock) {
            val all = readAllLocked()
            val valid = all.filter { nowMillis - it.trashedAtMillis <= RETENTION_MILLIS }
            if (valid.size != all.size) {
                writeLocked(valid)
            }
            valid.asSequence()
                .filter { it.accountId == accountId }
                .sortedByDescending { it.trashedAtMillis }
                .map { rec ->
                    CloudItem(
                        id = rec.itemId,
                        name = rec.name,
                        mimeType = rec.mimeType,
                        isFolder = rec.isFolder,
                        sizeBytes = rec.sizeBytes,
                        modifiedTimeMillis = rec.trashedAtMillis,
                        parentId = rec.parentId,
                        pathDisplay = rec.pathDisplay,
                        webViewLink = rec.webViewLink,
                        isTrashed = true
                    )
                }
                .toList()
        }

    fun removeEntry(accountId: String, itemId: String) = synchronized(lock) {
        val all = readAllLocked()
        val updated = all.filterNot { it.accountId == accountId && it.itemId == itemId }
        if (updated.size != all.size) {
            writeLocked(updated)
        }
    }

    fun clearAccount(accountId: String) = synchronized(lock) {
        val all = readAllLocked()
        val updated = all.filterNot { it.accountId == accountId }
        if (updated.size != all.size) {
            writeLocked(updated)
        }
    }

    private fun readPrunedLocked(nowMillis: Long): List<OneDriveTrashedRecord> =
        readAllLocked().filter { nowMillis - it.trashedAtMillis <= RETENTION_MILLIS }

    private fun readAllLocked(): List<OneDriveTrashedRecord> {
        if (!storeFile.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<OneDriveTrashedRecord>>(storeFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())
    }

    private fun writeLocked(records: List<OneDriveTrashedRecord>) {
        storeFile.parentFile?.mkdirs()
        val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
        runCatching {
            tmp.writeText(json.encodeToString(records), Charsets.UTF_8)
            if (!tmp.renameTo(storeFile)) {
                tmp.copyTo(storeFile, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        const val ONEDRIVE_WEB_RECYCLE_BIN_URL = "https://onedrive.live.com/?v=recyclebin"
        private const val RETENTION_MILLIS = 30L * 24L * 60L * 60L * 1000L
        private const val MAX_RECORDS = 500
    }
}
