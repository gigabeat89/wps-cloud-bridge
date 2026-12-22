package th.gigabeat.wpscloudbridge.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.widget.ImageView
import th.gigabeat.wpscloudbridge.R
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import kotlin.math.abs

/**
 * Compact, draggable floating Cloud Pill rendered directly via WindowManager
 * so it stays ultra-lightweight alongside WPS Office PC's Linux container.
 * Auto-minimizes when idle to a subtle semi-transparent cloud icon + status dot.
 */
@SuppressLint("ViewConstructor")
class FloatingPillView(
    context: Context,
    dark: Boolean,
    private val onTap: () -> Unit,
    private val onDragBy: (dx: Int, dy: Int) -> Unit,
    private val onDragEnd: () -> Unit
) : LinearLayout(context) {

    private val palette = OverlayStyle(dark)
    private val dot = View(context)
    private val spinner = ProgressBar(context)
    private val label = TextView(context)
    private var minimized = false
    private var currentStatus = SyncStatus.SYNCED

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        elevation = dp(8).toFloat()
        minimumHeight = dp(44)
        addView(ImageView(context).apply { setImageResource(R.drawable.ic_launcher_foreground) }, dp(28), dp(28))
        label.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.text)
            maxLines = 1
            maxWidth = dp(104)
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(8), 0, 0, 0)
        }
        addView(label)
        addView(dot, LayoutParams(dp(9), dp(9)).apply { marginStart = dp(8) })
        spinner.indeterminateTintList = android.content.res.ColorStateList.valueOf(palette.blue)
        addView(spinner, LayoutParams(dp(16), dp(16)).apply { marginStart = dp(8) })
        updateState(currentStatus, null, 0)
        attachDragAndTapListener()
    }

    fun updateState(status: SyncStatus, activeFileName: String?, attentionCount: Int) {
        currentStatus = status
        val busy = status == SyncStatus.UPLOADING
        dot.visibility = if (busy) GONE else VISIBLE
        spinner.visibility = if (busy) VISIBLE else GONE
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(palette.color(status))
        }
        label.text = when {
            status == SyncStatus.SYNCED && activeFileName != null -> activeFileName
            status == SyncStatus.CONFLICT -> context.getString(R.string.log_conflict)
            status == SyncStatus.PENDING_UPLOAD && attentionCount > 0 -> "${context.getString(R.string.pill_pending)} ($attentionCount)"
            else -> context.getString(status.labelRes)
        }
        contentDescription = context.getString(R.string.open_sync_panel, context.getString(status.labelRes))
        background = GradientDrawable().apply {
            cornerRadius = dp(30).toFloat()
            setColor(if (status == SyncStatus.CONFLICT) palette.warningTint else palette.surface)
        }
        setMinimized(minimized)
    }

    fun setMinimized(value: Boolean) {
        minimized = value && currentStatus != SyncStatus.CONFLICT && currentStatus != SyncStatus.UPLOADING
        label.visibility = if (minimized) GONE else VISIBLE
        setPadding(dp(8), dp(8), dp(13), dp(8))
        alpha = if (minimized) .72f else .99f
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
                    alpha = 1f
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - lastX).toInt()
                    val dy = (event.rawY - lastY).toInt()
                    if (!dragging && (abs(event.rawX - downX) > slop || abs(event.rawY - downY) > slop)) {
                        dragging = true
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

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
}
