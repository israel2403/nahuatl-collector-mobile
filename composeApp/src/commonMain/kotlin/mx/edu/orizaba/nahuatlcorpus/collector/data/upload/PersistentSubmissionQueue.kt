package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import kotlin.time.Instant
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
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
    fun scheduleAnnounce(contributionId: String) = Unit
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
 * tokens of its own account, whether or not that account is active on screen.
 */
class PersistentSubmissionQueue(
    private val dao: SubmissionDao,
    private val files: SubmissionFiles,
    private val scheduler: UploadScheduler,
    private val uploaderFor: (String) -> ContributionUploader,
    private val signedInAccount: () -> String?,
    private val nowMs: () -> Long,
    private val hasSession: (String) -> Boolean,
    private val autoSend: (String) -> Boolean = { false },
    private val onSubmitted: () -> Unit = {},
    private val canStartUploads: (String) -> Boolean = { true },
    /** Told when a contribution reaches the server, for "Último envío". */
    private val sentLog: SentLog? = null,
    private val grants: GrantUploader? = null,
    private val displayName: (String) -> String? = { null },
) : SubmissionQueue {
    private val lock = Mutex()
    private val audioLock = Mutex()

    internal fun exportCount() = dao.exportCount()

    // Uploads may finish during a copy. Keep their files alive until the reader closes them.
    internal suspend fun <T> withUnsentAudio(read: suspend (List<SubmissionEntity>) -> T): T =
        audioLock.withLock { read(dao.exportRows()) }

    private val grantLocks = mutableMapOf<String, Mutex>()
    private val deadlines = MutableStateFlow(emptyMap<String, Instant>())

    override fun grantStatus() = combine(deadlines, dao.hasEndedUploads()) { active, ended ->
        GrantStatus(active.values.distinct().sorted(), ended)
    }

    /** Restore previously authorized uploads even when no session survived. */
    suspend fun resumeReleased() {
        if (grants == null) return
        for (owner in dao.unsentOwners().first().distinct()) {
            if (!hasSession(owner)) dao.pending(owner).forEach(scheduler::schedule)
        }
    }

    override suspend fun enqueue(accountId: String, draft: RecordingDraft) {
        val newState = lock.withLock {
            if (dao.find(draft.contributionId) != null) return
            val target = if (autoSend(accountId)) SubmissionState.QUEUED else SubmissionState.SAVED
            val archived = files.archive(accountId, draft)
            dao.insert(
                SubmissionEntity(
                    contributionId = archived.contributionId,
                    accountId = accountId,
                    nahuatlText = archived.metadata.nahuatlText.trim(),
                    state = target.name,
                    publicCode = null,
                    problem = null,
                    schemaVersion = DraftCodec.SCHEMA_VERSION,
                    snapshot = DraftCodec.encode(archived.copy(displayName = displayName(accountId))),
                    createdAt = nowMs(),
                ),
            )
            target
        }
        if (!canStartUploads(accountId)) return
        if (newState == SubmissionState.SAVED) scheduler.scheduleAnnounce(draft.contributionId)
        else scheduler.schedule(draft.contributionId)
    }

    override fun submissions(accountId: String): Flow<List<Submission>> = dao.observe(accountId).map { rows ->
        rows.map { it.toSubmission() }
    }

    override fun unsentOwners(): Flow<List<String>> = dao.unsentOwners()

    override suspend fun send(accountId: String, ids: Collection<String>) {
        queueSaved(accountId, ids.toSet())
    }

    override suspend fun sendAll(accountId: String) {
        queueSaved(accountId, ids = null)
    }

    private suspend fun queueSaved(accountId: String, ids: Set<String>?) {
        if (signedInAccount() != accountId) return
        lock.withLock {
            val saved = dao.observe(accountId).first().filter { row ->
                row.state == SubmissionState.SAVED.name && (ids == null || row.contributionId in ids)
            }
            for (row in saved) {
                // Navigation can cancel the caller, but a committed queue entry still needs work.
                withContext(NonCancellable) {
                    dao.update(row.contributionId, SubmissionState.QUEUED.name, row.publicCode, null)
                    scheduler.schedule(row.contributionId)
                }
            }
        }
    }

    suspend fun announce(contributionId: String): ProcessResult {
        val row = dao.find(contributionId) ?: return ProcessResult.DONE
        if (row.state != SubmissionState.SAVED.name || row.announced || !hasSession(row.accountId)) {
            return ProcessResult.DONE
        }
        val draft = DraftCodec.decode(row.snapshot, row.schemaVersion) ?: return ProcessResult.DONE
        return when (val result = uploaderFor(row.accountId).announce(draft, Instant.fromEpochMilliseconds(row.createdAt).toString())) {
            AnnouncementResult.Announced -> {
                dao.markAnnounced(contributionId)
                ProcessResult.DONE
            }
            AnnouncementResult.Retry -> ProcessResult.RETRY
            AnnouncementResult.Stop -> ProcessResult.DONE
            is AnnouncementResult.Refused -> {
                // Tell the contributor now, not when they try to send it; skip if they already queued it.
                lock.withLock {
                    if (dao.find(contributionId)?.state == SubmissionState.SAVED.name) {
                        dao.update(contributionId, SubmissionState.NEEDS_ATTENTION.name, null, result.code?.name ?: "UNKNOWN")
                    }
                }
                ProcessResult.DONE
            }
        }
    }

    override suspend fun replaceVariant(accountId: String, id: String, code: String) {
        lock.withLock {
            if (signedInAccount() != accountId || code.isBlank()) return
            val row = dao.find(id) ?: return
            if (row.accountId != accountId || row.state != SubmissionState.NEEDS_ATTENTION.name ||
                row.problem != ErrorCode.UNKNOWN_VARIANT.name) return
            val draft = DraftCodec.decode(row.snapshot, row.schemaVersion) ?: return
            if (draft.metadata.variantCode == code) return
            val corrected = draft.copy(metadata = draft.metadata.copy(variantCode = code))
            dao.replace(row.copy(
                snapshot = DraftCodec.encode(corrected), schemaVersion = DraftCodec.SCHEMA_VERSION,
                state = SubmissionState.SAVED.name, problem = null, announced = false,
            ))
            scheduler.scheduleAnnounce(id)
        }
    }

    override suspend fun retryNow(accountId: String, ids: Set<String>?) {
        if (signedInAccount() != accountId) return
        val eligible = lock.withLock {
            dao.observe(accountId).first().filter { row ->
                (ids == null || row.contributionId in ids) && row.toSubmission().canRetry
            }.map { row ->
                if (state(row.state) == SubmissionState.NEEDS_ATTENTION) {
                    dao.update(row.contributionId, SubmissionState.QUEUED.name, row.publicCode, null)
                }
                row.contributionId
            }
        }
        for (id in eligible) scheduler.scheduleNow(id)
    }

    private fun SubmissionEntity.toSubmission(): Submission {
        val draft = DraftCodec.decode(snapshot, schemaVersion)
        val takes = draft?.confirmedTakes.orEmpty().sortedBy { it.number }
        return Submission(contributionId, nahuatlText, state(state), publicCode, problem, createdAt,
            kind = draft?.kind, spanishText = draft?.metadata?.spanishText?.takeIf { it.isNotBlank() },
            takeCount = takes.size, takeFiles = takes.map { it.filePath }, metadata = draft?.metadata, takes = takes)
    }

    /** Schedules every unfinished contribution of [accountId]; called when its owner signs in or opens the app. */
    suspend fun resume(accountId: String) {
        if (!canStartUploads(accountId)) return
        dao.pending(accountId).forEach(scheduler::schedule)
        dao.observe(accountId).first().filter { it.state == SubmissionState.SAVED.name && !it.announced }
            .forEach { scheduler.scheduleAnnounce(it.contributionId) }
    }

    /** One upload attempt; called by the background job. */
    suspend fun process(contributionId: String): ProcessResult {
        val row = dao.find(contributionId) ?: return ProcessResult.DONE
        if (state(row.state) !in setOf(SubmissionState.QUEUED, SubmissionState.UPLOADING)) {
            return ProcessResult.DONE
        }
        if (!hasSession(row.accountId) && grants == null) return ProcessResult.DONE
        val draft = DraftCodec.decode(row.snapshot, row.schemaVersion)
        if (draft == null) {
            dao.update(contributionId, SubmissionState.NEEDS_ATTENTION.name, null, "UNREADABLE_DRAFT")
            return ProcessResult.DONE
        }
        val owner = row.accountId
        val recordedAt = Instant.fromEpochMilliseconds(row.createdAt)
        try {
            if (hasSession(owner)) {
                dao.update(contributionId, SubmissionState.UPLOADING.name, null, null)
                val result = uploaderFor(owner).upload(draft, recordedAt.toString())
                if (result != UploadResult.SignedOut || hasSession(owner) || grants == null) {
                    return finish(row, result)
                }
            }
            val fallback = grants ?: return ProcessResult.DONE
            // A terminal refusal covers all pending rows. Re-read after waiting for a sibling worker.
            val mutex = lock.withLock { grantLocks.getOrPut(owner) { Mutex() } }
            return mutex.withLock {
                val current = dao.find(contributionId) ?: return@withLock ProcessResult.DONE
                if (state(current.state) !in setOf(SubmissionState.QUEUED, SubmissionState.UPLOADING)) {
                    return@withLock ProcessResult.DONE
                }
                dao.update(contributionId, SubmissionState.UPLOADING.name, null, null)
                val result = fallback.upload(owner, draft, recordedAt) { until ->
                    deadlines.update { it + (contributionId to until) }
                }
                if (result == UploadResult.SignedOut && hasSession(owner)) {
                    finish(row, uploaderFor(owner).upload(draft, recordedAt.toString()))
                } else finish(row, result)
            }
        } catch (failure: Exception) {
            // Cancellation must not leave an upload running or overwrite a terminal result.
            withContext(NonCancellable) {
                if (dao.find(contributionId)?.state == SubmissionState.UPLOADING.name) {
                    dao.update(contributionId, SubmissionState.QUEUED.name, null, null)
                }
            }
            throw failure
        } finally {
            deadlines.update { it - contributionId }
        }
    }

    private suspend fun finish(row: SubmissionEntity, result: UploadResult): ProcessResult {
        val contributionId = row.contributionId
        return when (result) {
            UploadResult.PeriodEnded -> {
                dao.endUploads(row.accountId)
                ProcessResult.DONE
            }
            is UploadResult.Submitted -> {
                dao.update(contributionId, SubmissionState.SUBMITTED.name, result.publicCode, null)
                onSubmitted()
                withContext(NonCancellable) { audioLock.withLock { files.release(row.accountId, contributionId) } }
                sentLog?.record(row.accountId, nowMs())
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
