package th.gigabeat.wpscloudbridge

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import th.gigabeat.wpscloudbridge.overlay.WpsForegroundAccessibilityService
import th.gigabeat.wpscloudbridge.ui.browser.BrowserEvent
import th.gigabeat.wpscloudbridge.ui.browser.CloudBrowserScreen
import th.gigabeat.wpscloudbridge.ui.browser.CloudBrowserViewModel
import th.gigabeat.wpscloudbridge.ui.onboarding.AccessOption
import th.gigabeat.wpscloudbridge.ui.onboarding.OnboardingScreen
import th.gigabeat.wpscloudbridge.ui.settings.SettingsAndLogsScreen
import th.gigabeat.wpscloudbridge.ui.settings.SettingsViewModel
import th.gigabeat.wpscloudbridge.ui.theme.WpsCloudBridgeTheme

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.localized())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as WpsCloudBridgeApplication).container

        setContent {
            val settings by container.settingsRepository.settingsFlow.collectAsState(initial = null)
            val dark = settings?.darkTheme ?: isSystemInDarkTheme()
            val scope = rememberCoroutineScope()
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            WpsCloudBridgeTheme(dark, toggle = {
                scope.launch { container.settingsRepository.setDarkTheme(!dark) }
            }) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.surface
                ) {
                    WpsCloudBridgeRoot(
                        activity = this,
                        container = container
                    )
                }
            }
        }
    }
}

