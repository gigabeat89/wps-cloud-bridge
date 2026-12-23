package th.gigabeat.wpscloudbridge.data.local.db

import androidx.room.TypeConverter

enum class CloudProviderType(val displayName: String) {
    ONEDRIVE("OneDrive"),
    GOOGLE_DRIVE("Google Drive"),
    LOCAL_STORAGE("Local Storage");

    val isCloud: Boolean
        get() = this != LOCAL_STORAGE

    companion object {
        val cloudProviders: List<CloudProviderType>
            get() = listOf(ONEDRIVE, GOOGLE_DRIVE)
    }
}

enum class SyncStatus {
    SYNCED,
    PENDING_UPLOAD,
    UPLOADING,
    CONFLICT,
    ERROR
}

enum class SyncAction {
    DOWNLOAD,
    UPLOAD,
    CREATE,
    EXPORT,
    LINK_LOCAL,
    CONFLICT,
    RENAME,
    TRASH,
    ERROR
}

class DbConverters {
    @TypeConverter
    fun fromProvider(value: CloudProviderType): String = value.name

    @TypeConverter
    fun toProvider(value: String): CloudProviderType = CloudProviderType.valueOf(value)

    @TypeConverter
    fun fromSyncStatus(value: SyncStatus): String = value.name

    @TypeConverter
    fun toSyncStatus(value: String): SyncStatus = SyncStatus.valueOf(value)

    @TypeConverter
    fun fromSyncAction(value: SyncAction): String = value.name

    @TypeConverter
    fun toSyncAction(value: String): SyncAction = SyncAction.valueOf(value)
}
