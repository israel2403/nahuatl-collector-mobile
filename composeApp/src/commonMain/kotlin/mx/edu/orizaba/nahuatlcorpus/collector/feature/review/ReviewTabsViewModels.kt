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
    val contributor: ContributorSummary? = null,
    val contributors: List<ContributorSummary> = emptyList(),
    val page: Int = 1,
    val total: Int = 0,
    val totalPages: Int = 0,
    val items: List<ReviewItem> = emptyList(),
    val loading: Boolean = true,
    val failure: ApiFailure? = null,
) {
    fun filter() = ReviewFilter(
        contributor = contributor?.id,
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
    data class Contributor(val value: ContributorSummary?) : ReviewListIntent
    data object Visit : ReviewListIntent
    data object Previous : ReviewListIntent
    data object Next : ReviewListIntent
    data object Refresh : ReviewListIntent
}

internal class ReviewListViewModel(private val repository: ReviewRepository, mode: ReviewListMode) : ViewModel() {
    private val mutable = MutableStateFlow(ReviewListState(mode))
    val state = mutable.asStateFlow()
    private var request: Job? = null
    private var waitingForSearch = false

    private var contributorRequest: Job? = null
    private var targetPage = 1

    fun onIntent(intent: ReviewListIntent) {
        when (intent) {
            is ReviewListIntent.Search -> if (intent.text != state.value.query) {
                mutable.update { it.copy(query = intent.text) }
                refresh(page = 1, debounce = true, replace = true)
            }
            is ReviewListIntent.Kind -> if (state.value.mode == ReviewListMode.PENDING && intent.kind != state.value.kind) {
                mutable.update { it.copy(kind = intent.kind) }
                refresh(page = 1, replace = true)
            }
            is ReviewListIntent.Result -> {
                val allowed = if (state.value.mode == ReviewListMode.PENDING) pendingResults else validatedResults
                if ((intent.result == null || intent.result in allowed) && intent.result != state.value.result) {
                    mutable.update { it.copy(result = intent.result) }
                    refresh(page = 1, replace = true)
                }
            }
            is ReviewListIntent.Contributor -> if (intent.value?.id != state.value.contributor?.id) {
                mutable.update { it.copy(contributor = intent.value) }
                refresh(page = 1, replace = true)
            }
            ReviewListIntent.Visit -> loadContributors()
            ReviewListIntent.Previous -> if (!state.value.loading && state.value.page > 1) refresh(state.value.page - 1)
            ReviewListIntent.Next -> if (!state.value.loading && state.value.page < state.value.totalPages) refresh(state.value.page + 1)
            ReviewListIntent.Refresh -> refresh()
            is ReviewListIntent.Open -> Unit
        }
    }

    /** The names for the contributor filter. A failed load keeps the names already there. */
    private fun loadContributors() {
        contributorRequest?.cancel()
        contributorRequest = viewModelScope.launch {
            val result = repository.contributors(null)
            currentCoroutineContext().ensureActive()
            if (result is Outcome.Success) {
                val options = result.value.sortedWith(compareBy(nullsLast()) { it.attributes.name?.lowercase() })
                mutable.update { it.copy(contributors = options) }
            }
        }
    }

    private fun refresh(page: Int = targetPage, debounce: Boolean = false, replace: Boolean = false) {
        if (!replace && !waitingForSearch && request?.isActive == true) return
        val filter = state.value.filter()
        request?.cancel()
        targetPage = page
        waitingForSearch = debounce
        mutable.update { it.copy(loading = true, failure = null) }
        request = viewModelScope.launch {
            if (debounce) delay(300)
            waitingForSearch = false
            var requested = page
            while (true) {
                val result = repository.itemsPage(filter, requested, 5)
                currentCoroutineContext().ensureActive()
                when (result) {
                    is Outcome.Success -> {
                        val data = result.value
                        val last = data.totalPages.coerceAtLeast(1)
                        if (requested > last) {
                            requested = last
                            targetPage = last
                            continue
                        }
                        mutable.update { it.copy(items = data.items.filter(ReviewItem::canOpen), loading = false,
                            page = data.number, total = data.total, totalPages = data.totalPages) }
                        // The names may have failed to load earlier, for example while offline.
                        if (state.value.contributors.isEmpty() && contributorRequest?.isActive != true) loadContributors()
                    }
                    is Outcome.Failure -> mutable.update { it.copy(loading = false, failure = result.error) }
                }
                break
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
