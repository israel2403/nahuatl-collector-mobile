package mx.edu.orizaba.nahuatlcorpus.collector.feature.sync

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
) {
    val canRetry: Boolean get() = !requesting && unsent.any { it.canRetry }
}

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
) : ViewModel() {
    private val requesting = MutableStateFlow(false)
    private data class Selection(
        val only: Set<String>? = null,
        val excluded: Set<String> = emptySet(),
        val retryId: String? = null,
    )
    private val selection = MutableStateFlow(Selection())
    private val messages = Channel<SyncEffect>(Channel.BUFFERED)
    val effects = messages.receiveAsFlow()
    val state = combine(queue.submissions(accountId), requesting, selection, settings.observe(accountId)) { items, busy, selection, autoSend ->
        val saved = items.filter { it.state == SubmissionState.SAVED }.newestFirst()
        val unsent = items.filter { it.state != SubmissionState.SUBMITTED && it.state != SubmissionState.SAVED }.newestFirst()
        val focusedRetry = unsent.firstOrNull {
            it.contributionId == selection.retryId && it.state == SubmissionState.NEEDS_ATTENTION && it.canRetry
        }
        val selected = saved.map { it.contributionId }.filter {
            if (selection.only != null) it in selection.only else it !in selection.excluded
        }.toSet()
        SyncState(SubmissionSummary.of(items), unsent, busy, saved, selected, autoSend, focusedRetry)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SyncState(autoSend = settings.enabled(accountId)))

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
