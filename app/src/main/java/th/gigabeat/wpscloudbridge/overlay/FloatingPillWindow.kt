package th.gigabeat.wpscloudbridge.overlay

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.core.view.isVisible
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus

/**
 * Android before API 34 can animate the origin of a right-aligned window whenever
 * its width changes. Keep two fixed sizes instead. The compact tab stays behind
 * the slide until it closes, then only the tab occupies touch space.
 */
internal class FloatingPillWindow(
    context: Context,
    initialOnRight: Boolean,
    onTap: () -> Unit,
    onDragStart: () -> Unit,
    onDragBy: (Int, Int) -> Unit,
    onDragEnd: () -> Unit
) {
    private val tab = FloatingPillView(
        context, initialOnRight, onTap, onDragStart, onDragBy, onDragEnd, compactOnly = true
    )
    private val slide = FloatingPillView(
        context, initialOnRight, onTap, onDragStart, onDragBy, onDragEnd, compactOnly = false
    )
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingEmerge: Runnable? = null
    private var isDragging = false
    val activeWindow get() = if (slide.isVisible) slide else tab
    val width get() = activeWindow.width
    val height get() = activeWindow.height

    init {
        tab.onTouchHeld = slide::holdSlide
        slide.onTouchHeld = slide::holdSlide
    }

    fun attach(manager: WindowManager, params: WindowManager.LayoutParams) {
        manager.addView(tab, params.copy())
        try {
            manager.addView(slide, params.copy())
        } catch (e: Exception) {
            manager.removeView(tab)
            throw e
        }
    }

    fun detach(manager: WindowManager) {
        cancelPendingEmerge()
        tab.cancelEmerge()
        slide.cancelEmerge()
        runCatching { manager.removeView(slide) }
        runCatching { manager.removeView(tab) }
    }

    fun hideForDrawer() {
        cancelPendingEmerge()
        tab.setDrawerHidden(true)
        slide.setDrawerHidden(true)
    }

    fun emergeAfterDrawer(delayMs: Long = 190L) {
        cancelPendingEmerge()
        // Keep the compact tab hidden while the wider slide window prepares its Surface invisibly
        // during the delay, then springs out from the edge in sync with GlideSwitch's floating pill.
        tab.setDrawerHidden(true)
        slide.prepareForEmerge()
        val runnable = Runnable {
            pendingEmerge = null
            slide.startEmerge {
                tab.setDrawerHidden(false)
                slide.setDrawerHidden(false)
            }
        }
        pendingEmerge = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelPendingEmerge() {
        pendingEmerge?.let { mainHandler.removeCallbacks(it) }
        pendingEmerge = null
    }

    fun move(manager: WindowManager, params: WindowManager.LayoutParams) {
        manager.updateViewLayout(activeWindow, params)
        if (!isDragging) {
            val other = if (activeWindow === slide) tab else slide
            manager.updateViewLayout(other, params.copy())
        }
    }

    fun updateState(status: SyncStatus, activeFileName: String?, attentionCount: Int, peek: Boolean) {
        tab.updateState(status, null, 0)
        slide.updateState(status, activeFileName, attentionCount, peek)
    }

    fun setTucked(value: Boolean) = slide.setTucked(value)

    fun setIndicatorVisible(visible: Boolean, animate: Boolean = true) {
        tab.setIndicatorVisible(visible, animate)
        slide.setIndicatorVisible(visible, animate)
    }

    fun setDragging(dragging: Boolean) {
        isDragging = dragging
        tab.alpha = if (dragging && activeWindow === slide) 0f else 1f
        tab.setDragging(dragging)
        slide.setDragging(dragging)
    }

    fun setDockedSide(onRight: Boolean) {
        tab.setDockedSide(onRight)
        slide.setDockedSide(onRight)
    }

    private fun WindowManager.LayoutParams.copy() = WindowManager.LayoutParams().also { it.copyFrom(this) }
}
