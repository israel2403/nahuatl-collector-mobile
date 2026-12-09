package mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain

import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionDraftValidator
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.FieldViolation
import mx.edu.orizaba.nahuatlcorpus.shared.domain.REQUIRED_TAKES
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality

/** Something that happened in the recording flow (from the UI or the recorder). */
sealed interface FlowEvent {
    data class KindChosen(val kind: ContributionKind) : FlowEvent

    data class MetadataChanged(val metadata: DraftMetadata) : FlowEvent

    data object MetadataConfirmed : FlowEvent

    data class RecordingStarted(val filePath: String, val roomToneMs: Int) : FlowEvent

    /** Recording stopped (by the user, the 30 s limit, or an interruption) and was analyzed. */
    data class RecordingFinished(val analysis: TakeAnalysis, val roomToneMs: Int? = null) : FlowEvent

    data object TakeConfirmed : FlowEvent

    /** "Eliminar y regrabar" confirmed in the modal, or a failed recording. */
    data object TakeDiscarded : FlowEvent

    data object OpenTakes : FlowEvent
    data object CloseTakes : FlowEvent
    data object ContinueTakes : FlowEvent
    data class RemoveTake(val number: Int) : FlowEvent
    data object BeginSave : FlowEvent

    data object Back : FlowEvent
}

/** Why an event was rejected. The draft is unchanged when an event is rejected. */
sealed interface FlowError {
    data class InvalidMetadata(val violations: List<FieldViolation>) : FlowError

    data class DuplicateTake(val sameAs: Int) : FlowError

    data class TakeNotConfirmable(val quality: RecordingQuality) : FlowError

    /** The event makes no sense in the current step (a UI bug if it ever happens). */
    data class NotAllowed(val step: FlowStep, val event: FlowEvent) : FlowError
}

/** Result of [RecordingFlow.reduce]. */
sealed interface FlowResult {
    data class Moved(val draft: RecordingDraft) : FlowResult

    data class Rejected(val error: FlowError) : FlowResult
}

/**
 * Pure state machine of the recording flow (plan 01/06). It never touches files or storage;
 * callers persist the returned draft and delete files no longer referenced
 * (see [orphanedFiles]).
 */
object RecordingFlow {
    /** Applies [event] to [draft] at time [nowEpochMs]. */
    fun reduce(draft: RecordingDraft, event: FlowEvent, nowEpochMs: Long): FlowResult {
        val step = draft.step
        val next: RecordingDraft? = when (event) {
            is FlowEvent.KindChosen ->
                if (step == FlowStep.ChoosingKind) draft.copy(kind = event.kind, step = FlowStep.EditingMetadata) else null

            is FlowEvent.MetadataChanged ->
                if (step == FlowStep.EditingMetadata) draft.copy(metadata = event.metadata) else null

            FlowEvent.MetadataConfirmed -> {
                if (step != FlowStep.EditingMetadata) return notAllowed(draft, event)
                val kind = draft.kind ?: return notAllowed(draft, event)
                val violations = ContributionDraftValidator.validate(draft.metadata.toContributionDraft(kind))
                if (violations.isNotEmpty()) return FlowResult.Rejected(FlowError.InvalidMetadata(violations))
                draft.copy(step = resumeStep(draft))
            }

            is FlowEvent.RecordingStarted ->
                if (step is FlowStep.Take && step.phase == TakePhase.READY) {
                    val take = DraftTake(step.number, event.filePath, TakeState.RECORDING, event.roomToneMs)
                    draft.copy(step = step.copy(phase = TakePhase.RECORDING), takes = draft.takes + (step.number to take))
                } else {
                    null
                }

            is FlowEvent.RecordingFinished -> {
                val take = (step as? FlowStep.Take)?.let { draft.takes[it.number] }
                if (step is FlowStep.Take && step.phase == TakePhase.RECORDING && take != null) {
                    val updated = take.copy(
                        state = TakeState.UNREVIEWED,
                        analysis = event.analysis,
                        roomToneMs = event.roomToneMs ?: take.roomToneMs,
                    )
                    draft.copy(step = step.copy(phase = TakePhase.REVIEWING), takes = draft.takes + (step.number to updated))
                } else {
                    null
                }
            }

            FlowEvent.TakeConfirmed -> {
                if (step !is FlowStep.Take || step.phase != TakePhase.REVIEWING) return notAllowed(draft, event)
                val take = draft.takes[step.number] ?: return notAllowed(draft, event)
                val analysis = take.analysis ?: return notAllowed(draft, event)
                if (!analysis.quality.canConfirm) return FlowResult.Rejected(FlowError.TakeNotConfirmable(analysis.quality))
                draft.confirmedTakes.firstOrNull { it.analysis?.sha256Hex == analysis.sha256Hex }?.let {
                    return FlowResult.Rejected(FlowError.DuplicateTake(it.number))
                }
                val confirmed = draft.copy(takes = draft.takes + (step.number to take.copy(state = TakeState.CONFIRMED)))
                confirmed.copy(step = resumeStep(confirmed))
            }

            FlowEvent.TakeDiscarded ->
                if (step is FlowStep.Take && step.phase != TakePhase.READY) {
                    draft.copy(step = step.copy(phase = TakePhase.READY), takes = draft.takes - step.number)
                } else {
                    null
                }

            FlowEvent.OpenTakes ->
                if (step is FlowStep.Take && step.phase != TakePhase.RECORDING) {
                    draft.copy(step = FlowStep.Overview(step))
                } else null

            FlowEvent.CloseTakes ->
                if (step is FlowStep.Overview) draft.copy(step = step.returnTo) else null

            FlowEvent.ContinueTakes ->
                if (step is FlowStep.Overview) draft.copy(step = resumeStep(draft)) else null

            is FlowEvent.RemoveTake ->
                if (canRemove(draft, event.number)) {
                    draft.copy(step = FlowStep.Take(event.number, TakePhase.READY), takes = draft.takes - event.number)
                } else null

            FlowEvent.BeginSave ->
                if (step == FlowStep.Complete && draft.allTakesConfirmed) draft.copy(step = FlowStep.Saving) else null

            FlowEvent.Back -> when {
                step == FlowStep.EditingMetadata -> draft.copy(step = FlowStep.ChoosingKind)
                step is FlowStep.Take && step.phase != TakePhase.RECORDING -> draft.copy(step = FlowStep.EditingMetadata)
                step is FlowStep.Overview -> draft.copy(step = step.returnTo)
                step == FlowStep.Complete -> draft.copy(step = FlowStep.EditingMetadata)
                else -> null
            }
        }
        return next?.let { FlowResult.Moved(it.copy(updatedAtEpochMs = nowEpochMs)) } ?: notAllowed(draft, event)
    }

