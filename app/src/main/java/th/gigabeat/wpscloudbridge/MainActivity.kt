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
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.ComposeView
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.core.content.FileProvider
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import th.gigabeat.wpscloudbridge.overlay.WpsForegroundAccessibilityService
import th.gigabeat.wpscloudbridge.ui.browser.BrowserEvent
import th.gigabeat.wpscloudbridge.ui.browser.CloudBrowserScreen
import th.gigabeat.wpscloudbridge.ui.browser.CloudBrowserViewModel
import th.gigabeat.wpscloudbridge.ui.browser.HardwareModifierState
import th.gigabeat.wpscloudbridge.ui.browser.LocalHardwareModifierState
import th.gigabeat.wpscloudbridge.ui.onboarding.AccessOption
import th.gigabeat.wpscloudbridge.ui.onboarding.OnboardingScreen
import th.gigabeat.wpscloudbridge.ui.settings.SettingsAndLogsScreen
import th.gigabeat.wpscloudbridge.ui.settings.SettingsViewModel
import th.gigabeat.wpscloudbridge.ui.theme.WpsCloudBridgeTheme
import th.gigabeat.wpscloudbridge.util.DisplayRefreshRateHelper
import th.gigabeat.wpscloudbridge.util.IncomingShareParser
import th.gigabeat.wpscloudbridge.util.LocalThumbnailLoader

class MainActivity : ComponentActivity() {

    private var hardwareKeyHandler: ((KeyEvent) -> Boolean)? = null
    private val consumedDownKeyCodes = mutableSetOf<Int>()
    private var keyInterceptContainer: KeyInterceptFrameLayout? = null
    val hardwareModifierState = HardwareModifierState()
    private val pendingShares = MutableStateFlow<List<Intent>>(emptyList())
    val pendingShareIntents = pendingShares.asStateFlow()
    private val _openBrowserSignal = MutableStateFlow(0)
    val openBrowserSignal: StateFlow<Int> = _openBrowserSignal.asStateFlow()
    private val _openSettingsStorageSignal = MutableStateFlow(0)
    val openSettingsStorageSignal: StateFlow<Int> = _openSettingsStorageSignal.asStateFlow()

    companion object {
        const val EXTRA_OPEN_BROWSER = "th.gigabeat.wpscloudbridge.extra.OPEN_BROWSER"
        const val EXTRA_OPEN_SETTINGS_STORAGE = "th.gigabeat.wpscloudbridge.extra.OPEN_SETTINGS_STORAGE"
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.localized())
    }

    private fun handleHardwareKeyEvent(event: KeyEvent): Boolean {
        hardwareModifierState.updateFromKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP && consumedDownKeyCodes.remove(event.keyCode)) {
            return true
        }
        if (hardwareKeyHandler?.invoke(event) == true) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                consumedDownKeyCodes.add(event.keyCode)
            }
            return true
        }
        return false
    }

    fun requestKeyContainerFocus(forceSelf: Boolean = false) {
        keyInterceptContainer?.let { container ->
            if (forceSelf) {
                if (!container.isFocused) {
                    container.requestFocus()
                }
            } else if (!container.hasFocus()) {
                container.requestFocus()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        DisplayRefreshRateHelper.applyPreferredRefreshRate(this)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        DisplayRefreshRateHelper.applyPreferredRefreshRate(this)
    }

    override fun onPause() {
        super.onPause()
        consumedDownKeyCodes.clear()
        hardwareModifierState.reset()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            consumedDownKeyCodes.clear()
            hardwareModifierState.reset()
        } else {
            requestKeyContainerFocus()
        }
    }

    private inner class KeyInterceptFrameLayout(context: Context) : FrameLayout(context) {
        init {
            isFocusable = true
            isFocusableInTouchMode = true
            defaultFocusHighlightEnabled = false
            // FOCUS_BEFORE_DESCENDANTS ensures container.requestFocus() focuses this container
            // itself rather than delegating into ComposeView (which would focus the search box).
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (handleHardwareKeyEvent(event)) return true
            return super.dispatchKeyEvent(event)
        }

        // Runs at ViewPreImeInputStage (Stage 1) — before Android's EarlyPostImeInputStage
        // checkForLeavingTouchModeAndConsume() can swallow the first Space/Enter press.
        override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
            if (handleHardwareKeyEvent(event)) return true
            return super.dispatchKeyEventPreIme(event)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_BROWSER, false)) {
            _openBrowserSignal.value++
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_SETTINGS_STORAGE, false)) {
            _openSettingsStorageSignal.value++
        }
        captureIncomingShareIfPresent(intent)
    }

    private fun captureIncomingShareIfPresent(intent: Intent?) {
        if (IncomingShareParser.isShareIntent(intent) && intent != null) {
            pendingShares.value = pendingShares.value + Intent(intent)
            // Clear action on the activity's stored intent so config changes do not re-trigger it.
            setIntent(Intent(this, MainActivity::class.java))
        }
    }

    fun consumePendingShareIntent() {
        pendingShares.value = pendingShares.value.drop(1)
    }

    fun setHardwareKeyHandler(handler: ((KeyEvent) -> Boolean)?) {
        hardwareKeyHandler = handler
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS_STORAGE, false) == true) {
            _openSettingsStorageSignal.value++
        }
        captureIncomingShareIfPresent(intent)
        val container = (application as WpsCloudBridgeApplication).container

        val composeView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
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
                WpsCloudBridgeTheme(dark) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = androidx.compose.material3.MaterialTheme.colorScheme.surface
                    ) {
                        CompositionLocalProvider(
                            LocalHardwareModifierState provides hardwareModifierState,
                            LocalThumbnailLoader provides container.thumbnailLoader
                        ) {
                            WpsCloudBridgeRoot(
                                activity = this@MainActivity,
                                container = container
                            )
                        }
                    }
                }
            }
        }
        val rootContainer = KeyInterceptFrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            addView(composeView)
        }
        keyInterceptContainer = rootContainer
        setContentView(rootContainer)
        rootContainer.requestFocus()
        DisplayRefreshRateHelper.applyPreferredRefreshRate(this)
    }
}

