package mx.edu.orizaba.nahuatlcorpus.collector.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogItem
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.*
import mx.edu.orizaba.nahuatlcorpus.shared.domain.REQUIRED_TAKES
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

internal data class ContributorsState(
    val query: String = "",
    val contributors: List<ContributorSummary> = emptyList(),
    val variants: Map<String, String> = emptyMap(),
    val loading: Boolean = true,
    val failure: ApiFailure? = null,
)

internal sealed interface ContributorsIntent {
    data class Search(val query: String) : ContributorsIntent
    data class Open(val contributor: ContributorSummary) : ContributorsIntent
    data object Refresh : ContributorsIntent
}

internal class ContributorsViewModel(
    private val repository: ReviewRepository,
    private val catalog: CatalogRepository,
) : ViewModel() {
    private val mutable = MutableStateFlow(ContributorsState())
    val state = mutable.asStateFlow()
    private var request: Job? = null
    private var labels: Job? = null
    private var waitingForSearch = false

    init { refresh() }

    fun onIntent(intent: ContributorsIntent) {
        when (intent) {
            is ContributorsIntent.Search -> if (intent.query != state.value.query) {
                mutable.update { it.copy(query = intent.query) }
                refresh(debounce = true)
            }
            ContributorsIntent.Refresh -> refresh()
            is ContributorsIntent.Open -> Unit // Shell navigation.
        }
    }

    private fun refresh(debounce: Boolean = false) {
        val query = state.value.query.trim()
        if (!debounce && !waitingForSearch && request?.isActive == true) return
        request?.cancel()
        waitingForSearch = debounce
        mutable.update { it.copy(loading = true, failure = null) }
        request = viewModelScope.launch {
            if (debounce) delay(300)
            waitingForSearch = false
            val result = repository.contributors(query.takeIf(String::isNotEmpty))
            currentCoroutineContext().ensureActive()
            when (result) {
                is Outcome.Success -> mutable.update { it.copy(contributors = result.value, loading = false) }
                is Outcome.Failure -> mutable.update { it.copy(failure = result.error, loading = false) }
            }
        }
        if (labels?.isActive != true) labels = viewModelScope.launch {
            catalog.variants().getOrNull()?.let { variants -> mutable.update { it.copy(variants = variants.labels()) } }
        }
    }
}

internal data class ReviewSection(val code: String, val label: String, val items: List<ReviewItem>)

internal data class ContributorRecordsState(
    val name: String?,
    val items: List<ReviewItem> = emptyList(),
    val categories: Map<String, String> = emptyMap(),
    val selected: String? = null,
    val loading: Boolean = true,
    val failure: ApiFailure? = null,
) {
    val allSections: List<ReviewSection> get() = items.groupBy { it.attributes.categoryCode }
        .map { (code, records) -> ReviewSection(code, categories[code] ?: code, records) }
        .sortedBy { it.label }
    val sections: List<ReviewSection> get() = allSections.filter { selected == null || it.code == selected }
    val notSent: Long get() = items.count { it.attributes.result == ReviewResult.NOT_SENT }.toLong()
    val sent: Long get() = items.count { it.canOpen }.toLong()
    val validated: Long get() = items.count { it.attributes.reviewedTakes == REQUIRED_TAKES }.toLong()
}

internal sealed interface ContributorRecordsIntent {
    data class Category(val code: String?) : ContributorRecordsIntent
    data class Open(val id: String) : ContributorRecordsIntent
    data object Refresh : ContributorRecordsIntent
}

internal class ContributorRecordsViewModel(
    private val id: String,
    name: String?,
    private val repository: ReviewRepository,
    private val catalog: CatalogRepository,
) : ViewModel() {
    private val mutable = MutableStateFlow(ContributorRecordsState(name))
    val state = mutable.asStateFlow()
    private var request: Job? = null
    private var labels: Job? = null
    private val navigation = kotlinx.coroutines.channels.Channel<ReviewItem>(kotlinx.coroutines.channels.Channel.BUFFERED)
    val effects = navigation.receiveAsFlow()

    init { refresh() }

    fun onIntent(intent: ContributorRecordsIntent) {
        when (intent) {
            is ContributorRecordsIntent.Category -> mutable.update { it.copy(selected = intent.code) }
            ContributorRecordsIntent.Refresh -> refresh()
            is ContributorRecordsIntent.Open -> state.value.items
                .firstOrNull { it.id == intent.id && it.canOpen }?.let { navigation.trySend(it) }
        }
    }

    private fun refresh() {
        if (request?.isActive == true) return
        mutable.update { it.copy(loading = true, failure = null) }
        request = viewModelScope.launch {
            when (val result = repository.items(ReviewFilter(contributor = id))) {
                is Outcome.Success -> mutable.update { state ->
                    state.copy(
                        name = result.value.firstNotNullOfOrNull { it.attributes.contributorName } ?: state.name,
                        items = result.value, loading = false,
                        selected = state.selected?.takeIf { code -> result.value.any { it.attributes.categoryCode == code } },
                    )
                }
                is Outcome.Failure -> mutable.update { it.copy(loading = false, failure = result.error) }
            }
        }
        if (labels?.isActive != true) labels = viewModelScope.launch {
            catalog.categories().getOrNull()?.let { categories -> mutable.update { it.copy(categories = categories.labels()) } }
        }
    }
}

private fun List<CatalogItem>.labels() = associate { it.code to it.label }

internal data class ReviewPreviewState(val text: String? = null, val failure: ApiFailure? = null)

internal class ReviewPreviewViewModel(
    private val repository: ReviewRepository, private val id: String, cachedText: String?,
) : ViewModel() {
    private val mutable = MutableStateFlow(ReviewPreviewState(text = cachedText))
    val state = mutable.asStateFlow()
    private var request: Job? = null

    init { if (cachedText == null) refresh() }

    fun refresh() {
        if (request?.isActive == true) return
        mutable.update { it.copy(failure = null) }
        request = viewModelScope.launch {
            mutable.value = when (val result = repository.item(id)) {
                is Outcome.Success -> ReviewPreviewState(text = result.value.attributes.nahuatlText)
                is Outcome.Failure -> ReviewPreviewState(failure = result.error)
            }
        }
    }
}
