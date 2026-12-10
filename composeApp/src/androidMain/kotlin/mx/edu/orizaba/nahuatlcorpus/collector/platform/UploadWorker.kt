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
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.ProcessResult
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.UploadScheduler

/** One upload attempt for one contribution; WorkManager retries it with backoff and after reboots. */
class UploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_CONTRIBUTION) ?: return Result.failure()
        if (!uploadStateLock.withLock { activeUploads.add(id) }) return Result.retry()
        return try {
            when (CollectorServices.get(applicationContext).queue.process(id)) {
                ProcessResult.DONE -> Result.success()
                ProcessResult.RETRY -> Result.retry()
            }
        } finally {
            withContext(NonCancellable) { uploadStateLock.withLock { activeUploads.remove(id) } }
        }
    }

    internal companion object {
        const val KEY_CONTRIBUTION = "contributionId"
    }
}

/** Announces metadata only. Its unique work never clears or replaces an upload. */
class AnnounceWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(UploadWorker.KEY_CONTRIBUTION) ?: return Result.failure()
        return when (CollectorServices.get(applicationContext).queue.announce(id)) {
            ProcessResult.DONE -> Result.success()
            ProcessResult.RETRY -> Result.retry()
        }
    }
}

// If WorkManager starts a worker between the state lookup and replacement, the worker
// waits here before touching the queue or the server.
private val uploadStateLock = Mutex()
private val activeUploads = mutableSetOf<String>()

internal fun policyFor(state: WorkInfo.State?): ExistingWorkPolicy =
    if (state == WorkInfo.State.RUNNING) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE

internal class WorkManagerUploadScheduler(private val context: Context) : UploadScheduler {
    override fun schedule(contributionId: String) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            workName(contributionId), ExistingWorkPolicy.KEEP, request(contributionId, expedited = false),
        )
    }

    override fun scheduleAnnounce(contributionId: String) {
        val request = OneTimeWorkRequestBuilder<AnnounceWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(UploadWorker.KEY_CONTRIBUTION to contributionId))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("announce-$contributionId", ExistingWorkPolicy.KEEP, request)
    }

    override suspend fun scheduleNow(contributionId: String) {
        uploadStateLock.withLock {
            if (contributionId in activeUploads) return
            val manager = WorkManager.getInstance(context)
            val name = workName(contributionId)
            val states = manager.getWorkInfosForUniqueWorkFlow(name).first()
            // Unique work can include historical attempts. Any RUNNING entry takes precedence.
            val state = states.firstOrNull { it.state == WorkInfo.State.RUNNING }?.state ?: states.firstOrNull()?.state
            val policy = policyFor(state)
            if (policy == ExistingWorkPolicy.REPLACE) {
                withContext(NonCancellable) {
                    manager.enqueueUniqueWork(name, policy, request(contributionId, expedited = true)).await()
                }
            }
        }
    }

    private fun workName(contributionId: String) = "upload-$contributionId"

    private fun request(contributionId: String, expedited: Boolean) =
        OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(UploadWorker.KEY_CONTRIBUTION to contributionId))
            .addTag("upload")
            .apply {
                if (expedited && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
            }
            .build()
}
