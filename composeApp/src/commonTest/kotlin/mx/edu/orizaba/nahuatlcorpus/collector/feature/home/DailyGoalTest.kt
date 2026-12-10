package mx.edu.orizaba.nahuatlcorpus.collector.feature.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.TimeZone
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind

class DailyGoalTest {
    private val mexico = TimeZone.of("America/Mexico_City")

    @Test
    fun todayRunsFromLocalMidnightToTheNextOne() {
        // 2026-12-09 17:30 in Mexico City (UTC-6) is 23:30 UTC.
        val day = DailyGoal.today(1_796_859_000_000, mexico)
        assertEquals(1_796_796_000_000, day.first) // 2026-12-09 00:00 local = 06:00 UTC
        assertEquals(1_796_882_400_000 - 1, day.last) // just before 2026-12-10 00:00 local
    }

    @Test
    fun anEveningRecordStillCountsForTheLocalDay() {
        // 2026-12-09 23:30 local is already 2026-12-10 in UTC.
        val lateEvening = 1_796_880_600_000
        assertTrue(lateEvening in DailyGoal.today(1_796_859_000_000, mexico))
    }

    @Test
    fun goalIsReachedAtFiveWordsAndThreePhrases() {
        val today = 0L until 100L
        val items = List(5) { saved(it.toLong(), ContributionKind.WORD) } + List(2) { saved(50, ContributionKind.PHRASE) }
        assertFalse(DailyGoal.of(items, today).reached)
        val done = DailyGoal.of(items + saved(60, ContributionKind.PHRASE), today)
        assertEquals(DailyGoal(words = 5, phrases = 3), done)
        assertTrue(done.reached)
        assertTrue(DailyGoal(words = 7, phrases = 4).reached)
    }

    private fun saved(at: Long, kind: ContributionKind) =
        Submission("$at-$kind-${counter++}", "x", SubmissionState.QUEUED, createdAt = at, kind = kind)

    private var counter = 0
}
