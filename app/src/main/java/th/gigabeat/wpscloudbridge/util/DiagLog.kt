package th.gigabeat.wpscloudbridge.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import android.view.InputDevice
import android.view.WindowManager
import androidx.core.content.ContextCompat
import th.gigabeat.wpscloudbridge.appLanguage
import th.gigabeat.wpscloudbridge.data.local.AppSettings
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.overlay.WpsForegroundAccessibilityService
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** Lightweight privacy-safe in-memory diagnostic log & device snapshot for troubleshooting. */
object DiagLog {
    private const val MAX_ENTRIES = 120
    private val buffer = ArrayDeque<String>(MAX_ENTRIES)
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    data class Snapshot(
        val settings: AppSettings,
        val accountProviders: List<CloudProviderType>,
        val trackedFiles: List<TrackedFileEntity>,
        val recentSyncLogs: List<SyncLogEntity>,
        val cacheSizeBytes: Long
    )

    @Synchronized
    fun log(tag: String, message: String?) {
        var safeMsg = (message ?: "").replace('\n', ' ').replace('\r', ' ')
        if (safeMsg.length > 240) safeMsg = safeMsg.substring(0, 240) + "…"
        val time = timeFmt.format(Date())
        val line = "$time [$tag] $safeMsg"
        if (buffer.size >= MAX_ENTRIES) buffer.removeFirst()
        buffer.addLast(line)
        Log.d("WPSCloudBridge", "[$tag] $safeMsg")
    }

