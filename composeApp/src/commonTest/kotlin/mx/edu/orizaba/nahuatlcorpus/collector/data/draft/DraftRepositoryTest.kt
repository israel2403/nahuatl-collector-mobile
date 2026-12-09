package mx.edu.orizaba.nahuatlcorpus.collector.data.draft

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.test.runTest
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.DraftMetadata
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.FlowEvent
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.FlowResult
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.FlowStep
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakeAnalysis
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakePhase
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TranslationState
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Prosody
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import kotlin.test.Test
import kotlin.test.assertNotNull

private class InMemoryStore : DraftStore {
    val rows = mutableMapOf<String, Pair<Int, String>>()
    override suspend fun load(accountId: String) = rows[accountId]?.let { DraftCodec.decode(it.second, it.first) }
    override suspend fun save(accountId: String, draft: RecordingDraft) {
        rows[accountId] = DraftCodec.SCHEMA_VERSION to DraftCodec.encode(draft)
    }
    override suspend fun delete(accountId: String) { rows.remove(accountId) }
}

private class FakeFiles(vararg existing: String) : DraftFiles {
    val present = existing.toMutableSet()
    override suspend fun delete(paths: Set<String>) { present -= paths }
    override suspend fun deleteAllExcept(accountId: String, keep: Set<String>) { present.retainAll(keep) }
}

class DraftRepositoryTest {
    private val store = InMemoryStore()
    private val files = FakeFiles()
    private var ids = 0
    private val repo = DraftRepository(store, files, newContributionId = { "c${++ids}" }, now = { 42L })
    private val metadata = DraftMetadata("Tletl", TranslationState.COMPLETE, "Fuego", categoryCode = "naturaleza", variantCode = "zongolica-ver")

    private suspend fun RecordingDraft.on(e: FlowEvent) = repo.apply("u1", this, e).shouldBeInstanceOf<FlowResult.Moved>().draft

    private suspend fun recordingDraft(): RecordingDraft = repo.start("u1")
        .on(FlowEvent.KindChosen(ContributionKind.WORD))
        .on(FlowEvent.MetadataChanged(metadata))
        .on(FlowEvent.MetadataConfirmed)
        .on(FlowEvent.RecordingStarted("/d/take-1.wav", 500))
        .also { files.present += "/d/take-1.wav" }

    @Test
    fun everyAcceptedEventIsSavedBeforeItIsReturned() = runTest {
        val draft = recordingDraft()
        store.load("u1") shouldBe draft
    }

    @Test
    fun restoreAfterACrashMidRecordingGoesToReview() = runTest {
        recordingDraft()
        files.present += "/d/leftover.wav"
        val restored = repo.restore("u1")
        restored?.step shouldBe FlowStep.Take(1, TakePhase.REVIEWING)
        store.load("u1") shouldBe restored
        files.present shouldBe setOf("/d/take-1.wav")
    }

    @Test
    fun discardedTakeFileIsDeletedOnlyAfterSaving() = runTest {
        val reviewing = recordingDraft().on(FlowEvent.RecordingFinished(TakeAnalysis("h", 900, -6.0, false, RecordingQuality.OPTIMAL)))
        reviewing.on(FlowEvent.TakeDiscarded)
        files.present shouldBe emptySet()
        store.load("u1")?.takes?.isEmpty() shouldBe true
    }

    @Test
    fun rejectedEventsChangeNothing() = runTest {
        val draft = repo.start("u1")
        repo.apply("u1", draft, FlowEvent.TakeConfirmed).shouldBeInstanceOf<FlowResult.Rejected>()
        store.load("u1") shouldBe draft
    }

    @Test
    fun startingANewDraftDropsTheOldAudio() = runTest {
        recordingDraft()
        val fresh = repo.start("u1")
        fresh.contributionId shouldBe "c2"
        files.present shouldBe emptySet()
    }

    @Test
    fun discardKeepsFilesWhenHandedToTheUploadQueue() = runTest {
        val draft = recordingDraft()
        repo.discard("u1", draft, keepFiles = true)
        store.load("u1") shouldBe null
        files.present shouldBe setOf("/d/take-1.wav")
    }

    @Test
    fun unreadableSnapshotsAreIgnored() {
        DraftCodec.decode("{not json", DraftCodec.SCHEMA_VERSION) shouldBe null
        DraftCodec.decode(DraftCodec.encode(RecordingDraft("c")), DraftCodec.SCHEMA_VERSION + 1) shouldBe null
    }
    @Test
    fun readsVersionOneAndRoundTripsVersionTwoProsody() {
        val v1 = """
            {
              "contributionId":"legacy", "step":{"type":"take","number":2,"phase":"READY"}, "kind":"WORD",
              "metadata":{"nahuatlText":"Tletl","translationState":"COMPLETE","spanishText":"Fuego",
                          "knownWord":"","knownWordMeaning":"","notes":""},
              "takes":[{"number":1,"filePath":"one.wav","state":"CONFIRMED","roomToneMs":500,
                        "analysis":{"sha256":"h","durationMs":1300,"peakDbfs":-6.0,"clipped":false,"quality":"OPTIMAL"}}],
              "updatedAt":42
            }
        """.trimIndent()
        val legacy = assertNotNull(DraftCodec.decode(v1, 1))
        legacy.step shouldBe FlowStep.Take(2, TakePhase.READY)
        legacy.metadata.nahuatlText shouldBe "Tletl"
        val take = legacy.confirmedTakes.single()
        val analysis = assertNotNull(take.analysis)
        analysis.prosody shouldBe null
        DraftCodec.SCHEMA_VERSION shouldBe 3
        DraftCodec.decode(DraftCodec.encode(legacy), 2) shouldBe legacy

        val upgraded = legacy.copy(takes = mapOf(
            1 to take.copy(analysis = analysis.copy(prosody = Prosody(810, 153.0, 2.5, 71))),
        ))
        DraftCodec.decode(DraftCodec.encode(upgraded), 2) shouldBe upgraded
    }

    @Test
    fun v3PersistsOverviewOriginAndReadsV2Complete() {
        val ready = FlowStep.Take(2, TakePhase.READY)
        val overview = RecordingDraft("draft", step = FlowStep.Overview(ready))
        DraftCodec.decode(DraftCodec.encode(overview), 3) shouldBe overview
        val complete = overview.copy(step = FlowStep.Complete)
        DraftCodec.decode(DraftCodec.encode(complete), 2) shouldBe complete
        val saving = complete.copy(step = FlowStep.Saving)
        DraftCodec.decode(DraftCodec.encode(saving), 3) shouldBe saving
    }

    @Test
    fun removingAnEarlierTakePersistsItsAbsenceBeforeDeletingTheFile() = runTest {
        val draft = recordingDraft()
            .on(FlowEvent.RecordingFinished(TakeAnalysis("h", 900, -6.0, false, RecordingQuality.OPTIMAL)))
            .on(FlowEvent.TakeConfirmed).on(FlowEvent.OpenTakes)
        val checkingFiles = object : DraftFiles by files {
            override suspend fun delete(paths: Set<String>) {
                paths shouldBe setOf("/d/take-1.wav")
                store.load("u1")?.takes?.isEmpty() shouldBe true
                store.load("u1")?.step shouldBe FlowStep.Take(1, TakePhase.READY)
                files.delete(paths)
            }
        }
        val repository = DraftRepository(store, checkingFiles, { "unused" }, { 43L })
        repository.apply("u1", draft, FlowEvent.RemoveTake(1)).shouldBeInstanceOf<FlowResult.Moved>()
        files.present shouldBe emptySet()
    }

}
