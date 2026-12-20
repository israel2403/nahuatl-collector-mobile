package mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain

import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionDraft
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TranslationState
import mx.edu.orizaba.nahuatlcorpus.shared.domain.REQUIRED_TAKES
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeNumber
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeStyle
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Prosody
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.TakeVariation
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

/** Where the contributor is in the recording flow. Persisted with the draft. */
sealed interface FlowStep {
    /** "¿Qué deseas grabar?" */
    data object ChoosingKind : FlowStep

    /** Metadata form. */
    data object EditingMetadata : FlowStep

    /** Recording screens for take [number] (1..REQUIRED_TAKES). */
    data class Take(val number: Int, val phase: TakePhase) : FlowStep {
        val style: TakeStyle? get() = TakeNumber.of(number).getOrNull()?.let(TakeStyle::forTake)
    }

    /** Overview opened from a take that the contributor can return to. */
    data class Overview(val returnTo: Take) : FlowStep

    /** All takes confirmed; the overview is now the current screen. */
    data object Complete : FlowStep

    /** Save was requested and may have started moving audio to the upload queue. */
    data object Saving : FlowStep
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
    val prosody: Prosody? = null,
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
    val displayName: String? = null,
) {
    /** Takes the contributor confirmed, in order. */
    val confirmedTakes: List<DraftTake>
        get() = takes.values.filter { it.state == TakeState.CONFIRMED }.sortedBy { it.number }

    val allTakesConfirmed: Boolean
        get() = (1..REQUIRED_TAKES).all { takes[it]?.state == TakeState.CONFIRMED }

    /** Always compares with the current first take. */
    internal fun takeVariation(number: Int): TakeVariation {
        val style = TakeNumber.of(number).getOrNull()?.let(TakeStyle::forTake) ?: return TakeVariation.UNKNOWN
        if (style == TakeStyle.NORMAL) return TakeVariation.UNKNOWN
        val first = takes[1]?.analysis?.prosody ?: return TakeVariation.UNKNOWN
        val current = takes[number]?.analysis?.prosody ?: return TakeVariation.UNKNOWN
        return TakeVariation.of(style, first, current)
    }

    /** Files referenced by this draft. */
    val files: Set<String> get() = takes.values.mapTo(mutableSetOf()) { it.filePath }
}
