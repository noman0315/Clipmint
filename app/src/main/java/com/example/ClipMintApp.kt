package com.example

import android.app.Application
import com.example.data.local.AppDatabase
import com.example.data.local.SettingsRepository

class ClipMintApp : Application() {
    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var database: AppDatabase
        private set

    override fun onCreate() {
        super.onCreate()
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val trace = android.util.Log.getStackTraceString(throwable).take(16_000)
                java.io.File(filesDir, "last_crash.txt").writeText(
                    "time=${System.currentTimeMillis()} thread=${thread.name}\n$trace"
                )
            } catch (_: Throwable) {
                // Ignore logger errors
            } finally {
                prevHandler?.uncaughtException(thread, throwable)
            }
        }
        settingsRepository = SettingsRepository(this)
        database = AppDatabase.getInstance(this)
        Thread({
            try {
                com.example.core.render.CaptionFontManager.ensureFontsInstalled(this)
            } catch (_: Throwable) {
                // Retry automatically inside MediaEngineManager / ClipRenderer if needed
            }
        }, "clipmint_font_init").apply {
            isDaemon = true
            start()
        }
    }
}
