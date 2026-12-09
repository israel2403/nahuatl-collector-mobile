package mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TranslationState
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Prosody
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.TakeVariation
import kotlin.test.Test

class RecordingFlowTest {
    private val validMetadata = DraftMetadata(
        nahuatlText = "Tletl",
        translationState = TranslationState.COMPLETE,
        spanishText = "Fuego",
        categoryCode = "naturaleza",
        variantCode = "zongolica-ver",
    )
    private var clock = 0L

    private fun RecordingDraft.on(event: FlowEvent): RecordingDraft {
        val result = RecordingFlow.reduce(this, event, ++clock)
        return result.shouldBeInstanceOf<FlowResult.Moved>().draft
    }

    private fun RecordingDraft.rejects(event: FlowEvent): FlowError =
        RecordingFlow.reduce(this, event, ++clock).shouldBeInstanceOf<FlowResult.Rejected>().error

    private fun analysis(hash: String, quality: RecordingQuality = RecordingQuality.OPTIMAL) =
        TakeAnalysis(hash, durationMs = 1200, peakDbfs = -6.0, clipped = false, quality = quality)

    private fun readyForTakes(): RecordingDraft =
        RecordingDraft("c1")
            .on(FlowEvent.KindChosen(ContributionKind.WORD))
            .on(FlowEvent.MetadataChanged(validMetadata))
            .on(FlowEvent.MetadataConfirmed)

    private fun RecordingDraft.recordTake(n: Int, hash: String = "h$n"): RecordingDraft =
        on(FlowEvent.RecordingStarted("/drafts/c1/take-$n.wav", roomToneMs = 500))
            .on(FlowEvent.RecordingFinished(analysis(hash)))

    @Test
    fun happyPathGoesThroughThreeTakesToComplete() {
        var d = readyForTakes()
        d.step shouldBe FlowStep.Take(1, TakePhase.READY)
        for (n in 1..3) {
            d = d.on(FlowEvent.RecordingStarted("/drafts/c1/take-$n.wav", 500))
            d.step shouldBe FlowStep.Take(n, TakePhase.RECORDING)
            d.takes.getValue(n).state shouldBe TakeState.RECORDING
            d = d.on(FlowEvent.RecordingFinished(analysis("h$n")))
            d.step shouldBe FlowStep.Take(n, TakePhase.REVIEWING)
            d = d.on(FlowEvent.TakeConfirmed)
        }
        d.step shouldBe FlowStep.Complete
        d.confirmedTakes.map { it.number } shouldContainExactly listOf(1, 2, 3)
        d.updatedAtEpochMs shouldBe clock
    }

    @Test
    fun invalidMetadataIsRejectedWithFieldViolations() {
        val d = RecordingDraft("c1").on(FlowEvent.KindChosen(ContributionKind.PHRASE))
        val error = d.rejects(FlowEvent.MetadataConfirmed).shouldBeInstanceOf<FlowError.InvalidMetadata>()
        error.violations.map { it.pointer }.toSet().contains("/data/attributes/nahuatlText") shouldBe true
    }

    @Test
    fun identicalAudioCannotBeConfirmedTwice() {
        val d = readyForTakes().recordTake(1, "same").on(FlowEvent.TakeConfirmed).recordTake(2, "same")
        d.rejects(FlowEvent.TakeConfirmed) shouldBe FlowError.DuplicateTake(sameAs = 1)
    }

    @Test
    fun silentTakeCannotBeConfirmed() {
        val d = readyForTakes()
            .on(FlowEvent.RecordingStarted("/f.wav", 500))
            .on(FlowEvent.RecordingFinished(analysis("x", RecordingQuality.SILENT)))
        d.rejects(FlowEvent.TakeConfirmed) shouldBe FlowError.TakeNotConfirmable(RecordingQuality.SILENT)
    }

    @Test
    fun discardingATakeReturnsToReadyAndReleasesTheFile() {
        val before = readyForTakes().recordTake(1)
        val after = before.on(FlowEvent.TakeDiscarded)
        after.step shouldBe FlowStep.Take(1, TakePhase.READY)
        after.takes.containsKey(1) shouldBe false
        RecordingFlow.orphanedFiles(before, after) shouldBe setOf("/drafts/c1/take-1.wav")
    }

    @Test
    fun backKeepsEverythingAndResumesAtTheFirstUnfinishedTake() {
        val d = readyForTakes().recordTake(1).on(FlowEvent.TakeConfirmed).recordTake(2)
        val back = d.on(FlowEvent.Back)
        back.step shouldBe FlowStep.EditingMetadata
        back.takes.size shouldBe 2
        back.on(FlowEvent.MetadataConfirmed).step shouldBe FlowStep.Take(2, TakePhase.REVIEWING)
    }

    @Test
    fun backFromMetadataKeepsTheKind() {
        val d = RecordingDraft("c1").on(FlowEvent.KindChosen(ContributionKind.WORD)).on(FlowEvent.Back)
        d.step shouldBe FlowStep.ChoosingKind
        d.kind shouldBe ContributionKind.WORD
    }

    @Test
    fun backIsNotAllowedWhileRecordingOrOnTheFirstScreen() {
        RecordingDraft("c1").rejects(FlowEvent.Back).shouldBeInstanceOf<FlowError.NotAllowed>()
        readyForTakes().on(FlowEvent.RecordingStarted("/f.wav", 500))
            .rejects(FlowEvent.Back).shouldBeInstanceOf<FlowError.NotAllowed>()
    }

