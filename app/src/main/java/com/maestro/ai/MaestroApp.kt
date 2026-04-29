package com.maestro.ai

import android.app.Application
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.repository.MusicRepository

class MaestroApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        PrefsManager.init(this)
        // Sync persisted Last.fm key to repository
        MusicRepository.lastFmApiKey = PrefsManager.lastFmApiKey
    }

    companion object {
        lateinit var instance: MaestroApp
            private set
    }
}
