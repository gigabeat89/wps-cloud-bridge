package th.gigabeat.wpscloudbridge.overlay

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import th.gigabeat.wpscloudbridge.WpsCloudBridgeApplication
import th.gigabeat.wpscloudbridge.wps.WpsLauncher

/**
 * Zero-polling foreground detector for WPS Office PC (com.huawei.hsl).
 * Survives reboot automatically once enabled in Accessibility Settings.
 */
class WpsForegroundAccessibilityService : AccessibilityService() {

    private var overlayController: OverlayController? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        val container = (applicationContext as WpsCloudBridgeApplication).container
        container.syncCoordinator.ensureWatcherRunning()
        overlayController = OverlayController(this, container)
        isRunning = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return

        if (pkg == WpsLauncher.HSL_PACKAGE) {
            val container = (applicationContext as WpsCloudBridgeApplication).container
            container.syncCoordinator.ensureWatcherRunning()
            overlayController?.showPill()
        } else if (shouldKeepOverlayFor(pkg)) {
            // Keep overlay visible during system UI / IME / our own drawer interactions
            return
        } else {
            overlayController?.hideAll()
        }
    }

    private fun shouldKeepOverlayFor(pkg: String): Boolean {
        if (pkg == packageName) return true
        if (pkg == "com.android.systemui") return true
        if (pkg.contains("inputmethod", ignoreCase = true)) return true
        if (pkg.contains("keyboard", ignoreCase = true)) return true
        if (pkg.contains("celia", ignoreCase = true) && pkg.contains("input", ignoreCase = true)) return true
        return false
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        isRunning = false
        overlayController?.destroy()
        overlayController = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
