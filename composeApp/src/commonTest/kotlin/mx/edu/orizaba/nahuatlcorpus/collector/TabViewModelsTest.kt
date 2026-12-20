package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import app.cash.turbine.test
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogItem
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.DraftMetadata
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoCatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.DemoNotificationRepository
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.home.DailyGoal
import mx.edu.orizaba.nahuatlcorpus.collector.feature.home.HomeViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.collector.feature.records.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.sync.*
import mx.edu.orizaba.nahuatlcorpus.collector.platform.AudioPlayer
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Role
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class TabViewModelsTest {
    private val session = Session("owner", "  Ana  García  ", "ana@example.invalid", setOf(Role.CONTRIBUTOR))

    @Test
    fun exportTracksCountProgressSuccessFailureAndCancellation() = withMain { store ->
        val count = MutableStateFlow(0)
        val model = ExportViewModel(count).stored(store)
        runCurrent()
        assertEquals(0, model.state.value.count)
        count.value = 2
        runCurrent()
        model.onIntent(ExportIntent.Open)
        assertEquals(2, model.state.value.count)
        val finish = CompletableDeferred<Int>()
        model.onIntent(ExportIntent.Save { progress ->
            progress(1, 2)
            finish.await()
        })
        assertEquals(1, model.state.value.completed)
        assertEquals(2, model.state.value.total)
        finish.complete(2)
        runCurrent()
        assertEquals(2, model.state.value.saved)
        assertNull(model.state.value.total)
        model.onIntent(ExportIntent.Close)
        assertFalse(model.state.value.visible)
        model.onIntent(ExportIntent.Open)
        model.onIntent(ExportIntent.Save { error("write failed") })
        assertTrue(model.state.value.failed)
        model.onIntent(ExportIntent.Save { kotlinx.coroutines.awaitCancellation() })
        model.onIntent(ExportIntent.Cancel)
        runCurrent()
        assertFalse(model.state.value.failed)
        assertNull(model.state.value.total)
        assertNull(model.state.value.saved)
    }

    @Test
    fun groupsStatusesAndRoundsTheSentPercentage() {
        assertEquals(SubmissionSummary(0, 0, 0, 0), SubmissionSummary.of(emptyList()))
        assertEquals(SubmissionSummary(2, 1, 2, 40), SubmissionSummary.of(listOf(
            item("1", SubmissionState.QUEUED), item("2", SubmissionState.UPLOADING),
            item("3", SubmissionState.NEEDS_ATTENTION), item("4", SubmissionState.SUBMITTED), item("5", SubmissionState.SUBMITTED),
        )))
        assertEquals(67, SubmissionSummary.of(listOf(
            item("1", SubmissionState.QUEUED), item("2", SubmissionState.SUBMITTED), item("3", SubmissionState.SUBMITTED),
        )).sentPercent)
        assertTrue(item("1", SubmissionState.NEEDS_ATTENTION, "SERVICE_UNAVAILABLE").canRetry)
        assertFalse(item("2", SubmissionState.NEEDS_ATTENTION, "DUPLICATE_EXPRESSION").canRetry)
        assertFalse(item("3", SubmissionState.NEEDS_ATTENTION, "UNREADABLE_DRAFT").canRetry)
        assertFalse(item("4", SubmissionState.UPLOADING).canRetry)
    }

    @Test
    fun homeCountsFollowQueueEmissions() = withMain { store ->
        val queue = FakeQueue()
        val home = HomeViewModel(session, queue).stored(store)
        assertEquals("Ana", home.state.value.firstName)
        queue.grant.value = queue.grant.value.copy(deadlines = listOf(kotlin.time.Instant.fromEpochMilliseconds(5000)))
        runCurrent()
        assertEquals(queue.grant.value, home.state.value.grant)
        queue.items.value = listOf(item("1", SubmissionState.QUEUED))
        runCurrent()
        assertEquals(1, home.state.value.summary.pending)
        queue.items.value = listOf(item("1", SubmissionState.SUBMITTED))
        runCurrent()
        assertEquals(100, home.state.value.summary.sentPercent)
    }

    @Test
    fun homeDailyGoalCountsTodaysWordsAndPhrases() = withMain { store ->
        val queue = FakeQueue()
        val home = HomeViewModel(session, queue, today = { 1_000L until 2_000L }).stored(store)
        queue.items.value = listOf(
            saved("yesterday", 999, ContributionKind.WORD),
            saved("w1", 1_000, ContributionKind.WORD), saved("w2", 1_500, ContributionKind.WORD),
            saved("p1", 1_999, ContributionKind.PHRASE), saved("tomorrow", 2_000, ContributionKind.PHRASE),
            saved("unreadable", 1_200, null),
        )
        runCurrent()
        assertEquals(DailyGoal(words = 2, phrases = 1), home.state.value.goal)
        assertFalse(home.state.value.goal.reached)
    }

    @Test
    fun recordsFilterAndSortByCreationTime() = withMain { store ->
        val queue = FakeQueue()
        val model = RecordsViewModel(session.accountId, queue, FakePlayer(), RecordAudio { _, item, number -> item.takeFiles.getOrNull(number - 1) }).stored(store)
        queue.items.value = listOf(
            item("2", SubmissionState.QUEUED), item("1", SubmissionState.SUBMITTED),
            item("3", SubmissionState.UPLOADING), item("4", SubmissionState.NEEDS_ATTENTION),
        )
        runCurrent()
        assertEquals(listOf("4", "3", "2", "1"), model.state.value.items.map { it.contributionId })
        model.onIntent(RecordsIntent.Filter(RecordsFilter.PENDING))
        runCurrent()
        assertEquals(listOf("3", "2"), model.state.value.items.map { it.contributionId })
        model.onIntent(RecordsIntent.Filter(RecordsFilter.PROBLEMS))
        runCurrent()
        assertEquals(listOf("4"), model.state.value.items.map { it.contributionId })
    }

    @Test
    fun syncOnlyRetriesEligibleItemsAndIgnoresExtraTapsWhileRequesting() = withMain { store ->
        val queue = FakeQueue()
        val model = SyncViewModel(session.accountId, queue).stored(store)
        queue.items.value = listOf(item("1", SubmissionState.NEEDS_ATTENTION, "DUPLICATE_EXPRESSION"))
        runCurrent()
        assertFalse(model.state.value.canRetry)
        model.onIntent(SyncIntent.Retry)
        assertTrue(queue.retryCalls.isEmpty())

        queue.items.value += item("2", SubmissionState.NEEDS_ATTENTION, "SERVICE_UNAVAILABLE")
        runCurrent()
        assertTrue(model.state.value.canRetry)
        model.onIntent(SyncIntent.Retry)
        model.onIntent(SyncIntent.Retry)
        runCurrent()
        assertEquals(listOf("owner"), queue.retryCalls)
        assertFalse(model.state.value.canRetry)
        queue.gate.complete(Unit)
        runCurrent()
        assertTrue(model.state.value.canRetry)
    }

    @Test
    fun profileRequiresConfirmationBeforeLoggingOut() = withMain { store ->
        val auth = object : AuthRepository {
            override val session = MutableStateFlow<Session?>(this@TabViewModelsTest.session)
            override suspend fun login(email: String, password: String) = Outcome.Success(this@TabViewModelsTest.session)
            override suspend fun logout() { session.value = null }
        }
        val profile = ProfileViewModel(session, auth, FakeQueue(), AppVersion("0.1.0"), notifications = DemoNotificationRepository()).stored(store)
        profile.onIntent(ProfileIntent.Confirm)
        runCurrent()
        assertNotNull(auth.session.value)
        profile.onIntent(ProfileIntent.SignOut)
        assertTrue(profile.state.value.confirmSignOut)
        profile.onIntent(ProfileIntent.Cancel)
        assertFalse(profile.state.value.confirmSignOut)
        assertNotNull(auth.session.value)
        profile.onIntent(ProfileIntent.SignOut)
        profile.onIntent(ProfileIntent.Confirm)
        runCurrent()
        assertNull(auth.session.value)
    }

    @Test
    fun profileShowsStoredAccountsAndCountsUnsentRecordsForSignOut() = withMain { store ->
        val other = session.copy(accountId = "other", fullname = "Otra cuenta")
        val auth = object : AuthRepository {
            override val session = MutableStateFlow<Session?>(this@TabViewModelsTest.session)
            override val accounts = MutableStateFlow(listOf(this@TabViewModelsTest.session, other))
            override suspend fun switchAccount(accountId: String): Boolean {
                session.value = accounts.value.firstOrNull { it.accountId == accountId }
                return session.value != null
            }
            override suspend fun login(email: String, password: String) = Outcome.Success(other)
            override suspend fun logout() = Unit
        }
        val queue = FakeQueue()
        queue.items.value = listOf(item("1", SubmissionState.SAVED), item("2", SubmissionState.QUEUED),
            item("3", SubmissionState.SUBMITTED))
        val model = ProfileViewModel(session, auth, queue, AppVersion(), notifications = DemoNotificationRepository()).stored(store)
        runCurrent()

        model.onIntent(ProfileIntent.SignOut)
        assertEquals(2, model.state.value.pendingSubmissions)
        model.onIntent(ProfileIntent.Cancel)
        model.onIntent(ProfileIntent.OpenAccounts)
        assertEquals(listOf(session, other), model.state.value.accounts)
        assertTrue(model.state.value.showAccounts)
        model.onIntent(ProfileIntent.SwitchAccount(other.accountId))
        runCurrent()
        assertEquals(other, auth.session.value)
        assertFalse(model.state.value.showAccounts)
    }

    @Test
    fun recordsSearchByTextTranslationOrCodeAndFilterByKind() = withMain { store ->
        val queue = FakeQueue()
        val model = RecordsViewModel(session.accountId, queue, FakePlayer(), RecordAudio { _, _, _ -> null }).stored(store)
        queue.items.value = listOf(
            record("1", "Tepētl", "Montaña", "REG-000016", ContributionKind.WORD),
            record("2", "Kuali tonali", "Buenos días", "REG-000013", ContributionKind.PHRASE),
            record("3", "Atl", "Agua", null, ContributionKind.WORD, SubmissionState.SAVED),
        )
        runCurrent()
        fun shown() = model.state.value.items.map { it.contributionId }
        model.onIntent(RecordsIntent.Search("tepetl")); runCurrent()
        assertEquals(listOf("1"), shown(), "accents and macrons are ignored")
        model.onIntent(RecordsIntent.Search("días")); runCurrent()
        assertEquals(listOf("2"), shown(), "the Spanish translation is searched")
        for (code in listOf("REG-000013", "reg-13", "13")) {
            model.onIntent(RecordsIntent.Search(code)); runCurrent()
            assertEquals(listOf("2"), shown(), code)
        }
        model.onIntent(RecordsIntent.Search("")); runCurrent()
        model.onIntent(RecordsIntent.Filter(RecordsFilter.WORD)); runCurrent()
        assertEquals(listOf("3", "1"), shown())
        model.onIntent(RecordsIntent.Filter(RecordsFilter.PHRASE)); runCurrent()
        assertEquals(listOf("2"), shown())
        assertEquals(1, model.state.value.unsynced)
        assertFalse(model.state.value.hasProblems)
    }

    @Test
    fun sendAllRunsOnceAndPlaybackTogglesTheTappedRecord() = withMain { store ->
        val queue = FakeQueue()
        val player = FakePlayer()
        val model = RecordsViewModel(session.accountId, queue, player, RecordAudio { _, item, _ -> "/audio/${item.contributionId}.wav" }).stored(store)
        val item = record("1", "Atl", "Agua", null, ContributionKind.WORD, SubmissionState.SAVED)
        queue.items.value = listOf(item)
        runCurrent()
        model.onIntent(RecordsIntent.SyncNow)
        model.onIntent(RecordsIntent.SyncNow)
        runCurrent()
        assertEquals(listOf<Pair<String, Set<String>?>>(session.accountId to null), queue.sent)
        assertTrue(model.state.value.syncing)
        queue.gate.complete(Unit); runCurrent()
        assertFalse(model.state.value.syncing)

        model.onIntent(RecordsIntent.Play(item)); runCurrent()
        assertEquals(listOf("/audio/1.wav"), player.played)
        assertEquals("1", model.state.value.playing)
        model.onIntent(RecordsIntent.Play(item)); runCurrent()
        assertNull(model.state.value.playing)
    }

    @Test
    fun playbackReportsAudioThatCannotBeLoaded() = withMain { store ->
        val queue = FakeQueue()
        val player = FakePlayer()
        val model = RecordsViewModel(session.accountId, queue, player, RecordAudio { _, _, _ -> null }).stored(store)
        model.onIntent(RecordsIntent.Play(record("1", "Atl", "Agua", "REG-000001", ContributionKind.WORD))); runCurrent()
        assertTrue(model.state.value.audioUnavailable)
        assertTrue(player.played.isEmpty())
        model.onIntent(RecordsIntent.DismissAudioMessage); runCurrent()
        assertFalse(model.state.value.audioUnavailable)
    }

    private fun record(
        id: String, text: String, spanish: String, code: String?, kind: ContributionKind,
        state: SubmissionState = SubmissionState.SUBMITTED,
    ) = Submission(id, text, state, publicCode = code, createdAt = id.toLong(), kind = kind, spanishText = spanish, takeCount = 3)

    private class FakePlayer : AudioPlayer {
        val played = mutableListOf<String>()
        override val positionMs = MutableStateFlow<Long?>(null)
        override suspend fun play(filePath: String) {
            played += filePath
            positionMs.value = 0
        }
        override fun stop() {
            positionMs.value = null
        }
    }

    private fun saved(id: String, at: Long, kind: ContributionKind?) =
        Submission(id, id, SubmissionState.SUBMITTED, createdAt = at, kind = kind)

    @Test
    fun syncCountsTheBatchBeingSentAndShowsTheLastSendTime() = withMain { store ->
        val queue = FakeQueue()
        val log = MemorySentLog()
        val model = SyncViewModel(session.accountId, queue, sentLog = log).stored(store)
        queue.items.value = listOf(item("1", SubmissionState.QUEUED), item("2", SubmissionState.QUEUED), item("3", SubmissionState.QUEUED))
        runCurrent()
        queue.grant.value = queue.grant.value.copy(ended = true)
        runCurrent()
        assertTrue(model.state.value.grant.ended)
        assertNull(model.state.value.sending, "queued but nothing uploading yet")
        assertNull(model.state.value.lastSentMs)

        queue.items.value = listOf(item("1", SubmissionState.UPLOADING), item("2", SubmissionState.QUEUED), item("3", SubmissionState.QUEUED))
        runCurrent()
        assertEquals(SendProgress(1, 3), model.state.value.sending)

        queue.items.value = listOf(item("1", SubmissionState.SUBMITTED), item("2", SubmissionState.SUBMITTED), item("3", SubmissionState.UPLOADING))
        log.record(session.accountId, 1_000)
        runCurrent()
        assertEquals(SendProgress(3, 3), model.state.value.sending)
        assertEquals(1_000L, model.state.value.lastSentMs)

        queue.items.value = queue.items.value.map { it.copy(state = SubmissionState.SUBMITTED) }
        runCurrent()
        assertNull(model.state.value.sending)

        // A new batch starts counting from one.
        queue.items.value += item("4", SubmissionState.UPLOADING)
        runCurrent()
        assertEquals(SendProgress(1, 1), model.state.value.sending)
    }

    @Test
    fun syncRereadsStorageWhenRecordsChangeAndHidesItWhenUnreadable() = withMain { store ->
        val queue = FakeQueue()
        var free = 2_000L * 1024 * 1024
        var fails = false
        val storage = object : mx.edu.orizaba.nahuatlcorpus.collector.data.storage.StorageInfo {
            override suspend fun status(accountId: String) =
                if (fails) error("unreadable") else mx.edu.orizaba.nahuatlcorpus.collector.data.storage.StorageStatus(free, 5_000_000)
        }
        val model = SyncViewModel(session.accountId, queue, storage = storage).stored(store)
        runCurrent()
        assertEquals(false, model.state.value.storage?.low)

        free = 100L * 1024 * 1024
        queue.items.value = listOf(item("1", SubmissionState.SAVED))
        runCurrent()
        assertEquals(true, model.state.value.storage?.low, "a new record re-reads the free space")

        fails = true
        queue.items.value = emptyList()
        runCurrent()
        assertNull(model.state.value.storage)
    }

    @Test
    fun theSentLogKeepsTheLatestTimePerAccount() = runTest {
        val log = MemorySentLog()
        log.record("a", 5)
        log.record("a", 3)
        log.record("b", 7)
        assertEquals(5L, log.lastSent("a").first())
        assertEquals(7L, log.lastSent("b").first())
        assertNull(log.lastSent("c").first())
    }

    private fun item(id: String, state: SubmissionState, problem: String? = null) =
        Submission(id, id, state, problem = problem, createdAt = id.toLong())

    @Test
    fun detailUsesOnlyTheRequestedRecordAndPlaysItsAvailableTakes() = withMain { store ->
        val queue = FakeQueue()
        val player = FakePlayer()
        val target = item("1", SubmissionState.SAVED)
        var missingSecond = true
        val model = RecordDetailViewModel(session.accountId, target.contributionId, queue, player,
            RecordAudio { accountId, record, number ->
                assertEquals(session.accountId, accountId)
                assertEquals("1", record.contributionId)
                if (number == 2 && missingSecond) null else "take-$number.wav"
            }, DemoCatalogRepository(emptyList(), emptyList())).stored(store)
        queue.items.value = listOf(item("2", SubmissionState.SAVED), target)
        runCurrent()
        assertEquals(target, model.state.value.record)
        assertEquals(mapOf(1 to true, 2 to false, 3 to true), model.state.value.audio)

        model.onIntent(RecordDetailIntent.Play(2))
        model.onIntent(RecordDetailIntent.Play(1))
        runCurrent()
        assertEquals(1, model.state.value.playing)
        model.onIntent(RecordDetailIntent.Play(3))
        runCurrent()
        assertEquals(3, model.state.value.playing)
        assertEquals(listOf("take-1.wav", "take-3.wav"), player.played)
        model.onIntent(RecordDetailIntent.Play(3))
        runCurrent()
        assertNull(model.state.value.playing)
        assertNull(player.positionMs.value)

        missingSecond = false
        queue.items.value = listOf(target.copy(state = SubmissionState.SUBMITTED))
        runCurrent()
        model.onIntent(RecordDetailIntent.Play(2))
        runCurrent()
        assertEquals(2, model.state.value.playing)
        assertEquals("take-2.wav", player.played.last())
        model.stopPlayback()
        assertNull(player.positionMs.value)
    }

    @Test
    fun detailOffersSyncOnlyForSendableRecordsAndHandlesAudioFailure() = withMain { store ->
        val queue = FakeQueue()
        val model = RecordDetailViewModel(session.accountId, "1", queue, FakePlayer(),
            RecordAudio { _, _, _ -> throw kotlinx.io.IOException("offline") },
            DemoCatalogRepository(emptyList(), emptyList())).stored(store)
        model.effects.test {
            queue.items.value = listOf(item("1", SubmissionState.SAVED))
            runCurrent()
            model.onIntent(RecordDetailIntent.Send)
            assertEquals(OpenRecordSync("1", retry = false), awaitItem())
            for (state in listOf(SubmissionState.QUEUED, SubmissionState.UPLOADING, SubmissionState.SUBMITTED)) {
                queue.items.value = listOf(item("1", state))
                runCurrent()
                assertFalse(model.state.value.canSend)
                assertEquals(mapOf(1 to false, 2 to false, 3 to false), model.state.value.audio)
                model.onIntent(RecordDetailIntent.Send)
                expectNoEvents()
            }
            queue.items.value = listOf(item("1", SubmissionState.NEEDS_ATTENTION, "SERVICE_UNAVAILABLE"))
            runCurrent()
            model.onIntent(RecordDetailIntent.Send)
            assertEquals(OpenRecordSync("1", retry = true), awaitItem())
        }
    }

    @Test
    fun syncPreselectOnlyIncludesRequestedSavedRecords() = withMain { store ->
        val queue = FakeQueue()
        queue.gate.complete(Unit)
        val sync = SyncViewModel(session.accountId, queue).stored(store)
        queue.items.value = listOf(item("1", SubmissionState.SAVED), item("2", SubmissionState.SAVED),
            item("3", SubmissionState.QUEUED))
        sync.onIntent(SyncIntent.Preselect(setOf("2", "3", "missing")))
        runCurrent()
        assertEquals(setOf("2"), sync.state.value.selectedIds)
        sync.onIntent(SyncIntent.Send)
        runCurrent()
        assertEquals(listOf<Pair<String, Set<String>?>>(session.accountId to setOf("2")), queue.sent)
    }

    @Test
    fun syncSelectsAllSavedAndCanSendASubset() = withMain { store ->
        val queue = FakeQueue()
        queue.gate.complete(Unit)
        val sync = SyncViewModel(session.accountId, queue).stored(store)
        queue.items.value = listOf(item("1", SubmissionState.SAVED), item("2", SubmissionState.SAVED))
        runCurrent()
        assertEquals(setOf("1", "2"), sync.state.value.selectedIds)
        sync.onIntent(SyncIntent.Toggle("1", false))
        runCurrent()
        sync.onIntent(SyncIntent.Send)
        runCurrent()
        assertEquals(listOf<Pair<String, Set<String>?>>(session.accountId to setOf("2")), queue.sent)
        sync.onIntent(SyncIntent.Toggle("1", true))
        runCurrent()
        sync.onIntent(SyncIntent.Send)
        runCurrent()
        assertEquals<Pair<String, Set<String>?>>(session.accountId to null, queue.sent.last())
    }

    @Test
    fun homeSendsAllAndProfilePersistsTheSettingPerAccount() = withMain { store ->
        val queue = FakeQueue()
        queue.gate.complete(Unit)
        val home = HomeViewModel(session, queue).also { store.put("home", it) }
        home.sendPending()
        runCurrent()
        assertEquals(listOf<Pair<String, Set<String>?>>(session.accountId to null), queue.sent)

        val settings = MemoryAutoSendSettings()
        val auth = object : AuthRepository {
            override val session = MutableStateFlow<Session?>(this@TabViewModelsTest.session)
            override suspend fun login(email: String, password: String) = Outcome.Success(this@TabViewModelsTest.session)
            override suspend fun logout() = Unit
        }
        val profile = ProfileViewModel(session, auth, queue, AppVersion(), settings, DemoNotificationRepository()).stored(store)
        assertFalse(profile.state.value.autoSend)
        profile.onIntent(ProfileIntent.SetAutoSend(true))
        runCurrent()
        assertTrue(profile.state.value.autoSend)
        assertTrue(settings.enabled(session.accountId))
        assertFalse(settings.enabled("other"))
    }

    @Test
    fun detailOnlyAcceptsAnotherListedVariant() = withMain { store ->
        val queue = FakeQueue()
        queue.items.value = listOf(item("1", SubmissionState.NEEDS_ATTENTION, "UNKNOWN_VARIANT")
            .copy(metadata = DraftMetadata(variantCode = "old")))
        val model = RecordDetailViewModel(session.accountId, "1", queue, FakePlayer(),
            RecordAudio { _, _, _ -> null }, DemoCatalogRepository(emptyList(),
                listOf(CatalogItem("old", "Old"), CatalogItem("otra", "Otra")))).stored(store)
        runCurrent()
        assertEquals(mapOf("otra" to "Otra"), model.state.value.replacements)
        model.onIntent(RecordDetailIntent.ReplaceVariant("otra"))
        runCurrent()
        assertEquals("otra", queue.replacement)
    }

    private class FakeQueue : SubmissionQueue {
        val grant = MutableStateFlow(mx.edu.orizaba.nahuatlcorpus.collector.data.upload.GrantStatus())
        override fun grantStatus() = grant
        var replacement: String? = null
        override suspend fun replaceVariant(accountId: String, id: String, code: String) { replacement = code }

        val items = MutableStateFlow<List<Submission>>(emptyList())
        val retryCalls = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        override fun submissions(accountId: String) = items
        override suspend fun enqueue(accountId: String, draft: RecordingDraft) = Unit
        val sent = mutableListOf<Pair<String, Set<String>?>>()
        override suspend fun send(accountId: String, ids: Collection<String>) {
            sent += accountId to ids.toSet()
            gate.await()
        }
        override suspend fun sendAll(accountId: String) {
            sent += accountId to null
            gate.await()
        }
        override suspend fun retryNow(accountId: String, ids: Set<String>?) {
            retryCalls += accountId
            gate.await()
        }
    }

    private fun <T : ViewModel> T.stored(store: ViewModelStore): T = apply { store.put("model", this) }

    private fun withMain(block: suspend TestScope.(ViewModelStore) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            block(store)
        } finally {
            store.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }
}
