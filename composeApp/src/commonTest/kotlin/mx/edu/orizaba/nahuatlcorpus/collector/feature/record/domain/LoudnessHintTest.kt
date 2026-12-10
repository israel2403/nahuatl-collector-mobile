package mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LoudnessHintTest {
    @Test
    fun triggersAtTheThresholdAndStaysVisibleForTwoSeconds() {
        val nearly = LoudnessHint().accept(-1.0, 299)
        assertFalse(nearly.visible)
        val triggered = nearly.accept(-1.0, 300)
        assertTrue(triggered.visible)
        assertTrue(triggered.accept(-12.0, 2299).visible)
        assertFalse(triggered.accept(-12.0, 2300).visible)
    }

    @Test
    fun aQuieterChunkBreaksTheRunAndLaterRunsCanWarnAgain() {
        val quiet = LoudnessHint().accept(0.0, 200).accept(-1.1, 250)
        val brief = quiet.accept(0.0, 549)
        assertFalse(brief.visible)
        val triggered = brief.accept(0.0, 550)
        assertTrue(triggered.visible)

        val stillLoud = triggered.accept(0.0, 2550).accept(0.0, 2600)
        assertFalse(stillLoud.visible)
        val quietAgain = stillLoud.accept(-20.0, 2650)
        assertTrue(quietAgain.accept(0.0, 2950).visible)
    }
}
