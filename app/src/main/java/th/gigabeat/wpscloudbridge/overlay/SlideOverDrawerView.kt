package th.gigabeat.wpscloudbridge.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.text.TextUtils
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.AccountLabels
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.ConflictResolutionChoice
import th.gigabeat.wpscloudbridge.sync.CacheManager
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator.LinkDuplicateResolution
import th.gigabeat.wpscloudbridge.sync.SyncCoordinator.LinkLocalOutcome
import th.gigabeat.wpscloudbridge.util.DefaultOpenBehavior
import th.gigabeat.wpscloudbridge.util.FileUtils
import th.gigabeat.wpscloudbridge.util.QuickPreviewHelper
import th.gigabeat.wpscloudbridge.util.SourcePathFormatter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Right-hand Slide-Over Drawer rendered inside WindowManager over WPS Office PC.
 * Provides active file Force Sync, 3-option Conflict resolution, quick Cloud file switcher,
 * "เชื่อมไฟล์ในเครื่องกับคลาวด์" scanner for /sdcard/PCEngine/Documents/, and recent 5 Sync Logs.
 */
@SuppressLint("ViewConstructor")
class SlideOverDrawerView(
    context: Context,
    dark: Boolean,
    private val dockOnRight: Boolean = true,
    private val onClose: () -> Unit,
    private val onOpenApp: () -> Unit,
    private val onOpenLocalStorageSettings: () -> Unit = {},
    private val onForceSync: (TrackedFileEntity) -> Unit,
    private val onResolveConflict: (TrackedFileEntity, ConflictResolutionChoice) -> Unit,
    private val onOpenTrackedFile: (TrackedFileEntity) -> Unit,
    private val onListFolders: (AccountEntity, String?, (Result<List<CloudItem>>) -> Unit) -> Unit,
    private val onRescanLocal: () -> Unit = {},
    private val onLinkLocalFile: (File, AccountEntity, String?, String, Boolean, LinkDuplicateResolution, (LinkLocalOutcome) -> Unit) -> Unit
) : FrameLayout(context) {

    private val palette = OverlayStyle(dark)
    private val drawerPrefs = context.applicationContext.getSharedPreferences("overlay_drawer_prefs", Context.MODE_PRIVATE)
    private val panelWidth = dp(410).coerceAtMost(resources.displayMetrics.widthPixels)
    private val scrim: View
    private val panel: LinearLayout
    private val contentContainer: LinearLayout
    private var conflictExpanded = drawerPrefs.getBoolean(PREF_CONFLICT_EXPANDED, true)
    private var linkLocalExpanded = drawerPrefs.getBoolean(PREF_LINK_LOCAL_EXPANDED, false)
    private var recentExpanded = drawerPrefs.getBoolean(PREF_RECENT_EXPANDED, true)
    private var localVisibleLimit = PAGE_SIZE
    private var localScrollY = 0
    private var pendingScrollMoreLocal = false
    private var recentVisibleLimit = PAGE_SIZE
    private var recentScrollY = 0
    private var pendingScrollMoreRecent = false
    private var syncHistoryExpanded = drawerPrefs.getBoolean(PREF_SYNC_HISTORY_EXPANDED, false)
    private var latestLocalUnlinkedFiles: List<File> = emptyList()
    private var latestLocalHasMore: Boolean = false
    private var latestScanPathDisplay: String = "PCEngine/Documents/"
    private var latestAccounts: List<AccountEntity> = emptyList()
    private var latestAccountLabels: Map<String, String> = emptyMap()
    private var linkModalOverlay: FrameLayout? = null
    private var duplicateModalOverlay: FrameLayout? = null
    private var pathTooltipView: TextView? = null
    private var pendingTooltipHideRunnable: Runnable? = null
    private var lastRenderedKey: RenderKey? = null
    private var openProgress = 0f
    private var isClosing = false
    private var slideAnimator: ValueAnimator? = null
    private var pendingPreDrawListener: ViewTreeObserver.OnPreDrawListener? = null
    private var pendingOpenRunnable: Runnable? = null
    private val openInterpolator = PathInterpolator(0.22f, 0f, 0.12f, 1f)
    private val closeInterpolator = PathInterpolator(0.32f, 0f, 0.25f, 1f)

    init {
        isFocusableInTouchMode = true

        scrim = View(context).apply {
            setBackgroundColor(Color.parseColor("#550F172A"))
            alpha = 0f
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            setOnClickListener { onClose() }
        }
        addView(scrim)

        panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val panelGravity = if (dockOnRight) Gravity.RIGHT else Gravity.LEFT
            layoutParams = LayoutParams(panelWidth, LayoutParams.MATCH_PARENT, panelGravity)
            background = GradientDrawable().apply {
                setColor(palette.canvas)
                val r = dp(20).toFloat()
                cornerRadii = if (dockOnRight) {
                    floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
                } else {
                    floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
                }
            }
            elevation = dp(16).toFloat()
            isClickable = true
            setPadding(dp(16), dp(20), dp(16), dp(16))
        }
        panel.translationX = hiddenTranslationX()

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val padLeft = dp(16) + if (dockOnRight) 0 else bars.left
            val padRight = dp(16) + if (dockOnRight) bars.right else 0
            panel.setPadding(padLeft, dp(20) + bars.top, padRight, dp(16) + bars.bottom)
            insets
        }

        // Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val title = TextView(context).apply {
            setText(th.gigabeat.wpscloudbridge.R.string.app_name)
            val mark = androidx.core.content.ContextCompat.getDrawable(context, th.gigabeat.wpscloudbridge.R.drawable.ic_bridge_mark)
            mark?.setBounds(0, 0, dp(34), dp(34))
            setCompoundDrawables(mark, null, null, null)
            compoundDrawablePadding = dp(10)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.text)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = styledChipButton(context.getString(R.string.close)) { onClose() }
        header.addView(title)
        header.addView(closeBtn)
        panel.addView(header)

        // Scrollable body
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        contentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        scroll.addView(contentContainer)
        panel.addView(scroll)

        // Footer button to open full Companion App
        val openAppBtn = primaryButton(context.getString(R.string.open_all_files)) {
            onOpenApp()
        }
        (openAppBtn.layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(12)
        panel.addView(openAppBtn)

        addView(panel)
    }

    private fun hiddenTranslationX(): Float {
        val w = (if (panel.width > 0) panel.width else panelWidth).toFloat()
        return if (dockOnRight) w else -w
    }

    private fun applyOpenProgress(progress: Float) {
        openProgress = progress.coerceIn(0f, 1f)
        scrim.alpha = openProgress
        panel.translationX = hiddenTranslationX() * (1f - openProgress)
    }

    fun animateOpen() {
        isClosing = false
        cancelPendingOpen()
        slideAnimator?.cancel()
        slideAnimator = null
        applyOpenProgress(0f)
        if (!ValueAnimator.areAnimatorsEnabled()) {
            applyOpenProgress(1f)
            return
        }
        val startRunnable = Runnable {
            pendingOpenRunnable = null
            if (!isAttachedToWindow || isClosing) return@Runnable
            startSlideAnimator(from = openProgress, to = 1f, durationMs = 380L, opening = true)
        }
        pendingOpenRunnable = startRunnable
        val preDrawListener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (viewTreeObserver.isAlive) {
                    viewTreeObserver.removeOnPreDrawListener(this)
                }
                if (pendingPreDrawListener === this) {
                    pendingPreDrawListener = null
                    applyOpenProgress(0f)
                    postOnAnimation(startRunnable)
                }
                return true
            }
        }
        pendingPreDrawListener = preDrawListener
        viewTreeObserver.addOnPreDrawListener(preDrawListener)
    }

    fun animateClose(onFinished: () -> Unit) {
        if (isClosing) return
        isClosing = true
        hidePathTooltip(immediate = true)
        cancelPendingOpen()
        slideAnimator?.cancel()
        slideAnimator = null
        if (!isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled() || openProgress <= 0.001f) {
            applyOpenProgress(0f)
            onFinished()
            return
        }
        val durationMs = (openProgress * 300L).toLong().coerceAtLeast(140L)
        startSlideAnimator(from = openProgress, to = 0f, durationMs = durationMs, opening = false, onFinished = onFinished)
    }

    fun cancelAnimations() {
        hidePathTooltip(immediate = true)
        cancelPendingOpen()
        slideAnimator?.cancel()
        slideAnimator = null
        panel.setLayerType(LAYER_TYPE_NONE, null)
    }

    private fun cancelPendingOpen() {
        pendingPreDrawListener?.let { listener ->
            if (viewTreeObserver.isAlive) {
                viewTreeObserver.removeOnPreDrawListener(listener)
            }
        }
        pendingPreDrawListener = null
        pendingOpenRunnable?.let { removeCallbacks(it) }
        pendingOpenRunnable = null
    }

    private fun startSlideAnimator(
        from: Float,
        to: Float,
        durationMs: Long,
        opening: Boolean,
        onFinished: (() -> Unit)? = null
    ) {
        panel.setLayerType(LAYER_TYPE_HARDWARE, null)
        var cancelled = false
        slideAnimator = ValueAnimator.ofFloat(from, to).apply {
            duration = durationMs
            interpolator = if (opening) openInterpolator else closeInterpolator
            addUpdateListener { applyOpenProgress(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (slideAnimator === animation) {
                        slideAnimator = null
                    }
                    panel.setLayerType(LAYER_TYPE_NONE, null)
                    if (!cancelled) {
                        onFinished?.invoke()
                    }
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        cancelAnimations()
        super.onDetachedFromWindow()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && pathTooltipView != null) {
            hidePathTooltip()
        }
        return super.onInterceptTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
            when {
                duplicateModalOverlay != null -> dismissDuplicateDialog()
                linkModalOverlay != null -> dismissLinkDialog()
                else -> onClose()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private data class RenderKey(
        val activeFile: TrackedFileEntity?,
        val recentFiles: List<TrackedFileEntity>,
        val recentLogs: List<SyncLogEntity>,
        val accounts: List<AccountEntity>,
        val visibleLocalFiles: List<File>,
        val localUnlinkedCount: Int,
        val localHasMore: Boolean,
        val localScanPathDisplay: String,
        val conflictExpanded: Boolean,
        val linkLocalExpanded: Boolean,
        val localVisibleLimit: Int,
        val recentExpanded: Boolean,
        val recentVisibleLimit: Int,
        val syncHistoryExpanded: Boolean
    )

    fun render(
        activeFile: TrackedFileEntity?,
        recentFiles: List<TrackedFileEntity>,
        recentLogs: List<SyncLogEntity>,
        accounts: List<AccountEntity>,
        localUnlinkedFiles: List<File>,
        localHasMore: Boolean = latestLocalHasMore,
        localScanPathDisplay: String = latestScanPathDisplay
    ) {
        latestLocalUnlinkedFiles = localUnlinkedFiles
        latestLocalHasMore = localHasMore
        latestScanPathDisplay = localScanPathDisplay
        latestAccounts = accounts
        latestAccountLabels = AccountLabels.resolveAll(accounts)
        val sortedRecentFiles = recentFiles
            .filter { item ->
                item.isActiveSyncState ||
                    QuickPreviewHelper.defaultOpenBehavior(item.fileName, item.mimeType) == DefaultOpenBehavior.WPS_PC
            }
            .sortedWith(TrackedFileEntity.RECENT_ACTIVITY_COMPARATOR)
        val visibleLocalFiles = if (linkLocalExpanded) latestLocalUnlinkedFiles else emptyList()
        val key = RenderKey(
            activeFile,
            recentFiles,
            recentLogs,
            accounts,
            visibleLocalFiles,
            latestLocalUnlinkedFiles.size,
            localHasMore,
            localScanPathDisplay,
            conflictExpanded,
            linkLocalExpanded,
            localVisibleLimit,
            recentExpanded,
            recentVisibleLimit,
            syncHistoryExpanded
        )
        if (key == lastRenderedKey) return
        lastRenderedKey = key
        contentContainer.removeAllViews()

        fun toggleSection(mutate: () -> Unit) {
            hidePathTooltip(immediate = true)
            mutate()
            render(activeFile, recentFiles, recentLogs, accounts, latestLocalUnlinkedFiles, latestLocalHasMore, latestScanPathDisplay)
        }

        // Show conflict resolution card only when at least one tracked file has a conflict
        val conflicts = recentFiles.filter { it.syncStatus == SyncStatus.CONFLICT }
        if (conflicts.isNotEmpty()) {
            collapsibleSectionHeader(
                text = context.getString(SyncStatus.CONFLICT.labelRes),
                expanded = conflictExpanded
            ) {
                toggleSection {
                    conflictExpanded = !conflictExpanded
                    drawerPrefs.edit().putBoolean(PREF_CONFLICT_EXPANDED, conflictExpanded).apply()
                }
            }
            if (conflictExpanded) {
                conflicts.forEach { conflictFile ->
                    val card = cardLayout()
                    card.addView(textLine(conflictFile.fileName, 14f, true, palette.text))
                    val conflictPath = formatRecentCloudPath(conflictFile)
                    card.addView(textLine(conflictPath, 10.5f, false, palette.secondary))
                    card.addView(
                        textLine(
                            "${accountLabelFor(conflictFile.accountId, conflictFile.provider)} • ${context.getString(conflictFile.syncStatus.labelRes)}",
                            12f,
                            false,
                            palette.color(conflictFile.syncStatus)
                        )
                    )
                    card.addView(textLine(context.getString(R.string.remote_changed), 12f, true, palette.warning).apply {
                        setPadding(0, dp(10), 0, dp(6))
                    })
                    card.addView(primaryButton(context.getString(R.string.keep_both)) {
                        onResolveConflict(conflictFile, ConflictResolutionChoice.SAFE_COPY)
                    })
                    card.addView(secondaryRowButton(context.getString(R.string.overwrite_remote)) {
                        onResolveConflict(conflictFile, ConflictResolutionChoice.OVERWRITE_CLOUD)
                    })
                    card.addView(secondaryRowButton(context.getString(R.string.discard_local)) {
                        onResolveConflict(conflictFile, ConflictResolutionChoice.DOWNLOAD_REMOTE)
                    })
                    contentContainer.addView(card)
                }
            }
        }

        // Quick switch recent files (starts at 5, expandable by +5 with More)
        collapsibleSectionHeader(
            text = context.getString(R.string.recent),
            expanded = recentExpanded
        ) {
            toggleSection {
                recentExpanded = !recentExpanded
                drawerPrefs.edit().putBoolean(PREF_RECENT_EXPANDED, recentExpanded).apply()
            }
        }
        if (recentExpanded) {
            val recentCard = cardLayout()
            if (sortedRecentFiles.isEmpty()) {
                recentCard.addView(textLine(context.getString(R.string.no_recent), 12f, false, palette.secondary))
            } else {
                val visibleRecentFiles = sortedRecentFiles.take(recentVisibleLimit)
                val hasMoreRecent = sortedRecentFiles.size > visibleRecentFiles.size
                val isScrollableRecent = visibleRecentFiles.size > PAGE_SIZE
                val recentList = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                }

                visibleRecentFiles.forEachIndexed { index, item ->
                    val isLastItem = index == visibleRecentFiles.lastIndex && !hasMoreRecent
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                        background = rippleRounded(
                            if (item.syncStatus == SyncStatus.CONFLICT) palette.warningTint else palette.surface,
                            dp(13).toFloat()
                        )
                        makeInteractive(this)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = if (isLastItem) 0 else dp(6) }
                        setOnClickListener {
                            onClose()
                            onOpenTrackedFile(item)
                        }
                    }
                    row.addView(textLine(item.fileName, 13f, true, palette.text))
                    val fullPath = formatRecentCloudPath(item)
                    val pathView = textLine(fullPath, 10.5f, false, palette.secondary).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dp(2), 0, dp(2))
                    }
                    row.addView(pathView)
                    row.setOnHoverListener { anchor, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_HOVER_ENTER -> {
                                if (isEllipsized(pathView)) {
                                    showPathTooltip(anchor, fullPath)
                                }
                            }
                            MotionEvent.ACTION_HOVER_EXIT -> hidePathTooltip()
                        }
                        false
                    }
                    row.setOnLongClickListener { anchor ->
                        if (isEllipsized(pathView)) {
                            showPathTooltip(anchor, fullPath, autoHideMs = 3500L)
                            true
                        } else {
                            false
                        }
                    }
                    row.addView(
                        textLine(
                            "${item.provider.displayName} • ${context.getString(item.syncStatus.labelRes)}${if (item.isPinned) " • ${context.getString(R.string.offline)}" else ""}",
                            11f,
                            false,
                            palette.color(item.syncStatus)
                        )
                    )
                    recentList.addView(row)
                }

                if (hasMoreRecent) {
                    recentList.addView(
                        buildLoadMoreButton(context.getString(R.string.show_more)) {
                            hidePathTooltip(immediate = true)
                            recentVisibleLimit += PAGE_SIZE
                            pendingScrollMoreRecent = true
                            render(activeFile, recentFiles, recentLogs, accounts, latestLocalUnlinkedFiles, latestLocalHasMore, latestScanPathDisplay)
                        }
                    )
                }

                if (isScrollableRecent) {
                    val savedScrollY = recentScrollY
                    val shouldNudge = pendingScrollMoreRecent
                    pendingScrollMoreRecent = false
                    val recentScroll = buildNestedScrollBox(
                        savedScrollY = savedScrollY,
                        shouldNudge = shouldNudge,
                        onScrollYChanged = { recentScrollY = it },
                        content = recentList
                    )
                    recentCard.addView(recentScroll)
                } else {
                    recentScrollY = 0
                    pendingScrollMoreRecent = false
                    recentCard.addView(recentList)
                }
            }
            contentContainer.addView(recentCard)
        }

        // Link local file section
        val localBadge = if (!linkLocalExpanded && latestLocalUnlinkedFiles.isNotEmpty()) {
            if (localHasMore) "${latestLocalUnlinkedFiles.size}+" else latestLocalUnlinkedFiles.size.toString()
        } else null
        collapsibleSectionHeader(
            text = context.getString(R.string.link_local),
            expanded = linkLocalExpanded,
            badgeText = localBadge
        ) {
            toggleSection {
                linkLocalExpanded = !linkLocalExpanded
                drawerPrefs.edit().putBoolean(PREF_LINK_LOCAL_EXPANDED, linkLocalExpanded).apply()
            }
        }
        if (linkLocalExpanded) {
            val linkCard = cardLayout()
            val folderBar = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), 0, 0, dp(6))
            }
            folderBar.addView(
                textLine(localScanPathDisplay, 11f, false, palette.secondary).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            folderBar.addView(
                TextView(context).apply {
                    text = "↻"
                    contentDescription = context.getString(R.string.refresh)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(palette.blue)
                    gravity = Gravity.CENTER
                    minWidth = dp(34)
                    minHeight = dp(34)
                    background = rippleRounded(Color.TRANSPARENT, dp(17).toFloat())
                    makeInteractive(this)
                    setOnClickListener {
                        localVisibleLimit = PAGE_SIZE
                        localScrollY = 0
                        pendingScrollMoreLocal = false
                        onRescanLocal()
                    }
                }
            )
            linkCard.addView(folderBar)

            if (accounts.isEmpty()) {
                linkCard.addView(textLine(context.getString(R.string.connect_first), 12f, false, palette.error))
            } else if (localUnlinkedFiles.isEmpty()) {
                linkCard.addView(textLine(context.getString(R.string.no_local_files, localScanPathDisplay), 12f, false, palette.secondary))
            } else {
                val cappedLocalFiles = localUnlinkedFiles.take(MAX_LOCAL_VISIBLE)
                val visibleLocal = cappedLocalFiles.take(localVisibleLimit)
                val canLoadMoreLocal = cappedLocalFiles.size > visibleLocal.size
                val showOpenInSettings = !canLoadMoreLocal &&
                    (localHasMore || localUnlinkedFiles.size > MAX_LOCAL_VISIBLE)
                val isScrollableLocal = visibleLocal.size > PAGE_SIZE
                val localList = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                }
                val scanPrefix = localScanPathDisplay.trimEnd('/')

                visibleLocal.forEachIndexed { index, file ->
                    val isLastItem = index == visibleLocal.lastIndex && !canLoadMoreLocal && !showOpenInSettings
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                        background = rippleRounded(palette.surface, dp(12).toFloat())
                        makeInteractive(this)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = if (isLastItem) 0 else dp(6) }
                        setOnClickListener { openLinkOrShowOpenError(file, accounts) }
                    }
                    val info = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                            rightMargin = dp(8)
                        }
                    }
                    info.addView(textLine(file.name, 12.5f, true, palette.text).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    val parentDir = file.parentFile
                    val fullFolderPath = if (parentDir != null) {
                        CacheManager.formatLocalScanPathDisplay(parentDir)
                    } else {
                        localScanPathDisplay
                    }
                    val displaySubPath = when {
                        fullFolderPath == localScanPathDisplay -> localScanPathDisplay
                        scanPrefix.isNotEmpty() && fullFolderPath.startsWith("$scanPrefix/") ->
                            fullFolderPath.removePrefix("$scanPrefix/")
                        else -> fullFolderPath
                    }
                    val subPathView = textLine(displaySubPath, 10.5f, false, palette.secondary).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dp(2), 0, dp(2))
                    }
                    info.addView(subPathView)
                    info.addView(textLine(FileUtils.formatBytes(file.length()), 11f, false, palette.secondary))
                    row.addView(info)

                    row.setOnHoverListener { anchor, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_HOVER_ENTER -> {
                                if (isEllipsized(subPathView)) {
                                    showPathTooltip(anchor, fullFolderPath)
                                }
                            }
                            MotionEvent.ACTION_HOVER_EXIT -> hidePathTooltip()
                        }
                        false
                    }
                    row.setOnLongClickListener { anchor ->
                        if (isEllipsized(subPathView)) {
                            showPathTooltip(anchor, fullFolderPath, autoHideMs = 3500L)
                            true
                        } else {
                            false
                        }
                    }

                    val linkPill = TextView(context).apply {
                        text = context.getString(R.string.link)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(palette.blue)
                        gravity = Gravity.CENTER
                        minHeight = dp(40)
                        minWidth = dp(64)
                        setPadding(dp(16), dp(8), dp(16), dp(8))
                        background = rippleRounded(palette.tint, dp(24).toFloat())
                        isClickable = false
                        isFocusable = false
                        isDuplicateParentStateEnabled = true
                    }
                    row.addView(linkPill)
                    localList.addView(row)
                }

                if (canLoadMoreLocal) {
                    localList.addView(
                        buildLoadMoreButton(context.getString(R.string.show_more)) {
                            hidePathTooltip(immediate = true)
                            localVisibleLimit = (localVisibleLimit + PAGE_SIZE).coerceAtMost(MAX_LOCAL_VISIBLE)
                            pendingScrollMoreLocal = true
                            render(activeFile, recentFiles, recentLogs, accounts, latestLocalUnlinkedFiles, latestLocalHasMore, latestScanPathDisplay)
                        }
                    )
                } else if (showOpenInSettings) {
                    localList.addView(
                        buildLoadMoreButton(context.getString(R.string.open_in_settings)) {
                            hidePathTooltip(immediate = true)
                            onOpenLocalStorageSettings()
                        }
                    )
                }

                if (isScrollableLocal) {
                    val savedScrollY = localScrollY
                    val shouldNudge = pendingScrollMoreLocal
                    pendingScrollMoreLocal = false
                    val localScroll = buildNestedScrollBox(
                        savedScrollY = savedScrollY,
                        shouldNudge = shouldNudge,
                        onScrollYChanged = { localScrollY = it },
                        content = localList
                    )
                    linkCard.addView(localScroll)
                } else {
                    localScrollY = 0
                    pendingScrollMoreLocal = false
                    linkCard.addView(localList)
                }
            }
            contentContainer.addView(linkCard)
        }

        // Sync history (box height matches Recently opened at max 5 files)
        collapsibleSectionHeader(
            text = context.getString(R.string.sync_history),
            expanded = syncHistoryExpanded
        ) {
            toggleSection {
                syncHistoryExpanded = !syncHistoryExpanded
                drawerPrefs.edit().putBoolean(PREF_SYNC_HISTORY_EXPANDED, syncHistoryExpanded).apply()
            }
        }
        if (syncHistoryExpanded) {
            val logCard = cardLayout()
            val logScroll = NestedFriendlyScrollView(context).apply {
                isVerticalScrollBarEnabled = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(400)
                )
            }
            val logList = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            }
            if (recentLogs.isEmpty()) {
                logList.addView(textLine(context.getString(R.string.no_activity), 12f, false, palette.secondary))
            } else {
                val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
                recentLogs.take(50).forEach { log ->
                    logList.addView(
                        textLine(
                            "[${fmt.format(Date(log.timestamp))}] ${log.fileName}: ${log.message}",
                            11f,
                            false,
                            if (log.success) palette.secondary else palette.error
                        ).apply { setPadding(0, dp(3), 0, dp(3)) }
                    )
                }
            }
            logScroll.addView(logList)
            logCard.addView(logScroll)
            contentContainer.addView(logCard)
        }
    }

    private fun buildLoadMoreButton(label: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.blue)
            gravity = Gravity.CENTER
            minHeight = dp(38)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rippleRounded(palette.tint, dp(12).toFloat())
            makeInteractive(this)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
            setOnClickListener { onClick() }
        }

    private class NestedFriendlyScrollView(context: Context) : ScrollView(context) {
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                    parent?.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    parent?.requestDisallowInterceptTouchEvent(false)
            }
            return super.dispatchTouchEvent(ev)
        }
    }

    private fun buildNestedScrollBox(
        savedScrollY: Int,
        shouldNudge: Boolean,
        onScrollYChanged: (Int) -> Unit,
        content: View
    ): ScrollView {
        val scroll = NestedFriendlyScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(400)
            )
            setOnScrollChangeListener { _, _, scrollY, _, _ ->
                onScrollYChanged(scrollY)
            }
        }
        scroll.addView(content)
        scroll.post {
            if (shouldNudge) {
                scroll.scrollTo(0, savedScrollY)
                scroll.smoothScrollBy(0, dp(72))
            } else if (savedScrollY > 0) {
                scroll.scrollTo(0, savedScrollY)
            }
        }
        return scroll
    }

    private fun accountLabelFor(accountId: String, provider: CloudProviderType): String =
        latestAccountLabels[accountId] ?: provider.displayName

    private fun formatRecentCloudPath(item: TrackedFileEntity): String {
        val providerRoot = accountLabelFor(item.accountId, item.provider)
        val folderSegments = SourcePathFormatter
            .normalizeFolderPath(item.remotePathDisplay, item.fileName)
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return if (folderSegments.isEmpty()) {
            providerRoot
        } else {
            "$providerRoot/${folderSegments.joinToString("/")}"
        }
    }

    private fun isEllipsized(tv: TextView): Boolean {
        val layout = tv.layout ?: return false
        val lines = layout.lineCount
        return lines > 0 && layout.getEllipsisCount(lines - 1) > 0
    }

    private fun showPathTooltip(anchor: View, fullPath: String, autoHideMs: Long? = null) {
        hidePathTooltip(immediate = true)
        val maxTooltipWidth = (panelWidth - dp(32)).coerceAtLeast(dp(200))
        val tooltip = TextView(context).apply {
            text = fullPath
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(palette.canvas)
            background = GradientDrawable().apply {
                setColor(palette.text)
                cornerRadius = dp(10).toFloat()
            }
            elevation = dp(56).toFloat()
            setPadding(dp(12), dp(8), dp(12), dp(8))
            maxWidth = maxTooltipWidth
            alpha = 0f
            scaleX = 0.96f
            scaleY = 0.96f
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT)
        }
        addView(tooltip)
        pathTooltipView = tooltip

        tooltip.measure(
            MeasureSpec.makeMeasureSpec(maxTooltipWidth, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(height.coerceAtLeast(dp(200)), MeasureSpec.AT_MOST)
        )
        val anchorLoc = IntArray(2)
        val rootLoc = IntArray(2)
        anchor.getLocationInWindow(anchorLoc)
        getLocationInWindow(rootLoc)
        val relX = anchorLoc[0] - rootLoc[0]
        val relY = anchorLoc[1] - rootLoc[1]

        val tipW = tooltip.measuredWidth
        val tipH = tooltip.measuredHeight
        val margin = dp(12)
        val maxLeft = (width - tipW - margin).coerceAtLeast(margin)
        val targetX = relX.coerceIn(margin, maxLeft)
        val aboveY = relY - tipH - dp(6)
        val targetY = if (aboveY >= margin) {
            aboveY
        } else {
            (relY + anchor.height + dp(6)).coerceAtMost((height - tipH - margin).coerceAtLeast(margin))
        }
        tooltip.translationX = targetX.toFloat()
        tooltip.translationY = targetY.toFloat()

        tooltip.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(130L)
            .setInterpolator(openInterpolator)
            .start()

        if (autoHideMs != null) {
            val hideTask = Runnable { hidePathTooltip() }
            pendingTooltipHideRunnable = hideTask
            postDelayed(hideTask, autoHideMs)
        }
    }

    private fun hidePathTooltip(immediate: Boolean = false) {
        pendingTooltipHideRunnable?.let { removeCallbacks(it) }
        pendingTooltipHideRunnable = null
        val tooltip = pathTooltipView ?: return
        pathTooltipView = null
        if (immediate) {
            tooltip.animate().cancel()
            removeView(tooltip)
            return
        }
        tooltip.animate()
            .alpha(0f)
            .setDuration(100L)
            .setInterpolator(closeInterpolator)
            .withEndAction { removeView(tooltip) }
            .start()
    }

    private fun updateModalFocusLock() {
        val hasModal = linkModalOverlay != null || duplicateModalOverlay != null
        panel.descendantFocusability = if (hasModal) {
            ViewGroup.FOCUS_BLOCK_DESCENDANTS
        } else {
            ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        panel.importantForAccessibility = if (hasModal) {
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        } else {
            View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
        val topModal = duplicateModalOverlay ?: linkModalOverlay
        if (topModal != null) {
            topModal.requestFocus()
        } else {
            requestFocus()
        }
    }

    private fun animateModalOpen(backdrop: FrameLayout, card: View) {
        backdrop.alpha = 0f
        card.alpha = 0f
        card.scaleX = 0.94f
        card.scaleY = 0.94f
        card.translationY = dp(10).toFloat()

        backdrop.animate()
            .alpha(1f)
            .setDuration(200L)
            .setInterpolator(openInterpolator)
            .start()

        card.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(220L)
            .setInterpolator(openInterpolator)
            .withLayer()
            .start()
    }

    private fun animateModalClose(overlay: FrameLayout, immediate: Boolean = false) {
        overlay.setOnClickListener(null)
        if (immediate) {
            overlay.animate().cancel()
            overlay.getChildAt(0)?.animate()?.cancel()
            removeView(overlay)
            return
        }
        val card = overlay.getChildAt(0)
        card?.animate()
            ?.alpha(0f)
            ?.scaleX(0.96f)
            ?.scaleY(0.96f)
            ?.translationY(dp(6).toFloat())
            ?.setDuration(150L)
            ?.setInterpolator(closeInterpolator)
            ?.withLayer()
            ?.start()

        overlay.animate()
            .alpha(0f)
            .setDuration(160L)
            .setInterpolator(closeInterpolator)
            .withEndAction {
                removeView(overlay)
            }
            .start()
    }

    private fun dismissDuplicateDialog(immediate: Boolean = false) {
        val overlay = duplicateModalOverlay ?: return
        duplicateModalOverlay = null
        animateModalClose(overlay, immediate)
        updateModalFocusLock()
    }

    private fun dismissLinkDialog(immediate: Boolean = false) {
        dismissDuplicateDialog(immediate)
        val overlay = linkModalOverlay ?: return
        linkModalOverlay = null
        animateModalClose(overlay, immediate)
        updateModalFocusLock()
    }

    private fun showDuplicateConfirmDialog(
        fileName: String,
        suggestedUniqueName: String,
        onOverwrite: () -> Unit,
        onKeepBoth: () -> Unit
    ) {
        dismissDuplicateDialog(immediate = true)

        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(Color.parseColor("#8C0F172A"))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            elevation = dp(48).toFloat()
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { dismissDuplicateDialog() }
        }

        val modalWidth = dp(350).coerceAtMost((resources.displayMetrics.widthPixels - dp(40)).coerceAtLeast(dp(250)))
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.canvas)
                cornerRadius = dp(20).toFloat()
            }
            elevation = dp(16).toFloat()
            isClickable = true
            setPadding(dp(20), dp(18), dp(20), dp(18))
            layoutParams = LayoutParams(modalWidth, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }

        card.addView(
            textLine(context.getString(R.string.link_duplicate_title), 15.5f, true, palette.text)
        )
        card.addView(
            textLine(
                context.getString(R.string.link_duplicate_message, fileName, suggestedUniqueName),
                12f,
                false,
                palette.secondary
            ).apply {
                setPadding(0, dp(8), 0, dp(14))
            }
        )

        card.addView(
            primaryButton(context.getString(R.string.link_duplicate_overwrite)) {
                dismissDuplicateDialog()
                onOverwrite()
            }.apply {
                background = rippleRounded(Color.parseColor("#DC2626"), dp(24).toFloat(), Color.parseColor("#44FFFFFF"))
            }
        )
        card.addView(
            secondaryRowButton(context.getString(R.string.link_duplicate_keep_both, suggestedUniqueName)) {
                dismissDuplicateDialog()
                onKeepBoth()
            }
        )
        card.addView(
            styledChipButton(context.getString(R.string.link_duplicate_cancel)) {
                dismissDuplicateDialog()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
        )

        backdrop.addView(card)
        addView(backdrop)
        duplicateModalOverlay = backdrop
        updateModalFocusLock()
        animateModalOpen(backdrop, card)
    }

    private fun openLinkOrShowOpenError(file: File, accounts: List<AccountEntity>) {
        if (accounts.isEmpty()) return
        if (!file.exists() || !file.isFile) {
            android.widget.Toast.makeText(context, R.string.transfer_missing_file, android.widget.Toast.LENGTH_SHORT).show()
            onRescanLocal()
            return
        }
        if (CacheManager.isLocalFileOpenInWps(file)) {
            dismissLinkDialog(immediate = true)
            showFileOpenInWpsDialog(fileName = file.name)
        } else {
            showLinkDestinationDialog(file, accounts)
        }
    }

    private fun showFileOpenInWpsDialog(fileName: String) {
        dismissDuplicateDialog(immediate = true)

        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(Color.parseColor("#8C0F172A"))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            elevation = dp(48).toFloat()
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { dismissDuplicateDialog() }
        }

        val modalWidth = dp(350).coerceAtMost((resources.displayMetrics.widthPixels - dp(40)).coerceAtLeast(dp(250)))
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.canvas)
                setStroke(dp(2), palette.error)
                cornerRadius = dp(20).toFloat()
            }
            elevation = dp(16).toFloat()
            isClickable = true
            setPadding(dp(20), dp(18), dp(20), dp(18))
            layoutParams = LayoutParams(modalWidth, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }

        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconBadge = TextView(context).apply {
            text = "!"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.error)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1AEF4444"))
                shape = GradientDrawable.OVAL
            }
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(10) }
        }
        titleRow.addView(iconBadge)
        titleRow.addView(
            textLine(context.getString(R.string.link_file_open_dialog_title), 15.5f, true, palette.text).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        card.addView(titleRow)

        card.addView(
            textLine(
                context.getString(R.string.link_file_open_dialog_message, fileName),
                12f,
                false,
                palette.secondary
            ).apply {
                setPadding(0, dp(10), 0, dp(14))
            }
        )

        card.addView(
            primaryButton(context.getString(R.string.close)) {
                dismissDuplicateDialog()
            }
        )

        backdrop.addView(card)
        addView(backdrop)
        duplicateModalOverlay = backdrop
        updateModalFocusLock()
        animateModalOpen(backdrop, card)
    }

    private fun showLinkDestinationDialog(file: File, accounts: List<AccountEntity>) {
        if (accounts.isEmpty()) return
        dismissLinkDialog(immediate = true)

        var selectedAccount = accounts.first()
        val folderStack = mutableListOf<Pair<String?, String>>(null to context.getString(R.string.link_root_folder))
        var isUploading = false
        var loadGeneration = 0

        val modalBackdrop = FrameLayout(context).apply {
            setBackgroundColor(Color.parseColor("#880F172A"))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            elevation = dp(32).toFloat()
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { if (!isUploading) dismissLinkDialog() }
        }

        val modalWidth = dp(380).coerceAtMost((resources.displayMetrics.widthPixels - dp(32)).coerceAtLeast(dp(260)))
        val modalMaxH = (resources.displayMetrics.heightPixels * 0.78f).toInt().coerceAtLeast(dp(340))

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.canvas)
                cornerRadius = dp(20).toFloat()
            }
            elevation = dp(16).toFloat()
            isClickable = true
            setPadding(dp(18), dp(18), dp(18), dp(16))
            layoutParams = LayoutParams(modalWidth, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }

        // Title + file info
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            textLine(context.getString(R.string.link_dialog_title), 16f, true, palette.text).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        val closeChip = styledChipButton(context.getString(R.string.close)) {
            if (!isUploading) dismissLinkDialog()
        }
        header.addView(closeChip)
        card.addView(header)

        card.addView(
            textLine("${file.name}  •  ${FileUtils.formatBytes(file.length())}", 11f, false, palette.secondary).apply {
                setPadding(0, dp(4), 0, dp(10))
            }
        )

        // Account selector
        card.addView(textLine(context.getString(R.string.link_choose_account), 12f, true, palette.text))
        val accountList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6); bottomMargin = dp(10) }
        }
        card.addView(accountList)

        // Folder header + breadcrumb + Up button
        val folderHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        folderHeader.addView(
            textLine(context.getString(R.string.link_choose_folder), 12f, true, palette.text).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        val upBtn = TextView(context).apply {
            text = context.getString(R.string.link_folder_back)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.blue)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            gravity = Gravity.CENTER
            background = rippleRounded(palette.tint, dp(12).toFloat())
            makeInteractive(this)
        }
        folderHeader.addView(upBtn)
        card.addView(folderHeader)

        val breadcrumbText = textLine("", 11f, false, palette.blue).apply {
            setPadding(0, dp(4), 0, dp(4))
        }
        card.addView(breadcrumbText)

        // Material-style linear loading bar (matches main screen LinearProgressIndicator)
        val folderLoadingBar = LinearLoadingBarView(context, palette.blue, palette.tint).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(4)
            ).apply {
                bottomMargin = dp(4)
            }
        }
        card.addView(folderLoadingBar)

        // Folder list inside bounded ScrollView
        val folderContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        val folderScroll = ScrollView(context).apply {
            background = GradientDrawable().apply {
                setColor(palette.surface)
                cornerRadius = dp(14).toFloat()
            }
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (modalMaxH * 0.42f).toInt().coerceIn(dp(130), dp(260))
            )
            addView(folderContainer)
        }
        card.addView(folderScroll)

        // Inline error / duplicate warning message
        val errorBanner = textLine("", 11.5f, true, palette.error).apply {
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1AEF4444"))
                cornerRadius = dp(10).toFloat()
            }
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        card.addView(errorBanner)

        // Option: open cloud file & delete local source copy (checked by default)
        val openAndDeleteCheck = CheckBox(context).apply {
            text = context.getString(R.string.link_open_and_delete_local)
            isChecked = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(palette.text)
            buttonTintList = ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_checked),
                    intArrayOf(-android.R.attr.state_checked)
                ),
                intArrayOf(palette.blue, palette.secondary)
            )
            setPadding(dp(4), dp(4), dp(4), dp(4))
            makeInteractive(this)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        card.addView(openAndDeleteCheck)

        // Bottom actions
        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val uploadingSpinner = ProgressBar(context).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(8) }
        }
        val linkHereBtn = primaryButton(context.getString(R.string.link_here)) { }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        actionRow.addView(uploadingSpinner)
        actionRow.addView(linkHereBtn)
        card.addView(actionRow)

        fun currentPathDisplay(): String {
            val parts = folderStack.drop(1).map { it.second }
            return if (parts.isEmpty()) "/" else "/${parts.joinToString("/")}/"
        }

        fun loadCurrentFolder() {
            val reqGen = ++loadGeneration
            val currentId = folderStack.last().first
            breadcrumbText.text = currentPathDisplay()
            upBtn.visibility = if (folderStack.size > 1) View.VISIBLE else View.INVISIBLE
            folderLoadingBar.setLoading(true)
            folderContainer.removeAllViews()
            folderContainer.addView(
                textLine(context.getString(R.string.link_loading_folders), 11f, false, palette.secondary).apply {
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                }
            )
            onListFolders(selectedAccount, currentId) { result ->
                if (reqGen != loadGeneration || linkModalOverlay !== modalBackdrop) return@onListFolders
                folderLoadingBar.setLoading(false)
                folderContainer.removeAllViews()
                result.onSuccess { folders ->
                    if (folders.isEmpty()) {
                        folderContainer.addView(
                            textLine(context.getString(R.string.link_no_subfolders), 11f, false, palette.secondary).apply {
                                setPadding(dp(6), dp(8), dp(6), dp(8))
                            }
                        )
                    } else {
                        folders.forEach { folder ->
                            val row = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setPadding(dp(10), dp(10), dp(10), dp(10))
                                background = rippleRounded(palette.canvas, dp(10).toFloat())
                                makeInteractive(this)
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = dp(5) }
                                setOnClickListener {
                                    if (isUploading) return@setOnClickListener
                                    folderStack.add(folder.id to folder.name)
                                    loadCurrentFolder()
                                }
                            }
                            row.addView(
                                textLine("📁  ${folder.name}", 12f, true, palette.text).apply {
                                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                                }
                            )
                            row.addView(textLine("›", 14f, true, palette.secondary))
                            folderContainer.addView(row)
                        }
                    }
                }.onFailure { err ->
                    folderContainer.addView(
                        textLine(
                            context.getString(R.string.link_folders_error, err.message.orEmpty()),
                            11f,
                            false,
                            palette.error
                        ).apply { setPadding(dp(6), dp(8), dp(6), dp(8)) }
                    )
                }
            }
        }

        fun renderAccounts() {
            accountList.removeAllViews()
            accounts.forEach { account ->
                val isSelected = account.id == selectedAccount.id
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(9), dp(12), dp(9))
                    background = rippleRounded(
                        color = if (isSelected) palette.tint else palette.surface,
                        radiusPx = dp(12).toFloat(),
                        strokeWidthPx = dp(1),
                        strokeColor = if (isSelected) palette.blue else Color.TRANSPARENT
                    )
                    makeInteractive(this)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(5) }
                    setOnClickListener {
                        if (isUploading || account.id == selectedAccount.id) return@setOnClickListener
                        selectedAccount = account
                        folderStack.clear()
                        folderStack.add(null to context.getString(R.string.link_root_folder))
                        errorBanner.visibility = View.GONE
                        renderAccounts()
                        loadCurrentFolder()
                    }
                }
                val label = accountLabelFor(account.id, account.provider)
                row.addView(
                    textLine(
                        "$label  (${account.email})",
                        11.5f,
                        isSelected,
                        if (isSelected) palette.blue else palette.text
                    ).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                )
                if (isSelected) {
                    row.addView(textLine("✓", 13f, true, palette.blue))
                }
                accountList.addView(row)
            }
        }

        upBtn.setOnClickListener {
            if (isUploading || folderStack.size <= 1) return@setOnClickListener
            folderStack.removeAt(folderStack.lastIndex)
            loadCurrentFolder()
        }

        fun performLink(resolution: LinkDuplicateResolution) {
            if (isUploading) return
            // Always require closing the file in WPS Office before linking
            if (resolution == LinkDuplicateResolution.ASK && CacheManager.isLocalFileOpenInWps(file)) {
                dismissLinkDialog()
                showFileOpenInWpsDialog(fileName = file.name)
                return
            }

            val openAndDeleteLocal = openAndDeleteCheck.isChecked
            isUploading = true
            errorBanner.visibility = View.GONE
            uploadingSpinner.visibility = View.VISIBLE
            linkHereBtn.isEnabled = false
            closeChip.isEnabled = false
            upBtn.isEnabled = false
            openAndDeleteCheck.isEnabled = false
            linkHereBtn.text = context.getString(R.string.linking_progress)

            val targetFolderId = folderStack.last().first
            val pathDisplay = currentPathDisplay() + file.name
            onLinkLocalFile(
                file,
                selectedAccount,
                targetFolderId,
                pathDisplay,
                openAndDeleteLocal,
                resolution
            ) { outcome ->
                if (linkModalOverlay !== modalBackdrop) return@onLinkLocalFile
                isUploading = false
                uploadingSpinner.visibility = View.GONE
                linkHereBtn.isEnabled = true
                closeChip.isEnabled = true
                upBtn.isEnabled = true
                openAndDeleteCheck.isEnabled = true
                linkHereBtn.text = context.getString(R.string.link_here)
                when (outcome) {
                    is LinkLocalOutcome.DuplicateFound -> {
                        showDuplicateConfirmDialog(
                            fileName = file.name,
                            suggestedUniqueName = outcome.suggestedUniqueName,
                            onOverwrite = { performLink(LinkDuplicateResolution.OVERWRITE) },
                            onKeepBoth = { performLink(LinkDuplicateResolution.KEEP_BOTH) }
                        )
                    }
                    is LinkLocalOutcome.Error -> {
                        errorBanner.text = outcome.message
                        errorBanner.visibility = View.VISIBLE
                    }
                    is LinkLocalOutcome.Success -> {
                        dismissLinkDialog()
                    }
                }
            }
        }

        linkHereBtn.setOnClickListener {
            performLink(LinkDuplicateResolution.ASK)
        }

        renderAccounts()
        loadCurrentFolder()

        modalBackdrop.addView(card)
        addView(modalBackdrop)
        linkModalOverlay = modalBackdrop
        updateModalFocusLock()
        animateModalOpen(modalBackdrop, card)
    }

    private fun collapsibleSectionHeader(
        text: String,
        expanded: Boolean,
        badgeCount: Int = 0,
        badgeText: String? = null,
        onToggle: () -> Unit
    ) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            setPadding(dp(10), dp(10), dp(14), dp(10))
            background = rippleRounded(Color.TRANSPARENT, dp(12).toFloat())
            makeInteractive(this)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(4)
            }
            contentDescription = "$text (${context.getString(if (expanded) R.string.collapse_section else R.string.expand_section)})"
            setOnClickListener { onToggle() }
        }
        row.addView(
            textLine(text, 15f, true, palette.text).apply {
                isClickable = false
                isFocusable = false
                isDuplicateParentStateEnabled = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        val resolvedBadge = badgeText ?: if (badgeCount > 0) badgeCount.toString() else null
        if (resolvedBadge != null) {
            row.addView(
                TextView(context).apply {
                    this.text = resolvedBadge
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(palette.blue)
                    setPadding(dp(8), dp(2), dp(8), dp(2))
                    isClickable = false
                    isFocusable = false
                    isDuplicateParentStateEnabled = true
                    background = GradientDrawable().apply {
                        setColor(palette.tint)
                        cornerRadius = dp(12).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = dp(8) }
                }
            )
        }
        row.addView(
            TextView(context).apply {
                this.text = if (expanded) "▾" else "▸"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(palette.secondary)
                gravity = Gravity.CENTER
                minWidth = dp(28)
                minHeight = dp(28)
                isClickable = false
                isFocusable = false
                isDuplicateParentStateEnabled = true
            }
        )
        contentContainer.addView(row)
    }

    private fun cardLayout(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(palette.surface)
            cornerRadius = dp(18).toFloat()
        }
        setPadding(dp(12), dp(12), dp(12), dp(12))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(4) }
    }

    private fun textLine(value: String, sizeSp: Float, bold: Boolean, color: Int): TextView =
        TextView(context).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp + 2f)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setTextColor(color)
        }

    private fun primaryButton(label: String, onClick: () -> Unit): Button = Button(context).apply {
        text = label
        isAllCaps = false
        minHeight = dp(48)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        background = rippleRounded(Color.parseColor("#0068E9"), dp(24).toFloat(), Color.parseColor("#44FFFFFF"))
        makeInteractive(this)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
        setOnClickListener { onClick() }
    }

    private fun secondaryRowButton(label: String, onClick: () -> Unit): Button = Button(context).apply {
        text = label
        isAllCaps = false
        minHeight = dp(48)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setTextColor(palette.blue)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        background = rippleRounded(palette.tint, dp(24).toFloat())
        makeInteractive(this)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
        setOnClickListener { onClick() }
    }

    private fun styledChipButton(label: String, onClick: () -> Unit): Button = Button(context).apply {
        text = label
        isAllCaps = false
        stateListAnimator = null
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(palette.blue)
        gravity = Gravity.CENTER
        minHeight = dp(40)
        minimumHeight = dp(40)
        minWidth = dp(64)
        minimumWidth = dp(64)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        background = rippleRounded(palette.tint, dp(24).toFloat())
        makeInteractive(this)
        setOnClickListener { onClick() }
    }

    private fun makeInteractive(view: View) {
        view.isClickable = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            view.pointerIcon = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_HAND)
        }
    }

    private fun rippleRounded(
        color: Int,
        radiusPx: Float,
        rippleColor: Int = Color.parseColor("#260068E9"),
        strokeWidthPx: Int = 0,
        strokeColor: Int = Color.TRANSPARENT
    ): RippleDrawable {
        val content = GradientDrawable().apply {
            setColor(color)
            if (strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
            cornerRadius = radiusPx
        }
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = radiusPx
        }
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private class LinearLoadingBarView(
        context: Context,
        indicatorColor: Int,
        trackColor: Int
    ) : View(context) {
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = trackColor
            style = Paint.Style.FILL
        }
        private val indicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = indicatorColor
            style = Paint.Style.FILL
        }
        private val rect = RectF()
        private var progress = 0f
        private var loading = false

        private val line1Head = PathInterpolator(0.2f, 0f, 0.8f, 1f)
        private val line1Tail = PathInterpolator(0.4f, 0f, 1f, 1f)
        private val line2Head = PathInterpolator(0f, 0f, 0.65f, 1f)
        private val line2Tail = PathInterpolator(0.1f, 0f, 0.45f, 1f)

        private var animator: ValueAnimator? = null

        init {
            visibility = INVISIBLE
        }

        fun setLoading(isLoading: Boolean) {
            if (loading == isLoading) return
            loading = isLoading
            visibility = if (isLoading) VISIBLE else INVISIBLE
            if (isLoading) {
                if (isAttachedToWindow) startAnim()
            } else {
                stopAnim()
            }
        }

        private fun startAnim() {
            if (animator?.isRunning == true) return
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1800L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        private fun stopAnim() {
            animator?.cancel()
            animator = null
            progress = 0f
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (loading) startAnim()
        }

        override fun onDetachedFromWindow() {
            stopAnim()
            super.onDetachedFromWindow()
        }

        private fun segment(startMs: Float, durMs: Float, interp: PathInterpolator): Float {
            val tMs = progress * 1800f
            val f = ((tMs - startMs) / durMs).coerceIn(0f, 1f)
            return interp.getInterpolation(f)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val radius = h / 2f

            // Track
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, radius, radius, trackPaint)

            // Material 3 indeterminate dual-segment bar
            val head1 = segment(0f, 750f, line1Head)
            val tail1 = segment(333f, 850f, line1Tail)
            if (head1 > tail1) {
                rect.set(tail1 * w, 0f, head1 * w, h)
                canvas.drawRoundRect(rect, radius, radius, indicatorPaint)
            }

            val head2 = segment(1000f, 567f, line2Head)
            val tail2 = segment(1267f, 533f, line2Tail)
            if (head2 > tail2) {
                rect.set(tail2 * w, 0f, head2 * w, h)
                canvas.drawRoundRect(rect, radius, radius, indicatorPaint)
            }
        }
    }

    companion object {
        private const val PAGE_SIZE = 5
        private const val MAX_LOCAL_VISIBLE = 50
        private const val PREF_CONFLICT_EXPANDED = "conflict_expanded"
        private const val PREF_LINK_LOCAL_EXPANDED = "link_local_expanded_v2"
        private const val PREF_RECENT_EXPANDED = "recent_expanded"
        private const val PREF_SYNC_HISTORY_EXPANDED = "sync_history_expanded_v2"
    }
}
