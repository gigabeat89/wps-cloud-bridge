package th.gigabeat.wpscloudbridge.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.toColorInt
import androidx.core.widget.TextViewCompat
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Edge-docked Sync Status tab rendered directly via WindowManager flush against the left or right edge.
 * Stays tucked as a pure-black 31dp x 48dp tab (matching GlideKeyboard's edge badge) when idle, can be
 * dragged vertically or across to the opposite screen edge, and always snaps flush to the nearest edge
 * on release (never floats mid-screen).
 */
@SuppressLint("ViewConstructor")
internal class FloatingPillView(
    context: Context,
    initialOnRight: Boolean,
    private val onTap: () -> Unit,
    private val onDragStart: () -> Unit,
    private val onDragBy: (dx: Int, dy: Int) -> Unit,
    private val onDragEnd: () -> Unit,
    private val compactOnly: Boolean
) : FrameLayout(context) {

    private val compactWidth = dp(31)
    private val compactHeight = dp(48)
    private val tallCompactHeight = dp(58)
    private val iconSize = dp(19)
    private val indicatorSize = dp(14)
    private val inset = dp(7)
    private val gap = dp(4)
    private val labelWidth = dp(52)
    private val labelHeight = dp(22)
    // One open size for every status. Changing the text must never restart the slide.
    private val expandedWidth = inset * 2 + iconSize + gap * 2 + labelWidth + indicatorSize
    private val chrome = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG)
    private val icon = ImageView(context).apply { setImageResource(R.drawable.ic_cloud_sync_badge) }
    private val spinner = ProgressBar(context).apply {
        indeterminateTintList = ColorStateList.valueOf("#60A5FA".toColorInt())
        visibility = INVISIBLE
    }

    private fun statusLabel() = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.WHITE)
        includeFontPadding = false
        maxLines = 1
        gravity = Gravity.CENTER
        ellipsize = TextUtils.TruncateAt.END
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            this, 9, 12, 1, TypedValue.COMPLEX_UNIT_SP
        )
    }

    private var label = statusLabel()
    private var previousLabel = statusLabel().apply { alpha = 0f }
    private val labels = FrameLayout(context).apply {
        addView(previousLabel, LayoutParams(labelWidth, labelHeight, Gravity.CENTER))
        addView(label, LayoutParams(labelWidth, labelHeight, Gravity.CENTER))
    }
    private var dockedOnRight = initialOnRight
    var onTouchHeld: (Boolean) -> Unit = {}
    private var touchHeld = false
    private var isDragging = false
    private var tucked = true
    private var currentStatus = SyncStatus.SYNCED
    private var visualWidth = compactWidth.toFloat()
    private var expanded = false
    private var indicatorVisible = false
    private var indicatorProgress = 0f
    private var spinnerPresence = 0f
    private var indicatorAnimator: ValueAnimator? = null
    private val indicatorInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private var drawerHidden = false
    private var emergeProgress = 1f
    private var emergeAnimator: ValueAnimator? = null
    private val springEmerge = PathInterpolator(0.22f, 1.16f, 0.36f, 1f)
    private val windowWidth = if (compactOnly) compactWidth else expandedWidth
    private val resize = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 340L
        addUpdateListener { renderOpenFraction(it.animatedFraction) }
    }
    private val statusFade = ValueAnimator.ofFloat(0f, 1f).apply { duration = 160L }

    init {
        if (!compactOnly) visibility = INVISIBLE
        setWillNotDraw(false)
        addView(icon, LayoutParams(iconSize, iconSize))
        addView(spinner, LayoutParams(indicatorSize, indicatorSize))
        addView(labels, LayoutParams(labelWidth, labelHeight))
        updateState(currentStatus, null, 0)
        attachDragAndTapListener()
    }

    fun updateState(status: SyncStatus, activeFileName: String?, attentionCount: Int, peek: Boolean = false) {
        val text = when {
            status == SyncStatus.CONFLICT -> context.getString(R.string.log_conflict)
            status == SyncStatus.PENDING_UPLOAD && attentionCount > 0 ->
                "${context.getString(R.string.pill_pending)} ($attentionCount)"
            else -> context.getString(status.labelRes)
        }
        if (peek) tucked = false
        if (status == currentStatus && label.text == text) {
            resizeIfNeeded()
            return
        }
        currentStatus = status
        contentDescription = context.getString(R.string.open_sync_panel, context.getString(status.labelRes))
        changeStatus(text, status)
        resizeIfNeeded()
    }

    private fun changeStatus(text: String, status: SyncStatus) {
        statusFade.cancel()
        statusFade.removeAllUpdateListeners()
        val color = brightStatusColor(status)
        val showSpinner = status == SyncStatus.UPLOADING || status == SyncStatus.PENDING_UPLOAD
        val indicatorHidden = !indicatorVisible && indicatorProgress < 0.05f && openFraction < 0.05f
        val animate = isLaidOut && ValueAnimator.areAnimatorsEnabled() && !indicatorHidden
        if (!animate) {
            label.text = text
            label.alpha = 1f
            previousLabel.alpha = 0f
            marker.color = color
            spinnerPresence = if (showSpinner) 1f else 0f
            spinner.visibility = if (showSpinner && maxOf(indicatorProgress, openFraction) > 0.01f) VISIBLE else INVISIBLE
            positionContents()
            return
        }

        // If statuses arrive faster than the fade, keep the more visible label.
        if (label.alpha >= previousLabel.alpha) {
            val old = label
            label = previousLabel
            previousLabel = old
        }
        label.text = text
        val fromAlpha = label.alpha
        val fromColor = marker.color or Color.BLACK
        val fromSpinner = spinnerPresence
        if (showSpinner) spinner.visibility = VISIBLE
        statusFade.addUpdateListener {
            val t = it.animatedFraction
            label.alpha = fromAlpha + (1f - fromAlpha) * t
            previousLabel.alpha = 1f - label.alpha
            marker.color = ColorUtils.blendARGB(fromColor, color, t)
            spinnerPresence = fromSpinner + ((if (showSpinner) 1f else 0f) - fromSpinner) * t
            positionContents()
        }
        statusFade.start()
    }

    fun setDockedSide(onRight: Boolean) {
        dockedOnRight = onRight
        positionContents()
    }

    fun setDragging(dragging: Boolean) {
        isDragging = dragging
        positionContents()
    }

    // Capture the active window on down, before the finger passes the drag threshold.
    fun holdSlide(held: Boolean) {
        touchHeld = held
        if (held) {
            resize.pause()
        } else {
            resize.resume()
            resizeIfNeeded()
        }
    }

    fun setTucked(value: Boolean) {
        tucked = value
        resizeIfNeeded()
    }

    fun setIndicatorVisible(visible: Boolean, animate: Boolean = true) {
        val target = if (visible) 1f else 0f
        if (indicatorVisible == visible && indicatorAnimator == null && abs(indicatorProgress - target) < 0.001f) {
            return
        }
        indicatorVisible = visible
        indicatorAnimator?.cancel()
        indicatorAnimator = null
        if (!animate || !isAttachedToWindow || !isLaidOut || !ValueAnimator.areAnimatorsEnabled()) {
            indicatorProgress = target
            positionContents()
            return
        }
        val start = indicatorProgress
        indicatorAnimator = ValueAnimator.ofFloat(start, target).apply {
            duration = 260L
            interpolator = indicatorInterpolator
            addUpdateListener {
                indicatorProgress = it.animatedValue as Float
                positionContents()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (indicatorAnimator === animation) {
                        indicatorAnimator = null
                    }
                }
            })
            start()
        }
    }

    fun setDrawerHidden(hidden: Boolean) {
        drawerHidden = hidden
        if (hidden) {
            cancelEmerge()
            animate().cancel()
            visibility = INVISIBLE
        } else {
            alpha = 1f
            emergeProgress = 1f
            if (compactOnly) {
                visibility = VISIBLE
            } else {
                val showSlide = expanded || openFraction > 0.001f
                visibility = if (showSlide) VISIBLE else INVISIBLE
                resizeIfNeeded()
            }
            invalidate()
        }
    }

    fun prepareForEmerge() {
        cancelEmerge()
        animate().cancel()
        drawerHidden = true
        emergeProgress = 0f
        alpha = 0f
        visibility = VISIBLE
        invalidate()
    }

    fun startEmerge(onFinished: () -> Unit) {
        cancelEmerge()
        animate().cancel()
        drawerHidden = false
        if (!isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled()) {
            emergeProgress = 1f
            alpha = 1f
            visibility = VISIBLE
            invalidate()
            onFinished()
            return
        }
        emergeProgress = 0f
        alpha = 0.25f
        visibility = VISIBLE
        invalidate()
        var cancelled = false
        emergeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280L
            interpolator = springEmerge
            addUpdateListener {
                val value = it.animatedValue as Float
                emergeProgress = value
                alpha = (0.25f + 0.75f * it.animatedFraction).coerceIn(0f, 1f)
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (emergeAnimator === animation) {
                        emergeAnimator = null
                    }
                    emergeProgress = 1f
                    alpha = 1f
                    invalidate()
                    if (!cancelled) {
                        onFinished()
                    }
                }
            })
            start()
        }
    }

    fun cancelEmerge() {
        emergeAnimator?.cancel()
        emergeAnimator = null
        emergeProgress = 1f
    }

    private fun resizeIfNeeded() {
        if (compactOnly || drawerHidden) return
        val pinned = currentStatus == SyncStatus.CONFLICT
        val next = !tucked || pinned
        if (touchHeld || next == expanded) return
        expanded = next
        if (expanded) visibility = VISIBLE
        when {
            !isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled() -> {
                resize.cancel()
                renderOpenFraction(if (expanded) 1f else 0f)
            }
            // Reverse on the same timeline, including a peek during auto-hide.
            resize.isStarted || !expanded -> resize.reverse()
            else -> resize.start()
        }
    }

    private fun renderOpenFraction(progress: Float) {
        visualWidth = compactWidth + (expandedWidth - compactWidth) * progress
        positionContents()
        if (!expanded && progress == 0f && emergeAnimator == null && !drawerHidden) {
            visibility = INVISIBLE
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        setMeasuredDimension(
            resolveSize(windowWidth, widthMeasureSpec),
            resolveSize(maxOf(tallCompactHeight, labels.measuredHeight + dp(8)), heightMeasureSpec)
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        positionContents()
    }

    private val pillLeft get() = if (dockedOnRight) width - visualWidth else 0f
    private val openFraction get() = (visualWidth - compactWidth) / (expandedWidth - compactWidth)
    private val visualHeight: Float
        get() = compactHeight + (tallCompactHeight - compactHeight) * indicatorProgress * (1f - openFraction)

    private fun positionContents() {
        val open = openFraction
        val remaining = 1f - open
        val lift = remaining * remaining * remaining
        val compactCenterY = compactHeight / 2f
        val start = pillLeft
        val edgeBias = when {
            isDragging -> 0f
            dockedOnRight -> dpf(2f)
            else -> -dpf(2f)
        }
        val iconOffset = (compactWidth - iconSize) / 2f + edgeBias
        val markerOffset = (compactWidth - indicatorSize) / 2f - edgeBias
        val effectiveIndicator = maxOf(indicatorProgress, open)
        val indicatorScale = 0.55f + 0.45f * effectiveIndicator

        icon.x = start + inset + (iconOffset - inset) * lift
        icon.y = compactCenterY - iconSize / 2f - dpf(4.5f) * indicatorProgress * lift
        spinner.x = start + visualWidth - indicatorSize - inset + (inset - markerOffset) * lift
        spinner.y = compactCenterY - indicatorSize / 2f + dpf(18f) * indicatorProgress * lift
        spinner.scaleX = indicatorScale
        spinner.scaleY = indicatorScale
        spinner.alpha = spinnerPresence * effectiveIndicator
        spinner.visibility = if (spinner.alpha > 0.01f) VISIBLE else INVISIBLE

        // Reveal the whole line as space opens between the icons. The text follows
        // the same progress in both directions, without clipping through letters.
        val available = (spinner.x - icon.x - iconSize - 2 * gap).coerceAtLeast(0f)
        val scale = (available / labelWidth).coerceAtMost(1f)
        labels.x = (icon.x + iconSize + spinner.x - labelWidth) / 2f
        labels.y = compactCenterY - labels.measuredHeight / 2f
        labels.scaleX = scale
        labels.scaleY = scale
        labels.alpha = ((scale - 0.45f) / 0.55f).coerceIn(0f, 1f)
        invalidate()
    }

    override fun draw(canvas: Canvas) {
        if (emergeProgress == 1f) {
            super.draw(canvas)
            return
        }
        val t = emergeProgress
        val travel = visualWidth + dpf(8f)
        val rawTx = if (dockedOnRight) travel * (1f - t) else -travel * (1f - t)
        val scale = 0.84f + 0.16f * t
        val pivotX = if (dockedOnRight) width.toFloat() else 0f
        val currentH = visualHeight
        val pivotY = currentH / 2f
        val save = canvas.save()
        canvas.translate(rawTx, 0f)
        canvas.scale(scale, scale, pivotX, pivotY)
        if (!isDragging && t > 1f) {
            val overlap = abs(rawTx) + dpf(4f)
            if (dockedOnRight) {
                canvas.drawRect(width - dpf(2f), 0f, width + overlap, currentH, chrome)
            } else {
                canvas.drawRect(-overlap, 0f, dpf(2f), currentH, chrome)
            }
        }
        super.draw(canvas)
        canvas.restoreToCount(save)
    }

    override fun onDraw(canvas: Canvas) {
        val left = pillLeft
        val right = left + visualWidth
        val bottom = visualHeight
        val open = openFraction
        val radius = dp(16) + dp(8) * open
        canvas.drawRoundRect(left, 0f, right, bottom, radius, radius, chrome)
        if (!isDragging) {
            val mid = (left + right) / 2f
            if (dockedOnRight) canvas.drawRect(mid, 0f, right, bottom, chrome)
            else canvas.drawRect(left, 0f, mid, bottom, chrome)
        }
        val effectiveIndicator = maxOf(indicatorProgress, open)
        val dotAlpha = effectiveIndicator * (1f - spinnerPresence)
        if (dotAlpha > 0.01f) {
            marker.alpha = (255 * dotAlpha).roundToInt()
            val dotScale = 0.55f + 0.45f * effectiveIndicator
            canvas.drawCircle(
                spinner.x + indicatorSize / 2f, spinner.y + indicatorSize / 2f,
                (dp(4) + dp(1) * open) * dotScale, marker
            )
        }
    }

    override fun onDetachedFromWindow() {
        cancelEmerge()
        indicatorAnimator?.cancel()
        indicatorAnimator = null
        resize.cancel()
        statusFade.cancel()
        super.onDetachedFromWindow()
    }

    private fun brightStatusColor(status: SyncStatus): Int = when (status) {
        SyncStatus.SYNCED -> "#22C55E".toColorInt()
        SyncStatus.UPLOADING -> "#60A5FA".toColorInt()
        SyncStatus.PENDING_UPLOAD -> "#FBBF24".toColorInt()
        SyncStatus.CONFLICT -> "#FB923C".toColorInt()
        SyncStatus.ERROR -> "#F87171".toColorInt()
    }

    override fun performClick(): Boolean {
        super.performClick()
        onTap()
        return true
    }

    private fun attachDragAndTapListener() {
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var lastY = 0f
        var dragging = false
        var tracking = false
        val origin = IntArray(2)
        val slop = dp(6)

        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (drawerHidden) return@setOnTouchListener false
                    // Ignore the transparent margin of the moving pill.
                    getLocationOnScreen(origin)
                    val x = event.rawX - origin[0]
                    val y = event.rawY - origin[1]
                    tracking = x >= pillLeft && x <= pillLeft + visualWidth && y >= 0f && y <= visualHeight
                    if (!tracking) return@setOnTouchListener false
                    onTouchHeld(true)
                    downX = event.rawX
                    downY = event.rawY
                    lastX = event.rawX
                    lastY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!tracking) return@setOnTouchListener false
                    val dx = (event.rawX - lastX).toInt()
                    val dy = (event.rawY - lastY).toInt()
                    if (!dragging && (abs(event.rawX - downX) > slop || abs(event.rawY - downY) > slop)) {
                        dragging = true
                        onDragStart()
                    }
                    if (dragging && (dx != 0 || dy != 0)) {
                        onDragBy(dx, dy)
                    }
                    lastX = event.rawX
                    lastY = event.rawY
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!tracking) return@setOnTouchListener false
                    tracking = false
                    if (dragging) {
                        onDragEnd()
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        performClick()
                    }
                    onTouchHeld(false)
                    true
                }
                else -> false
            }
        }
    }

    private fun dp(value: Int): Int = dpf(value.toFloat()).toInt()

    private fun dpf(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)
}
