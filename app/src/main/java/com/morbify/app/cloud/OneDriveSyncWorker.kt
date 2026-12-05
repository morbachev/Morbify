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
        val verifyAll = inputData.getBoolean(CloudSyncRuntime.WORK_INPUT_VERIFY_ALL, false)
        return when (CloudSyncRuntime.runWorkerSync(verifyAll)) {
            is SyncRunResult.Retry -> Result.retry()
            else -> Result.success()
        }
    }
}
