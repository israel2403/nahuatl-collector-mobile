package mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain

internal const val NO_SPEECH_WARNING_MS = 5_000L
internal const val TRAILING_SILENCE_MS = 3_000L
internal const val NO_SPEECH_COUNTDOWN_MS = 3_000L
internal const val TRAILING_COUNTDOWN_MS = 2_000L

enum class SilenceKind(val countdownMs: Long) {
    NO_SPEECH(NO_SPEECH_COUNTDOWN_MS),
    TRAILING(TRAILING_COUNTDOWN_MS),
}

data class SilencePrompt(val kind: SilenceKind, val seconds: Int)

internal sealed interface SpeechEvent {
    data class Warning(val prompt: SilencePrompt) : SpeechEvent
    data object Resumed : SpeechEvent
    data class Expired(val kind: SilenceKind) : SpeechEvent
}

/** Uses captured audio time, so delayed UI frames do not advance silence independently of the mic. */
internal class SpeechWatch {
    private val roomLevels = mutableListOf<Double>()
    private var floor = MIN_FLOOR_DB
    private var lastChunkEnd = 0L
    private var waitFrom = 0L
    private var aboveSince: Long? = null
    private var belowSince: Long? = null
    private var heardSpeech = false
    private var warning: SilencePrompt? = null
    private var deadline = 0L
    private var expired = false

    fun keepRecording() {
        if (warning == null || expired) return
        warning = null
        waitFrom = lastChunkEnd
        belowSince = null
    }

    fun accept(dbfs: Double, elapsedMs: Long): SpeechEvent? {
        if (elapsedMs <= lastChunkEnd || expired) return null
        val start = lastChunkEnd
        lastChunkEnd = elapsedMs
        if (elapsedMs <= ROOM_TONE_MS) {
            roomLevels += dbfs
            return null
        }
        if (roomLevels.isNotEmpty()) {
            val sorted = roomLevels.sorted()
            floor = ((sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2).coerceAtLeast(MIN_FLOOR_DB)
            roomLevels.clear()
        }

        if (dbfs > maxOf(floor + ONSET_MARGIN_DB, MIN_SPEECH_DB)) {
            val onset = aboveSince ?: maxOf(start, ROOM_TONE_MS).also { aboveSince = it }
            if (elapsedMs - onset >= SPEECH_ONSET_MS) {
                heardSpeech = true
                belowSince = null
                if (warning != null) {
                    warning = null
                    return SpeechEvent.Resumed
                }
            }
        } else {
            aboveSince = null
        }

        if (heardSpeech && dbfs < floor + SILENCE_MARGIN_DB) {
            if (belowSince == null) belowSince = maxOf(start, waitFrom)
        } else {
            belowSince = null
        }

        val pending = warning
        if (pending != null) {
            val remaining = deadline - elapsedMs
            if (remaining <= 0) {
                expired = true
                return SpeechEvent.Expired(pending.kind)
            }
            return updateWarning(pending.kind, remaining)
        }

        val kind = when {
            !heardSpeech && elapsedMs - waitFrom >= NO_SPEECH_WARNING_MS -> SilenceKind.NO_SPEECH
            heardSpeech && belowSince?.let { elapsedMs - it >= TRAILING_SILENCE_MS } == true -> SilenceKind.TRAILING
            else -> return null
        }
        deadline = elapsedMs + kind.countdownMs
        return updateWarning(kind, kind.countdownMs)
    }

    private fun updateWarning(kind: SilenceKind, remaining: Long): SpeechEvent? {
        val prompt = SilencePrompt(kind, ((remaining + 999) / 1000).toInt())
        if (warning == prompt) return null
        warning = prompt
        return SpeechEvent.Warning(prompt)
    }

    private companion object {
        const val ROOM_TONE_MS = 500L
        const val SPEECH_ONSET_MS = 200L
        const val MIN_FLOOR_DB = -70.0
        const val MIN_SPEECH_DB = -50.0
        const val ONSET_MARGIN_DB = 12.0
        const val SILENCE_MARGIN_DB = 6.0
    }
}