@Composable
private fun WpsCloudBridgeRoot(
    activity: MainActivity,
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
                val hadAllFiles = hasAllFiles
                hasAllFiles = checkAllFilesAccess()
                hasOverlay = Settings.canDrawOverlays(activity)
                hasA11y = isAccessibilityEnabled(activity)
                hasNotif = checkNotificationPermission(activity)
                if (hasAllFiles) {
                    container.syncCoordinator.ensureWatcherRunning()
                    if (!hadAllFiles && browserViewModel.uiState.value.isLocalStorage) {
                        browserViewModel.refresh()
                    }
                }
                settingsViewModel.refreshCacheSize()
                settingsViewModel.refreshLocalScanFiles()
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
        container.oauthConfigRepository.clearLegacyCustomOneDriveIfBuiltIn()
        if (checkAllFilesAccess()) {
            container.syncCoordinator.ensureWatcherRunning()
            scope.launch { container.syncCoordinator.runScheduledCleanup() }
        }
    }

    var invalidClientIdAlert by remember { mutableStateOf<BrowserEvent.InvalidClientId?>(null) }
    var sessionExpiredAlert by remember { mutableStateOf<BrowserEvent.SessionExpired?>(null) }
    var missingScopeAlert by remember { mutableStateOf<BrowserEvent.MissingScope?>(null) }

    LaunchedEffect(browserViewModel) {
        browserViewModel.events.collect { event ->
            when (event) {
                is BrowserEvent.Toast -> Toast.makeText(activity, event.message, Toast.LENGTH_SHORT).show()
                is BrowserEvent.CopyShareLink -> {
                    copyToClipboard(activity, "Share Link", event.url)
                    Toast.makeText(activity, activity.getString(R.string.link_copied), Toast.LENGTH_SHORT).show()
                }
                is BrowserEvent.ShareLocalFile -> shareLocalFile(activity, event.filePath, event.mimeType)
                is BrowserEvent.LaunchAuthIntent -> {
                    if (!event.stayOnCurrentScreen &&
                        navController.currentBackStackEntry?.destination?.route == "settings"
                    ) {
                        val popped = navController.popBackStack("browser", inclusive = false)
                        if (!popped) {
                            navController.navigate("browser") {
                                launchSingleTop = true
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    }
                    authLauncher.launch(event.intent)
                }
                is BrowserEvent.InvalidClientId -> invalidClientIdAlert = event
                is BrowserEvent.SessionExpired -> {
                    if (sessionExpiredAlert?.accountId != event.accountId) {
                        sessionExpiredAlert = event
                    }
                }
                is BrowserEvent.MissingScope -> missingScopeAlert = event
                is BrowserEvent.OpenExternalUrl -> {
                    runCatching {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(event.url)))
                    }.onFailure {
                        Toast.makeText(activity, it.message ?: event.url, Toast.LENGTH_SHORT).show()
                    }
                }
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
    val pendingShares by activity.pendingShareIntents.collectAsState()
    val pendingShare = pendingShares.firstOrNull()
    val openBrowserSignal by activity.openBrowserSignal.collectAsState()
    val openSettingsStorageSignal by activity.openSettingsStorageSignal.collectAsState()

    fun navigateSafelyToBrowser() {
        val currentRoute = navController.currentBackStackEntry?.destination?.route
        if (currentRoute == "browser") return
        val popped = navController.popBackStack("browser", inclusive = false)
        if (!popped) {
            navController.navigate("browser") {
                launchSingleTop = true
                popUpTo(0) { inclusive = true }
            }
        }
    }

    LaunchedEffect(openBrowserSignal, currentSettings.onboardingCompleted) {
        if (openBrowserSignal > 0 && currentSettings.onboardingCompleted) {
            navigateSafelyToBrowser()
        }
    }

    LaunchedEffect(openSettingsStorageSignal, currentSettings.onboardingCompleted) {
        if (openSettingsStorageSignal > 0 && currentSettings.onboardingCompleted) {
            if (navController.currentBackStackEntry?.destination?.route != "settings") {
                navController.navigate("settings") {
                    launchSingleTop = true
                }
            }
        }
    }

    LaunchedEffect(pendingShare, currentSettings.onboardingCompleted) {
        val shareIntent = pendingShare ?: return@LaunchedEffect
        activity.consumePendingShareIntent()
        browserViewModel.handleIncomingShareIntent(shareIntent)
        if (currentSettings.onboardingCompleted) {
            navigateSafelyToBrowser()
        }
    }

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
            // Keep text input on the immediate UI path even while a large folder is sorting.
            val searchText by browserViewModel.searchText.collectAsState()
            CloudBrowserScreen(
                state = browserState.copy(searchQuery = searchText),
                hasAllFilesAccess = hasAllFiles,
                onGrantAllFilesAccess = { openAllFilesAccessSettings(activity) },
                onSelectAccount = browserViewModel::selectAccount,
                onSelectBrowseScope = browserViewModel::selectBrowseScope,
                onRestoreTrashItems = browserViewModel::restoreFromTrash,
                onDeletePermanentlyItems = browserViewModel::deletePermanentlyFromTrash,
                onOpenExternalUrl = browserViewModel::openExternalUrl,
                onAddAccount = browserViewModel::startAddAccount,
                onReauthenticateAccount = { account ->
                    browserViewModel.reauthenticateAccount(account, stayOnCurrentScreen = false)
                },
                onRenameAccount = browserViewModel::renameAccount,
                onRemoveAccount = browserViewModel::removeAccount,
                onSelectSidebarFilter = browserViewModel::selectSidebarFilter,
                onNavigateBreadcrumb = browserViewModel::navigateToBreadcrumb,
                onNavigateUp = browserViewModel::navigateUp,
                onDismissTransferNotice = browserViewModel::dismissTransferNotice,
                onSearchQueryChange = browserViewModel::onSearchQueryChanged,
                onAdvanceSearchScope = browserViewModel::advanceSearchScope,
                onResetSearchScope = browserViewModel::resetSearchScope,
                onSubmitSearch = browserViewModel::submitSearch,
                onSelectTypeFilter = browserViewModel::setTypeFilter,
                onSelectViewMode = browserViewModel::setViewMode,
                onSetOrder = browserViewModel::setOrder,
                onSetFolderOrder = browserViewModel::setFolderOrder,
                onGroupFolders = browserViewModel::setGroupFolders,
                onRefresh = browserViewModel::refresh,
                onItemClick = browserViewModel::onItemClick,
                onTrackedFileClick = browserViewModel::openTrackedFile,
                onOpenWithOtherApp = browserViewModel::openItemWithOtherApp,
                onOpenTrackedWithOtherApp = browserViewModel::openTrackedFileWithOtherApp,
                onExportGoogleDoc = browserViewModel::exportGoogleDocToWps,
                onCreateNewFile = browserViewModel::createNewFile,
                onCreateFolder = browserViewModel::createFolder,
                onRenameItem = browserViewModel::renameItem,
                onMoveToTrash = browserViewModel::moveToTrash,
                onMoveItemsToTrash = browserViewModel::moveItemsToTrash,
                onToggleSelectItem = browserViewModel::toggleSelectItem,
                onModifierSelectItem = browserViewModel::handleModifierSelect,
                onKeyboardRangeExtend = browserViewModel::handleKeyboardRangeExtend,
                onFocusSelectionAnchor = browserViewModel::setSelectionAnchor,
                onToggleSelectAll = browserViewModel::toggleSelectAllVisible,
                onClearSelection = browserViewModel::clearSelection,
                onCutItems = { browserViewModel.stageClipboard(th.gigabeat.wpscloudbridge.domain.model.ClipboardMode.MOVE, it) },
                onCopyItems = { browserViewModel.stageClipboard(th.gigabeat.wpscloudbridge.domain.model.ClipboardMode.COPY, it) },
                onClearClipboard = browserViewModel::clearClipboard,
                onPasteClipboard = browserViewModel::pasteClipboard,
                onDropItemsToDestination = browserViewModel::moveItemsToDestination,
                onUploadIncomingShare = browserViewModel::uploadIncomingShare,
                onCancelIncomingShare = browserViewModel::clearIncomingShare,
                onRegisterKeyHandler = activity::setHardwareKeyHandler,
                onRequestKeyFocus = { activity.requestKeyContainerFocus(forceSelf = true) },
                onResolveGoogleNativeChoice = browserViewModel::resolveGoogleNativeChoice,
                onResolveDuplicateChoice = browserViewModel::resolveDuplicateChoice,
                onSetTransferMinimized = browserViewModel::setTransferMinimized,
                onCancelTransfer = browserViewModel::cancelTransfer,
                onShareLink = browserViewModel::shareItemLink,
                onCopyPath = { item, tracked, isShortcut ->
                    val path = browserViewModel.buildCopyPath(item, tracked, isShortcut)
                    val label = activity.getString(R.string.path_label)
                    copyToClipboard(activity, label, path)
                    Toast.makeText(activity, activity.getString(R.string.copied, label), Toast.LENGTH_SHORT).show()
                },
                onDismissVaultBlockedPrompt = browserViewModel::dismissVaultBlockedPrompt,
                onTogglePinItem = browserViewModel::togglePin,
                onMakeItemsOffline = browserViewModel::makeItemsAvailableOffline,
                onTogglePinFolder = browserViewModel::togglePinFolder,
                onTogglePinCurrentFolder = browserViewModel::togglePinCurrentFolder,
                onOpenPinnedFolder = browserViewModel::openPinnedFolder,
                onUnpinFolder = browserViewModel::unpinFolder,
                onToggleShortcutsExpanded = browserViewModel::toggleShortcutsExpanded,
                onTogglePinnedFoldersExpanded = browserViewModel::togglePinnedFoldersExpanded,
                onTogglePinTracked = browserViewModel::togglePinTracked,
                onClearFileCache = browserViewModel::clearFileCache,
                onConfirmForceClearFileCache = browserViewModel::confirmForceClearFileCache,
                onDismissClearFileCachePrompt = browserViewModel::dismissClearFileCachePrompt,
                onOpenSourceFolder = browserViewModel::openSourceFolder,
                onForceSync = browserViewModel::forceSync,
                onOpenConflict = browserViewModel::openConflictPrompt,
                onResolveConflict = browserViewModel::resolveConflict,
                onDismissConflict = browserViewModel::dismissConflictPrompt,
                onOpenProperties = browserViewModel::openProperties,
                onDismissProperties = browserViewModel::dismissProperties,
                onOpenQuickPreview = browserViewModel::openQuickPreview,
                onRetryQuickPreview = browserViewModel::retryQuickPreview,
                onOpenFromQuickPreview = browserViewModel::openFromQuickPreview,
                onDismissQuickPreview = browserViewModel::dismissQuickPreview,
                onOpenVersionHistory = browserViewModel::openVersionHistory,
                onRestoreVersionSnapshot = browserViewModel::restoreVersionSnapshot,
                onDeleteVersionSnapshot = browserViewModel::deleteVersionSnapshot,
                onDismissVersionHistory = browserViewModel::dismissVersionHistory,
                onCopyText = { label, text ->
                    copyToClipboard(activity, label, text)
                    Toast.makeText(activity, activity.getString(R.string.copied, label), Toast.LENGTH_SHORT).show()
                },
                onOpenSettings = { navController.navigate("settings") }
            )
        }

        composable("settings") {
            val settingsState by settingsViewModel.uiState.collectAsState()
            LaunchedEffect(Unit) {
                settingsViewModel.refreshCacheSize()
                settingsViewModel.refreshLocalScanFiles()
            }
            SettingsAndLogsScreen(
                state = settingsState,
                openStorageSignal = openSettingsStorageSignal,
                options = access,
                battery = { openAppDetailsSettings(activity) },
                language = activity.appLanguage(),
                onLanguage = activity::selectLanguage,
                onTheme = { dark -> scope.launch { container.settingsRepository.setDarkTheme(dark) } },
                onFloatingPillEnabledChange = settingsViewModel::setFloatingPillEnabled,
                onBack = { navigateSafelyToBrowser() },
                onAddAccount = { provider ->
                    browserViewModel.startAddAccount(provider)
                },
                onReauthenticateAccount = { account ->
                    browserViewModel.reauthenticateAccount(account, stayOnCurrentScreen = true)
                },
                onRenameAccount = settingsViewModel::renameAccount,
                onRemoveAccount = browserViewModel::removeAccount,
                onReorderAccounts = settingsViewModel::reorderAccounts,
                onCacheMaxAgeDaysChange = settingsViewModel::setCacheMaxAgeDays,
                onCacheMaxSizeMbChange = settingsViewModel::setCacheMaxSizeMb,
                onLocalScanPathChange = settingsViewModel::setLocalScanPath,
                onLocalScanIncludeSubfoldersChange = settingsViewModel::setLocalScanIncludeSubfolders,
                onResetLocalScanPath = settingsViewModel::resetLocalScanPath,
                onRefreshLocalScanFiles = { settingsViewModel.refreshLocalScanFiles() },
                onListCloudFolders = settingsViewModel::listCloudFolders,
                onLinkLocalFile = settingsViewModel::linkLocalFile,
                onClearCacheNow = settingsViewModel::clearCacheNow,
                onClearAllOfflineFiles = settingsViewModel::clearAllOfflineFiles,
                onRetryUpload = settingsViewModel::retryUpload,
                onResolveConflict = { tracked ->
                    browserViewModel.selectSidebarFilter(th.gigabeat.wpscloudbridge.ui.browser.SidebarFilter.PENDING_SYNC)
                    browserViewModel.openConflictPrompt(tracked)
                    navigateSafelyToBrowser()
                },
                onSaveCustomOAuthClientIds = settingsViewModel::saveCustomOAuthClientIds,
                onResetCustomOAuthClientIds = settingsViewModel::resetCustomOAuthClientIds,
                onCopyText = { label, text ->
                    copyToClipboard(activity, label, text)
                    Toast.makeText(activity, activity.getString(R.string.copied, label), Toast.LENGTH_SHORT).show()
                }
            )
        }
    }

    invalidClientIdAlert?.let { alert ->
        val isOnSettings = navController.currentBackStackEntry?.destination?.route == "settings"
        AlertDialog(
            onDismissRequest = { invalidClientIdAlert = null },
            title = { Text(stringResource(R.string.invalid_google_client_id_title)) },
            text = { Text(alert.message) },
            confirmButton = {
                if (!isOnSettings) {
                    TextButton(
                        onClick = {
                            invalidClientIdAlert = null
                            navController.navigate("settings") { launchSingleTop = true }
                        }
                    ) {
                        Text(stringResource(R.string.open_settings))
                    }
                } else {
                    TextButton(onClick = { invalidClientIdAlert = null }) {
                        Text(stringResource(R.string.close))
                    }
                }
            },
            dismissButton = if (!isOnSettings) {
                {
                    TextButton(onClick = { invalidClientIdAlert = null }) {
                        Text(stringResource(R.string.close))
                    }
                }
            } else null
        )
    }

    sessionExpiredAlert?.let { alert ->
        AlertDialog(
            onDismissRequest = { sessionExpiredAlert = null },
            title = { Text(stringResource(R.string.session_expired_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.session_expired_message,
                        alert.accountLabel,
                        alert.email
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        sessionExpiredAlert = null
                        browserViewModel.startAddAccount(alert.provider, loginHint = alert.email)
                    }
                ) {
                    Text(stringResource(R.string.sign_in_again))
                }
            },
            dismissButton = {
                TextButton(onClick = { sessionExpiredAlert = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    missingScopeAlert?.let { alert ->
        AlertDialog(
            onDismissRequest = { missingScopeAlert = null },
            title = { Text(stringResource(R.string.missing_google_drive_scope_title)) },
            text = { Text(alert.message) },
            confirmButton = {
                TextButton(
                    onClick = {
                        missingScopeAlert = null
                        browserViewModel.startAddAccount(alert.provider)
                    }
                ) {
                    Text(stringResource(R.string.sign_in_again))
                }
            },
            dismissButton = {
                TextButton(onClick = { missingScopeAlert = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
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

private fun shareLocalFile(context: Context, filePath: String, mimeType: String) {
    try {
        val file = java.io.File(filePath)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.share_file)))
    } catch (e: Exception) {
        Toast.makeText(context, context.getString(R.string.share_file_error, e.message.orEmpty()), Toast.LENGTH_SHORT).show()
    }
}

@Suppress("UNCHECKED_CAST")
private fun <T : ViewModel> simpleFactory(creator: () -> T): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = creator() as VM
    }
