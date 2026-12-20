package mx.edu.orizaba.nahuatlcorpus.collector.feature.sync

import mx.edu.orizaba.nahuatlcorpus.collector.data.storage.StorageInfo
import mx.edu.orizaba.nahuatlcorpus.collector.data.storage.StorageStatus
import mx.edu.orizaba.nahuatlcorpus.collector.data.storage.storageStatus
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.GrantStatus
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.AutoSendSettings
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.MemoryAutoSendSettings
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.MemorySentLog
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SentLog
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionSummary
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.canRetry
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.newestFirst

internal data class SyncState(
    val summary: SubmissionSummary = SubmissionSummary.of(emptyList()),
    val unsent: List<Submission> = emptyList(),
    val requesting: Boolean = false,
    val saved: List<Submission> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val autoSend: Boolean = false,
    val focusedRetry: Submission? = null,
    /** When this phone last delivered a contribution, in epoch milliseconds. */
    val lastSentMs: Long? = null,
    /** "Enviando 2 de 3" while the queue is uploading. */
    val sending: SendProgress? = null,
    val storage: StorageStatus? = null,
    val grant: GrantStatus = GrantStatus(),
) {
    val canRetry: Boolean get() = !requesting && unsent.any { it.canRetry }
}

/** The [current] contribution being uploaded out of the [total] queued since the queue was last empty. */
internal data class SendProgress(val current: Int, val total: Int)

internal sealed interface SyncIntent {
    data object Retry : SyncIntent
    data object Send : SyncIntent
    data class Preselect(val ids: Set<String>) : SyncIntent
    data class FocusRetry(val id: String) : SyncIntent
    data object SendFocusedRetry : SyncIntent
    data class Toggle(val id: String, val selected: Boolean) : SyncIntent
}
internal enum class SyncEffect { RETRYING, FAILED }

internal class SyncViewModel(
    private val accountId: String,
    private val queue: SubmissionQueue,
    settings: AutoSendSettings = MemoryAutoSendSettings(),
    sentLog: SentLog = MemorySentLog(),
    storage: StorageInfo? = null,
) : ViewModel() {
    /** Contributions queued since the queue was last empty; the "de 3" in "Enviando 2 de 3". */
    private var batchTotal = 0
    private val requesting = MutableStateFlow(false)
    private data class Selection(
        val only: Set<String>? = null,
        val excluded: Set<String> = emptySet(),
        val retryId: String? = null,
    )
    private val selection = MutableStateFlow(Selection())
    private val messages = Channel<SyncEffect>(Channel.BUFFERED)
    val effects = messages.receiveAsFlow()
    private val items = combine(queue.submissions(accountId), sentLog.lastSent(accountId), queue.grantStatus(), ::Triple)
    private val space = storageStatus(storage, accountId, queue.submissions(accountId))

    val state = combine(items, requesting, selection, settings.observe(accountId), space) { (items, lastSent, grant), busy, selection, autoSend, space ->
        val saved = items.filter { it.state == SubmissionState.SAVED }.newestFirst()
        val unsent = items.filter { it.state != SubmissionState.SUBMITTED && it.state != SubmissionState.SAVED }.newestFirst()
        val focusedRetry = unsent.firstOrNull {
            it.contributionId == selection.retryId && it.state == SubmissionState.NEEDS_ATTENTION && it.canRetry
        }
        val selected = saved.map { it.contributionId }.filter {
            if (selection.only != null) it in selection.only else it !in selection.excluded
        }.toSet()
        SyncState(SubmissionSummary.of(items), unsent, busy, saved, selected, autoSend, focusedRetry, lastSent, progress(items), space, grant)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SyncState(autoSend = settings.enabled(accountId)))

    private fun progress(items: List<Submission>): SendProgress? {
        val waiting = items.count { it.state == SubmissionState.QUEUED || it.state == SubmissionState.UPLOADING }
        if (waiting == 0) {
            batchTotal = 0
            return null
        }
        batchTotal = maxOf(batchTotal, waiting)
        if (items.none { it.state == SubmissionState.UPLOADING }) return null
        return SendProgress(batchTotal - waiting + 1, batchTotal)
    }

    fun onIntent(intent: SyncIntent) {
        when (intent) {
            SyncIntent.Retry -> if (state.value.canRetry) request { queue.retryNow(accountId) }
            SyncIntent.Send -> {
                val current = state.value
                if (current.selectedIds.isEmpty()) return
                request {
                    if (selection.value.only == null && current.selectedIds.size == current.saved.size) queue.sendAll(accountId)
                    else queue.send(accountId, current.selectedIds)
                }
            }
            is SyncIntent.Preselect -> selection.value = Selection(only = intent.ids)
            is SyncIntent.FocusRetry -> selection.value = Selection(only = emptySet(), retryId = intent.id)
            SyncIntent.SendFocusedRetry -> state.value.focusedRetry?.let { item ->
                request { queue.retryNow(accountId, setOf(item.contributionId)) }
            }
            is SyncIntent.Toggle -> {
                val current = selection.value
                val only = current.only
                selection.value = if (only == null) {
                    current.copy(excluded = if (intent.selected) current.excluded - intent.id else current.excluded + intent.id)
                } else current.copy(only = if (intent.selected) only + intent.id else only - intent.id)
            }
        }
    }

    private fun request(action: suspend () -> Unit) {
        if (!requesting.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                action()
                messages.send(SyncEffect.RETRYING)
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                messages.send(SyncEffect.FAILED)
            } finally {
                requesting.value = false
            }
        }
    }
}
