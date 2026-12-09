package mx.edu.orizaba.nahuatlcorpus.collector.platform

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.ProcessResult
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.UploadScheduler

/** One upload attempt for one contribution; WorkManager retries it with backoff and after reboots. */
class UploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_CONTRIBUTION) ?: return Result.failure()
        return when (CollectorServices.get(applicationContext).queue.process(id)) {
            ProcessResult.DONE -> Result.success()
            ProcessResult.RETRY -> Result.retry()
        }
    }

    internal companion object {
        const val KEY_CONTRIBUTION = "contributionId"
    }
}

internal class WorkManagerUploadScheduler(private val context: Context) : UploadScheduler {
    override fun schedule(contributionId: String) = enqueue(contributionId, expedited = false)

    override fun scheduleNow(contributionId: String) = enqueue(contributionId, expedited = true)

    private fun enqueue(contributionId: String, expedited: Boolean) {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(UploadWorker.KEY_CONTRIBUTION to contributionId))
            .addTag("upload")
            .apply { if (expedited && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
            .build()
        // KEEP: an attempt already waiting (or backing off) for this contribution is enough.
        WorkManager.getInstance(context).enqueueUniqueWork("upload-$contributionId", ExistingWorkPolicy.KEEP, request)
    }
}
