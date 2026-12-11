package mx.edu.orizaba.nahuatlcorpus.collector.platform

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakeAnalysis
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

/** Why the microphone could not be used. */
enum class RecorderError { PERMISSION_DENIED, MICROPHONE_BUSY, STORAGE_FULL, IO }

/** Result of starting a recording. */
data class RecordingStarted(
    /** Leading milliseconds captured before the contributor is cued to speak (room tone). */
    val roomToneMs: Int,
)

/** Why a recording ended. */
enum class StopReason { USER, TIME_LIMIT, INTERRUPTED }

/**
 * Microphone capture to a mono 16-bit PCM WAV file (48 kHz, or 44.1 kHz where 48 kHz is unsupported).
 * The file is valid on disk at all times (header patched while recording), so a crash loses at most
 * the last buffer. Implementations: AndroidAudioRecorder (androidMain), fakes in tests.
 */
interface AudioRecorder {
    /** Input level 0..1, about 20 values per second while recording; drives the waveform. */
    val levels: Flow<Float>

    /** Unclamped RMS level and capture time for each chunk. */
    val levelsDb: Flow<AudioLevelDb> get() = emptyFlow()

    /** Elapsed recording time in ms (0 when idle). */
    val elapsedMs: StateFlow<Long>

    /** Emits once when recording ends without [stop] (time limit, phone call, other app took the mic). */
    val autoStops: Flow<StopReason>

    suspend fun start(filePath: String): Outcome<RecordingStarted, RecorderError>

    /** Stops and finalizes the file. Safe to call when not recording. */
    suspend fun stop(): Outcome<Unit, RecorderError>
}

data class AudioLevelDb(val dbfs: Double, val elapsedMs: Long)

data class AnalyzedRecording(val analysis: TakeAnalysis, val roomToneMs: Int? = null)

/** Measures a finished take (hash, duration, peak, quality label) with nahuatl-shared WAV + DSP. */
fun interface TakeAnalyzer {
    /** Repairs the header of an interrupted file first. Null if the file is unreadable. */
    suspend fun analyze(filePath: String): TakeAnalysis?

    /** Prepares recorded audio for review and reports any change in the retained room tone. */
    suspend fun analyzeRecording(filePath: String): AnalyzedRecording? =
        analyze(filePath)?.let { AnalyzedRecording(it) }
}

/** Playback of a take on the review screen. */
interface AudioPlayer {
    /** Playback position in ms, or null when stopped. */
    val positionMs: StateFlow<Long?>

    suspend fun play(filePath: String)

    fun pause(): Boolean = false
    fun resume(): Boolean = false

    fun stop()
}

/** Where draft audio lives: app-private storage, one folder per account and contribution. */
fun interface DraftAudioPaths {
    fun takeFile(accountId: String, contributionId: String, takeNumber: Int): String
}
