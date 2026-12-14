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
        settingsRepository = SettingsRepository(this)
        database = AppDatabase.getInstance(this)
    }
}
