package mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain

import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionDraft
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TranslationState
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality

/** Where the contributor is in the recording flow. Persisted with the draft. */
sealed interface FlowStep {
    /** "¿Qué deseas grabar?" */
    data object ChoosingKind : FlowStep

    /** Metadata form. */
    data object EditingMetadata : FlowStep

    /** Recording screens for take [number] (1..REQUIRED_TAKES). */
    data class Take(val number: Int, val phase: TakePhase) : FlowStep

    /** All takes confirmed; waiting for "Guardar registro" to move it into the upload queue. */
    data object Complete : FlowStep
}

/** The three recording screens of one take. */
enum class TakePhase { READY, RECORDING, REVIEWING }

/** Lifecycle of one take file. */
enum class TakeState {
    /** Audio is being written; after a crash the file header must be repaired. */
    RECORDING,

    /** Recorded, waiting for the contributor's decision. */
    UNREVIEWED,

    /** Confirmed by the contributor. */
    CONFIRMED,
}

/** Metadata typed in the form; all fields optional until validated. */
data class DraftMetadata(
    val nahuatlText: String = "",
    val translationState: TranslationState = TranslationState.COMPLETE,
    val spanishText: String = "",
    val knownWord: String = "",
    val knownWordMeaning: String = "",
    val categoryCode: String? = null,
    val variantCode: String? = null,
    val notes: String = "",
) {
    /** Converts to the shared draft used by the validator (blank strings become null). */
    fun toContributionDraft(kind: ContributionKind): ContributionDraft =
        ContributionDraft(
            kind = kind,
            nahuatlText = nahuatlText.trim(),
            translationState = translationState,
            spanishText = spanishText.trim().ifEmpty { null },
            knownWord = knownWord.trim().ifEmpty { null },
            knownWordMeaning = knownWordMeaning.trim().ifEmpty { null },
            notes = notes.trim().ifEmpty { null },
            categoryCode = categoryCode,
            variantCode = variantCode,
        )
}

/** Measurements of a recorded take, computed by [TakeAnalyzer]. */
data class TakeAnalysis(
    val sha256Hex: String,
    val durationMs: Long,
    val peakDbfs: Double,
    val clipped: Boolean,
    val quality: RecordingQuality,
)

/** One take of the draft. */
data class DraftTake(
    val number: Int,
    val filePath: String,
    val state: TakeState,
    /** Leading milliseconds that contain only room tone (noise profile for cleaning). */
    val roomToneMs: Int,
    val analysis: TakeAnalysis? = null,
)

/**
 * The single in-progress contribution of an account. Saved on every change so nothing is lost
 * when the app is left or killed.
 */
data class RecordingDraft(
    val contributionId: String,
    val step: FlowStep = FlowStep.ChoosingKind,
    val kind: ContributionKind? = null,
    val metadata: DraftMetadata = DraftMetadata(),
    val takes: Map<Int, DraftTake> = emptyMap(),
    val updatedAtEpochMs: Long = 0,
) {
    /** Takes the contributor confirmed, in order. */
    val confirmedTakes: List<DraftTake>
        get() = takes.values.filter { it.state == TakeState.CONFIRMED }.sortedBy { it.number }

    /** Files referenced by this draft. */
    val files: Set<String> get() = takes.values.mapTo(mutableSetOf()) { it.filePath }
}
