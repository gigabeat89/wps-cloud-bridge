package th.gigabeat.wpscloudbridge.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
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
    private val onTap: () -> Unit,
    private val onDragBy: (dx: Int, dy: Int) -> Unit,
    private val onDragEnd: () -> Unit
) : LinearLayout(context) {

    private val dotView: View
    private val spinner: ProgressBar
    private val iconText: TextView
    private val labelText: TextView

    private var minimized = false
    private var currentStatus: SyncStatus = SyncStatus.SYNCED
    private var currentLabel: String = "Cloud"

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        elevation = dp(8).toFloat()
        setPadding(dp(12), dp(8), dp(12), dp(8))
        applyPillBackground(Color.parseColor("#EEFFFFFF"), Color.parseColor("#CBD5E1"))

        dotView = View(context).apply {
            layoutParams = LayoutParams(dp(9), dp(9)).apply {
                marginEnd = dp(6)
            }
            background = circleDrawable(Color.parseColor("#10B981"))
        }

        spinner = ProgressBar(context).apply {
            layoutParams = LayoutParams(dp(14), dp(14)).apply {
                marginEnd = dp(6)
            }
            isIndeterminate = true
            visibility = View.GONE
        }

        iconText = TextView(context).apply {
            text = "☁"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.parseColor("#2563EB"))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        labelText = TextView(context).apply {
            text = currentLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F172A"))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(6)
            }
            maxLines = 1
        }

        addView(dotView)
        addView(spinner)
        addView(iconText)
        addView(labelText)
        attachDragAndTapListener()
    }

    fun updateState(status: SyncStatus, activeFileName: String?, attentionCount: Int) {
        currentStatus = status
        when (status) {
            SyncStatus.SYNCED -> {
                dotView.visibility = View.VISIBLE
                spinner.visibility = View.GONE
                dotView.background = circleDrawable(Color.parseColor("#10B981"))
                iconText.setTextColor(Color.parseColor("#2563EB"))
                currentLabel = activeFileName?.take(14)?.let { "$it ✓" } ?: "Synced"
                applyPillBackground(Color.parseColor("#EEFFFFFF"), Color.parseColor("#CBD5E1"))
            }
            SyncStatus.UPLOADING -> {
                dotView.visibility = View.GONE
                spinner.visibility = View.VISIBLE
                iconText.setTextColor(Color.parseColor("#0284C7"))
                currentLabel = "กำลังซิงค์..."
                applyPillBackground(Color.parseColor("#F2EFF6FF"), Color.parseColor("#93C5FD"))
            }
            SyncStatus.PENDING_UPLOAD -> {
                dotView.visibility = View.VISIBLE
                spinner.visibility = View.GONE
                dotView.background = circleDrawable(Color.parseColor("#64748B"))
                iconText.setTextColor(Color.parseColor("#475569"))
                currentLabel = if (attentionCount > 0) "รอซิงค์ ($attentionCount)" else "รอซิงค์"
                applyPillBackground(Color.parseColor("#EEF1F5F9"), Color.parseColor("#CBD5E1"))
            }
            SyncStatus.CONFLICT -> {
                dotView.visibility = View.VISIBLE
                spinner.visibility = View.GONE
                dotView.background = circleDrawable(Color.parseColor("#F59E0B"))
                iconText.setTextColor(Color.parseColor("#B45309"))
                currentLabel = "Conflict ⚠"
                applyPillBackground(Color.parseColor("#FCFEF3C7"), Color.parseColor("#F59E0B"))
            }
            SyncStatus.ERROR -> {
                dotView.visibility = View.VISIBLE
                spinner.visibility = View.GONE
                dotView.background = circleDrawable(Color.parseColor("#EF4444"))
                iconText.setTextColor(Color.parseColor("#B91C1C"))
                currentLabel = "ซิงค์ไม่สำเร็จ"
                applyPillBackground(Color.parseColor("#FCFEE2E2"), Color.parseColor("#EF4444"))
            }
        }
        labelText.text = currentLabel
        if (minimized && status != SyncStatus.CONFLICT && status != SyncStatus.UPLOADING) {
            setMinimized(true)
        } else {
            setMinimized(false)
        }
    }

    fun setMinimized(value: Boolean) {
        minimized = value && currentStatus != SyncStatus.CONFLICT && currentStatus != SyncStatus.UPLOADING
        if (minimized) {
            labelText.visibility = View.GONE
            setPadding(dp(9), dp(7), dp(9), dp(7))
            alpha = 0.58f
        } else {
            labelText.visibility = View.VISIBLE
            setPadding(dp(12), dp(8), dp(12), dp(8))
            alpha = 0.98f
        }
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
                    } else {
                        onTap()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun applyPillBackground(fillColor: Int, strokeColor: Int) {
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(24).toFloat()
            setColor(fillColor)
            setStroke(dp(1), strokeColor)
        }
    }

    private fun circleDrawable(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
}
