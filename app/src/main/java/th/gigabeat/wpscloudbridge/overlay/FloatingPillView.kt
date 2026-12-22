package th.gigabeat.wpscloudbridge.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import kotlin.math.abs

/**
 * Edge-docked Sync Status tab rendered directly via WindowManager flush against the left or right edge.
 * Stays tucked as a pure-black 31dp x 48dp tab (matching GlideKeyboard's edge badge) when idle, can be
 * dragged vertically or across to the opposite screen edge, and always snaps flush to the nearest edge
 * on release (never floats mid-screen).
 */
@SuppressLint("ViewConstructor")
class FloatingPillView(
    context: Context,
    dark: Boolean,
    initialOnRight: Boolean,
    private val onTap: () -> Unit,
    private val onDragStart: () -> Unit,
    private val onDragBy: (dx: Int, dy: Int) -> Unit,
    private val onDragEnd: () -> Unit
) : FrameLayout(context) {

    // Slim high-contrast tucked edge tab (32dp x 56dp, glued flush to left or right edge)
    private val edgeTab = LinearLayout(context)
    private val edgeIcon = ImageView(context)
    private val edgeDot = View(context)
    private val edgeSpinner = ProgressBar(context)

    // Expanded edge-anchored pill (shown briefly on status transitions or while UPLOADING / CONFLICT)
    private val expandedRow = LinearLayout(context)
    private val dot = View(context)
    private val spinner = ProgressBar(context)
    private val label = TextView(context)

    private var dockedOnRight = initialOnRight
    private var isDragging = false
    private var tucked = true
    private var currentStatus = SyncStatus.SYNCED

    init {
        elevation = dp(10).toFloat()

        // --- Tucked edge tab (31dp x 48dp, corner radius 18dp to align cleanly with GlideKeyboard) ---
        edgeTab.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumWidth = dp(31)
            minimumHeight = dp(48)
            edgeIcon.setImageResource(R.drawable.ic_launcher_foreground)
            addView(edgeIcon, LinearLayout.LayoutParams(dp(19), dp(19)))
            addView(edgeDot, LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                topMargin = dp(5)
            })
            edgeSpinner.indeterminateTintList = ColorStateList.valueOf(Color.parseColor("#60A5FA"))
            addView(edgeSpinner, LinearLayout.LayoutParams(dp(12), dp(12)).apply {
                topMargin = dp(4)
            })
        }
        addView(edgeTab, LayoutParams(dp(31), dp(48)))

        // --- Expanded edge-anchored pill ---
        expandedRow.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(46)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_launcher_foreground) }, dp(24), dp(24))
            label.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
                maxLines = 1
                maxWidth = dp(120)
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(8), 0, 0, 0)
            }
            addView(label)
            addView(dot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginStart = dp(8) })
            spinner.indeterminateTintList = ColorStateList.valueOf(Color.parseColor("#60A5FA"))
            addView(spinner, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(8) })
        }
        addView(expandedRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        updateState(currentStatus, null, 0)
        attachDragAndTapListener()
    }

    fun updateState(status: SyncStatus, activeFileName: String?, attentionCount: Int) {
        currentStatus = status
        val busy = status == SyncStatus.UPLOADING
        val dotColor = brightStatusColor(status)

        dot.visibility = if (busy) GONE else VISIBLE
        spinner.visibility = if (busy) VISIBLE else GONE
        edgeDot.visibility = if (busy) GONE else VISIBLE
        edgeSpinner.visibility = if (busy) VISIBLE else GONE

        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(dotColor)
        }
        edgeDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(dotColor)
        }

        label.text = when {
            status == SyncStatus.SYNCED && activeFileName != null -> activeFileName
            status == SyncStatus.CONFLICT -> context.getString(R.string.log_conflict)
            status == SyncStatus.PENDING_UPLOAD && attentionCount > 0 ->
                "${context.getString(R.string.pill_pending)} ($attentionCount)"
            else -> context.getString(status.labelRes)
        }
        contentDescription = context.getString(R.string.open_sync_panel, context.getString(status.labelRes))

        applyChrome()
        applyTuckedState()
    }

    fun setDockedSide(onRight: Boolean) {
        dockedOnRight = onRight
        applyChrome()
    }

    fun setDragging(dragging: Boolean) {
        if (isDragging == dragging) return
        isDragging = dragging
        applyChrome()
    }

    fun setTucked(value: Boolean) {
        tucked = value
        applyTuckedState()
    }

    private fun applyChrome() {
        val fill = Color.BLACK
        if (isDragging) {
            edgeTab.setPadding(dp(5), dp(7), dp(5), dp(7))
            edgeTab.background = roundedBackground(dp(18).toFloat(), fill)
            expandedRow.background = roundedBackground(dp(23).toFloat(), fill)
        } else if (dockedOnRight) {
            edgeTab.setPadding(dp(6), dp(7), dp(4), dp(7))
            edgeTab.background = dockedBackground(dp(18).toFloat(), onRight = true, fill)
            expandedRow.background = dockedBackground(dp(23).toFloat(), onRight = true, fill)
        } else {
            edgeTab.setPadding(dp(4), dp(7), dp(6), dp(7))
            edgeTab.background = dockedBackground(dp(18).toFloat(), onRight = false, fill)
            expandedRow.background = dockedBackground(dp(23).toFloat(), onRight = false, fill)
        }
    }

    private fun applyTuckedState() {
        val forceExpanded = currentStatus == SyncStatus.CONFLICT || currentStatus == SyncStatus.UPLOADING
        val showTucked = tucked && !forceExpanded
        edgeTab.visibility = if (showTucked) VISIBLE else GONE
        expandedRow.visibility = if (showTucked) GONE else VISIBLE
        alpha = 1f
    }

    private fun brightStatusColor(status: SyncStatus): Int = when (status) {
        SyncStatus.SYNCED -> Color.parseColor("#22C55E")
        SyncStatus.UPLOADING -> Color.parseColor("#60A5FA")
        SyncStatus.PENDING_UPLOAD -> Color.parseColor("#FBBF24")
        SyncStatus.CONFLICT -> Color.parseColor("#FB923C")
        SyncStatus.ERROR -> Color.parseColor("#F87171")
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
        val slop = dp(6)

        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    lastX = event.rawX
                    lastY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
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
                    if (dragging) {
                        onDragEnd()
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        performClick()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun dockedBackground(radius: Float, onRight: Boolean, fillColor: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(fillColor)
            cornerRadii = if (onRight) {
                floatArrayOf(radius, radius, 0f, 0f, 0f, 0f, radius, radius)
            } else {
                floatArrayOf(0f, 0f, radius, radius, radius, radius, 0f, 0f)
            }
        }

    private fun roundedBackground(radius: Float, fillColor: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = radius
        }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
}
