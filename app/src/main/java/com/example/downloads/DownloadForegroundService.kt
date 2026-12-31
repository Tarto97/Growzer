package com.example.downloads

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
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Lightweight dataSync Foreground Service keeping active segmented downloads alive
 * when the user switches browser tabs or minimizes Growzer. Respects Android 13+
 * notification permission restrictions and stops itself as soon as no active tasks remain.
 */
class DownloadForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val activeCount = intent?.getIntExtra(EXTRA_ACTIVE_COUNT, 0) ?: 0
        if (activeCount <= 0) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val label = intent?.getStringExtra(EXTRA_LABEL).orEmpty().ifBlank { "Downloading files..." }
        val progress = intent?.getIntExtra(EXTRA_PROGRESS, 0)?.coerceIn(0, 100) ?: 0

        val notification = buildNotification(this, activeCount, label, progress)

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            isRunning = true
        } catch (_: Exception) {
            isRunning = false
            // Gracefully avoid crashing if background start restrictions apply on newer OS builds
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "growzer_downloads"
        const val NOTIFICATION_ID = 4201
        private const val ACTION_UPDATE = "com.example.downloads.ACTION_UPDATE"
        private const val ACTION_STOP = "com.example.downloads.ACTION_STOP"
        private const val EXTRA_ACTIVE_COUNT = "active_count"
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_PROGRESS = "progress"
        private const val UPDATE_THROTTLE_MS = 750L

        @Volatile
        private var isRunning: Boolean = false

        @Volatile
        private var lastUpdateMs: Long = 0L

        private fun buildNotification(
            context: Context,
            activeCount: Int,
            label: String,
            progress: Int
        ): android.app.Notification {
            ensureChannel(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentPending = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(if (activeCount == 1) "Growzer Download" else "Growzer · $activeCount downloads")
                .setContentText(label)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setContentIntent(contentPending)
                .setProgress(100, progress, progress == 0)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Downloads",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Shows progress for active Growzer downloads"
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        fun updateStatus(context: Context, activeCount: Int, label: String, progressPercent: Int) {
            try {
                if (activeCount <= 0) {
                    if (isRunning) {
                        isRunning = false
                        val stopIntent = Intent(context, DownloadForegroundService::class.java).apply {
                            action = ACTION_STOP
                        }
                        context.stopService(stopIntent)
                    }
                    return
                }
                val now = System.currentTimeMillis()
                if (isRunning) {
                    if (now - lastUpdateMs < UPDATE_THROTTLE_MS) return
                    lastUpdateMs = now
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    if (nm != null) {
                        nm.notify(NOTIFICATION_ID, buildNotification(context, activeCount, label, progressPercent.coerceIn(0, 100)))
                        return
                    }
                }
                lastUpdateMs = now
                val intent = Intent(context, DownloadForegroundService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_ACTIVE_COUNT, activeCount)
                    putExtra(EXTRA_LABEL, label)
                    putExtra(EXTRA_PROGRESS, progressPercent)
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // Non-fatal on restricted background contexts or JVM unit tests
            }
        }
    }
}
