package mx.edu.orizaba.nahuatlcorpus.collector.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import kotlin.test.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.JsonObject
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoCatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.*
import mx.edu.orizaba.nahuatlcorpus.collector.platform.AudioPlayer
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewWorkflowTest {
    private val sample = ReviewItem("record", ReviewItemAttributes(
        publicCode = "REG-000016", contributorId = "owner", nahuatlText = "Tlētl", categoryCode = "naturaleza",
        variantCode = "zongolica-ver", createdAt = "2026-12-10T12:00:00Z", result = ReviewResult.IN_REVIEW,
        takes = listOf(ReviewTake(1, verdict = TakeVerdict.PENDING, durationMs = 500),
            ReviewTake(2, verdict = TakeVerdict.INCORRECT, durationMs = 550),
            ReviewTake(3, verdict = TakeVerdict.PENDING)),
    ), version = 3)

    @Test
    fun showsActionsByTakeAndOwnerAndValidatesBothForms() = withMain { store ->
        val repo = FakeReviews(sample)
        val model = detail(repo).store(store)
        runCurrent()
        assertEquals(setOf(ReviewAction.CORRECT, ReviewAction.INCORRECT), model.state.value.actions(1))
        assertEquals(setOf(ReviewAction.CORRECTION), model.state.value.actions(2))
        assertTrue(model.state.value.actions(3).isEmpty())
        assertTrue(model.state.value.copy(accountId = "owner").actions(1).isEmpty())

        model.onIntent(ReviewDetailIntent.OpenForm(1, ReviewAction.INCORRECT))
        assertFalse(checkNotNull(model.state.value.form).valid)
        model.onIntent(ReviewDetailIntent.Submit)
        runCurrent()
        assertEquals(0, repo.calls)
        model.onIntent(ReviewDetailIntent.Edit("😀".repeat(601)))
        val capped = assertIs<ReviewForm.Incorrect>(model.state.value.form)
        assertEquals(600, capped.reason.characterCount())
        assertFalse(capped.valid)
        model.onIntent(ReviewDetailIntent.SelectReason(ReviewReason.AUDIO_NOT_VERIFIABLE))
        assertTrue(checkNotNull(model.state.value.form).valid)
        model.onIntent(ReviewDetailIntent.DismissForm)

        model.onIntent(ReviewDetailIntent.OpenForm(2, ReviewAction.CORRECTION))
        model.onIntent(ReviewDetailIntent.Edit("  "))
        assertFalse(checkNotNull(model.state.value.form).valid)
        model.onIntent(ReviewDetailIntent.Check(CorrectionCheck.TRANSLATION, true))
        assertTrue(checkNotNull(model.state.value.form).valid)
        model.onIntent(ReviewDetailIntent.Check(CorrectionCheck.TRANSLATION, false))
        assertFalse(checkNotNull(model.state.value.form).valid)
        model.onIntent(ReviewDetailIntent.Edit("Revisar el significado"))
        assertTrue(checkNotNull(model.state.value.form).valid)
    }

    @Test
    fun submitsOnceWithTheCapturedVersionAndReplacesTheItem() = withMain { store ->
        val repo = FakeReviews(sample)
        val result = CompletableDeferred<Outcome<ReviewItem, ApiFailure>>()
        repo.respond = { result.await() }
        val model = detail(repo).store(store)
        runCurrent()

        model.onIntent(ReviewDetailIntent.OpenForm(1, ReviewAction.CORRECT))
        model.onIntent(ReviewDetailIntent.Submit)
        model.onIntent(ReviewDetailIntent.Submit)
        runCurrent()
        assertTrue(model.state.value.submitting)
        assertEquals(1, repo.calls)
        assertEquals(3, repo.lastVersion)

        val revised = decided()
        result.complete(Outcome.Success(revised))
        runCurrent()
        assertEquals(revised, model.state.value.item)
        assertNull(model.state.value.form)
        assertFalse(model.state.value.submitting)
        assertTrue(model.state.value.actions(1).isEmpty())
    }

    @Test
    fun networkFailureRetainsTheFormAndConflictReloadsTheRecord() = withMain { store ->
        val repo = FakeReviews(sample)
        repo.respond = { Outcome.Failure(ApiFailure.Transient("offline")) }
        val model = detail(repo).store(store)
        runCurrent()
        model.onIntent(ReviewDetailIntent.OpenForm(1, ReviewAction.CORRECT))
        model.onIntent(ReviewDetailIntent.Submit)
        runCurrent()
        assertIs<ReviewForm.Correct>(model.state.value.form)
        assertIs<ApiFailure.Transient>(model.state.value.formFailure)
        assertEquals(sample, model.state.value.item)

        repo.record = decided()
        repo.respond = { Outcome.Failure(ApiFailure.Conflict(ErrorCode.VERSION_CONFLICT, JsonObject(emptyMap()))) }
        model.onIntent(ReviewDetailIntent.Submit)
        runCurrent()
        assertEquals(2, repo.reads)
        assertEquals(decided(), model.state.value.item)
        assertEquals(ReviewNotice.CONFLICT, model.state.value.notice)
        assertNull(model.state.value.form)
    }

    @Test
    fun pausesAndResumesOneTakeAndStopsWhenLeaving() = withMain { store ->
        val audio = mutableListOf<Int>()
        val player = FakePlayer()
        val model = detail(FakeReviews(sample), player) { _, _, number ->
            audio += number
            Outcome.Success("take-$number.wav")
        }.store(store)
        runCurrent()
        model.onIntent(ReviewDetailIntent.Play(1))
        runCurrent()
        model.onIntent(ReviewDetailIntent.Play(1))
        assertEquals(1, model.state.value.paused)
        model.onIntent(ReviewDetailIntent.Play(1))
        assertEquals(listOf(1), audio)
        assertEquals(1, model.state.value.playing)
        model.onIntent(ReviewDetailIntent.Play(2))
        runCurrent()
        assertEquals(listOf(1, 2), audio)
        assertEquals(2, model.state.value.playing)
        model.onIntent(ReviewDetailIntent.StopPlayback)
        assertNull(player.positionMs.value)
        assertNull(model.state.value.playing)
    }

    @Test
    fun queueFiltersAndSortsMatchTheApiAndValidatedIncludesCorrectionRequests() = withMain { store ->
        val repo = FakeReviews(sample)
        val pending = ReviewListViewModel(repo, ReviewListMode.PENDING).store(store, "pending")
        pending.onIntent(ReviewListIntent.Refresh)
        runCurrent()
        assertEquals(ReviewSort.SUBMITTED, repo.filter?.sort)
        assertEquals(setOf(ReviewResult.PENDING, ReviewResult.IN_REVIEW), repo.filter?.results)
        pending.onIntent(ReviewListIntent.Search("atl"))
        pending.onIntent(ReviewListIntent.Kind(ContributionKind.WORD))
        advanceUntilIdle()
        assertEquals("atl", repo.filter?.query)
        assertEquals(ContributionKind.WORD, repo.filter?.kind)
        repo.rows = emptyList()
        pending.onIntent(ReviewListIntent.Refresh)
        runCurrent()
        assertTrue(pending.state.value.items.isEmpty())
        assertFalse(pending.state.value.loading)

        val validated = ReviewListViewModel(repo, ReviewListMode.VALIDATED).store(store, "validated")
        repo.rows = listOf(sample.copy(attributes = sample.attributes.copy(result = ReviewResult.CORRECTION_REQUESTED)))
        validated.onIntent(ReviewListIntent.Refresh)
        runCurrent()
        assertEquals(ReviewSort.COMPLETED_DESC, repo.filter?.sort)
        assertEquals(validatedResults, repo.filter?.results)
        assertEquals(1, validated.state.value.items.size)
        validated.onIntent(ReviewListIntent.Result(ReviewResult.PARTIAL))
        runCurrent()
        assertEquals(setOf(ReviewResult.PARTIAL), repo.filter?.results)
    }

    @Test
    fun contributorNamesLostOfflineComeBackWithTheNextSuccessfulLoad() = withMain { store ->
        val repo = FakeReviews(sample).apply { names = listOf(ContributorSummary("owner", ContributorAttributes("Ariel López"))) }
        val model = ReviewListViewModel(repo, ReviewListMode.VALIDATED).store(store)
        fun intent(intent: ReviewListIntent) {
            model.onIntent(intent)
            advanceUntilIdle()
        }
        // Opened while offline: the names can't load.
        repo.failContributors = true
        intent(ReviewListIntent.Visit)
        assertTrue(model.state.value.contributors.isEmpty())

        // Back online: the next successful load of the records also brings the names.
        repo.failContributors = false
        intent(ReviewListIntent.Refresh)
        assertEquals(listOf("owner"), model.state.value.contributors.map { it.id })

        // A later failure keeps the names already shown.
        repo.failContributors = true
        intent(ReviewListIntent.Visit)
        assertEquals(listOf("owner"), model.state.value.contributors.map { it.id })
    }

    @Test
    fun pagingResetsForFiltersAndRecoversWhenTheLastPageDisappears() = withMain { store ->
        for (mode in ReviewListMode.entries) {
            val repo = FakeReviews(sample)
            repo.rows = List(11) { sample.copy(id = "record-$it") }
            repo.failContributors = true
            val model = ReviewListViewModel(repo, mode).store(store, mode.name)
            fun intent(intent: ReviewListIntent) {
                model.onIntent(intent)
                advanceUntilIdle()
            }
            intent(ReviewListIntent.Visit)
            intent(ReviewListIntent.Refresh)
            assertTrue(model.state.value.contributors.isEmpty())
            assertEquals(5, model.state.value.items.size)
            assertEquals(11, model.state.value.total)
            intent(ReviewListIntent.Previous)
            assertEquals(listOf(1), repo.pages)
            intent(ReviewListIntent.Next)
            intent(ReviewListIntent.Refresh)
            assertEquals(listOf(1, 2, 2), repo.pages)
            intent(ReviewListIntent.Next)
            intent(ReviewListIntent.Next)
            assertEquals(3, model.state.value.page)
            assertEquals(4, repo.pages.size)
            repo.rows = repo.rows.take(6)
            intent(ReviewListIntent.Refresh)
            assertEquals(listOf(3, 2), repo.pages.takeLast(2))
            assertEquals(2, model.state.value.page)
            intent(ReviewListIntent.Previous)
            assertEquals(1, model.state.value.page)
            intent(ReviewListIntent.Next)
            intent(ReviewListIntent.Contributor(ContributorSummary("owner", ContributorAttributes("Ana"))))
            assertEquals("owner", repo.filter?.contributor)
            assertEquals(1, model.state.value.page)
            intent(ReviewListIntent.Next)
            intent(ReviewListIntent.Search("atl"))
            assertEquals(1, model.state.value.page)
            assertEquals("atl", repo.filter?.query)
            intent(ReviewListIntent.Next)
            if (mode == ReviewListMode.PENDING) intent(ReviewListIntent.Kind(ContributionKind.WORD))
            else intent(ReviewListIntent.Result(ReviewResult.COMPLETE))
            assertEquals(1, model.state.value.page)
        }
    }

    @Test
    fun homeUsesTheServerGoalAndKeepsItsSnapshotDuringARefreshFailure() = withMain { store ->
        val repo = FakeReviews(sample)
        val model = SpecialistHomeViewModel("  Ana López  ", repo).store(store)
        model.onIntent(SpecialistHomeIntent.Refresh)
        runCurrent()
        val state = model.state.value
        assertEquals("Ana", state.firstName)
        val stats = assertNotNull(state.stats)
        assertTrue(stats.goal.met)
        assertEquals(5, stats.goal.words.target)
        assertEquals(10L, stats.counts.validated)
        assertTrue(stats.recent.isEmpty())
        repo.failStats = true
        model.onIntent(SpecialistHomeIntent.Refresh)
        runCurrent()
        assertEquals(stats, model.state.value.stats)
        assertIs<ApiFailure.Transient>(model.state.value.failure)
    }

    private fun decided() = sample.copy(version = 4, attributes = sample.attributes.copy(takes =
        sample.attributes.takes.map { if (it.number == 1) it.copy(verdict = TakeVerdict.CORRECT) else it }))

    private fun detail(repo: FakeReviews, player: AudioPlayer = FakePlayer(),
        audio: ReviewAudio = ReviewAudio { _, _, _ -> Outcome.Failure(ApiFailure.NotFound) }) =
        ReviewDetailViewModel("specialist", sample.id, repo, DemoCatalogRepository(emptyList(), emptyList()), audio, player)

    private class FakeReviews(var record: ReviewItem) : ReviewRepository by DemoReviewRepository() {
        var names = emptyList<ContributorSummary>()
        var reads = 0
        var calls = 0
        var lastVersion: Int? = null
        var rows = listOf(record)
        var failContributors = false
        val pages = mutableListOf<Int>()
        var filter: ReviewFilter? = null
        var failStats = false
        var respond: suspend () -> Outcome<ReviewItem, ApiFailure> = { Outcome.Success(record) }

        override suspend fun item(id: String): Outcome<ReviewItem, ApiFailure> {
            reads++
            return Outcome.Success(record)
        }

        override suspend fun items(filter: ReviewFilter): Outcome<List<ReviewItem>, ApiFailure> {
            this.filter = filter
            return Outcome.Success(rows)
        }

        override suspend fun contributors(q: String?): Outcome<List<ContributorSummary>, ApiFailure> =
            if (failContributors) Outcome.Failure(ApiFailure.Transient("offline")) else Outcome.Success(names)

        override suspend fun itemsPage(filter: ReviewFilter, page: Int, size: Int): Outcome<ReviewPage, ApiFailure> {
            assertEquals(5, size)
            this.filter = filter
            pages += page
            return Outcome.Success(ReviewPage(rows.drop((page - 1) * size).take(size), page, size, rows.size,
                (rows.size + size - 1) / size))
        }

        override suspend fun stats(): Outcome<ReviewStats, ApiFailure> =
            if (failStats) Outcome.Failure(ApiFailure.Transient("offline"))
            else Outcome.Success(ReviewStats(ReviewGoal("2026-12-10", ReviewGoalCount(5, 5), ReviewGoalCount(3, 3), true),
                ReviewCounts(complete = 1, partial = 2, incorrect = 3, correctionRequested = 4), emptyList()))

        override suspend fun giveVerdict(
            id: String, n: Int, verdict: TakeVerdict, reasonCategory: ReviewReason?, reason: String?, version: Int,
        ): Outcome<ReviewItem, ApiFailure> {
            calls++
            lastVersion = version
            return respond()
        }
    }

    private class FakePlayer : AudioPlayer {
        override val positionMs = MutableStateFlow<Long?>(null)
        override suspend fun play(filePath: String) { positionMs.value = 0 }
        override fun stop() { positionMs.value = null }
        override fun pause() = true
        override fun resume() = true
    }

    private fun <T : ViewModel> T.store(store: ViewModelStore, key: String = "model"): T = also { store.put(key, it) }
    private fun withMain(block: suspend TestScope.(ViewModelStore) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try { block(store) } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }
}
