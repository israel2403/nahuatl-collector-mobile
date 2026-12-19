package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.lifecycle.ViewModelStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.RemoteCatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftFiles
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftStore
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.CatalogCacheDao
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.CatalogCacheEntity
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AccessTokens
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.ContributionUploader
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.MemorySubmissionDao
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.PersistentSubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionFiles
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.UploadScheduler
import mx.edu.orizaba.nahuatlcorpus.collector.feature.home.HomeViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.MetadataField
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.RecordIntent
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.RecordViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.*
import mx.edu.orizaba.nahuatlcorpus.collector.platform.*
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Role
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TranslationState
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Prosody
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Plan 9b: a contributor records and saves a full contribution while the server never answers.
 * The real catalog, draft and upload-queue code runs against an HTTP engine that hangs on every
 * request, so anything on the record path that waited for the network would never finish.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OfflineRecordingTest {
    private val requests = mutableListOf<String>()
    private val deadServer = HttpClient(MockEngine { request ->
        synchronized(requests) { requests += "${request.method.value} ${request.url.encodedPath}" }
        awaitCancellation()
    })
    private val tokens = object : AccessTokens {
        override val accountId = "account"
        override suspend fun current() = Outcome.Success("token")
        override suspend fun renew(rejected: String) = Outcome.Success("token")
    }

    @Test
    fun recordsAndSavesThreeTakesWithoutWaitingForTheServer() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val api = AuthorizedApi(JsonApiHttp(deadServer, "https://api.test"), tokens)
            val emptyCache = object : CatalogCacheDao {
                override suspend fun find(kind: String): CatalogCacheEntity? = null
                override suspend fun upsert(entity: CatalogCacheEntity) = Unit
            }
            // Worst case: the phone believes it is online, so the catalog does try to refresh.
            val catalog = RemoteCatalogRepository(api, emptyCache, { 0 }, backgroundScope, online = { true }, warn = {})
            val dao = MemorySubmissionDao()
            val scheduled = mutableListOf<String>()
            val queue = PersistentSubmissionQueue(
                dao,
                object : SubmissionFiles {
                    override suspend fun archive(accountId: String, draft: RecordingDraft) = draft
                    override suspend fun release(accountId: String, contributionId: String) = Unit
                },
                object : UploadScheduler { override fun schedule(contributionId: String) { scheduled += contributionId } },
                { ContributionUploader(api, Dispatchers.IO, "Test") },
                signedInAccount = { "account" },
                nowMs = { Clock.System.now().toEpochMilliseconds() },
                hasSession = { true },
                autoSend = { true },
            )
            val session = Session("account", "Ana García", "ana@example.invalid", setOf(Role.CONTRIBUTOR))
            val home = HomeViewModel(session, queue).also { store.put("home", it) }
            val model = RecordViewModel(
                session, DraftRepository(MemoryDraftStore(), NoDraftFiles, { "draft-1" }, { 1L }), catalog,
                SilentRecorder, SpeechAnalyzer, IdlePlayer, DraftAudioPaths { _, id, take -> "$id/$take.wav" },
                MicrophonePermission { true }, queue,
            ).also { store.put("record", it) }
            fun send(vararg intents: RecordIntent) { intents.forEach(model::onIntent); runCurrent() }

            // The lists come from the seed in the APK; reading it is local I/O.
            eventually("the variant and category lists to load") {
                model.state.value.categories.isNotEmpty() && model.state.value.variants.isNotEmpty()
            }
            send(RecordIntent.ContinueKind)
            eventually("the metadata form") { model.state.value.draft?.step == FlowStep.EditingMetadata }
            send(
                RecordIntent.Edit(MetadataField.NAHUATL, "Kuali tonali"),
                RecordIntent.Translation(TranslationState.PENDING),
                RecordIntent.Edit(MetadataField.CATEGORY, model.state.value.categories.first().code),
                RecordIntent.Edit(MetadataField.VARIANT, model.state.value.variants.first().code),
                RecordIntent.ContinueMetadata,
            )
            assertEquals(FlowStep.Take(1, TakePhase.READY), model.state.value.draft?.step)
            for (number in 1..3) {
                send(RecordIntent.Start, RecordIntent.Stop)
                assertEquals(FlowStep.Take(number, TakePhase.REVIEWING), model.state.value.draft?.step)
                send(RecordIntent.ConfirmTake)
            }
            assertEquals(FlowStep.Complete, model.state.value.draft?.step)
            send(RecordIntent.Save)
            eventually("the contribution to be saved") { model.state.value.saved != null }

            assertEquals(3, model.state.value.saved?.confirmedTakes?.size)
            val row = dao.rows.value.single()
            assertEquals(SubmissionState.QUEUED.name, row.state, "waits in the phone's queue for the network")
            assertEquals(listOf(row.contributionId), scheduled, "the upload is left to the background job")
            eventually("the daily goal to count it") { home.state.value.goal.let { it.words + it.phrases } == 1 }

            // Only the catalog's background refresh touched the network, and nothing waited for it.
            val made = synchronized(requests) { requests.toList() }
            assertTrue(made.isNotEmpty(), "the catalog refresh was still hanging during the whole recording")
            assertTrue(made.all { it.startsWith("GET /api/v1/catalog/") }, "unexpected requests: $made")
        } finally {
            store.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    /** Runs pending work until [done], allowing real time for local file reads. */
    private fun TestScope.eventually(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (true) {
            runCurrent()
            if (done()) return
            if (System.currentTimeMillis() > deadline) fail("Timed out waiting for $what")
            Thread.sleep(10)
        }
    }

    private class MemoryDraftStore : DraftStore {
        private var draft: RecordingDraft? = null
        override suspend fun load(accountId: String) = draft
        override suspend fun save(accountId: String, draft: RecordingDraft) { this.draft = draft }
        override suspend fun delete(accountId: String) { draft = null }
    }

    private object NoDraftFiles : DraftFiles {
        override suspend fun delete(paths: Set<String>) = Unit
        override suspend fun deleteAllExcept(accountId: String, keep: Set<String>) = Unit
    }

    private object SilentRecorder : AudioRecorder {
        override val levels = emptyFlow<Float>()
        override val elapsedMs = MutableStateFlow(0L)
        override val autoStops = emptyFlow<StopReason>()
        override suspend fun start(filePath: String) = Outcome.Success(RecordingStarted(500))
        override suspend fun stop() = Outcome.Success(Unit)
    }

    private object SpeechAnalyzer : TakeAnalyzer {
        override suspend fun analyze(filePath: String) =
            TakeAnalysis(filePath, 1400, -6.0, false, RecordingQuality.OPTIMAL, Prosody(900, 150.0, 1.0, 50))
        override suspend fun analyzeRecording(filePath: String) = AnalyzedRecording(analyze(filePath), 125)
    }

    private object IdlePlayer : AudioPlayer {
        override val positionMs = MutableStateFlow<Long?>(null)
        override suspend fun play(filePath: String) = Unit
        override fun stop() = Unit
    }
}