    fun buildReport(
        context: Context,
        snapshot: Snapshot,
        liveProbeEvents: List<String> = emptyList()
    ): String {
        val sb = StringBuilder()
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        sb.append("=== WPS Cloud Bridge Diagnostics ===\n")
        sb.append("Generated: ").append(now).append('\n')

        runCatching {
            val pi = context.packageManager.getPackageInfo(context.packageName, 0)
            sb.append("App: ").append(pi.versionName).append(" (code ").append(pi.longVersionCode).append(")\n")
        }

        sb.append("\n--- Device ---\n")
        sb.append("Manufacturer: ").append(Build.MANUFACTURER).append('\n')
        sb.append("Brand / Model: ").append(Build.BRAND).append(" / ").append(Build.MODEL).append('\n')
        sb.append("Device / Product: ").append(Build.DEVICE).append(" / ").append(Build.PRODUCT).append('\n')
        sb.append("Display: ").append(Build.DISPLAY).append('\n')
        sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        val hmos = sysProp("hw_sc.build.platform.version")
        val emui = sysProp("ro.build.version.emui")
        if (hmos.isNotEmpty()) sb.append("HarmonyOS: ").append(hmos).append('\n')
        if (emui.isNotEmpty()) sb.append("EMUI: ").append(emui).append('\n')

        val dm = context.resources.displayMetrics
        val wm = context.getSystemService(WindowManager::class.java)
        val refreshHz = runCatching {
            if (Build.VERSION.SDK_INT >= 30) context.display?.refreshRate else @Suppress("DEPRECATION") wm?.defaultDisplay?.refreshRate
        }.getOrNull()
        sb.append("Screen: ").append(dm.widthPixels).append('x').append(dm.heightPixels)
            .append(" @ ").append(dm.densityDpi).append("dpi")
        if (refreshHz != null && refreshHz > 0f) {
            sb.append(", refresh=").append(String.format(Locale.US, "%.1fHz", refreshHz))
        }
        sb.append('\n')

        sb.append("\n--- Permissions & Services ---\n")
        val allFiles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true
        val overlay = Settings.canDrawOverlays(context)
        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val canInstallApk = if (Build.VERSION.SDK_INT >= 26) context.packageManager.canRequestPackageInstalls() else true
        val wpsVersion = runCatching {
            val pi = context.packageManager.getPackageInfo("com.huawei.hsl", 0)
            "${pi.versionName} (${pi.longVersionCode})"
        }.getOrNull() ?: "not installed"

        sb.append("All Files Access: ").append(allFiles).append('\n')
        sb.append("Overlay (canDrawOverlays): ").append(overlay).append('\n')
        sb.append("WPS Foreground A11y: ").append(WpsForegroundAccessibilityService.isRunning).append('\n')
        sb.append("Notifications: ").append(notifications).append('\n')
        sb.append("Install Unknown Apps: ").append(canInstallApk).append('\n')
        sb.append("WPS Office PC (com.huawei.hsl): ").append(wpsVersion).append('\n')

        sb.append("\n--- Bridge & Sync Status (Privacy-Safe) ---\n")
        val providerCounts = snapshot.accountProviders.groupingBy { it.name }.eachCount()
        sb.append("Accounts: ").append(if (providerCounts.isEmpty()) "none" else providerCounts.entries.joinToString { "${it.key}=${it.value}" }).append('\n')
        val tracked = snapshot.trackedFiles
        val synced = tracked.count { it.syncStatus == SyncStatus.SYNCED }
        val pending = tracked.count { it.syncStatus == SyncStatus.PENDING_UPLOAD || it.syncStatus == SyncStatus.UPLOADING }
        val conflicts = tracked.count { it.syncStatus == SyncStatus.CONFLICT }
        val errors = tracked.count { it.syncStatus == SyncStatus.ERROR }
        val starred = tracked.count { it.isPinned }
        sb.append("Tracked files: total=").append(tracked.size)
            .append(", synced=").append(synced)
            .append(", pending=").append(pending)
            .append(", conflict=").append(conflicts)
            .append(", error=").append(errors)
            .append(", starred=").append(starred).append('\n')

        val s = snapshot.settings
        val themeLabel = when (s.darkTheme) {
            true -> "dark"
            false -> "light"
            null -> "system"
        }
        sb.append("Settings: theme=").append(themeLabel)
            .append(", language=").append(context.appLanguage().name.lowercase(Locale.US))
            .append(", viewMode=").append(s.fileViewMode)
            .append(", debounceMs=").append(s.debounceMillis)
            .append(", cacheMaxAgeDays=").append(s.cacheMaxAgeDays)
            .append(", cacheMaxSizeMb=").append(s.cacheMaxSizeMb)
            .append(", cacheUsed=").append(FileUtils.formatBytes(snapshot.cacheSizeBytes)).append('\n')

        sb.append("\n--- Connected Keyboard / Stylus / Touchpad Devices ---\n")
        var found = 0
        for (id in InputDevice.getDeviceIds()) {
            val dev = InputDevice.getDevice(id) ?: continue
            if (dev.isVirtual) continue
            val name = dev.name ?: ""
            val lower = name.lowercase(Locale.ROOT)
            val src = dev.sources
            val interesting = (src and InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS ||
                (src and InputDevice.SOURCE_BLUETOOTH_STYLUS) == InputDevice.SOURCE_BLUETOOTH_STYLUS ||
                (src and InputDevice.SOURCE_TOUCHPAD) == InputDevice.SOURCE_TOUCHPAD ||
                (src and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD && dev.isExternal ||
                lower.contains("pen") || lower.contains("stylus") ||
                lower.contains("pencil") || lower.contains("glide") ||
                lower.contains("touchpad") || lower.contains("keyboard")
            if (!interesting) continue
            found++
            sb.append("• [").append(id).append("] ").append(name)
                .append(" (vid=").append(String.format(Locale.US, "%04x", dev.vendorId))
                .append(", pid=").append(String.format(Locale.US, "%04x", dev.productId))
                .append(", ext=").append(dev.isExternal)
                .append(", src=0x").append(Integer.toHexString(src)).append(")\n")
        }
        if (found == 0) sb.append("(none detected)\n")

        if (liveProbeEvents.isNotEmpty()) {
            sb.append("\n--- Live Keyboard / Input Probe ---\n")
            for (ev in liveProbeEvents) {
                sb.append(ev).append('\n')
            }
        }

        sb.append("\n--- Recent Sync Events (Redacted) ---\n")
        val recentSync = snapshot.recentSyncLogs.take(25)
        if (recentSync.isEmpty()) {
            sb.append("(no sync events yet)\n")
        } else {
            val syncTimeFmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
            for (entry in recentSync) {
                val ext = entry.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val fileType = if (ext.isNotEmpty() && ext.length <= 8 && ext != entry.fileName.lowercase(Locale.ROOT)) ".$ext" else "file"
                sb.append(syncTimeFmt.format(Date(entry.timestamp)))
                    .append(" [").append(entry.action.name).append(']')
                    .append(if (entry.success) " OK" else " FAIL")
                    .append(" (").append(fileType).append(')')
                if (!entry.success && entry.message.isNotBlank()) {
                    val safeErr = entry.message.replace('\n', ' ').take(120)
                    sb.append(" — ").append(safeErr)
                }
                sb.append('\n')
            }
        }

        sb.append("\n--- Recent App Events ---\n")
        synchronized(this) {
            if (buffer.isEmpty()) {
                sb.append("(no events yet)\n")
            } else {
                for (entry in buffer) {
                    sb.append(entry).append('\n')
                }
            }
        }
        return sb.toString()
    }

    private fun sysProp(key: String): String = runCatching {
        val sp = Class.forName("android.os.SystemProperties")
        val get = sp.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, key, "") as? String)?.trim().orEmpty()
    }.getOrDefault("")
}
