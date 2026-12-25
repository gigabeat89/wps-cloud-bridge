package th.gigabeat.wpscloudbridge.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val provider: CloudProviderType,
    val email: String,
    val displayName: String,
    val customLabel: String = "",
    val avatarUrl: String? = null,
    val quotaUsedBytes: Long = 0L,
    val quotaTotalBytes: Long = 0L,
    val sortOrder: Int = 0,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "tracked_files",
    indices = [
        Index(value = ["accountId"]),
        Index(value = ["localPath"], unique = true),
        Index(value = ["syncStatus"])
    ]
)
data class TrackedFileEntity(
    @PrimaryKey val localKey: String, // "${accountId}_${remoteFileId}"
    val accountId: String,
    val provider: CloudProviderType,
    val remoteFileId: String,
    val parentRemoteId: String? = null,
    val remotePathDisplay: String = "",
    val fileName: String,
    val mimeType: String,
    val localPath: String,
    val remoteEtag: String? = null,
    val remoteRevisionId: String? = null,
    val remoteMd5: String? = null,
    val remoteModifiedAt: Long = 0L,
    val lastSyncedSha256: String = "",
    val fileSizeBytes: Long = 0L,
    val syncStatus: SyncStatus = SyncStatus.SYNCED,
    val lastError: String? = null,
    val isPinned: Boolean = false,
    val lastOpenedAt: Long = System.currentTimeMillis(),
    val lastSyncedAt: Long = System.currentTimeMillis()
) {
    val isActiveSyncState: Boolean
        get() = syncStatus != SyncStatus.SYNCED

    val recentActivityAt: Long
        get() = maxOf(lastOpenedAt, lastSyncedAt)

    companion object {
        fun keyOf(accountId: String, remoteFileId: String): String = "${accountId}_${remoteFileId}"

        val RECENT_ACTIVITY_COMPARATOR: Comparator<TrackedFileEntity> =
            compareByDescending<TrackedFileEntity> { it.isActiveSyncState }
                .thenByDescending { it.recentActivityAt }
                .thenBy { it.fileName.lowercase() }
    }
}

@Entity(
    tableName = "sync_logs",
    indices = [Index(value = ["timestamp"]), Index(value = ["accountId"])]
)
data class SyncLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val accountId: String,
    val remoteFileId: String? = null,
    val fileName: String,
    val action: SyncAction,
    val message: String,
    val timestamp: Long = System.currentTimeMillis(),
    val success: Boolean = true
)
