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
 * Hardened Android 12–16 (targetSdk 36) dataSync foreground service.
 * Avoids startService()/startForegroundService() races by posting progress/completion
 * updates directly via NotificationManager, handles startForeground failures safely
 * with stopSelf(), and overrides onTimeout() for Android 15/16 compliance.
 */
class PipelineForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return try {
            when (intent?.action) {
                ACTION_STOP -> {
                    shutdownCleanly()
                    START_NOT_STICKY
                }
                else -> {
                    val title = intent?.getStringExtra(EXTRA_TITLE) ?: "ClipMint processing"
                    val text = intent?.getStringExtra(EXTRA_TEXT) ?: "Working..."
                    acquireWakeLock()
                    val notification = buildNotification(this, title, text, 0, indeterminate = true)
                    val started = try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            startForeground(
                                NOTIFICATION_ID,
                                notification,
                                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                            )
                        } else {
                            startForeground(NOTIFICATION_ID, notification)
                        }
                        true
                    } catch (_: Throwable) {
                        false
                    }
                    if (!started) {
                        // Crucial on Android 12+: stop immediately if startForeground failed
                        // so the OS never throws ForegroundServiceDidNotStartInTimeException.
                        shutdownCleanly()
                    } else {
                        isForegroundActive = true
                    }
                    START_NOT_STICKY
                }
            }
        } catch (_: Throwable) {
            shutdownCleanly()
            START_NOT_STICKY
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        shutdownCleanly()
    }

    override fun onDestroy() {
        isRunning = false
        isForegroundActive = false
        releaseWakeLock()
        super.onDestroy()
    }

    private fun shutdownCleanly() {
        releaseWakeLock()
        isForegroundActive = false
        isRunning = false
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
            // Ignore
        }
        try {
            stopSelf()
        } catch (_: Throwable) {
            // Ignore
        }
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ClipMint::PipelineWakeLock").apply {
                setReferenceCounted(false)
                acquire(60L * 60L * 1000L) // Max 1 hour safety timeout
            }
        } catch (_: Throwable) {
            wakeLock = null
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Throwable) {
            // Ignore
        }
        wakeLock = null
    }

    companion object {
        private const val CHANNEL_ID = "clipmint_pipeline"
        private const val NOTIFICATION_ID = 4201
        private const val DONE_NOTIFICATION_ID = 4202
        const val ACTION_START = "com.example.clipmint.PIPELINE_START"
        const val ACTION_STOP = "com.example.clipmint.PIPELINE_STOP"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"

        @Volatile
        private var isRunning: Boolean = false

        @Volatile
        private var isForegroundActive: Boolean = false

        fun ensureChannel(context: Context) {
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(
                            CHANNEL_ID,
                            "ClipMint Processing",
                            NotificationManager.IMPORTANCE_LOW
                        ).apply {
                            description = "Shows download, audio extraction, ranking, and rendering progress."
                        }
                    )
                }
            } catch (_: Throwable) {
                // Ignore if notification service is unavailable
            }
        }

        private fun buildNotification(
            context: Context,
            title: String,
            text: String,
            progress: Int,
            indeterminate: Boolean,
            ongoing: Boolean = true
        ): Notification {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title.take(80))
                .setContentText(text.take(180))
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

        fun start(context: Context, title: String, text: String) {
            val appCtx = context.applicationContext
            ensureChannel(appCtx)
            if (isForegroundActive) {
                // Already running as foreground — just update the notification directly
                // to avoid stop/start race crashes on Android 12–16.
                update(appCtx, title, text, 0)
                return
            }
            val intent = Intent(appCtx, PipelineForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, text)
            }
            try {
                appCtx.startForegroundService(intent)
            } catch (_: Throwable) {
                // Android may restrict FGS start from certain states; continue without crashing.
            }
        }

        fun update(context: Context, title: String, text: String, progress: Int) {
            try {
                val appCtx = context.applicationContext
                ensureChannel(appCtx)
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val notif = buildNotification(appCtx, title, text, progress, indeterminate = progress <= 0)
                nm.notify(NOTIFICATION_ID, notif)
            } catch (_: Throwable) {
                // Non-fatal notification failure
            }
        }

        fun finish(context: Context, title: String, text: String) {
            val appCtx = context.applicationContext
            try {
                ensureChannel(appCtx)
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.notify(
                    DONE_NOTIFICATION_ID,
                    buildNotification(appCtx, title, text, 100, indeterminate = false, ongoing = false)
                )
            } catch (_: Throwable) {
                // Non-fatal
            }
            stop(appCtx)
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            try {
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(NOTIFICATION_ID)
            } catch (_: Throwable) {
                // Ignore
            }
            if (isRunning || isForegroundActive) {
                try {
                    appCtx.stopService(Intent(appCtx, PipelineForegroundService::class.java))
                } catch (_: Throwable) {
                    // Ignore
                }
            }
            isRunning = false
            isForegroundActive = false
        }
    }
}
