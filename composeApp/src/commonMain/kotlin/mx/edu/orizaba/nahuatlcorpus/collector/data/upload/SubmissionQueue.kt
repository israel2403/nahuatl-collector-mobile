package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import kotlinx.coroutines.flow.Flow
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft

/** Upload state of a saved contribution. */
enum class SubmissionState { QUEUED, UPLOADING, SUBMITTED, NEEDS_ATTENTION }

data class Submission(
    val contributionId: String,
    val nahuatlText: String,
    val state: SubmissionState,
    /** The recording service's contribution resource attribute, once available. */
    val publicCode: String? = null,
    val problem: String? = null,
)

/**
 * Background upload of completed drafts (create → 3 takes → submit, idempotent, retried with backoff,
 * survives restarts). Implementation: WorkManager on Android.
 */
interface SubmissionQueue {
    /** Takes ownership of a complete draft and its audio files. */
    suspend fun enqueue(accountId: String, draft: RecordingDraft)

    fun submissions(accountId: String): Flow<List<Submission>>
}
