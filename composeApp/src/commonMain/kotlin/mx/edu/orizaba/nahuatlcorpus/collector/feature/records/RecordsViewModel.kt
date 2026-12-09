package mx.edu.orizaba.nahuatlcorpus.collector.feature.records

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionFilter
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.newestFirst

internal data class RecordsState(
    val filter: SubmissionFilter = SubmissionFilter.ALL,
    val items: List<Submission> = emptyList(),
)

internal sealed interface RecordsIntent {
    data class Filter(val value: SubmissionFilter) : RecordsIntent
    data object Record : RecordsIntent
}

internal class RecordsViewModel(
    accountId: String,
    queue: SubmissionQueue,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val filter = savedState.getStateFlow(FILTER_KEY, SubmissionFilter.ALL.name).map { name ->
        SubmissionFilter.entries.firstOrNull { it.name == name } ?: SubmissionFilter.ALL
    }
    val state = combine(queue.submissions(accountId), filter) { items, selected ->
        RecordsState(selected, items.filter(selected::matches).newestFirst())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RecordsState())

    fun onIntent(intent: RecordsIntent.Filter) {
        savedState[FILTER_KEY] = intent.value.name
    }

    private companion object { const val FILTER_KEY = "records_filter" }
}
