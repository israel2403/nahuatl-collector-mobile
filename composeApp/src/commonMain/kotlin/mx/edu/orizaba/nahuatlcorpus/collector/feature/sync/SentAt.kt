package mx.edu.orizaba.nahuatlcorpus.collector.feature.sync

import kotlin.time.Instant
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime

/** "hoy 10:42", "ayer 10:42" or "12/12 10:42", relative to [nowMs] in [zone]. */
internal sealed interface SentAt {
    val time: String

    data class Today(override val time: String) : SentAt
    data class Yesterday(override val time: String) : SentAt
    data class Earlier(val date: String, override val time: String) : SentAt

    companion object {
        fun of(sentMs: Long, nowMs: Long, zone: TimeZone): SentAt {
            val sent = Instant.fromEpochMilliseconds(sentMs).toLocalDateTime(zone)
            val today = Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(zone).date
            val time = "${sent.hour.toString().padStart(2, '0')}:${sent.minute.toString().padStart(2, '0')}"
            return when (sent.date) {
                today -> Today(time)
                today.minus(DatePeriod(days = 1)) -> Yesterday(time)
                else -> Earlier("${sent.day.toString().padStart(2, '0')}/${sent.month.ordinal.plus(1).toString().padStart(2, '0')}", time)
            }
        }
    }
}