    /**
     * Brings a draft loaded after a crash or reboot into a consistent state: a take that was
     * being recorded becomes an unreviewed take (its file must be repaired and re-analyzed by
     * the caller, see [needsAnalysis]).
     */
    fun recover(draft: RecordingDraft): RecordingDraft {
        val step = draft.step
        if (step !is FlowStep.Take || step.phase != TakePhase.RECORDING) return draft
        val take = draft.takes[step.number] ?: return draft.copy(step = step.copy(phase = TakePhase.READY))
        return draft.copy(
            step = step.copy(phase = TakePhase.REVIEWING),
            takes = draft.takes + (step.number to take.copy(state = TakeState.UNREVIEWED, analysis = null)),
        )
    }

    internal fun canRemove(draft: RecordingDraft, number: Int): Boolean =
        number in 1..REQUIRED_TAKES && draft.takes[number]?.let { it.state != TakeState.RECORDING } == true &&
            when (val step = draft.step) {
                is FlowStep.Take -> step.phase != TakePhase.RECORDING
                is FlowStep.Overview, FlowStep.Complete -> true
                else -> false
            }

    internal fun nextTake(draft: RecordingDraft): Int? =
        (resumeStep(draft) as? FlowStep.Take)?.number

    /** Takes whose file needs header repair and analysis before they can be reviewed. */
    fun needsAnalysis(draft: RecordingDraft): List<DraftTake> =
        draft.takes.values.filter { it.state != TakeState.RECORDING && it.analysis == null }

    /** Files referenced by [before] but not by [after]; safe to delete once [after] is saved. */
    fun orphanedFiles(before: RecordingDraft, after: RecordingDraft): Set<String> = before.files - after.files

    /** First take that is not confirmed yet, or [FlowStep.Complete]. */
    private fun resumeStep(draft: RecordingDraft): FlowStep {
        for (n in 1..REQUIRED_TAKES) {
            val take = draft.takes[n]
            when (take?.state) {
                TakeState.CONFIRMED -> continue
                TakeState.UNREVIEWED -> return FlowStep.Take(n, TakePhase.REVIEWING)
                TakeState.RECORDING, null -> return FlowStep.Take(n, TakePhase.READY)
            }
        }
        return FlowStep.Complete
    }

    private fun notAllowed(draft: RecordingDraft, event: FlowEvent) =
        FlowResult.Rejected(FlowError.NotAllowed(draft.step, event))
}
