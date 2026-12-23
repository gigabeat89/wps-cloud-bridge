package th.gigabeat.wpscloudbridge.util

import android.app.Activity
import android.os.Build
import android.view.Display
import kotlin.math.abs

data class RefreshModeOption(
    val modeId: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float
)

object DisplayRefreshRateHelper {

    const val DEFAULT_TARGET_FPS = 120f
    private const val MIN_HIGH_REFRESH_FPS = 61f
    private const val TARGET_TOLERANCE_FPS = 1.5f

    /**
     * Selects the best display mode at the current physical resolution for [targetFps] (default 120 Hz):
     * 1. Exact/near match within +/-1.5 Hz of [targetFps] (e.g. 120.00001 Hz over 144 Hz / 60 Hz).
     * 2. Highest high-refresh mode below [targetFps] (e.g. 90 Hz on a 90 Hz screen).
     * 3. Closest high-refresh mode above [targetFps] (e.g. 144 Hz if 120 Hz isn't advertised).
     * Returns null if no high-refresh (>61 Hz) mode exists at the current resolution.
     */
    fun selectPreferredMode(
        currentWidth: Int,
        currentHeight: Int,
        candidates: List<RefreshModeOption>,
        targetFps: Float = DEFAULT_TARGET_FPS
    ): RefreshModeOption? {
        val sameResolution = candidates.filter {
            it.width == currentWidth && it.height == currentHeight && it.refreshRate > MIN_HIGH_REFRESH_FPS
        }
        if (sameResolution.isEmpty()) return null

        val nearTarget = sameResolution.filter { abs(it.refreshRate - targetFps) <= TARGET_TOLERANCE_FPS }
        if (nearTarget.isNotEmpty()) {
            return nearTarget.minByOrNull { abs(it.refreshRate - targetFps) }
        }

        val upToTarget = sameResolution.filter { it.refreshRate <= targetFps + TARGET_TOLERANCE_FPS }
        if (upToTarget.isNotEmpty()) {
            return upToTarget.maxByOrNull { it.refreshRate }
        }

        return sameResolution.minByOrNull { abs(it.refreshRate - targetFps) }
    }

    fun applyPreferredRefreshRate(activity: Activity, targetFps: Float = DEFAULT_TARGET_FPS) {
        val display = resolveDisplay(activity) ?: return
        val currentMode = display.mode ?: return
        val supportedModes = display.supportedModes ?: return
        val options = supportedModes.map { mode ->
            RefreshModeOption(
                modeId = mode.modeId,
                width = mode.physicalWidth,
                height = mode.physicalHeight,
                refreshRate = mode.refreshRate
            )
        }
        val best = selectPreferredMode(
            currentWidth = currentMode.physicalWidth,
            currentHeight = currentMode.physicalHeight,
            candidates = options,
            targetFps = targetFps
        ) ?: return

        val window = activity.window ?: return
        val attrs = window.attributes
        if (attrs.preferredDisplayModeId != best.modeId || attrs.preferredRefreshRate != best.refreshRate) {
            attrs.preferredDisplayModeId = best.modeId
            attrs.preferredRefreshRate = best.refreshRate
            window.attributes = attrs
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveDisplay(activity: Activity): Display? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display ?: activity.windowManager.defaultDisplay
        } else {
            activity.windowManager.defaultDisplay
        }
}
