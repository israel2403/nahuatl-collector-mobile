package mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeechWatchTest {
    private class Signal {
        val watch = SpeechWatch()
        val events = mutableListOf<Pair<Long, SpeechEvent>>()
        var elapsed = 0L

        fun feed(durationMs: Int, dbfs: Double = Double.NEGATIVE_INFINITY) {
            repeat(durationMs / 50) {
                elapsed += 50
                watch.accept(dbfs, elapsed)?.let { events += elapsed to it }
            }
        }
    }

    @Test
    fun noSpeechWarnsAtFiveSecondsAndDiscardsAtEight() {
        val signal = Signal()
        signal.feed(8_000)
        assertEquals(listOf(
            5_000L to SpeechEvent.Warning(SilencePrompt(SilenceKind.NO_SPEECH, 3)),
            6_000L to SpeechEvent.Warning(SilencePrompt(SilenceKind.NO_SPEECH, 2)),
            7_000L to SpeechEvent.Warning(SilencePrompt(SilenceKind.NO_SPEECH, 1)),
            8_000L to SpeechEvent.Expired(SilenceKind.NO_SPEECH),
        ), signal.events)
    }

    @Test
    fun speechDuringEitherCountdownClosesIt() {
        val initial = Signal()
        initial.feed(5_000)
        initial.feed(200, -35.0)
        assertEquals(5_200L to SpeechEvent.Resumed, initial.events.last())

        val trailing = Signal()
        trailing.feed(500)
        trailing.feed(500, -35.0)
        trailing.feed(3_000)
        trailing.feed(200, -35.0)
        assertEquals(4_200L to SpeechEvent.Resumed, trailing.events.last())
    }

    @Test
    fun trailingSilenceOnlyPromptsAfterThreeSecondsAndKeepsTheTake() {
        val signal = Signal()
        signal.feed(500)
        signal.feed(500, -30.0)
        signal.feed(2_950)
        assertTrue(signal.events.isEmpty())
        signal.feed(50)
        signal.feed(2_000)
        assertEquals(listOf(
            4_000L to SpeechEvent.Warning(SilencePrompt(SilenceKind.TRAILING, 2)),
            5_000L to SpeechEvent.Warning(SilencePrompt(SilenceKind.TRAILING, 1)),
            6_000L to SpeechEvent.Expired(SilenceKind.TRAILING),
        ), signal.events)
    }

    @Test
    fun keepRecordingRestartsEachWait() {
        val initial = Signal()
        initial.feed(5_000)
        initial.watch.keepRecording()
        initial.feed(5_000)
        assertEquals(listOf(5_000L, 10_000L), initial.events.map { it.first })

        val trailing = Signal()
        trailing.feed(500, -72.0)
        trailing.feed(500, -35.0)
        trailing.feed(3_000, -72.0)
        trailing.watch.keepRecording()
        trailing.feed(3_000, -72.0)
        assertEquals(listOf(4_000L, 7_000L), trailing.events.map { it.first })
    }

    @Test
    fun loudSteadyNoiseIsNotSpeechAndDigitalSilenceStillRequiresAnAudibleSignal() {
        val loudRoom = Signal()
        loudRoom.feed(5_000, -32.0)
        assertEquals(SilenceKind.NO_SPEECH, (loudRoom.events.single().second as SpeechEvent.Warning).prompt.kind)

        val quietRoom = Signal()
        quietRoom.feed(500)
        quietRoom.feed(4_500, -51.0)
        assertEquals(SilenceKind.NO_SPEECH, (quietRoom.events.single().second as SpeechEvent.Warning).prompt.kind)
    }
    @Test
    fun digitalRoomToneStillAllowsQuietTrailingChunksToCountAsSilence() {
        val signal = Signal()
        signal.feed(500)
        signal.feed(500, -35.0)
        signal.feed(3_000, -66.0)
        assertEquals(4_000L to SpeechEvent.Warning(SilencePrompt(SilenceKind.TRAILING, 2)), signal.events.single())
    }

}
