package th.gigabeat.wpscloudbridge.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.ConflictResolutionChoice
import th.gigabeat.wpscloudbridge.util.FileUtils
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
    private val onForceSync: (TrackedFileEntity) -> Unit,
    private val onResolveConflict: (TrackedFileEntity, ConflictResolutionChoice) -> Unit,
    private val onOpenTrackedFile: (TrackedFileEntity) -> Unit,
    private val onLinkLocalFile: (File, AccountEntity) -> Unit
) : FrameLayout(context) {

    private val palette = OverlayStyle(dark)
    private val panelWidth = dp(410).coerceAtMost(resources.displayMetrics.widthPixels)
    private val scrim: View
    private val panel: LinearLayout
    private val contentContainer: LinearLayout
    private var showLocalPicker = false
    private var latestLocalUnlinkedFiles: List<File> = emptyList()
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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
            onClose()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private data class RenderKey(
        val activeFile: TrackedFileEntity?,
        val recentFiles: List<TrackedFileEntity>,
        val recentLogs: List<SyncLogEntity>,
        val accounts: List<AccountEntity>,
        val showLocalPicker: Boolean,
        val visibleLocalFiles: List<File>
    )

    fun render(
        activeFile: TrackedFileEntity?,
        recentFiles: List<TrackedFileEntity>,
        recentLogs: List<SyncLogEntity>,
        accounts: List<AccountEntity>,
        localUnlinkedFiles: List<File>
    ) {
        latestLocalUnlinkedFiles = localUnlinkedFiles
        val visibleLocalFiles = if (showLocalPicker) latestLocalUnlinkedFiles else emptyList()
        val key = RenderKey(activeFile, recentFiles, recentLogs, accounts, showLocalPicker, visibleLocalFiles)
        if (key == lastRenderedKey) return
        lastRenderedKey = key
        contentContainer.removeAllViews()

        // Active file card
        sectionTitle(context.getString(R.string.active_file))
        if (activeFile != null) {
            val card = cardLayout()
            card.addView(textLine(activeFile.fileName, 14f, true, palette.text))
            card.addView(
                textLine(
                    "${activeFile.provider.displayName} • ${context.getString(activeFile.syncStatus.labelRes)}",
                    12f,
                    false,
                    palette.color(activeFile.syncStatus)
                )
            )
            val actions = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            actions.addView(styledChipButton(context.getString(R.string.sync_now)) { onForceSync(activeFile) })
            card.addView(actions)

            if (activeFile.syncStatus == SyncStatus.CONFLICT) {
                card.addView(textLine(context.getString(R.string.remote_changed), 12f, true, palette.warning).apply {
                    setPadding(0, dp(10), 0, dp(6))
                })
                card.addView(primaryButton(context.getString(R.string.keep_both)) {
                    onResolveConflict(activeFile, ConflictResolutionChoice.SAFE_COPY)
                })
                card.addView(secondaryRowButton(context.getString(R.string.overwrite_remote)) {
                    onResolveConflict(activeFile, ConflictResolutionChoice.OVERWRITE_CLOUD)
                })
                card.addView(secondaryRowButton(context.getString(R.string.discard_local)) {
                    onResolveConflict(activeFile, ConflictResolutionChoice.DOWNLOAD_REMOTE)
                })
            }
            contentContainer.addView(card)
        } else {
            val emptyCard = cardLayout()
            emptyCard.addView(textLine(context.getString(R.string.no_active_file), 12f, false, palette.secondary))
            contentContainer.addView(emptyCard)
        }

        // Link local file section
        sectionTitle(context.getString(R.string.link_local))
        val linkCard = cardLayout()
        linkCard.addView(
            secondaryRowButton(
                if (showLocalPicker) context.getString(R.string.hide_local) else context.getString(R.string.scan_local)
            ) {
                showLocalPicker = !showLocalPicker
                render(activeFile, recentFiles, recentLogs, accounts, latestLocalUnlinkedFiles)
            }
        )
        if (showLocalPicker) {
            if (accounts.isEmpty()) {
                linkCard.addView(textLine(context.getString(R.string.connect_first), 12f, false, palette.error))
            } else if (localUnlinkedFiles.isEmpty()) {
                linkCard.addView(textLine(context.getString(R.string.no_local_files), 12f, false, palette.secondary))
            } else {
                val targetAccount = accounts.first()
                linkCard.addView(
                    textLine(context.getString(R.string.destination, targetAccount.provider.displayName, targetAccount.email), 11f, false, palette.secondary)
                        .apply { setPadding(0, dp(4), 0, dp(4)) }
                )
                localUnlinkedFiles.take(6).forEach { file ->
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(6), 0, dp(6))
                    }
                    val info = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    info.addView(textLine(file.name, 12f, true, palette.text))
                    info.addView(textLine(FileUtils.formatBytes(file.length()), 11f, false, palette.secondary))
                    row.addView(info)
                    row.addView(styledChipButton(context.getString(R.string.link)) {
                        onLinkLocalFile(file, targetAccount)
                        showLocalPicker = false
                    })
                    linkCard.addView(row)
                }
            }
        }
        contentContainer.addView(linkCard)

        // Quick switch recent files
        sectionTitle(context.getString(R.string.recent))
        val recentCard = cardLayout()
        if (recentFiles.isEmpty()) {
            recentCard.addView(textLine(context.getString(R.string.no_recent), 12f, false, palette.secondary))
        } else {
            recentFiles.take(6).forEach { item ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    background = GradientDrawable().apply {
                        setColor(if (item.syncStatus == SyncStatus.CONFLICT) palette.warningTint else palette.surface)
                        cornerRadius = dp(13).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    setOnClickListener {
                        onClose()
                        onOpenTrackedFile(item)
                    }
                }
                row.addView(textLine(item.fileName, 13f, true, palette.text))
                row.addView(
                    textLine(
                        "${item.provider.displayName} • ${context.getString(item.syncStatus.labelRes)}${if (item.isPinned) " • ${context.getString(R.string.pinned)}" else ""}",
                        11f,
                        false,
                        palette.color(item.syncStatus)
                    )
                )
                recentCard.addView(row)
            }
        }
        contentContainer.addView(recentCard)

        // Recent 5 sync logs
        sectionTitle(context.getString(R.string.sync_history))
        val logCard = cardLayout()
        if (recentLogs.isEmpty()) {
            logCard.addView(textLine(context.getString(R.string.no_activity), 12f, false, palette.secondary))
        } else {
            val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
            recentLogs.take(5).forEach { log ->
                logCard.addView(
                    textLine(
                        "[${fmt.format(Date(log.timestamp))}] ${log.fileName}: ${log.message}",
                        11f,
                        false,
                        if (log.success) palette.secondary else palette.error
                    ).apply { setPadding(0, dp(3), 0, dp(3)) }
                )
            }
        }
        contentContainer.addView(logCard)
    }

    private fun sectionTitle(text: String) {
        contentContainer.addView(
            textLine(text, 15f, true, palette.text).apply {
                setPadding(dp(4), dp(17), dp(4), dp(10))
            }
        )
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
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#0068E9"))
            cornerRadius = dp(24).toFloat()
        }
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
        background = GradientDrawable().apply {
            setColor(palette.tint)
            cornerRadius = dp(24).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
        setOnClickListener { onClick() }
    }

    private fun styledChipButton(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(palette.blue)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        background = GradientDrawable().apply {
            setColor(palette.tint)
            cornerRadius = dp(24).toFloat()
        }
        setOnClickListener { onClick() }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
}
