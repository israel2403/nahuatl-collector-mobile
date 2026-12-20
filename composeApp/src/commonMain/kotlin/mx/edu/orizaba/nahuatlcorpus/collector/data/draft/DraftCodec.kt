package mx.edu.orizaba.nahuatlcorpus.collector.data.draft

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.DraftMetadata
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.DraftTake
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.FlowStep
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakeAnalysis
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakePhase
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakeState
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TranslationState
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Prosody
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality

/**
 * Converts drafts to and from a versioned JSON snapshot. The snapshot types are private so the
 * domain model can change freely; bump [SCHEMA_VERSION] and add a migration when the format changes.
 */
object DraftCodec {
    const val SCHEMA_VERSION: Int = 4

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(draft: RecordingDraft): String = json.encodeToString(Snapshot.serializer(), draft.toSnapshot())

    /** Returns null for unreadable snapshots (corrupt or from a newer app version). */
    fun decode(text: String, schemaVersion: Int): RecordingDraft? {
        if (schemaVersion !in 1..SCHEMA_VERSION) return null
        return try {
            json.decodeFromString(Snapshot.serializer(), text).toDomain()
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    @Serializable
    private data class Snapshot(
        val contributionId: String,
        val step: Step,
        val kind: ContributionKind? = null,
        val metadata: Metadata,
        val takes: List<Take> = emptyList(),
        val updatedAt: Long,
        val displayName: String? = null,
    )

    @Serializable
    private sealed interface Step {
        @Serializable @SerialName("kind") data object Kind : Step
        @Serializable @SerialName("metadata") data object Metadata : Step
        @Serializable @SerialName("take") data class Take(val number: Int, val phase: TakePhase) : Step
        @Serializable @SerialName("overview") data class Overview(val returnTo: Take) : Step
        @Serializable @SerialName("saving") data object Saving : Step
        @Serializable @SerialName("complete") data object Complete : Step
    }

    @Serializable
    private data class Metadata(
        val nahuatlText: String,
        val translationState: TranslationState,
        val spanishText: String,
        val knownWord: String,
        val knownWordMeaning: String,
        val categoryCode: String? = null,
        val variantCode: String? = null,
        val notes: String,
    )

    @Serializable
    private data class Take(
        val number: Int,
        val filePath: String,
        val state: TakeState,
        val roomToneMs: Int,
        val analysis: Analysis? = null,
    )

    @Serializable
    private data class Analysis(
        val sha256: String,
        val durationMs: Long,
        val peakDbfs: Double,
        val clipped: Boolean,
        val quality: RecordingQuality,
        val prosody: ProsodySnapshot? = null,
    )

    @Serializable
    private data class ProsodySnapshot(
        val speechMs: Long,
        val medianPitchHz: Double?,
        val pitchRangeSemitones: Double?,
        val voicedFrames: Int,
    )

    private fun RecordingDraft.toSnapshot() = Snapshot(
        contributionId = contributionId,
        step = when (val s = step) {
            FlowStep.ChoosingKind -> Step.Kind
            FlowStep.EditingMetadata -> Step.Metadata
            is FlowStep.Take -> Step.Take(s.number, s.phase)
            is FlowStep.Overview -> Step.Overview(Step.Take(s.returnTo.number, s.returnTo.phase))
            FlowStep.Complete -> Step.Complete
            FlowStep.Saving -> Step.Saving
        },
        kind = kind,
        metadata = with(metadata) {
            Metadata(nahuatlText, translationState, spanishText, knownWord, knownWordMeaning, categoryCode, variantCode, notes)
        },
        takes = takes.values.sortedBy { it.number }.map { t ->
            Take(t.number, t.filePath, t.state, t.roomToneMs, t.analysis?.let {
                Analysis(it.sha256Hex, it.durationMs, it.peakDbfs, it.clipped, it.quality, it.prosody?.let { p ->
                    ProsodySnapshot(p.speechMs, p.medianPitchHz, p.pitchRangeSemitones, p.voicedFrames)
                })
            })
        },
        updatedAt = updatedAtEpochMs,
        displayName = displayName,
    )

    private fun Snapshot.toDomain() = RecordingDraft(
        contributionId = contributionId,
        step = when (val s = step) {
            Step.Kind -> FlowStep.ChoosingKind
            Step.Metadata -> FlowStep.EditingMetadata
            is Step.Take -> FlowStep.Take(s.number, s.phase)
            is Step.Overview -> FlowStep.Overview(FlowStep.Take(s.returnTo.number, s.returnTo.phase))
            Step.Complete -> FlowStep.Complete
            Step.Saving -> FlowStep.Saving
        },
        kind = kind,
        metadata = with(metadata) {
            DraftMetadata(nahuatlText, translationState, spanishText, knownWord, knownWordMeaning, categoryCode, variantCode, notes)
        },
        takes = takes.associate { t ->
            t.number to DraftTake(t.number, t.filePath, t.state, t.roomToneMs, t.analysis?.let {
                TakeAnalysis(it.sha256, it.durationMs, it.peakDbfs, it.clipped, it.quality, it.prosody?.let { p ->
                    Prosody(p.speechMs, p.medianPitchHz, p.pitchRangeSemitones, p.voicedFrames)
                })
            })
        },
        updatedAtEpochMs = updatedAt,
        displayName = displayName,
    )
}
