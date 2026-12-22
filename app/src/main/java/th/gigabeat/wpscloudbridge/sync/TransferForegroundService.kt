package th.gigabeat.wpscloudbridge.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import th.gigabeat.wpscloudbridge.MainActivity
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.WpsCloudBridgeApplication
import th.gigabeat.wpscloudbridge.appString

/**
 * Foreground Service keeping multi-file and cross-cloud Move/Copy/Delete operations alive
 * even when the user switches to WPS Office PC or minimizes the app.
 */
class TransferForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CANCEL -> {
                (application as? WpsCloudBridgeApplication)?.container?.transferManager?.cancel()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: appString(R.string.transfer_in_progress)
                val message = intent?.getStringExtra(EXTRA_MESSAGE).orEmpty()
                val progress = intent?.getIntExtra(EXTRA_PROGRESS, -1) ?: -1
                val notification = buildNotification(this, title, message, progress)
                val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else 0
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            }
        }
        return START_NOT_STICKY
    }

    companion object {
        const val CHANNEL_ID = "wps_cloud_bridge_transfer"
        const val NOTIFICATION_ID = 4103
        const val ACTION_START = "th.gigabeat.wpscloudbridge.action.TRANSFER_START"
        const val ACTION_STOP = "th.gigabeat.wpscloudbridge.action.TRANSFER_STOP"
        const val ACTION_CANCEL = "th.gigabeat.wpscloudbridge.action.TRANSFER_CANCEL"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_MESSAGE = "extra_message"
        const val EXTRA_PROGRESS = "extra_progress"

        fun ensureNotificationChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            val name = context.appString(R.string.transfer_notification_channel_name)
            val detail = context.appString(R.string.transfer_notification_channel_desc)
            if (existing == null || existing.name != name || existing.description != detail) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    name,
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = detail
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }

        fun buildNotification(
            context: Context,
            title: String,
            message: String,
            progressPercent: Int
        ): Notification {
            ensureNotificationChannel(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                1,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val cancelIntent = Intent(context, TransferForegroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            val cancelPending = PendingIntent.getService(
                context,
                2,
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_cloud_notification)
                .setContentTitle(title)
                .setContentText(message)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openPending)
                .setProgress(100, progressPercent.coerceIn(0, 100), progressPercent < 0)
                .addAction(0, context.appString(R.string.cancel), cancelPending)
                .build()
        }

        fun startOrUpdate(context: Context, title: String, message: String, progressPercent: Int) {
            val intent = Intent(context, TransferForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_MESSAGE, message)
                putExtra(EXTRA_PROGRESS, progressPercent)
            }
            try {
                context.startForegroundService(intent)
            } catch (_: Exception) {
                // Fallback to direct notification update if FGS launch is restricted
                runCatching {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(NOTIFICATION_ID, buildNotification(context, title, message, progressPercent))
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, TransferForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                runCatching {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.cancel(NOTIFICATION_ID)
                }
            }
        }
    }
}
