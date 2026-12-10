package mx.edu.orizaba.nahuatlcorpus.collector.data.draft

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.FlowEvent
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.FlowResult
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingFlow

/**
 * Applies flow events and saves the result before returning, so whatever the contributor sees is
 * already on disk. Files are deleted only after the draft that no longer references them is
 * saved (a crash in between leaves an orphan file, cleaned by [restore], never a dangling reference).
 */
class DraftRepository(
    private val store: DraftStore,
    private val files: DraftFiles,
    private val newContributionId: () -> String,
    private val now: () -> Long,
) {
    private val mutex = Mutex()

    /** Loads the account's draft after a restart, recovering an interrupted recording. */
    suspend fun restore(accountId: String): RecordingDraft? = mutex.withLock {
        val stored = store.load(accountId)
        if (stored == null) {
            files.deleteAllExcept(accountId, emptySet())
            return null
        }
        val recovered = RecordingFlow.recover(stored)
        if (recovered != stored) store.save(accountId, recovered)
        files.deleteAllExcept(accountId, recovered.files)
        recovered
    }

    /** Starts a new draft, discarding any previous one and its audio. */
    suspend fun start(accountId: String): RecordingDraft = mutex.withLock {
        val previous = store.load(accountId)
        val draft = RecordingDraft(contributionId = newContributionId(), updatedAtEpochMs = now())
        store.save(accountId, draft)
        previous?.let { files.delete(it.files) }
        draft
    }

    /** Applies [event]; on success the new draft is saved before it is returned. */
    suspend fun apply(accountId: String, current: RecordingDraft, event: FlowEvent): FlowResult = mutex.withLock {
        val result = RecordingFlow.reduce(current, event, now())
        if (result is FlowResult.Moved) {
            store.save(accountId, result.draft)
            files.delete(RecordingFlow.orphanedFiles(current, result.draft))
        }
        result
    }

    /** Replaces the draft after background work (take analysis) without a flow event. */
    suspend fun update(accountId: String, draft: RecordingDraft) = mutex.withLock { store.save(accountId, draft.copy(updatedAtEpochMs = now())) }

    /** Removes the draft. With [keepFiles] the audio stays (it was handed to the upload queue). */
    suspend fun discard(accountId: String, draft: RecordingDraft, keepFiles: Boolean) = mutex.withLock {
        store.delete(accountId)
        if (!keepFiles) files.delete(draft.files)
    }
}
