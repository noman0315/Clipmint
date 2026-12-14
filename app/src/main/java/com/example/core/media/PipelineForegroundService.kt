package com.example.core.media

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity

/**
 * Lightweight Android 14/15+ dataSync foreground service that keeps the CPU awake
 * with a partial wake lock while downloading, extracting audio, or transcribing.
 */
class PipelineForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "ClipMint processing"
                val text = intent.getStringExtra(EXTRA_TEXT) ?: "Working..."
                val progress = intent.getIntExtra(EXTRA_PROGRESS, 0)
                val notif = buildNotification(title, text, progress, indeterminate = progress <= 0)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, notif)
                return START_NOT_STICKY
            }
            ACTION_NOTIFY_DONE -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "ClipMint finished"
                val text = intent.getStringExtra(EXTRA_TEXT) ?: "Transcript ready."
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(DONE_NOTIFICATION_ID, buildNotification(title, text, 100, indeterminate = false, ongoing = false))
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "ClipMint processing"
                val text = intent?.getStringExtra(EXTRA_TEXT) ?: "Starting pipeline..."
                acquireWakeLock()
                val notification = buildNotification(title, text, 0, indeterminate = true)
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(
                            NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                        )
                    } else {
                        startForeground(NOTIFICATION_ID, notification)
                    }
                } catch (_: Exception) {
                    // Safe fallback if Android blocks foreground start from background
                }
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ClipMint::PipelineWakeLock").apply {
            setReferenceCounted(false)
            acquire(60L * 60L * 1000L) // Max 1 hour safety timeout
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
            // Ignore
        }
        wakeLock = null
    }

    private fun buildNotification(
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean,
        ongoing: Boolean = true
    ): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                if (ongoing) {
                    setProgress(100, progress.coerceIn(0, 100), indeterminate)
                }
            }
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "clipmint_pipeline"
        private const val NOTIFICATION_ID = 4201
        private const val DONE_NOTIFICATION_ID = 4202
        const val ACTION_START = "com.example.clipmint.PIPELINE_START"
        const val ACTION_UPDATE = "com.example.clipmint.PIPELINE_UPDATE"
        const val ACTION_STOP = "com.example.clipmint.PIPELINE_STOP"
        const val ACTION_NOTIFY_DONE = "com.example.clipmint.PIPELINE_DONE"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        const val EXTRA_PROGRESS = "progress"

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "ClipMint Processing",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Shows download, audio extraction, and transcription progress."
                    }
                )
            }
        }

        fun start(context: Context, title: String, text: String) {
            val intent = Intent(context, PipelineForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, text)
            }
            try {
                context.startForegroundService(intent)
            } catch (_: Exception) {
                // Ignore if restricted
            }
        }

        fun update(context: Context, title: String, text: String, progress: Int) {
            val intent = Intent(context, PipelineForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_PROGRESS, progress)
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                // Ignore
            }
        }

        fun finish(context: Context, title: String, text: String) {
            val intent = Intent(context, PipelineForegroundService::class.java).apply {
                action = ACTION_NOTIFY_DONE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, text)
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                // Ignore
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, PipelineForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                // Ignore
            }
        }
    }
}
