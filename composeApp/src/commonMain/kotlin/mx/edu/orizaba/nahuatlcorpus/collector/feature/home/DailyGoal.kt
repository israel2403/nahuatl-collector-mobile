package mx.edu.orizaba.nahuatlcorpus.collector.feature.home

import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind

/** Contributor's daily goal: records saved on this phone today, sent or not. */
internal data class DailyGoal(val words: Int = 0, val phrases: Int = 0) {
    val wordsTarget: Int get() = WORDS_TARGET
    val phrasesTarget: Int get() = PHRASES_TARGET
    val reached: Boolean get() = words >= WORDS_TARGET && phrases >= PHRASES_TARGET

    companion object {
        const val WORDS_TARGET = 5
        const val PHRASES_TARGET = 3

        fun of(items: List<Submission>, today: LongRange): DailyGoal {
            val saved = items.filter { it.createdAt in today }
            return DailyGoal(
                words = saved.count { it.kind == ContributionKind.WORD },
                phrases = saved.count { it.kind == ContributionKind.PHRASE },
            )
        }

        /** Epoch milliseconds from local midnight to just before the next one, in [zone]. */
        fun today(nowMs: Long, zone: TimeZone = TimeZone.currentSystemDefault()): LongRange {
            val date = Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(zone).date
            val start = date.atStartOfDayIn(zone).toEpochMilliseconds()
            val end = date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone).toEpochMilliseconds()
            return start until end
        }
    }
}