@Composable
private fun WpsCloudBridgeRoot(
    activity: ComponentActivity,
    container: AppContainer
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settingsFlow.collectAsState(initial = null)

    val browserViewModel: CloudBrowserViewModel = viewModel(
        factory = simpleFactory { CloudBrowserViewModel(container) }
    )
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = simpleFactory { SettingsViewModel(container) }
    )

    var hasAllFiles by remember { mutableStateOf(checkAllFilesAccess()) }
    var hasOverlay by remember { mutableStateOf(Settings.canDrawOverlays(activity)) }
    var hasA11y by remember { mutableStateOf(isAccessibilityEnabled(activity)) }
    var hasNotif by remember { mutableStateOf(checkNotificationPermission(activity)) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasAllFiles = checkAllFilesAccess()
                hasOverlay = Settings.canDrawOverlays(activity)
                hasA11y = isAccessibilityEnabled(activity)
                hasNotif = checkNotificationPermission(activity)
                if (hasAllFiles) {
                    container.syncCoordinator.ensureWatcherRunning()
                }
                settingsViewModel.refreshCacheSize()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotif = granted
    }

    val authLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        browserViewModel.handleAuthActivityResult(result.data)
    }

    LaunchedEffect(Unit) {
        if (checkAllFilesAccess()) {
            container.syncCoordinator.ensureWatcherRunning()
            scope.launch { container.syncCoordinator.runScheduledCleanup() }
        }
    }

    LaunchedEffect(browserViewModel) {
        browserViewModel.events.collect { event ->
            when (event) {
                is BrowserEvent.Toast -> Toast.makeText(activity, event.message, Toast.LENGTH_SHORT).show()
                is BrowserEvent.CopyShareLink -> {
                    copyToClipboard(activity, "Share Link", event.url)
                    Toast.makeText(activity, activity.getString(R.string.link_copied), Toast.LENGTH_SHORT).show()
                }
                is BrowserEvent.LaunchAuthIntent -> authLauncher.launch(event.intent)
            }
        }
    }

    LaunchedEffect(settingsViewModel) {
        settingsViewModel.toastEvents.collect { msg ->
            Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val currentSettings = settings ?: return
    val startDestination = if (currentSettings.onboardingCompleted) "browser" else "onboarding"

    val access = listOf(
        AccessOption(stringResource(R.string.all_files_access), stringResource(R.string.all_files_description),
            Icons.Outlined.FolderOpen, hasAllFiles) { openAllFilesAccessSettings(activity) },
        AccessOption(stringResource(R.string.overlay_access), stringResource(R.string.overlay_description),
            Icons.Outlined.Layers, hasOverlay) { openOverlaySettings(activity) },
        AccessOption(stringResource(R.string.accessibility_access), stringResource(R.string.accessibility_description),
            Icons.Outlined.AccessibilityNew, hasA11y) { openAccessibilitySettings(activity) },
        AccessOption(stringResource(R.string.notifications), stringResource(R.string.notifications_description),
            Icons.Outlined.NotificationsNone, hasNotif) {
            if (!hasNotif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else openAppDetailsSettings(activity)
        }
    )

    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = Modifier.windowInsetsPadding(
            WindowInsets.systemBars.union(WindowInsets.displayCutout)
        )
    ) {
        composable("onboarding") {
            OnboardingScreen(
                language = activity.appLanguage(),
                onLanguage = activity::selectLanguage,
                options = access,
                battery = { openAppDetailsSettings(activity) },
                onContinue = {
                    scope.launch {
                        container.settingsRepository.setOnboardingCompleted(true)
                    }
                    navController.navigate("browser") {
                        popUpTo("onboarding") { inclusive = true }
                    }
                }
            )
        }

        composable("browser") {
            val browserState by browserViewModel.uiState.collectAsState()
            CloudBrowserScreen(
                state = browserState,
                onSelectAccount = browserViewModel::selectAccount,
                onAddAccount = browserViewModel::startAddAccount,
                onRemoveAccount = browserViewModel::removeAccount,
                onSelectSidebarFilter = browserViewModel::selectSidebarFilter,
                onNavigateBreadcrumb = browserViewModel::navigateToBreadcrumb,
                onSearchQueryChange = browserViewModel::onSearchQueryChanged,
                onSubmitSearch = browserViewModel::submitSearch,
                onSelectTypeFilter = browserViewModel::setTypeFilter,
                onSelectViewMode = browserViewModel::setViewMode,
                onSetOrder = browserViewModel::setOrder,
                onSetFolderOrder = browserViewModel::setFolderOrder,
                onGroupFolders = browserViewModel::setGroupFolders,
                onRefresh = browserViewModel::refresh,
                onItemClick = browserViewModel::onItemClick,
                onTrackedFileClick = browserViewModel::openTrackedFile,
                onExportGoogleDoc = browserViewModel::exportGoogleDocToWps,
                onCreateNewFile = browserViewModel::createNewFile,
                onCreateFolder = browserViewModel::createFolder,
                onRenameItem = browserViewModel::renameItem,
                onMoveToTrash = browserViewModel::moveToTrash,
                onMoveItemsToTrash = browserViewModel::moveItemsToTrash,
                onToggleSelectItem = browserViewModel::toggleSelectItem,
                onToggleSelectAll = browserViewModel::toggleSelectAllVisible,
                onClearSelection = browserViewModel::clearSelection,
                onCutItems = { browserViewModel.stageClipboard(th.gigabeat.wpscloudbridge.domain.model.ClipboardMode.MOVE, it) },
                onCopyItems = { browserViewModel.stageClipboard(th.gigabeat.wpscloudbridge.domain.model.ClipboardMode.COPY, it) },
                onClearClipboard = browserViewModel::clearClipboard,
                onPasteClipboard = browserViewModel::pasteClipboard,
                onResolveGoogleNativeChoice = browserViewModel::resolveGoogleNativeChoice,
                onResolveDuplicateChoice = browserViewModel::resolveDuplicateChoice,
                onSetTransferMinimized = browserViewModel::setTransferMinimized,
                onCancelTransfer = browserViewModel::cancelTransfer,
                onShareLink = browserViewModel::shareItemLink,
                onTogglePinItem = browserViewModel::togglePin,
                onTogglePinFolder = browserViewModel::togglePinFolder,
                onTogglePinCurrentFolder = browserViewModel::togglePinCurrentFolder,
                onOpenPinnedFolder = browserViewModel::openPinnedFolder,
                onUnpinFolder = browserViewModel::unpinFolder,
                onTogglePinTracked = browserViewModel::togglePinTracked,
                onForceSync = browserViewModel::forceSync,
                onOpenConflict = browserViewModel::openConflictPrompt,
                onResolveConflict = browserViewModel::resolveConflict,
                onDismissConflict = browserViewModel::dismissConflictPrompt,
                onOpenSettings = { navController.navigate("settings") }
            )
        }

        composable("settings") {
            val settingsState by settingsViewModel.uiState.collectAsState()
            SettingsAndLogsScreen(
                state = settingsState,
                options = access,
                battery = { openAppDetailsSettings(activity) },
                language = activity.appLanguage(),
                onLanguage = activity::selectLanguage,
                onTheme = { dark -> scope.launch { container.settingsRepository.setDarkTheme(dark) } },
                onBack = { navController.popBackStack() },
                onDebounceSecondsChange = settingsViewModel::setDebounceSeconds,
                onCacheMaxAgeDaysChange = settingsViewModel::setCacheMaxAgeDays,
                onCacheMaxSizeMbChange = settingsViewModel::setCacheMaxSizeMb,
                onClearCacheNow = settingsViewModel::clearCacheNow,
                onRetryUpload = settingsViewModel::retryUpload,
                onSaveCustomOAuthClientIds = settingsViewModel::saveCustomOAuthClientIds,
                onResetCustomOAuthClientIds = settingsViewModel::resetCustomOAuthClientIds,
                onCopyText = { label, text ->
                    copyToClipboard(activity, label, text)
                    Toast.makeText(activity, activity.getString(R.string.copied, label), Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

private fun checkAllFilesAccess(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else true

private fun checkNotificationPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else true

private fun isAccessibilityEnabled(context: Context): Boolean {
    if (WpsForegroundAccessibilityService.isRunning) return true
    val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
    val expected = ComponentName(context, WpsForegroundAccessibilityService::class.java)
    val enabledList = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
    return enabledList.any { info ->
        val si = info.resolveInfo?.serviceInfo ?: return@any false
        si.packageName == expected.packageName && si.name == expected.className
    }
}

private fun openAllFilesAccessSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        runCatching { context.startActivity(intent) }.onFailure {
            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        }
    }
}

private fun openOverlaySettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}")
    )
    runCatching { context.startActivity(intent) }
}

private fun openAccessibilitySettings(context: Context) {
    runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.parse("package:${context.packageName}")
    }
    runCatching { context.startActivity(intent) }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

@Suppress("UNCHECKED_CAST")
private fun <T : ViewModel> simpleFactory(creator: () -> T): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = creator() as VM
    }
