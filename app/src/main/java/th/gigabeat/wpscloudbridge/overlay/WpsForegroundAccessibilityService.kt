package th.gigabeat.wpscloudbridge.overlay

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import th.gigabeat.wpscloudbridge.WpsCloudBridgeApplication
import th.gigabeat.wpscloudbridge.wps.WpsLauncher
import java.lang.ref.WeakReference

/**
 * Zero-polling foreground detector for WPS Office PC (com.huawei.hsl).
 * Uses both TYPE_WINDOWS_CHANGED (interactive window stack inspection, required for HarmonyOS's
 * native LinuxWindowActivity which often skips TYPE_WINDOW_STATE_CHANGED on resume) and
 * TYPE_WINDOW_STATE_CHANGED as fallback.
 */
class WpsForegroundAccessibilityService : AccessibilityService() {

    private var overlayController: OverlayController? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        val container = (applicationContext as WpsCloudBridgeApplication).container
        container.syncCoordinator.ensureWatcherRunning()
        overlayController = OverlayController(this, container)
        activeInstance = WeakReference(this)
        isRunning = true
        syncOverlayWithCurrentWindows()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) return

        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.packageName?.toString() == packageName &&
            event.className?.toString()?.contains("MainActivity") == true
        ) {
            overlayController?.hideAll()
            return
        }

        // Primary path: inspect the live interactive window stack so returning to WPS PC
        // (LinuxWindowActivity) from Home / Recents / another app is always detected.
        val windowState = inspectInteractiveWindows()
        if (windowState != WindowStackState.UNAVAILABLE) {
            when (windowState) {
                WindowStackState.WPS_VISIBLE -> {
                    val container = (applicationContext as WpsCloudBridgeApplication).container
                    container.syncCoordinator.ensureWatcherRunning()
                    overlayController?.showPill()
                }
                WindowStackState.WPS_NOT_VISIBLE -> {
                    overlayController?.hideAll()
                }
                WindowStackState.UNAVAILABLE -> Unit
            }
            return
        }

        // Fallback path if getWindows() is unavailable
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return

        if (pkg == WpsLauncher.HSL_PACKAGE) {
            val container = (applicationContext as WpsCloudBridgeApplication).container
            container.syncCoordinator.ensureWatcherRunning()
            overlayController?.showPill()
        } else if (pkg == packageName && event.className?.toString()?.contains("MainActivity") == true) {
            overlayController?.hideAll()
        } else if (!event.isFullScreen || shouldKeepOverlayFor(pkg)) {
            return
        } else {
            overlayController?.hideAll()
        }
    }

    private fun syncOverlayWithCurrentWindows() {
        if (inspectInteractiveWindows() == WindowStackState.WPS_VISIBLE) {
            overlayController?.showPill()
        }
    }

    private fun inspectInteractiveWindows(): WindowStackState {
        val activeWindows = runCatching { windows }.getOrNull()
        if (activeWindows.isNullOrEmpty()) return WindowStackState.UNAVAILABLE

        val drawerOpen = overlayController?.isDrawerOpen() == true
        var wpsVisible = false
        var drawerVisible = false
        var otherAppVisible = false
        var ownMainActivityFocused = false

        for (window in activeWindows) {
            val title = window.title?.toString().orEmpty()
            if (title == OverlayController.PILL_WINDOW_TITLE) continue
            if (title == OverlayController.DRAWER_WINDOW_TITLE) {
                drawerVisible = true
                continue
            }
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            if (window.isInPictureInPictureMode) continue

            val rootPkg = extractRootPackage(window)
            val isWpsWindow = rootPkg == WpsLauncher.HSL_PACKAGE ||
                title == LINUX_WINDOW_ACTIVITY_TITLE
            if (isWpsWindow) {
                wpsVisible = true
            } else if (rootPkg == packageName) {
                // While our overlay drawer is open, HarmonyOS may omit its window title or report
                // it as TYPE_APPLICATION under our package; do not confuse it with MainActivity.
                if (drawerOpen && title.isEmpty()) {
                    drawerVisible = true
                } else {
                    if (window.isFocused || window.isActive) {
                        ownMainActivityFocused = true
                    }
                    otherAppVisible = true
                }
            } else {
                otherAppVisible = true
            }
        }

        val keepForDrawer = (drawerVisible || drawerOpen) && !otherAppVisible && !ownMainActivityFocused
        return if ((wpsVisible && !ownMainActivityFocused) || keepForDrawer) {
            WindowStackState.WPS_VISIBLE
        } else {
            WindowStackState.WPS_NOT_VISIBLE
        }
    }

    private fun extractRootPackage(window: AccessibilityWindowInfo): String? {
        val root = runCatching { window.root }.getOrNull() ?: return null
        return try {
            root.packageName?.toString()
        } finally {
            @Suppress("DEPRECATION")
            runCatching { root.recycle() }
        }
    }

    private enum class WindowStackState {
        WPS_VISIBLE,
        WPS_NOT_VISIBLE,
        UNAVAILABLE
    }

    private fun shouldKeepOverlayFor(pkg: String): Boolean {
        if (pkg == packageName) return true
        if (pkg == "com.android.systemui") return true
        if (pkg == "com.huawei.hiwrite") return true
        if (pkg.contains("inputmethod", ignoreCase = true)) return true
        if (pkg.contains("keyboard", ignoreCase = true)) return true
        if (pkg.contains("capslite", ignoreCase = true)) return true
        if (pkg.contains("celia", ignoreCase = true) && pkg.contains("input", ignoreCase = true)) return true
        return false
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        isRunning = false
        if (activeInstance?.get() === this) {
            activeInstance = null
        }
        overlayController?.destroy()
        overlayController = null
        super.onDestroy()
    }

    companion object {
        private const val LINUX_WINDOW_ACTIVITY_TITLE = "LinuxWindowActivity"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        private var activeInstance: WeakReference<WpsForegroundAccessibilityService>? = null

        fun showOverlayIfRunning() {
            activeInstance?.get()?.overlayController?.showPill()
        }

        fun syncOverlayIfRunning() {
            activeInstance?.get()?.syncOverlayWithCurrentWindows()
        }
    }
}
