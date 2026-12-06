package com.morbify.app.cloud

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.morbify.app.cloud.sync.SyncRunResult

class OneDriveSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        CloudSyncRuntime.initialize(applicationContext)
        return when (CloudSyncRuntime.runWorkerSync()) {
            is SyncRunResult.Retry -> Result.retry()
            else -> Result.success()
        }
    }
}
