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
import th.gigabeat.wpscloudbridge.appString

/**
 * Lightweight dataSync Foreground Service started ONLY while active cloud uploads/downloads run,
 * stopping immediately when idle to stay compliant with Android 14 FGS limits.
 */
class SyncForegroundService : Service() {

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
            else -> {
                val message = intent?.getStringExtra(EXTRA_MESSAGE) ?: appString(R.string.syncing_cloud)
                val notification = buildNotification(this, message)
                val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else 0
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            }
        }
        return START_NOT_STICKY
    }

    companion object {
        const val CHANNEL_ID = "wps_cloud_bridge_sync"
        const val NOTIFICATION_ID = 4102
        const val ACTION_START = "th.gigabeat.wpscloudbridge.action.SYNC_START"
        const val ACTION_STOP = "th.gigabeat.wpscloudbridge.action.SYNC_STOP"
        const val EXTRA_MESSAGE = "extra_message"

        fun ensureNotificationChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            val name = context.appString(R.string.sync_notification_channel_name)
            val detail = context.appString(R.string.sync_notification_channel_desc)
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

        fun buildNotification(context: Context, message: String): Notification {
            ensureNotificationChannel(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_cloud_notification)
                .setContentTitle("WPS Cloud Bridge")
                .setContentText(message)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pendingIntent)
                .build()
        }

        fun start(context: Context, message: String) {
            val intent = Intent(context, SyncForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_MESSAGE, message)
            }
            try {
                context.startForegroundService(intent)
            } catch (_: Exception) {
                // App may be background-restricted; WorkManager still runs the upload safely
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, SyncForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                // Ignore if already stopped
            }
        }
    }
}
