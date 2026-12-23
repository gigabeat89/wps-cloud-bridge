package th.gigabeat.wpscloudbridge.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.AppContainer
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.auth.OAuthClientConfig
import th.gigabeat.wpscloudbridge.data.local.AppSettings
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.util.FileUtils

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val oauthConfig: OAuthClientConfig? = null,
    val cacheSizeBytes: Long = 0L,
    val offlineCount: Int = 0,
    val offlineUnsyncedCount: Int = 0,
    val offlineSizeBytes: Long = 0L,
    val logs: List<SyncLogEntity> = emptyList(),
    val pendingQueue: List<TrackedFileEntity> = emptyList(),
    val accounts: List<AccountEntity> = emptyList(),
    val accountProviders: List<CloudProviderType> = emptyList(),
    val allTrackedFiles: List<TrackedFileEntity> = emptyList()
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    private val _cacheSizeBytes = MutableStateFlow(0L)
    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents = _toastEvents.asSharedFlow()

    val uiState: StateFlow<SettingsUiState> = combine(
        container.settingsRepository.settingsFlow,
        container.oauthConfigRepository.configFlow,
        _cacheSizeBytes,
        container.database.syncLogDao().observeRecent(100),
        combine(
            container.database.accountDao().observeAll(),
            container.database.trackedFileDao().observeAll()
        ) { accounts, tracked -> accounts to tracked }
    ) { settings, oauth, cacheBytes, logs, (accounts, allTracked) ->
        val pending = allTracked.filter { it.syncStatus != SyncStatus.SYNCED }
        val offline = allTracked.filter { it.isPinned }
        val offlineUnsynced = offline.count { it.syncStatus != SyncStatus.SYNCED }
        val offlineBytes = offline.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }
        SettingsUiState(
            settings = settings,
            oauthConfig = oauth,
            cacheSizeBytes = cacheBytes,
            offlineCount = offline.size,
            offlineUnsyncedCount = offlineUnsynced,
            offlineSizeBytes = offlineBytes,
            logs = logs,
            pendingQueue = pending,
            accounts = accounts,
            accountProviders = accounts.map { it.provider },
            allTrackedFiles = allTracked
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState()
    )

    init {
        refreshCacheSize()
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            val size = withContext(Dispatchers.IO) {
                container.cacheManager.calculateCacheSizeBytes()
            }
            _cacheSizeBytes.value = size
        }
    }

    fun setDebounceSeconds(seconds: Float) {
        viewModelScope.launch {
            val ms = (seconds * 1000f).toLong().coerceIn(1000L, 5000L)
            container.settingsRepository.setDebounceMillis(ms)
        }
    }

    fun setCacheMaxAgeDays(days: Int) {
        viewModelScope.launch {
            container.settingsRepository.setCacheMaxAgeDays(days)
        }
    }

    fun setCacheMaxSizeMb(mb: Int) {
        viewModelScope.launch {
            container.settingsRepository.setCacheMaxSizeMb(mb)
        }
    }

    fun clearCacheNow() {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                container.syncCoordinator.clearEvictableCache()
            }
            refreshCacheSize()
            _toastEvents.emit(container.appString(R.string.cache_cleared, count))
        }
    }

    fun clearAllOfflineFiles() {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                container.syncCoordinator.clearAllOfflineFiles()
            }
            refreshCacheSize()
            _toastEvents.emit(
                container.appString(
                    R.string.clear_offline_full_done,
                    result.removedCount,
                    FileUtils.formatBytes(result.freedBytes)
                )
            )
        }
    }

    fun retryUpload(tracked: TrackedFileEntity) {
        container.syncCoordinator.forceSync(tracked.localKey)
        viewModelScope.launch { _toastEvents.emit(container.appString(R.string.retry_queued)) }
    }

    fun saveCustomOAuthClientIds(googleClientId: String, oneDriveClientId: String) {
        viewModelScope.launch {
            container.oauthConfigRepository.setCustomClientId(CloudProviderType.GOOGLE_DRIVE, googleClientId)
            container.oauthConfigRepository.setCustomClientId(CloudProviderType.ONEDRIVE, oneDriveClientId)
            _toastEvents.emit(container.appString(R.string.clients_saved))
        }
    }

    fun resetCustomOAuthClientIds() {
        viewModelScope.launch {
            container.oauthConfigRepository.resetCustomClientIds()
            _toastEvents.emit(container.appString(R.string.defaults_restored))
        }
    }
}
