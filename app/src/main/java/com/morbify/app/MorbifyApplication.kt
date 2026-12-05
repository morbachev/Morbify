package com.morbify.app

import android.app.Application
import com.morbify.app.cloud.CloudSyncRuntime
import com.morbify.app.diagnostics.DiagnosticRepository
import com.morbify.app.history.PlaybackHistoryRuntime

class MorbifyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DiagnosticRepository.initialize(this)
        PlaybackHistoryRuntime.initialize(this)
        CloudSyncRuntime.initialize(this)
    }
}
