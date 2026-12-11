package mx.edu.orizaba.nahuatlcorpus.collector.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import kotlin.test.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoCatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogItem
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.*
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewViewModelsTest {
    private val catalog = DemoCatalogRepository(
        listOf(CatalogItem("saludos", "Saludos"), CatalogItem("naturaleza", "Naturaleza")),
        listOf(CatalogItem("zongolica-ver", "Zongolica, Veracruz")),
    )

    @Test
    fun contributorsPresentLoadingSearchEmptyAndRetainRowsOnRefreshFailure() = withMain { owner ->
        val demo = DemoReviewRepository()
        val first = CompletableDeferred<Unit>()
        var fail = false
        val repository = object : ReviewRepository by demo {
            override suspend fun contributors(q: String?): Outcome<List<ContributorSummary>, ApiFailure> {
                first.await()
                return if (fail) Outcome.Failure(ApiFailure.Transient("offline")) else demo.contributors(q)
            }
        }
        val model = ContributorsViewModel(repository, catalog).store(owner)
        runCurrent()
        assertTrue(model.state.value.loading)
        first.complete(Unit)
        runCurrent()
        assertEquals(3, model.state.value.contributors.size)
        assertEquals("Zongolica, Veracruz", model.state.value.variants["zongolica-ver"])

        model.onIntent(ContributorsIntent.Search("Ana"))
        advanceUntilIdle()
        val ana = model.state.value.contributors.single()
        fail = true
        model.onIntent(ContributorsIntent.Refresh)
        runCurrent()
        assertEquals(listOf(ana), model.state.value.contributors)
        assertIs<ApiFailure.Transient>(model.state.value.failure)
        fail = false
        model.onIntent(ContributorsIntent.Search("nobody"))
        advanceUntilIdle()
        assertTrue(model.state.value.contributors.isEmpty())
        assertNull(model.state.value.failure)
        assertFalse(model.state.value.loading)
    }

    @Test
    fun contributorRecordsGroupAndFilterByCategoryAndOnlyOpenSentRecords() = withMain { owner ->
        val demo = DemoReviewRepository()
        val ana = demo.contributors("Ana").value.single()
        var fail = false
        val repository = object : ReviewRepository by demo {
            override suspend fun items(filter: ReviewFilter): Outcome<List<ReviewItem>, ApiFailure> {
                assertEquals(ana.id, filter.contributor)
                return if (fail) Outcome.Failure(ApiFailure.Transient("offline")) else demo.items(filter)
            }
        }
        val model = ContributorRecordsViewModel(ana.id, ana.attributes.name, repository, catalog).store(owner)
        runCurrent()
        assertEquals(listOf("Naturaleza", "Saludos"), model.state.value.sections.map { it.label })
        val items = model.state.value.items
        val unsent = items.single { !it.canOpen }
        assertEquals(1L, model.state.value.notSent)
        model.effects.test {
            model.onIntent(ContributorRecordsIntent.Open(unsent.id))
            expectNoEvents()
            model.onIntent(ContributorRecordsIntent.Category("naturaleza"))
            assertEquals(listOf("Naturaleza"), model.state.value.sections.map { it.label })
            val sent = model.state.value.sections.single().items.single()
            model.onIntent(ContributorRecordsIntent.Open(sent.id))
            assertEquals(sent, awaitItem())
        }
        fail = true
        model.onIntent(ContributorRecordsIntent.Refresh)
        runCurrent()
        assertEquals(items, model.state.value.items)
        assertIs<ApiFailure.Transient>(model.state.value.failure)
        assertEquals("naturaleza", model.state.value.selected)
    }

    private fun <T : ViewModel> T.store(owner: ViewModelStore): T = also { owner.put("model", it) }
    private fun withMain(block: suspend TestScope.(ViewModelStore) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try { block(owner) } finally {
            owner.clear()
            Dispatchers.resetMain()
        }
    }
}
