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
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionSummary
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.canRetry
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.newestFirst

internal data class SyncState(
    val summary: SubmissionSummary = SubmissionSummary.of(emptyList()),
    val unsent: List<Submission> = emptyList(),
    val requesting: Boolean = false,
) {
    val canRetry: Boolean get() = !requesting && unsent.any { it.canRetry }
}

internal sealed interface SyncIntent { data object Retry : SyncIntent }
internal enum class SyncEffect { RETRYING, FAILED }

internal class SyncViewModel(private val accountId: String, private val queue: SubmissionQueue) : ViewModel() {
    private val requesting = MutableStateFlow(false)
    private val messages = Channel<SyncEffect>(Channel.BUFFERED)
    val effects = messages.receiveAsFlow()
    val state = combine(queue.submissions(accountId), requesting) { items, busy ->
        SyncState(SubmissionSummary.of(items), items.filter { it.state != SubmissionState.SUBMITTED }.newestFirst(), busy)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SyncState())

    fun onIntent(intent: SyncIntent) {
        when (intent) {
            SyncIntent.Retry -> retry()
        }
    }

    private fun retry() {
        if (!state.value.canRetry || !requesting.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                queue.retryNow(accountId)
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
