package th.gigabeat.wpscloudbridge.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import th.gigabeat.wpscloudbridge.WpsCloudBridgeApplication

class SyncUploadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val localKey = inputData.getString(KEY_LOCAL_KEY) ?: return Result.failure()
        val forceOverwrite = inputData.getBoolean(KEY_FORCE_OVERWRITE, false)
        val container = (applicationContext as WpsCloudBridgeApplication).container

        return when (container.syncCoordinator.performUploadNow(localKey, forceOverwrite)) {
            SyncCoordinator.UploadOutcome.Uploaded,
            SyncCoordinator.UploadOutcome.SkippedUnchanged,
            SyncCoordinator.UploadOutcome.ConflictDetected,
            SyncCoordinator.UploadOutcome.NotFound -> Result.success()
            SyncCoordinator.UploadOutcome.RetryLater -> Result.retry()
            SyncCoordinator.UploadOutcome.Failed -> {
                if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
            }
        }
    }

    companion object {
        const val KEY_LOCAL_KEY = "local_key"
        const val KEY_FORCE_OVERWRITE = "force_overwrite"
        private const val MAX_RETRIES = 4
    }
}
