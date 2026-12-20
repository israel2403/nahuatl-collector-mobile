package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.DraftMetadata
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.DraftTake

data class GrantStatus(val deadlines: List<Instant> = emptyList(), val ended: Boolean = false)

/** Upload state of a saved contribution. */
enum class SubmissionState { SAVED, QUEUED, UPLOADING, SUBMITTED, NEEDS_ATTENTION }

data class Submission(
    val contributionId: String,
    val nahuatlText: String,
    val state: SubmissionState,
    /** The recording service's contribution resource attribute, once available. */
    val publicCode: String? = null,
    val problem: String? = null,
    val createdAt: Long = 0,
    /** Word or phrase; null for rows whose snapshot cannot be read. */
    val kind: ContributionKind? = null,
    val spanishText: String? = null,
    val takeCount: Int = 0,
    /** Audio kept on the phone until the server has it, in take order; empty once sent. */
    val takeFiles: List<String> = emptyList(),
    val metadata: DraftMetadata? = null,
    val takes: List<DraftTake> = emptyList(),
)

/**
 * Background upload of completed drafts (create → 3 takes → submit, idempotent, retried with backoff,
 * survives restarts). Implementation: WorkManager on Android.
 */
interface SubmissionQueue {
    fun grantStatus(): Flow<GrantStatus> = flowOf(GrantStatus())

    /** Takes ownership of a complete draft and its audio files. */
    suspend fun enqueue(accountId: String, draft: RecordingDraft)

    fun submissions(accountId: String): Flow<List<Submission>>

    suspend fun retryNow(accountId: String, ids: Set<String>? = null)
    suspend fun send(accountId: String, ids: Collection<String>)
    /** Return a rejected recording to saved items for explicit resubmission. */
    suspend fun replaceVariant(accountId: String, id: String, code: String) = Unit

    suspend fun sendAll(accountId: String)

    /** The owner of each outstanding record, excluding permanently expired uploads. */
    fun unsentOwners(): Flow<List<String>> = flowOf(emptyList())
}

internal val Submission.canRetry: Boolean
    get() = when (state) {
        SubmissionState.QUEUED -> true
        SubmissionState.NEEDS_ATTENTION -> ErrorCode.entries.firstOrNull { it.name == problem }?.let {
            it.httpStatus >= 500 || it == ErrorCode.TOO_MANY_REQUESTS || it == ErrorCode.VERSION_CONFLICT
        } == true
        else -> false
    }
