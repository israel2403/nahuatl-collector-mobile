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
) {
    val canRetry: Boolean get() = !requesting && unsent.any { it.canRetry }
}

internal sealed interface SyncIntent {
    data object Retry : SyncIntent
    data object Send : SyncIntent
    data class Toggle(val id: String, val selected: Boolean) : SyncIntent
}
internal enum class SyncEffect { RETRYING, FAILED }

internal class SyncViewModel(
    private val accountId: String,
    private val queue: SubmissionQueue,
    settings: AutoSendSettings = MemoryAutoSendSettings(),
) : ViewModel() {
    private val requesting = MutableStateFlow(false)
    private val excluded = MutableStateFlow<Set<String>>(emptySet())
    private val messages = Channel<SyncEffect>(Channel.BUFFERED)
    val effects = messages.receiveAsFlow()
    val state = combine(queue.submissions(accountId), requesting, excluded, settings.observe(accountId)) { items, busy, unchecked, autoSend ->
        val saved = items.filter { it.state == SubmissionState.SAVED }.newestFirst()
        SyncState(SubmissionSummary.of(items),
            items.filter { it.state != SubmissionState.SUBMITTED && it.state != SubmissionState.SAVED }.newestFirst(),
            busy, saved, saved.map { it.contributionId }.filterNot { it in unchecked }.toSet(), autoSend)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SyncState(autoSend = settings.enabled(accountId)))

    fun onIntent(intent: SyncIntent) {
        when (intent) {
            SyncIntent.Retry -> if (state.value.canRetry) request { queue.retryNow(accountId) }
            SyncIntent.Send -> {
                val current = state.value
                if (current.selectedIds.isEmpty()) return
                request {
                    if (current.selectedIds.size == current.saved.size) queue.sendAll(accountId)
                    else queue.send(accountId, current.selectedIds)
                }
            }
            is SyncIntent.Toggle -> if (intent.selected) excluded.value -= intent.id else excluded.value += intent.id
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
