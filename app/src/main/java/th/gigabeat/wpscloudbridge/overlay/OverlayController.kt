package th.gigabeat.wpscloudbridge.overlay

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.AppContainer
import th.gigabeat.wpscloudbridge.MainActivity
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.appString
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.ConflictResolutionChoice
import th.gigabeat.wpscloudbridge.localized
import th.gigabeat.wpscloudbridge.sync.CacheManager
import java.io.File

class OverlayController(
    private val context: Context,
    private val container: AppContainer
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var pillView: FloatingPillWindow? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var drawerView: SlideOverDrawerView? = null

    private var dark = false
    private var dockedOnRight = true
    private var isShowing = false
    private var attachJob: Job? = null
    private var scanJob: Job? = null
    private var cachedScanDirPath: String? = null
    private var cachedScanIncludeSubfolders: Boolean? = null
    private var cachedLocalUnlinkedFiles: List<File> = emptyList()
    private var cachedLocalHasMore: Boolean = false
    private var lastStatus: SyncStatus? = null
    private var lastTracked: List<TrackedFileEntity> = emptyList()
    private var lastLogs: List<SyncLogEntity> = emptyList()
    private var lastAccounts: List<AccountEntity> = emptyList()
    private var activeKey: String? = null
    private var localScanPath: String = ""
    private var localScanIncludeSubfolders: Boolean = false
    private var floatingPillEnabled: Boolean = true

    private val minimizeRunnable = Runnable {
        pillView?.setTucked(true)
    }
    private val hideIndicatorRunnable = Runnable {
        pillView?.setIndicatorVisible(false)
    }

    init {
        scope.launch {
            combine(
                container.syncCoordinator.trackedFilesFlow,
                container.syncCoordinator.recentLogsFlow,
                container.database.accountDao().observeAll(),
                container.syncCoordinator.activeTrackedFileKey,
                container.settingsRepository.settingsFlow
            ) { tracked, logs, accounts, currentKey, settings ->
                Snapshot(
                    tracked,
                    logs,
                    accounts,
                    currentKey,
                    settings.localScanPath,
                    settings.localScanIncludeSubfolders,
                    settings.floatingPillEnabled
                )
            }.collect { snap ->
                val scanConfigChanged = snap.localScanPath != localScanPath ||
                    snap.localScanIncludeSubfolders != localScanIncludeSubfolders
                lastTracked = snap.tracked
                lastLogs = snap.logs
                lastAccounts = snap.accounts
                activeKey = snap.activeKey
                localScanPath = snap.localScanPath
                localScanIncludeSubfolders = snap.localScanIncludeSubfolders
                val reenabled = !floatingPillEnabled && snap.floatingPillEnabled
                floatingPillEnabled = snap.floatingPillEnabled
                if (!floatingPillEnabled) {
                    hideAllImmediate()
                    return@collect
                }
                if (reenabled) {
                    WpsForegroundAccessibilityService.syncOverlayIfRunning()
                }
                if (scanConfigChanged) {
                    cachedScanDirPath = null
                    cachedScanIncludeSubfolders = null
                }
                updatePillUi()
                if (drawerView != null) {
                    refreshDrawer(rescanLocal = scanConfigChanged)
                }
            }
        }
    }

    fun showPill() {
        mainHandler.post {
            if (!floatingPillEnabled || !Settings.canDrawOverlays(context)) return@post
            if ((isShowing && pillView != null) || attachJob?.isActive == true) return@post

            val dm = context.resources.displayMetrics
            val screenH = dm.heightPixels
            attachJob = scope.launch(Dispatchers.IO) {
                val settings = container.settingsRepository.settingsFlow.first()
                if (!settings.floatingPillEnabled) return@launch
                val yFrac = settings.pillYFraction
                val onRight = settings.pillOnRight
                withContext(Dispatchers.Main) {
                    if (!floatingPillEnabled || (isShowing && pillView != null)) return@withContext
                    dark = settings.darkTheme ?: ((context.resources.configuration.uiMode and
                        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES)
                    dockedOnRight = onRight
                    attachPill(screenH, yFrac, onRight)
                }
            }
        }
    }

    private fun attachPill(screenH: Int, yFraction: Int, onRight: Boolean) {
        val density = context.resources.displayMetrics.density
        val minTop = (40 * density).toInt()
        val maxTop = (screenH - (96 * density).toInt()).coerceAtLeast(minTop)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            // Use absolute Gravity.RIGHT / Gravity.LEFT so HarmonyOS WindowManager always anchors flush to the edge.
            title = PILL_WINDOW_TITLE
            if (Build.VERSION.SDK_INT >= 34) setCanPlayMoveAnimation(false)
            gravity = Gravity.TOP or (if (onRight) Gravity.RIGHT else Gravity.LEFT)
            x = 0
            y = (screenH * yFraction / 100f).toInt().coerceIn(minTop, maxTop)
        }

        val view = FloatingPillWindow(
            context = context.localized(),
            initialOnRight = onRight,
            onTap = {
                mainHandler.removeCallbacks(minimizeRunnable)
                openDrawer()
            },
            onDragStart = {
                mainHandler.removeCallbacks(minimizeRunnable)
                val p = pillParams ?: return@FloatingPillWindow
                val v = pillView ?: return@FloatingPillWindow
                val dm = context.resources.displayMetrics
                val startX = if (dockedOnRight) (dm.widthPixels - v.width).coerceAtLeast(0) else 0
                p.gravity = Gravity.TOP or Gravity.LEFT
                p.x = startX
                v.setDragging(true)
                runCatching { v.move(windowManager, p) }
            },
            onDragBy = { dx, dy ->
                val p = pillParams ?: return@FloatingPillWindow
                val v = pillView ?: return@FloatingPillWindow
                val dm = context.resources.displayMetrics
                val topBound = (40 * dm.density).toInt()
                val bottomBound = (dm.heightPixels - v.height - (24 * dm.density).toInt()).coerceAtLeast(topBound)
                val maxX = (dm.widthPixels - v.width).coerceAtLeast(0)
                p.x = (p.x + dx).coerceIn(0, maxX)
                p.y = (p.y + dy).coerceIn(topBound, bottomBound)
                runCatching { v.move(windowManager, p) }
            },
            onDragEnd = {
                snapToNearestEdgeAndSave()
                scheduleMinimize()
            }
        )

        try {
            view.attach(windowManager, params)
            pillView = view
            pillParams = params
            isShowing = true
            lastStatus = null
            updatePillUi()
            // Start quietly tucked at the screen edge unless attention/uploading is active
            view.setTucked(true)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach edge sync status tab", e)
            isShowing = false
        }
    }

    fun isDrawerOpen(): Boolean = drawerView != null

    fun hideAll() {
        mainHandler.post { hideAllImmediate() }
    }

    private fun hideAllImmediate() {
        attachJob?.cancel()
        attachJob = null
        mainHandler.removeCallbacks(minimizeRunnable)
        mainHandler.removeCallbacks(hideIndicatorRunnable)
        closeDrawerInternal()
        pillView?.detach(windowManager)
        pillView = null
        pillParams = null
        isShowing = false
    }

    private fun openDrawer() {
        if (drawerView != null || !Settings.canDrawOverlays(context)) return

        val drawer = SlideOverDrawerView(
            context = context.localized(),
            dark = dark,
            dockOnRight = dockedOnRight,
            onClose = { closeDrawer() },
            onOpenApp = {
                hideAllImmediate()
                val intent = Intent(context, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    )
                    putExtra(MainActivity.EXTRA_OPEN_BROWSER, true)
                }
                context.startActivity(intent)
            },
            onOpenLocalStorageSettings = {
                hideAllImmediate()
                val intent = Intent(context, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    )
                    putExtra(MainActivity.EXTRA_OPEN_SETTINGS_STORAGE, true)
                }
                context.startActivity(intent)
            },
            onForceSync = { entity ->
                container.syncCoordinator.forceSync(entity.localKey)
                Toast.makeText(context, context.appString(R.string.queued_file, entity.fileName), Toast.LENGTH_SHORT).show()
            },
            onResolveConflict = { entity, choice ->
                scope.launch(Dispatchers.IO) {
                    container.syncCoordinator.resolveConflict(entity.localKey, choice)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.appString(R.string.resolved), Toast.LENGTH_SHORT).show()
                        closeDrawer()
                    }
                }
            },
            onOpenTrackedFile = { entity ->
                scope.launch(Dispatchers.IO) {
                    val item = CloudItem(
                        id = entity.remoteFileId,
                        name = entity.fileName,
                        mimeType = entity.mimeType,
                        isFolder = false,
                        sizeBytes = entity.fileSizeBytes,
                        modifiedTimeMillis = entity.remoteModifiedAt,
                        parentId = entity.parentRemoteId,
                        pathDisplay = entity.remotePathDisplay,
                        eTag = entity.remoteEtag,
                        headRevisionId = entity.remoteRevisionId,
                        md5Checksum = entity.remoteMd5
                    )
                    container.syncCoordinator.openCloudFile(entity.accountId, item)
                }
            },
            onListFolders = { account, folderId, onResult ->
                scope.launch(Dispatchers.IO) {
                    val result = runCatching {
                        container.providerFor(account.provider)
                            .listChildren(account.id, folderId)
                            .filter { it.isFolder }
                            .sortedBy { it.name.lowercase() }
                    }
                    withContext(Dispatchers.Main) {
                        onResult(result)
                    }
                }
            },
            onRescanLocal = {
                refreshDrawer(rescanLocal = true)
            },
            onLinkLocalFile = { file, account, parentFolderId, sourcePathDisplay, openAndDeleteLocal, duplicateResolution, onComplete ->
                scope.launch(Dispatchers.IO) {
                    val outcome = container.syncCoordinator.linkLocalFileToCloud(
                        localSourceFile = file,
                        accountId = account.id,
                        parentFolderId = parentFolderId,
                        sourcePathDisplay = sourcePathDisplay,
                        openAndDeleteLocal = openAndDeleteLocal,
                        duplicateResolution = duplicateResolution
                    )
                    withContext(Dispatchers.Main) {
                        when (outcome) {
                            is th.gigabeat.wpscloudbridge.sync.SyncCoordinator.LinkLocalOutcome.DuplicateFound -> {
                                onComplete(outcome)
                            }
                            is th.gigabeat.wpscloudbridge.sync.SyncCoordinator.LinkLocalOutcome.Error -> {
                                Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                                onComplete(outcome)
                            }
                            is th.gigabeat.wpscloudbridge.sync.SyncCoordinator.LinkLocalOutcome.Success -> {
                                if (outcome.openOutcome is th.gigabeat.wpscloudbridge.sync.SyncCoordinator.OpenOutcome.Error) {
                                    Toast.makeText(context, outcome.openOutcome.message, Toast.LENGTH_LONG).show()
                                    onComplete(
                                        th.gigabeat.wpscloudbridge.sync.SyncCoordinator.LinkLocalOutcome.Error(
                                            outcome.openOutcome.message,
                                            outcome.openOutcome.cause
                                        )
                                    )
                                } else {
                                    val msgRes = if (openAndDeleteLocal) R.string.linked_file_deleted else R.string.linked_file
                                    val accountLabel = th.gigabeat.wpscloudbridge.data.local.db.AccountLabels.resolveFor(account, lastAccounts)
                                    val msg = context.appString(msgRes, file.name, accountLabel)
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    cachedScanDirPath = null
                                    onComplete(outcome)
                                    closeDrawer()
                                }
                            }
                        }
                    }
                }
            }
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            title = DRAWER_WINDOW_TITLE
            windowAnimations = 0
        }

        try {
            windowManager.addView(drawer, params)
            drawerView = drawer
            pillView?.hideForDrawer()
            drawer.requestFocus()
            val active = lastTracked.firstOrNull { it.localKey == activeKey }
                ?: lastTracked.firstOrNull { it.syncStatus == SyncStatus.CONFLICT }
                ?: lastTracked.firstOrNull()
            val scanDir = CacheManager.resolveLocalScanDir(localScanPath)
            val initialLocal = if (cachedScanDirPath == scanDir.absolutePath) cachedLocalUnlinkedFiles else emptyList()
            val initialHasMore = if (cachedScanDirPath == scanDir.absolutePath) cachedLocalHasMore else false
            drawer.render(active, lastTracked, lastLogs, lastAccounts, initialLocal, initialHasMore, currentScanPathDisplay())
            drawer.animateOpen()
            refreshDrawer(rescanLocal = true)
        } catch (_: Exception) {
            drawerView = null
            pillView?.emergeAfterDrawer(delayMs = 0L)
        }
    }

    private fun refreshDrawer(rescanLocal: Boolean = false) {
        val drawer = drawerView ?: return
        val active = lastTracked.firstOrNull { it.localKey == activeKey }
            ?: lastTracked.firstOrNull { it.syncStatus == SyncStatus.CONFLICT }
            ?: lastTracked.firstOrNull()

        val scanDir = CacheManager.resolveLocalScanDir(localScanPath)
        val scanPathDisplay = CacheManager.formatLocalScanPathDisplay(scanDir)
        val includeSubfolders = localScanIncludeSubfolders
        if (!rescanLocal && cachedScanDirPath == scanDir.absolutePath && cachedScanIncludeSubfolders == includeSubfolders) {
            drawer.render(active, lastTracked, lastLogs, lastAccounts, cachedLocalUnlinkedFiles, cachedLocalHasMore, scanPathDisplay)
            return
        }
        scanJob?.cancel()
        scanJob = scope.launch(Dispatchers.IO) {
            val result = CacheManager.scanLocalDocuments(scanDir, includeSubfolders, MAX_LOCAL_RESULTS)
            withContext(Dispatchers.Main) {
                cachedScanDirPath = scanDir.absolutePath
                cachedScanIncludeSubfolders = includeSubfolders
                cachedLocalUnlinkedFiles = result.files
                cachedLocalHasMore = result.hasMore
                if (drawerView === drawer) {
                    val latestActive = lastTracked.firstOrNull { it.localKey == activeKey }
                        ?: lastTracked.firstOrNull { it.syncStatus == SyncStatus.CONFLICT }
                        ?: lastTracked.firstOrNull()
                    drawer.render(
                        latestActive,
                        lastTracked,
                        lastLogs,
                        lastAccounts,
                        result.files,
                        result.hasMore,
                        scanPathDisplay
                    )
                }
            }
        }
    }

    private fun currentScanPathDisplay(): String =
        CacheManager.formatLocalScanPathDisplay(CacheManager.resolveLocalScanDir(localScanPath))

    private fun closeDrawer() {
        mainHandler.post {
            scanJob?.cancel()
            scanJob = null
            val drawer = drawerView ?: return@post
            drawer.animateClose {
                if (drawerView === drawer) {
                    runCatching { windowManager.removeView(drawer) }
                    drawerView = null
                }
                pillView?.emergeAfterDrawer()
                scheduleMinimize()
            }
        }
    }

    private fun closeDrawerInternal() {
        scanJob?.cancel()
        scanJob = null
        drawerView?.let { v ->
            v.cancelAnimations()
            runCatching { windowManager.removeView(v) }
        }
        drawerView = null
    }

    private fun updatePillUi() {
        val pill = pillView ?: return
        val conflictCount = lastTracked.count { it.syncStatus == SyncStatus.CONFLICT }
        val uploadingCount = lastTracked.count { it.syncStatus == SyncStatus.UPLOADING }
        val pendingCount = lastTracked.count { it.syncStatus == SyncStatus.PENDING_UPLOAD }
        val errorCount = lastTracked.count { it.syncStatus == SyncStatus.ERROR }
        val active = lastTracked.firstOrNull { it.localKey == activeKey } ?: lastTracked.firstOrNull()

        val status = when {
            conflictCount > 0 -> SyncStatus.CONFLICT
            uploadingCount > 0 -> SyncStatus.UPLOADING
            errorCount > 0 -> SyncStatus.ERROR
            pendingCount > 0 -> SyncStatus.PENDING_UPLOAD
            else -> SyncStatus.SYNCED
        }
        val previous = lastStatus
        lastStatus = status
        // Keep the compact tab tucked during normal save/upload cycles so it never flashes open;
        // only expand automatically for ERROR or CONFLICT that needs attention.
        val keepTucked = status == SyncStatus.PENDING_UPLOAD ||
            status == SyncStatus.UPLOADING ||
            status == SyncStatus.SYNCED
        val peek = previous != null && previous != status && !keepTucked
        pill.updateState(status, active?.fileName, conflictCount + pendingCount + errorCount, peek)
        if (status != SyncStatus.SYNCED) {
            mainHandler.removeCallbacks(hideIndicatorRunnable)
            pill.setIndicatorVisible(true)
        } else if (previous != null && previous != SyncStatus.SYNCED) {
            mainHandler.removeCallbacks(hideIndicatorRunnable)
            pill.setIndicatorVisible(true)
            mainHandler.postDelayed(hideIndicatorRunnable, SYNCED_DOT_HOLD_MS)
        } else if (previous == null) {
            mainHandler.removeCallbacks(hideIndicatorRunnable)
            pill.setIndicatorVisible(false, animate = false)
        }
        if (keepTucked) {
            mainHandler.removeCallbacks(minimizeRunnable)
            pill.setTucked(true)
        } else if (peek) {
            scheduleMinimize()
        }
    }

    private fun snapToNearestEdgeAndSave() {
        val p = pillParams ?: return
        val v = pillView ?: return
        val dm = context.resources.displayMetrics
        val topBound = (40 * dm.density).toInt()
        val bottomBound = (dm.heightPixels - v.height - (24 * dm.density).toInt()).coerceAtLeast(topBound)
        val centerX = p.x + v.width / 2
        dockedOnRight = centerX >= dm.widthPixels / 2
        p.gravity = Gravity.TOP or (if (dockedOnRight) Gravity.RIGHT else Gravity.LEFT)
        p.x = 0
        p.y = p.y.coerceIn(topBound, bottomBound)
        v.setDockedSide(dockedOnRight)
        v.setDragging(false)
        runCatching { v.move(windowManager, p) }

        val yFraction = ((p.y.toFloat() / dm.heightPixels.coerceAtLeast(1)) * 100f).toInt().coerceIn(10, 90)
        scope.launch(Dispatchers.IO) {
            container.settingsRepository.setPillPosition(yFraction, dockedOnRight)
        }
    }

    private fun scheduleMinimize() {
        mainHandler.removeCallbacks(minimizeRunnable)
        mainHandler.postDelayed(minimizeRunnable, IDLE_MINIMIZE_DELAY_MS)
    }

    fun destroy() {
        hideAll()
        scope.cancel()
    }

    private data class Snapshot(
        val tracked: List<TrackedFileEntity>,
        val logs: List<SyncLogEntity>,
        val accounts: List<AccountEntity>,
        val activeKey: String?,
        val localScanPath: String,
        val localScanIncludeSubfolders: Boolean,
        val floatingPillEnabled: Boolean
    )

    companion object {
        private const val TAG = "WpsOverlay"
        private const val IDLE_MINIMIZE_DELAY_MS = 2500L
        private const val SYNCED_DOT_HOLD_MS = 2000L
        private const val MAX_LOCAL_RESULTS = 50
        const val PILL_WINDOW_TITLE = "WpsCloudSyncTab"
        const val DRAWER_WINDOW_TITLE = "WpsCloudSyncDrawer"
    }
}
