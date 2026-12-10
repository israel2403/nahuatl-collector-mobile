package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftCodec
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.SubmissionDao
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.SubmissionEntity
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft

/** Runs [PersistentSubmissionQueue.process] in the background (Android: WorkManager), retrying with backoff. */
interface UploadScheduler {
    fun schedule(contributionId: String)
    suspend fun scheduleNow(contributionId: String) = schedule(contributionId)
}

/** Owns the audio of queued contributions, outside the draft folder that new drafts clean up. */
interface SubmissionFiles {
    /** Moves the confirmed takes to queue storage; returns the draft pointing at the moved files. */
    suspend fun archive(accountId: String, draft: RecordingDraft): RecordingDraft

    /** Deletes the queued audio once the server has it. */
    suspend fun release(accountId: String, contributionId: String)
}

/** What the background job should do after [PersistentSubmissionQueue.process]. */
enum class ProcessResult { DONE, RETRY }

/**
 * The upload queue, stored in Room so it survives restarts. A contribution is only uploaded with the
 * tokens of its own account: when someone else is signed in it waits until its owner signs in again.
 */
class PersistentSubmissionQueue(
    private val dao: SubmissionDao,
    private val files: SubmissionFiles,
    private val scheduler: UploadScheduler,
    private val uploader: ContributionUploader,
    private val signedInAccount: () -> String?,
    private val nowMs: () -> Long,
) : SubmissionQueue {
    private val lock = Mutex()

    override suspend fun enqueue(accountId: String, draft: RecordingDraft) {
        lock.withLock {
            if (dao.find(draft.contributionId) != null) return
            val archived = files.archive(accountId, draft)
            dao.insert(
                SubmissionEntity(
                    contributionId = archived.contributionId,
                    accountId = accountId,
                    nahuatlText = archived.metadata.nahuatlText.trim(),
                    state = SubmissionState.QUEUED.name,
                    publicCode = null,
                    problem = null,
                    schemaVersion = DraftCodec.SCHEMA_VERSION,
                    snapshot = DraftCodec.encode(archived),
                    createdAt = nowMs(),
                ),
            )
        }
        scheduler.schedule(draft.contributionId)
    }

    override fun submissions(accountId: String): Flow<List<Submission>> = dao.observe(accountId).map { rows ->
        rows.map { it.toSubmission() }
    }

    override suspend fun retryNow(accountId: String) {
        if (signedInAccount() != accountId) return
        val ids = lock.withLock {
            dao.observe(accountId).first().filter { it.toSubmission().canRetry }.map { row ->
                if (state(row.state) == SubmissionState.NEEDS_ATTENTION) {
                    dao.update(row.contributionId, SubmissionState.QUEUED.name, row.publicCode, null)
                }
                row.contributionId
            }
        }
        for (id in ids) scheduler.scheduleNow(id)
    }

    private fun SubmissionEntity.toSubmission(): Submission {
        val draft = DraftCodec.decode(snapshot, schemaVersion)
        val takes = draft?.confirmedTakes.orEmpty().sortedBy { it.number }
        return Submission(contributionId, nahuatlText, state(state), publicCode, problem, createdAt,
            kind = draft?.kind, spanishText = draft?.metadata?.spanishText?.takeIf { it.isNotBlank() },
            takeCount = takes.size, takeFiles = takes.map { it.filePath })
    }

    /** Schedules every unfinished contribution of [accountId]; called when its owner signs in or opens the app. */
    suspend fun resume(accountId: String) {
        dao.pending(accountId).forEach(scheduler::schedule)
    }

    /** One upload attempt; called by the background job. */
    suspend fun process(contributionId: String): ProcessResult {
        val row = dao.find(contributionId) ?: return ProcessResult.DONE
        if (state(row.state) == SubmissionState.SUBMITTED || state(row.state) == SubmissionState.NEEDS_ATTENTION) {
            return ProcessResult.DONE
        }
        // Waits for its owner; [resume] schedules it again at their next sign-in.
        if (signedInAccount() != row.accountId) return ProcessResult.DONE
        val draft = DraftCodec.decode(row.snapshot, row.schemaVersion)
        if (draft == null) {
            dao.update(contributionId, SubmissionState.NEEDS_ATTENTION.name, null, "UNREADABLE_DRAFT")
            return ProcessResult.DONE
        }
        dao.update(contributionId, SubmissionState.UPLOADING.name, null, null)
        val result = try {
            uploader.upload(draft, Instant.fromEpochMilliseconds(row.createdAt).toString())
        } catch (failure: Exception) {
            // Includes cancellation (job stopped by the system): the row must not stay UPLOADING.
            dao.update(contributionId, SubmissionState.QUEUED.name, null, null)
            throw failure
        }
        return when (result) {
            is UploadResult.Submitted -> {
                dao.update(contributionId, SubmissionState.SUBMITTED.name, result.publicCode, null)
                files.release(row.accountId, contributionId)
                ProcessResult.DONE
            }
            UploadResult.RetryLater -> {
                dao.update(contributionId, SubmissionState.QUEUED.name, null, null)
                ProcessResult.RETRY
            }
            UploadResult.SignedOut -> {
                dao.update(contributionId, SubmissionState.QUEUED.name, null, null)
                ProcessResult.DONE
            }
            is UploadResult.Rejected -> {
                dao.update(contributionId, SubmissionState.NEEDS_ATTENTION.name, null, result.code?.name ?: "UNKNOWN")
                ProcessResult.DONE
            }
        }
    }

    private fun state(name: String) = SubmissionState.entries.firstOrNull { it.name == name } ?: SubmissionState.QUEUED
}
