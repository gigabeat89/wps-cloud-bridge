package th.gigabeat.wpscloudbridge

import android.app.Application
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import th.gigabeat.wpscloudbridge.data.auth.EncryptedTokenStore
import th.gigabeat.wpscloudbridge.data.auth.OAuthConfigRepository
import th.gigabeat.wpscloudbridge.data.auth.OAuthManager
import th.gigabeat.wpscloudbridge.data.cloud.GoogleDriveProvider
import th.gigabeat.wpscloudbridge.data.cloud.OneDriveProvider
import th.gigabeat.wpscloudbridge.data.cloud.OneDriveTrashStore
import th.gigabeat.wpscloudbridge.data.local.LocalStorageProvider
import th.gigabeat.wpscloudbridge.data.local.SettingsRepository
import th.gigabeat.wpscloudbridge.data.local.db.AppDatabase
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.domain.cloud.CloudProvider
import th.gigabeat.wpscloudbridge.sync.CacheManager
import th.gigabeat.wpscloudbridge.sync.CloudTransferManager
import th.gigabeat.wpscloudbridge.sync.LocalVersionSnapshotManager
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator
import th.gigabeat.wpscloudbridge.sync.SyncForegroundService
import th.gigabeat.wpscloudbridge.sync.TransferForegroundService
import th.gigabeat.wpscloudbridge.util.ThumbnailLoader
import th.gigabeat.wpscloudbridge.wps.TemplateProvider
import th.gigabeat.wpscloudbridge.wps.WpsLauncher
import java.util.concurrent.TimeUnit

class AppContainer(private val application: Application) {
    fun appString(@androidx.annotation.StringRes id: Int, vararg args: Any) = application.appString(id, *args)

    val database: AppDatabase = AppDatabase.getInstance(application)
    val settingsRepository = SettingsRepository(application)
    val oauthConfigRepository = OAuthConfigRepository(application)
    val tokenStore = EncryptedTokenStore(application)
    val oauthManager = OAuthManager(application, oauthConfigRepository, tokenStore)

    private val json = Json { ignoreUnknownKeys = true }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val oneDriveTrashStore = OneDriveTrashStore(application)
    val snapshotManager = LocalVersionSnapshotManager(application)

    val oneDriveProvider = OneDriveProvider(
        httpClient = okHttpClient,
        accessTokenProvider = { accountId -> oauthManager.getValidAccessToken(accountId) },
        json = json,
        trashStore = oneDriveTrashStore,
        onUnauthorized = { accountId -> oauthManager.handleUnauthorized(accountId) }
    )

    val googleDriveProvider = GoogleDriveProvider(
        httpClient = okHttpClient,
        accessTokenProvider = { accountId -> oauthManager.getValidAccessToken(accountId) },
        json = json,
        onUnauthorized = { accountId -> oauthManager.handleUnauthorized(accountId) }
    )

    val localStorageProvider = LocalStorageProvider(application)

    fun providerFor(type: CloudProviderType): CloudProvider = when (type) {
        CloudProviderType.ONEDRIVE -> oneDriveProvider
        CloudProviderType.GOOGLE_DRIVE -> googleDriveProvider
        CloudProviderType.LOCAL_STORAGE -> localStorageProvider
    }

    val cacheManager = CacheManager(database.trackedFileDao())
    val thumbnailLoader = ThumbnailLoader(
        context = application,
        httpClient = okHttpClient,
        accessTokenProvider = { accountId -> oauthManager.getValidAccessToken(accountId) }
    )
    val templateProvider = TemplateProvider(application)
    val wpsLauncher = WpsLauncher(application)

    val syncCoordinator = SyncCoordinator(
        context = application,
        accountDao = database.accountDao(),
        trackedFileDao = database.trackedFileDao(),
        syncLogDao = database.syncLogDao(),
        cacheManager = cacheManager,
        templateProvider = templateProvider,
        wpsLauncher = wpsLauncher,
        settingsRepository = settingsRepository,
        providerByType = ::providerFor,
        snapshotManager = snapshotManager
    )

    val transferManager = CloudTransferManager(
        context = application,
        trackedFileDao = database.trackedFileDao(),
        settingsRepository = settingsRepository,
        providerByType = ::providerFor,
        oneDriveTrashStore = oneDriveTrashStore
    )
}

class WpsCloudBridgeApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        SyncForegroundService.ensureNotificationChannel(this)
        TransferForegroundService.ensureNotificationChannel(this)
        container = AppContainer(this)
    }
}
