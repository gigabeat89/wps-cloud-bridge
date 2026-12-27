package th.gigabeat.wpscloudbridge.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY sortOrder ASC, addedAt ASC")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY sortOrder ASC, addedAt ASC")
    suspend fun getAll(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AccountEntity)

    @Query("UPDATE accounts SET customLabel = :customLabel WHERE id = :id")
    suspend fun updateCustomLabel(id: String, customLabel: String)

    @Query("UPDATE accounts SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun updateSortOrder(id: String, sortOrder: Int)

    @Transaction
    suspend fun updateSortOrders(orderedIds: List<String>) {
        orderedIds.forEachIndexed { index, id ->
            updateSortOrder(id, index)
        }
    }

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface TrackedFileDao {
    @Query("SELECT * FROM tracked_files ORDER BY lastOpenedAt DESC")
    fun observeAll(): Flow<List<TrackedFileEntity>>

    @Query("SELECT * FROM tracked_files ORDER BY lastOpenedAt DESC")
    suspend fun getAll(): List<TrackedFileEntity>

    @Query("SELECT * FROM tracked_files WHERE isPinned = 1 ORDER BY lastOpenedAt DESC")
    fun observePinned(): Flow<List<TrackedFileEntity>>

    @Query("SELECT * FROM tracked_files WHERE syncStatus IN ('PENDING_UPLOAD', 'UPLOADING', 'CONFLICT', 'ERROR') ORDER BY lastOpenedAt DESC")
    fun observeAttentionNeeded(): Flow<List<TrackedFileEntity>>

    @Query("SELECT * FROM tracked_files WHERE localKey = :localKey LIMIT 1")
    suspend fun getByKey(localKey: String): TrackedFileEntity?

    @Query("SELECT * FROM tracked_files WHERE localPath = :localPath LIMIT 1")
    suspend fun getByLocalPath(localPath: String): TrackedFileEntity?

    @Query("SELECT * FROM tracked_files WHERE accountId = :accountId ORDER BY lastOpenedAt DESC")
    suspend fun getByAccount(accountId: String): List<TrackedFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TrackedFileEntity)

    @Update
    suspend fun update(entity: TrackedFileEntity)

    @Query("UPDATE tracked_files SET syncStatus = :status, lastError = :error WHERE localKey = :localKey")
    suspend fun updateStatus(localKey: String, status: SyncStatus, error: String? = null)

    @Query("UPDATE tracked_files SET isPinned = :pinned WHERE localKey = :localKey")
    suspend fun setPinned(localKey: String, pinned: Boolean)

    @Query("UPDATE tracked_files SET lastOpenedAt = :timestamp WHERE localKey = :localKey")
    suspend fun touchOpened(localKey: String, timestamp: Long = System.currentTimeMillis())

    @Query("DELETE FROM tracked_files WHERE localKey = :localKey")
    suspend fun deleteByKey(localKey: String)

    @Query("DELETE FROM tracked_files WHERE localKey = :key AND syncStatus = 'SYNCED' AND lastSyncedSha256 = :hash")
    suspend fun deleteIfSynced(key: String, hash: String)

    @Query("UPDATE tracked_files SET fileName = :name, parentRemoteId = :parent, remotePathDisplay = :path WHERE localKey = :key")
    suspend fun updateLocation(key: String, name: String, parent: String?, path: String)

    @Query("DELETE FROM tracked_files WHERE accountId = :accountId")
    suspend fun deleteByAccount(accountId: String)
}

@Dao
interface SyncLogDao {
    @Query("SELECT * FROM sync_logs ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<SyncLogEntity>>

    @Insert
    suspend fun insert(log: SyncLogEntity)

    @Query("DELETE FROM sync_logs WHERE timestamp < :olderThan")
    suspend fun pruneOlderThan(olderThan: Long)

    @Query("DELETE FROM sync_logs")
    suspend fun clearAll()
}