    @Test
    fun eventsOutOfOrderAreRejectedWithoutChangingTheDraft() {
        val d = readyForTakes()
        d.rejects(FlowEvent.TakeConfirmed).shouldBeInstanceOf<FlowError.NotAllowed>()
        d.rejects(FlowEvent.RecordingFinished(analysis("x"))).shouldBeInstanceOf<FlowError.NotAllowed>()
        d.rejects(FlowEvent.KindChosen(ContributionKind.PHRASE)).shouldBeInstanceOf<FlowError.NotAllowed>()
        d.rejects(FlowEvent.TakeDiscarded).shouldBeInstanceOf<FlowError.NotAllowed>()
    }

    @Test
    fun recoveryTurnsAnInterruptedRecordingIntoAnUnreviewedTake() {
        val crashed = readyForTakes().on(FlowEvent.RecordingStarted("/drafts/c1/take-1.wav", 500))
        val recovered = RecordingFlow.recover(crashed)
        recovered.step shouldBe FlowStep.Take(1, TakePhase.REVIEWING)
        recovered.takes.getValue(1).state shouldBe TakeState.UNREVIEWED
        RecordingFlow.needsAnalysis(recovered).map { it.number } shouldContainExactly listOf(1)
    }

    @Test
    fun recoveryLeavesConsistentDraftsAlone() {
        val d = readyForTakes().recordTake(1)
        RecordingFlow.recover(d) shouldBe d
        RecordingFlow.needsAnalysis(d) shouldBe emptyList()
    }
    @Test
    fun similarTakesWarnWithoutBlockingAndUseCurrentFirstTake() {
        val first = Prosody(900, 150.0, 1.0, 60)
        val baseline = readyForTakes()
            .on(FlowEvent.RecordingStarted("one.wav", 500))
            .on(FlowEvent.RecordingFinished(analysis("one").copy(prosody = first)))
            .on(FlowEvent.TakeConfirmed)
        val second = baseline.on(FlowEvent.RecordingStarted("two.wav", 500))
        val similar = second.on(FlowEvent.RecordingFinished(analysis("two").copy(prosody = first)))
        similar.takeVariation(2) shouldBe TakeVariation.TOO_SIMILAR

        val replacement = similar.takes.getValue(1).copy(analysis = analysis("new-one").copy(prosody = first.copy(speechMs = 500)))
        similar.copy(takes = similar.takes + (1 to replacement)).takeVariation(2) shouldBe TakeVariation.DISTINCT
        second.on(FlowEvent.RecordingFinished(analysis("no-prosody"))).takeVariation(2) shouldBe TakeVariation.UNKNOWN

        val third = similar.on(FlowEvent.TakeConfirmed).on(FlowEvent.RecordingStarted("three.wav", 500))
        val expressive = third.on(FlowEvent.RecordingFinished(analysis("three").copy(prosody = first.copy(medianPitchHz = 205.0))))
        expressive.takeVariation(3) shouldBe TakeVariation.DISTINCT
        val unvoiced = first.copy(medianPitchHz = null, pitchRangeSemitones = null)
        third.on(FlowEvent.RecordingFinished(analysis("three").copy(prosody = unvoiced))).takeVariation(3) shouldBe TakeVariation.UNKNOWN
        val flat = third.on(FlowEvent.RecordingFinished(analysis("three").copy(prosody = first)))
        flat.takeVariation(3) shouldBe TakeVariation.TOO_SIMILAR
        flat.on(FlowEvent.TakeConfirmed).step shouldBe FlowStep.Complete
    }

    @Test
    fun anyConfirmedTakeCanBeRemovedAndConfirmedAgainFromComplete() {
        var draft = readyForTakes()
        for (number in 1..3) draft = draft.recordTake(number).on(FlowEvent.TakeConfirmed)
        for (number in 1..3) {
            val removed = draft.on(FlowEvent.RemoveTake(number))
            removed.step shouldBe FlowStep.Take(number, TakePhase.READY)
            RecordingFlow.orphanedFiles(draft, removed) shouldBe setOf("/drafts/c1/take-$number.wav")
            RecordingFlow.recover(removed) shouldBe removed
            draft = removed.recordTake(number, "retake-$number").on(FlowEvent.TakeConfirmed)
            draft.step shouldBe FlowStep.Complete
        }
        RecordingFlow.recover(draft) shouldBe draft
    }

    @Test
    fun midFlowOverviewRestoresItsOriginOrContinuesTheFirstUnconfirmedTake() {
        val reviewing = readyForTakes().recordTake(1).on(FlowEvent.TakeConfirmed).recordTake(2)
        val overview = reviewing.on(FlowEvent.OpenTakes)
        RecordingFlow.recover(overview) shouldBe overview
        overview.on(FlowEvent.CloseTakes).step shouldBe reviewing.step
        overview.on(FlowEvent.ContinueTakes).step shouldBe reviewing.step
        overview.rejects(FlowEvent.BeginSave).shouldBeInstanceOf<FlowError.NotAllowed>()

        val removed = overview.on(FlowEvent.RemoveTake(1))
        removed.recordTake(1, "replacement").on(FlowEvent.TakeConfirmed).step shouldBe reviewing.step
        overview.on(FlowEvent.RemoveTake(2)).step shouldBe FlowStep.Take(2, TakePhase.READY)

        val recording = removed.on(FlowEvent.RecordingStarted("new.wav", 500))
        recording.rejects(FlowEvent.OpenTakes).shouldBeInstanceOf<FlowError.NotAllowed>()
        recording.rejects(FlowEvent.RemoveTake(2)).shouldBeInstanceOf<FlowError.NotAllowed>()
    }

}
