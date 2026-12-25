package th.gigabeat.wpscloudbridge.overlay

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.WpsCloudBridgeApplication
import th.gigabeat.wpscloudbridge.appString

class FloatingPillTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch {
            val enabled = withContext(Dispatchers.IO) {
                (applicationContext as WpsCloudBridgeApplication)
                    .container
                    .settingsRepository
                    .settingsFlow
                    .first()
                    .floatingPillEnabled
            }
            updateTile(enabled)
        }
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            val repo = (applicationContext as WpsCloudBridgeApplication).container.settingsRepository
            val next = withContext(Dispatchers.IO) {
                val current = repo.settingsFlow.first().floatingPillEnabled
                val toggled = !current
                repo.setFloatingPillEnabled(toggled)
                toggled
            }
            updateTile(next)
            if (next) {
                WpsForegroundAccessibilityService.syncOverlayIfRunning()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun updateTile(enabled: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = appString(R.string.floating_pill_tile_label)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = appString(if (enabled) R.string.tile_on else R.string.tile_off)
        }
        tile.updateTile()
    }

    companion object {
        fun requestUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context,
                    ComponentName(context, FloatingPillTileService::class.java)
                )
            }
        }
    }
}
