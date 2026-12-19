package mx.edu.orizaba.nahuatlcorpus.collector.feature.record

import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoCatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogItem
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftFiles
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftStore
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.*
import mx.edu.orizaba.nahuatlcorpus.collector.platform.*
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Role
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TranslationState
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Prosody
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.TakeVariation
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class RecordViewModelTest {
    @Test
    fun registrationVariantIsSuggestedOnlyIfListedAndNeverReplacesAChoice() = withFixture {
        restart("retired")
        send(RecordIntent.ContinueKind)
        assertNull(model.state.value.draft?.metadata?.variantCode)
        persisted = null
        restart("otra")
        send(RecordIntent.ContinueKind)
        assertEquals("otra", model.state.value.draft?.metadata?.variantCode)
        send(RecordIntent.Edit(MetadataField.VARIANT, "sierra-pue"), RecordIntent.Back, RecordIntent.ContinueKind)
        assertEquals("sierra-pue", model.state.value.draft?.metadata?.variantCode)
    }

    @Test
    fun twentyRapidEditsUpdateImmediatelyAndSaveOnce() = withFixture {
        send(RecordIntent.ContinueKind)
        val writesBefore = writes
        val text = "Tletl cualli tonalli"
        repeat(20) { index ->
            val value = text.take(index + 1)
            model.onIntent(RecordIntent.Edit(MetadataField.NAHUATL, value))
            assertEquals(value, model.state.value.draft?.metadata?.nahuatlText)
        }
        assertEquals("", persisted?.metadata?.nahuatlText)
        elapse(299)
        assertEquals(writesBefore, writes)
        elapse(1)
        assertEquals(text, persisted?.metadata?.nahuatlText)
        assertEquals(writesBefore + 1, writes)
    }

    @Test
    fun slowDraftSaveDoesNotReplaceNewerInput() = withFixture {
        send(RecordIntent.ContinueKind)
        val firstWrite = CompletableDeferred<Unit>()
        saveGate = firstWrite
        send(RecordIntent.Edit(MetadataField.NAHUATL, "Tle"))
        elapse(300)
        send(RecordIntent.Edit(MetadataField.NAHUATL, "Tletl"))
        firstWrite.complete(Unit)
        drain()
        assertEquals("Tle", persisted?.metadata?.nahuatlText)
        assertEquals("Tletl", model.state.value.draft?.metadata?.nahuatlText)
        elapse(300)
        assertEquals("Tletl", persisted?.metadata?.nahuatlText)
    }

    @Test
    fun backgroundAndBackFlushWithoutWaitingForDebounce() = withFixture {
        send(RecordIntent.ContinueKind)
        send(RecordIntent.Edit(MetadataField.NAHUATL, "Tletl"), RecordIntent.Background)
        assertEquals("Tletl", persisted?.metadata?.nahuatlText)
        send(RecordIntent.Edit(MetadataField.NAHUATL, "Atl"), RecordIntent.Back)
        assertEquals("Atl", persisted?.metadata?.nahuatlText)
        assertEquals(FlowStep.ChoosingKind, persisted?.step)
    }

    @Test
    fun completesThreeTakesAndShowsUploadStatus() = withFixture {
        ready()
        send(RecordIntent.Save)
        assertTrue(uploads.value.isEmpty())
        model.state.test {
            assertEquals(FlowStep.Take(1, TakePhase.READY), awaitItem().draft?.step)
            for (number in 1..3) {
                send(RecordIntent.Start, RecordIntent.Stop)
                assertEquals(FlowStep.Take(number, TakePhase.REVIEWING), expectMostRecentItem().draft?.step)
                send(RecordIntent.ConfirmTake)
                expectMostRecentItem()
            }
            assertEquals(FlowStep.Complete, persisted?.step)
            assertNull(model.state.value.saved)
            assertTrue(uploads.value.isEmpty())
            send(RecordIntent.Save)
            assertEquals(3, expectMostRecentItem().saved?.confirmedTakes?.size)
            assertNull(persisted)
            assertNull(model.state.value.publicCode)
            uploads.value = uploads.value.map { it.copy(state = SubmissionState.UPLOADING) } +
                Submission("another-draft", "atl", SubmissionState.SUBMITTED, publicCode = "REG-000014")
            drain()
            val uploading = expectMostRecentItem()
            assertEquals(SubmissionState.UPLOADING, uploading.submission)
            assertNull(uploading.publicCode)

            uploads.value = uploads.value.map {
                if (it.contributionId == model.state.value.saved?.contributionId)
                    it.copy(state = SubmissionState.SUBMITTED, publicCode = "REG-000015")
                else it
            }
            drain()
            val submitted = expectMostRecentItem()
            assertEquals(SubmissionState.SUBMITTED, submitted.submission)
            assertEquals("REG-000015", submitted.publicCode)
            send(RecordIntent.Another)
            assertNull(expectMostRecentItem().publicCode)
        }
    }

    @Test
    fun backAndDeleteModalPreserveDraftUntilConfirmed() = withFixture {
        ready()
        send(RecordIntent.Back)
        assertEquals(FlowStep.EditingMetadata, persisted?.step)
        send(RecordIntent.Back)
        assertEquals(FlowStep.ChoosingKind, persisted?.step)
        send(RecordIntent.ContinueKind, RecordIntent.ContinueMetadata, RecordIntent.Start, RecordIntent.Stop)
        send(RecordIntent.RequestDeleteTake(1))
        assertEquals(RecordDialog.DELETE_TAKE, model.state.value.dialog)
        send(RecordIntent.DismissDialog)
        assertEquals(FlowStep.Take(1, TakePhase.REVIEWING), persisted?.step)
        send(RecordIntent.RequestDeleteTake(1), RecordIntent.DeleteTake)
        assertEquals(FlowStep.Take(1, TakePhase.READY), persisted?.step)
        assertTrue(persisted?.takes.orEmpty().isEmpty())
    }

    @Test
    fun clippedTakeCanBeKeptAfterReview() = withFixture {
        quality = RecordingQuality.CLIPPED
        ready()
        send(RecordIntent.Start, RecordIntent.Stop)
        assertTrue(model.state.value.reviewingClippedTake)

        send(RecordIntent.ConfirmTake)

        assertEquals(FlowStep.Take(2, TakePhase.READY), persisted?.step)
        assertEquals(true, persisted?.confirmedTakes?.single()?.analysis?.clipped)
        assertFalse(model.state.value.reviewingClippedTake)
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun retryingAClippedTakeDeletesItWithoutADialog() = withFixture {
        quality = RecordingQuality.CLIPPED
        ready()
        send(RecordIntent.Start, RecordIntent.Stop)
        val file = requireNotNull(persisted?.takes?.get(1)).filePath

        send(RecordIntent.RetryClippedTake)

        assertEquals(FlowStep.Take(1, TakePhase.READY), persisted?.step)
        assertTrue(persisted?.takes.orEmpty().isEmpty())
        assertEquals(listOf(file), deleted)
        assertNull(model.state.value.dialog)
        assertFalse(model.state.value.reviewingClippedTake)
    }

    @Test
    fun loudnessHintFollowsRecorderLevelsAndClearsWhenRecordingStops() = withFixture {
        ready()
        send(RecordIntent.Start)
        feed(250, -1.0)
        assertFalse(model.state.value.loudnessHint)
        feed(50, -1.0)
        assertTrue(model.state.value.loudnessHint)
        send(RecordIntent.Stop)
        assertFalse(model.state.value.loudnessHint)
    }

    @Test
    fun silentTakeCannotBeConfirmed() = withFixture {
        quality = RecordingQuality.SILENT
        ready()
        send(RecordIntent.Start, RecordIntent.Stop, RecordIntent.ConfirmTake)
        assertEquals(FlowStep.Take(1, TakePhase.REVIEWING), persisted?.step)
        assertIs<FlowError.TakeNotConfirmable>(model.state.value.flowError)
    }

    @Test
    fun processRestartRecoversInterruptedTakeAndCanDiscardDraft() = withFixture {
        ready()
        send(RecordIntent.Start)
        restart()
        assertEquals(RecordDialog.RESUME, model.state.value.dialog)
        send(RecordIntent.ContinueDraft)
        assertEquals(FlowStep.Take(1, TakePhase.REVIEWING), persisted?.step)
        assertEquals(RecordingQuality.OPTIMAL, persisted?.takes?.get(1)?.analysis?.quality)
        restart()
        send(RecordIntent.RequestDiscardDraft)
        assertEquals(RecordDialog.DISCARD_DRAFT, model.state.value.dialog)
        send(RecordIntent.DismissDialog)
        assertEquals(RecordDialog.RESUME, model.state.value.dialog)
        send(RecordIntent.RequestDiscardDraft, RecordIntent.DiscardDraft)
        assertEquals(FlowStep.ChoosingKind, persisted?.step)
        assertNull(model.state.value.dialog)
        assertTrue(persisted?.takes.orEmpty().isEmpty())
    }

    @Test
    fun overviewSwitchesPlaybackAndRecomputesWarningsAfterRetake() = withFixture {
        ready()
        repeat(2) { send(RecordIntent.Start, RecordIntent.Stop, RecordIntent.ConfirmTake) }
        send(RecordIntent.OpenTakes, RecordIntent.Save)
        assertTrue(uploads.value.isEmpty())
        assertEquals(TakeVariation.TOO_SIMILAR, persisted?.takeVariation(2))
        send(RecordIntent.PlayPause(1), RecordIntent.PlayPause(2))
        assertEquals(listOf("1.wav", "stop", "2.wav"), playbackCalls)
        assertEquals(2, model.state.value.playingTake)
        send(RecordIntent.PlayPause(2))
        assertNull(model.state.value.playingTake)
        send(RecordIntent.RequestDeleteTake(1), RecordIntent.DeleteTake)
        assertEquals(TakeVariation.UNKNOWN, persisted?.takeVariation(2))
        assertEquals(FlowStep.Take(1, TakePhase.READY), persisted?.step)
        restart()
        send(RecordIntent.ContinueDraft)
        prosody = prosody.copy(speechMs = 500)
        send(RecordIntent.Start, RecordIntent.Stop, RecordIntent.ConfirmTake)
        assertEquals(FlowStep.Take(3, TakePhase.READY), persisted?.step)
        assertEquals(TakeVariation.DISTINCT, persisted?.takeVariation(2))
    }

    @Test
    fun restartsAnExplicitSaveInterruptedWhileHandingOffAudio() = withFixture {
        ready()
        repeat(3) { send(RecordIntent.Start, RecordIntent.Stop, RecordIntent.ConfirmTake) }
        queueGate = CompletableDeferred()
        send(RecordIntent.Save)
        assertEquals(FlowStep.Saving, persisted?.step)
        assertTrue(uploads.value.isEmpty())
        queueGate = null
        restart()
        assertNull(persisted)
        assertEquals(3, model.state.value.saved?.confirmedTakes?.size)
        assertEquals(1, uploads.value.size)
    }

    @Test
    fun noSpeechDiscardsTheFileAndReturnsToReady() = withFixture {
        ready()
        send(RecordIntent.Start)
        val path = persisted?.takes?.get(1)?.filePath
        feed(5_000)
        assertEquals(SilencePrompt(SilenceKind.NO_SPEECH, 3), model.state.value.silencePrompt)
        feed(3_000)
        assertEquals(FlowStep.Take(1, TakePhase.READY), persisted?.step)
        assertTrue(persisted?.takes.orEmpty().isEmpty())
        assertEquals(listOf(path), deleted)
        assertEquals(RecordProblem.NO_SPEECH, model.state.value.problem)
        assertNull(model.state.value.silencePrompt)
    }

    @Test
    fun speechClosesThePromptAndTrailingSilenceStopsForReview() = withFixture {
        ready()
        send(RecordIntent.Start)
        feed(5_000)
        feed(200, -31.0)
        assertNull(model.state.value.silencePrompt)
        feed(3_000)
        assertEquals(SilencePrompt(SilenceKind.TRAILING, 2), model.state.value.silencePrompt)
        feed(2_000)
        assertEquals(FlowStep.Take(1, TakePhase.REVIEWING), persisted?.step)
        assertEquals(125, persisted?.takes?.get(1)?.roomToneMs)
        assertTrue(deleted.isEmpty())
        assertNull(model.state.value.silencePrompt)
    }

    private fun withFixture(block: suspend Fixture.() -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val fixture = Fixture(this)
        try {
            fixture.restart()
            fixture.block()
        } finally {
            fixture.close()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private class Fixture(private val scope: TestScope) {
        var quality = RecordingQuality.OPTIMAL
        var persisted: RecordingDraft? = null
        var writes = 0
        var saveGate: CompletableDeferred<Unit>? = null
        var prosody = Prosody(900, 150.0, 1.0, 50)
        var queueGate: CompletableDeferred<Unit>? = null
        val deleted = mutableListOf<String>()
        private val db = MutableSharedFlow<AudioLevelDb>(extraBufferCapacity = 8)
        private var captured = 0L
        val playbackCalls = mutableListOf<String>()
        val uploads = MutableStateFlow<List<Submission>>(emptyList())
        lateinit var model: RecordViewModel
        private var owner = ViewModelStore()
        private var sequence = 0
        private val store = object : DraftStore {
            override suspend fun load(accountId: String) = persisted
            override suspend fun save(accountId: String, draft: RecordingDraft) {
                saveGate?.await()
                writes++
                persisted = draft
            }
            override suspend fun delete(accountId: String) { persisted = null }
        }
        private val files = object : DraftFiles {
            override suspend fun delete(paths: Set<String>) { deleted += paths }
            override suspend fun deleteAllExcept(accountId: String, keep: Set<String>) = Unit
        }
        private val recorder = object : AudioRecorder {
            override val levels = emptyFlow<Float>()
            override val levelsDb = db
            override val elapsedMs = MutableStateFlow(0L)
            override val autoStops = emptyFlow<StopReason>()
            override suspend fun start(filePath: String) = Outcome.Success(RecordingStarted(500))
            override suspend fun stop() = Outcome.Success(Unit)
        }
        private val player = object : AudioPlayer {
            override val positionMs = MutableStateFlow<Long?>(null)
            override suspend fun play(filePath: String) {
                assertNull(positionMs.value, "previous playback must be stopped before starting another take")
                playbackCalls += filePath.substringAfterLast('/')
                positionMs.value = 0
            }
            override fun stop() {
                playbackCalls += "stop"
                positionMs.value = null
            }
        }
        private val queue = object : SubmissionQueue {
            override suspend fun enqueue(accountId: String, draft: RecordingDraft) {
                queueGate?.await()
                uploads.value = listOf(Submission(draft.contributionId, draft.metadata.nahuatlText, SubmissionState.QUEUED))
            }
            override fun submissions(accountId: String) = uploads
            override suspend fun send(accountId: String, ids: Collection<String>) = Unit
            override suspend fun sendAll(accountId: String) = Unit
            override suspend fun retryNow(accountId: String, ids: Set<String>?) = Unit
        }

        fun restart(defaultVariant: String? = null) {
            owner.clear()
            owner = ViewModelStore()
            val session = Session("account", "Demo", "demo@example.invalid", setOf(Role.CONTRIBUTOR), defaultVariant)
            model = RecordViewModel(
                session,
                DraftRepository(store, files, { "draft-${++sequence}" }, { 1L }),
                DemoCatalogRepository(listOf(CatalogItem("otros", "Otros")), listOf(CatalogItem("otra", "Otra"), CatalogItem("sierra-pue", "Sierra Norte"))),
                recorder, object : TakeAnalyzer {
                    override suspend fun analyze(filePath: String) = TakeAnalysis(filePath, 1400, -6.0, quality == RecordingQuality.CLIPPED, quality, prosody)
                    override suspend fun analyzeRecording(filePath: String) = AnalyzedRecording(analyze(filePath), 125)
                }, player,
                DraftAudioPaths { _, id, take -> "$id/$take.wav" }, MicrophonePermission { true }, queue,
            )
            owner.put("record", model)
            scope.runCurrent()
        }

        fun feed(durationMs: Int, dbfs: Double = Double.NEGATIVE_INFINITY) {
            repeat(durationMs / 50) {
                captured += 50
                assertTrue(db.tryEmit(AudioLevelDb(dbfs, captured)))
                scope.runCurrent()
            }
        }

        fun close() { owner.clear() }
        fun drain() = scope.runCurrent()

        fun elapse(ms: Long) { scope.advanceTimeBy(ms); scope.runCurrent() }

        fun ready() {
            send(RecordIntent.ContinueKind)
            send(
                RecordIntent.Edit(MetadataField.NAHUATL, "atl"),
                RecordIntent.Translation(TranslationState.PENDING),
                RecordIntent.Edit(MetadataField.CATEGORY, "otros"),
                RecordIntent.Edit(MetadataField.VARIANT, "otra"),
                RecordIntent.ContinueMetadata,
            )
        }

        fun send(vararg intents: RecordIntent) {
            intents.forEach(model::onIntent)
            scope.runCurrent()
        }
    }
}
