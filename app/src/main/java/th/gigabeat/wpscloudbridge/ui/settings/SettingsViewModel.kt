package th.gigabeat.wpscloudbridge.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.AppContainer
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.auth.OAuthClientConfig
import th.gigabeat.wpscloudbridge.data.local.AppSettings
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.AccountLabels
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.sync.CacheManager
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator.LinkDuplicateResolution
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator.LinkLocalOutcome
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator.OpenOutcome
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File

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
    val refreshTokenExpiresAt: Map<String, Long> = emptyMap(),
    val expiredAccountIds: Set<String> = emptySet(),
    val accountProviders: List<CloudProviderType> = emptyList(),
    val allTrackedFiles: List<TrackedFileEntity> = emptyList(),
    val localScanFiles: List<File> = emptyList()
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    private val _cacheSizeBytes = MutableStateFlow(0L)
    private val _localScanFiles = MutableStateFlow<List<File>>(emptyList())
    private var localScanJob: Job? = null
    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents = _toastEvents.asSharedFlow()

    val uiState: StateFlow<SettingsUiState> = combine(
        container.settingsRepository.settingsFlow,
        container.oauthConfigRepository.configFlow,
        _cacheSizeBytes,
        container.database.syncLogDao().observeRecent(1000),
        combine(
            container.database.accountDao().observeAll(),
            container.database.trackedFileDao().observeAll(),
            _localScanFiles
        ) { accounts, tracked, localFiles -> Triple(accounts, tracked, localFiles) }
    ) { settings, oauth, cacheBytes, logs, (accounts, allTracked, localFiles) ->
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
            allTrackedFiles = allTracked,
            localScanFiles = localFiles
        )
    }.combine(container.oauthManager.refreshTokenExpiresAt) { state, expiries ->
        state.copy(refreshTokenExpiresAt = expiries)
    }.combine(container.oauthManager.expiredAccountIds) { state, expired ->
        state.copy(expiredAccountIds = expired)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState()
    )

    init {
        refreshCacheSize()
        viewModelScope.launch {
            container.settingsRepository.settingsFlow
                .map { it.localScanPath to it.localScanIncludeSubfolders }
                .distinctUntilChanged()
                .collect { (path, includeSubfolders) ->
                    refreshLocalScanFiles(path, includeSubfolders)
                }
        }
    }

    fun refreshLocalScanFiles(pathOverride: String? = null, includeSubfoldersOverride: Boolean? = null) {
        localScanJob?.cancel()
        localScanJob = viewModelScope.launch {
            val settings = container.settingsRepository.settingsFlow.first()
            val path = pathOverride ?: settings.localScanPath
            val includeSubfolders = includeSubfoldersOverride ?: settings.localScanIncludeSubfolders
            val files = withContext(Dispatchers.IO) {
                val dir = CacheManager.resolveLocalScanDir(path)
                CacheManager.scanLocalDocuments(dir, includeSubfolders, maxResults = 500).files
            }
            _localScanFiles.value = files
        }
    }

    fun setLocalScanIncludeSubfolders(include: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.setLocalScanIncludeSubfolders(include)
        }
    }

    fun setFloatingPillEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.setFloatingPillEnabled(enabled)
        }
    }

    fun listCloudFolders(
        account: AccountEntity,
        folderId: String?,
        onResult: (Result<List<CloudItem>>) -> Unit
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    container.providerFor(account.provider)
                        .listChildren(account.id, folderId)
                        .filter { it.isFolder }
                        .sortedBy { it.name.lowercase() }
                }
            }
            onResult(result)
        }
    }

    fun linkLocalFile(
        file: File,
        account: AccountEntity,
        parentFolderId: String?,
        sourcePathDisplay: String,
        openAndDeleteLocal: Boolean,
        duplicateResolution: LinkDuplicateResolution,
        onComplete: (LinkLocalOutcome) -> Unit
    ) {
        viewModelScope.launch {
            val stillExists = withContext(Dispatchers.IO) { file.exists() && file.isFile }
            if (!stillExists) {
                val msg = container.appString(R.string.transfer_missing_file)
                _toastEvents.emit(msg)
                refreshLocalScanFiles()
                onComplete(LinkLocalOutcome.Error(msg))
                return@launch
            }
            val outcome = withContext(Dispatchers.IO) {
                container.syncCoordinator.linkLocalFileToCloud(
                    localSourceFile = file,
                    accountId = account.id,
                    parentFolderId = parentFolderId,
                    sourcePathDisplay = sourcePathDisplay,
                    openAndDeleteLocal = openAndDeleteLocal,
                    duplicateResolution = duplicateResolution
                )
            }
            when (outcome) {
                is LinkLocalOutcome.DuplicateFound -> onComplete(outcome)
                is LinkLocalOutcome.Error -> {
                    _toastEvents.emit(outcome.message)
                    onComplete(outcome)
                }
                is LinkLocalOutcome.Success -> {
                    if (outcome.openOutcome is OpenOutcome.Error) {
                        _toastEvents.emit(outcome.openOutcome.message)
                        onComplete(LinkLocalOutcome.Error(outcome.openOutcome.message, outcome.openOutcome.cause))
                    } else {
                        val accountLabel = AccountLabels.resolveFor(account, uiState.value.accounts)
                        val msgRes = if (openAndDeleteLocal) R.string.linked_file_deleted else R.string.linked_file
                        _toastEvents.emit(container.appString(msgRes, file.name, accountLabel))
                        refreshLocalScanFiles()
                        onComplete(outcome)
                    }
                }
            }
        }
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

    fun setLocalScanPath(path: String) {
        viewModelScope.launch {
            val trimmed = path.trim()
            val defaultDir = CacheManager.pcEngineDocumentsDir()
            val resolved = CacheManager.resolveLocalScanDir(trimmed)
            if (CacheManager.isBlockedCacheScanPath(resolved)) {
                _toastEvents.emit(container.appString(R.string.local_scan_path_cache_blocked))
                return@launch
            }
            val normalized = if (resolved.absolutePath.trimEnd('/') == defaultDir.absolutePath.trimEnd('/')) {
                ""
            } else {
                resolved.absolutePath
            }
            container.settingsRepository.setLocalScanPath(normalized)
            if (normalized.isEmpty()) {
                _toastEvents.emit(container.appString(R.string.local_scan_path_reset))
            } else {
                _toastEvents.emit(
                    container.appString(
                        R.string.local_scan_path_saved,
                        CacheManager.formatLocalScanPathDisplay(resolved)
                    )
                )
            }
        }
    }

    fun resetLocalScanPath() {
        viewModelScope.launch {
            container.settingsRepository.setLocalScanPath("")
            _toastEvents.emit(container.appString(R.string.local_scan_path_reset))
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

    fun renameAccount(account: AccountEntity, newLabel: String) {
        viewModelScope.launch {
            val allAccounts = withContext(Dispatchers.IO) {
                container.database.accountDao().getAll()
            }
            when (val validation = th.gigabeat.wpscloudbridge.data.local.db.AccountLabels.validateRename(account.id, newLabel, allAccounts)) {
                is th.gigabeat.wpscloudbridge.data.local.db.AccountLabels.RenameValidation.Empty -> {
                    _toastEvents.emit(container.appString(R.string.cloud_account_name_empty))
                }
                is th.gigabeat.wpscloudbridge.data.local.db.AccountLabels.RenameValidation.Duplicate -> {
                    _toastEvents.emit(container.appString(R.string.cloud_account_name_duplicate))
                }
                is th.gigabeat.wpscloudbridge.data.local.db.AccountLabels.RenameValidation.Valid -> {
                    withContext(Dispatchers.IO) {
                        container.database.accountDao().updateCustomLabel(account.id, validation.normalizedName)
                    }
                    _toastEvents.emit(container.appString(R.string.cloud_account_renamed, validation.normalizedName))
                }
            }
        }
    }

    fun reorderAccounts(orderedIds: List<String>) {
        if (orderedIds.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                container.database.accountDao().updateSortOrders(orderedIds)
            }
        }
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
