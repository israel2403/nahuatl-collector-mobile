package mx.edu.orizaba.nahuatlcorpus.collector.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.*
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.REQUIRED_TAKES
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

private val pendingResults = setOf(ReviewResult.PENDING, ReviewResult.IN_REVIEW)
internal val validatedResults = setOf(ReviewResult.COMPLETE, ReviewResult.PARTIAL, ReviewResult.INCORRECT, ReviewResult.CORRECTION_REQUESTED)

internal enum class ReviewListMode { PENDING, VALIDATED }

internal data class ReviewListState(
    val mode: ReviewListMode,
    val query: String = "",
    val kind: ContributionKind? = null,
    val result: ReviewResult? = null,
    val items: List<ReviewItem> = emptyList(),
    val loading: Boolean = true,
    val failure: ApiFailure? = null,
) {
    fun filter() = ReviewFilter(
        kind = kind,
        results = result?.let(::setOf) ?: if (mode == ReviewListMode.PENDING) pendingResults else validatedResults,
        query = query.trim().takeIf(String::isNotEmpty),
        sort = if (mode == ReviewListMode.PENDING) ReviewSort.SUBMITTED else ReviewSort.COMPLETED_DESC,
    )
}

internal sealed interface ReviewListIntent {
    data class Search(val text: String) : ReviewListIntent
    data class Kind(val kind: ContributionKind?) : ReviewListIntent
    data class Result(val result: ReviewResult?) : ReviewListIntent
    data class Open(val id: String) : ReviewListIntent
    data object Refresh : ReviewListIntent
}

internal class ReviewListViewModel(private val repository: ReviewRepository, mode: ReviewListMode) : ViewModel() {
    private val mutable = MutableStateFlow(ReviewListState(mode))
    val state = mutable.asStateFlow()
    private var request: Job? = null
    private var waitingForSearch = false

    fun onIntent(intent: ReviewListIntent) {
        when (intent) {
            is ReviewListIntent.Search -> if (intent.text != state.value.query) {
                mutable.update { it.copy(query = intent.text) }
                refresh(debounce = true, replace = true)
            }
            is ReviewListIntent.Kind -> if (state.value.mode == ReviewListMode.PENDING && intent.kind != state.value.kind) {
                mutable.update { it.copy(kind = intent.kind) }
                refresh(replace = true)
            }
            is ReviewListIntent.Result -> {
                val allowed = if (state.value.mode == ReviewListMode.PENDING) pendingResults else validatedResults
                if ((intent.result == null || intent.result in allowed) && intent.result != state.value.result) {
                    mutable.update { it.copy(result = intent.result) }
                    refresh(replace = true)
                }
            }
            ReviewListIntent.Refresh -> refresh()
            is ReviewListIntent.Open -> Unit
        }
    }

    private fun refresh(debounce: Boolean = false, replace: Boolean = false) {
        if (!replace && !waitingForSearch && request?.isActive == true) return
        val filter = state.value.filter()
        request?.cancel()
        waitingForSearch = debounce
        mutable.update { it.copy(loading = true, failure = null) }
        request = viewModelScope.launch {
            if (debounce) delay(300)
            waitingForSearch = false
            val result = repository.items(filter)
            currentCoroutineContext().ensureActive()
            when (result) {
                is Outcome.Success -> mutable.update { current ->
                    val items = result.value.filter {
                        it.canOpen && (current.mode != ReviewListMode.VALIDATED || it.attributes.reviewedTakes == REQUIRED_TAKES)
                    }
                    current.copy(items = items, loading = false)
                }
                is Outcome.Failure -> mutable.update { it.copy(loading = false, failure = result.error) }
            }
        }
    }
}

internal data class SpecialistHomeState(
    val firstName: String,
    val stats: ReviewStats? = null,
    val loading: Boolean = true,
    val failure: ApiFailure? = null,
)

internal sealed interface SpecialistHomeIntent {
    data object Refresh : SpecialistHomeIntent
    data object Pending : SpecialistHomeIntent
    data object InReview : SpecialistHomeIntent
    data object Validated : SpecialistHomeIntent
    data class Open(val id: String) : SpecialistHomeIntent
}

internal class SpecialistHomeViewModel(name: String, private val repository: ReviewRepository) : ViewModel() {
    private val mutable = MutableStateFlow(SpecialistHomeState(name.trim().split(Regex("\\s+")).firstOrNull().orEmpty()))
    val state = mutable.asStateFlow()
    private var request: Job? = null

    fun onIntent(intent: SpecialistHomeIntent) {
        if (intent != SpecialistHomeIntent.Refresh || request?.isActive == true) return
        mutable.update { it.copy(loading = true, failure = null) }
        request = viewModelScope.launch {
            when (val result = repository.stats()) {
                is Outcome.Success -> mutable.update { it.copy(stats = result.value, loading = false) }
                is Outcome.Failure -> mutable.update { it.copy(failure = result.error, loading = false) }
            }
        }
    }
}
