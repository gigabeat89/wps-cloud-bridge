package th.gigabeat.wpscloudbridge.overlay

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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

    private var pillView: FloatingPillView? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var drawerView: SlideOverDrawerView? = null

    private var dark = false
    private var isShowing = false
    private var lastTracked: List<TrackedFileEntity> = emptyList()
    private var lastLogs: List<SyncLogEntity> = emptyList()
    private var lastAccounts: List<AccountEntity> = emptyList()
    private var activeKey: String? = null

    private val minimizeRunnable = Runnable {
        pillView?.setMinimized(true)
    }

    init {
        scope.launch {
            combine(
                container.syncCoordinator.trackedFilesFlow,
                container.syncCoordinator.recentLogsFlow,
                container.database.accountDao().observeAll(),
                container.syncCoordinator.activeTrackedFileKey
            ) { tracked, logs, accounts, currentKey ->
                Snapshot(tracked, logs, accounts, currentKey)
            }.collect { snap ->
                lastTracked = snap.tracked
                lastLogs = snap.logs
                lastAccounts = snap.accounts
                activeKey = snap.activeKey
                updatePillUi()
                if (drawerView != null) {
                    refreshDrawer()
                }
            }
        }
    }

    fun showPill() {
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            if (isShowing && pillView != null) return@post

            val dm = context.resources.displayMetrics
            val screenW = dm.widthPixels
            val screenH = dm.heightPixels
            var yFrac = 45
            var onRight = true
            scope.launch(Dispatchers.IO) {
                val settings = container.settingsRepository.settingsFlow.first()
                yFrac = settings.pillYFraction
                onRight = settings.pillOnRight
                withContext(Dispatchers.Main) {
                    if (isShowing && pillView != null) return@withContext
                    dark = settings.darkTheme ?: ((context.resources.configuration.uiMode and
                        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES)
                    attachPill(screenW, screenH, yFrac, onRight)
                }
            }
        }
    }

    private fun attachPill(screenW: Int, screenH: Int, yFraction: Int, onRight: Boolean) {
        val margin = (12 * context.resources.displayMetrics.density).toInt()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (onRight) screenW - (172 * context.resources.displayMetrics.density).toInt() - margin else margin
            y = (screenH * yFraction / 100f).toInt().coerceIn(margin, screenH - margin * 8)
        }

        val view = FloatingPillView(
            context = context.localized(),
            dark = dark,
            onTap = {
                mainHandler.removeCallbacks(minimizeRunnable)
                pillView?.setMinimized(false)
                openDrawer()
            },
            onDragBy = { dx, dy ->
                mainHandler.removeCallbacks(minimizeRunnable)
                val p = pillParams ?: return@FloatingPillView
                p.x += dx
                p.y += dy
                runCatching { windowManager.updateViewLayout(pillView, p) }
            },
            onDragEnd = {
                snapAndSavePill()
                scheduleMinimize()
            }
        )

        try {
            windowManager.addView(view, params)
            pillView = view
            pillParams = params
            isShowing = true
            updatePillUi()
            scheduleMinimize()
        } catch (_: Exception) {
            isShowing = false
        }
    }

    fun hideAll() {
        mainHandler.post {
            mainHandler.removeCallbacks(minimizeRunnable)
            closeDrawerInternal()
            pillView?.let { v ->
                runCatching { windowManager.removeView(v) }
            }
            pillView = null
            pillParams = null
            isShowing = false
        }
    }

    private fun openDrawer() {
        if (drawerView != null || !Settings.canDrawOverlays(context)) return

        val drawer = SlideOverDrawerView(
            context = context.localized(),
            dark = dark,
            onClose = { closeDrawer() },
            onOpenApp = {
                val intent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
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
            onLinkLocalFile = { file, account ->
                scope.launch(Dispatchers.IO) {
                    val outcome = container.syncCoordinator.linkLocalFileToCloud(file, account.id)
                    withContext(Dispatchers.Main) {
                        val msg = if (outcome is th.gigabeat.wpscloudbridge.sync.SyncCoordinator.OpenOutcome.Error) {
                            outcome.message
                        } else {
                            context.appString(R.string.linked_file, file.name, account.provider.displayName)
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        closeDrawer()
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
        )

        try {
            windowManager.addView(drawer, params)
            drawerView = drawer
            drawer.requestFocus()
            refreshDrawer()
        } catch (_: Exception) {
            drawerView = null
        }
    }

    private fun refreshDrawer() {
        val drawer = drawerView ?: return
        val active = lastTracked.firstOrNull { it.localKey == activeKey }
            ?: lastTracked.firstOrNull { it.syncStatus == SyncStatus.CONFLICT }
            ?: lastTracked.firstOrNull()

        scope.launch(Dispatchers.IO) {
            val unlinked = scanRecentLocalDocs()
            withContext(Dispatchers.Main) {
                if (drawerView === drawer) {
                    drawer.render(active, lastTracked, lastLogs, lastAccounts, unlinked)
                }
            }
        }
    }

    private fun scanRecentLocalDocs(): List<File> {
        val dir = CacheManager.pcEngineDocumentsDir()
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val cachePath = CacheManager.defaultCacheRootDir().absolutePath
        return dir.walkTopDown()
            .maxDepth(3)
            .filter { file ->
                file.isFile &&
                    !file.absolutePath.startsWith(cachePath) &&
                    !file.name.startsWith(".") &&
                    file.extension.lowercase() in CloudItem.SUPPORTED_OFFICE_EXTENSIONS
            }
            .sortedByDescending { it.lastModified() }
            .take(10)
            .toList()
    }

    private fun closeDrawer() {
        mainHandler.post {
            closeDrawerInternal()
            scheduleMinimize()
        }
    }

    private fun closeDrawerInternal() {
        drawerView?.let { v ->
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
        pill.updateState(status, active?.fileName, conflictCount + pendingCount + errorCount)
    }

    private fun snapAndSavePill() {
        val p = pillParams ?: return
        val v = pillView ?: return
        val dm = context.resources.displayMetrics
        val margin = (12 * dm.density).toInt()
        val onRight = (p.x + v.width / 2) >= dm.widthPixels / 2
        p.x = if (onRight) (dm.widthPixels - v.width - margin).coerceAtLeast(margin) else margin
        p.y = p.y.coerceIn(margin * 2, (dm.heightPixels - v.height - margin * 2).coerceAtLeast(margin * 2))
        runCatching { windowManager.updateViewLayout(v, p) }

        val yFraction = ((p.y.toFloat() / dm.heightPixels.coerceAtLeast(1)) * 100f).toInt().coerceIn(10, 90)
        scope.launch(Dispatchers.IO) {
            container.settingsRepository.setPillPosition(yFraction, onRight)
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
        val activeKey: String?
    )

    companion object {
        private const val IDLE_MINIMIZE_DELAY_MS = 4000L
    }
}
