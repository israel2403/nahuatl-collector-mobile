package mx.edu.orizaba.nahuatlcorpus.collector.feature.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

class SentAtTest {
    private val zone = TimeZone.of("America/Mexico_City")
    private val now = Instant.parse("2026-12-19T16:30:00Z").toEpochMilliseconds() // 10:30 local

    private fun at(iso: String) = SentAt.of(Instant.parse(iso).toEpochMilliseconds(), now, zone)

    @Test
    fun namesTodayYesterdayAndOlderDaysInLocalTime() {
        assertEquals(SentAt.Today("09:05"), at("2026-12-19T15:05:00Z"))
        assertEquals(SentAt.Today("00:10"), at("2026-12-19T06:10:00Z"))
        assertEquals(SentAt.Yesterday("23:59"), at("2026-12-19T05:59:00Z"))
        assertEquals(SentAt.Earlier("03/12", "08:00"), at("2026-12-03T14:00:00Z"))
    }
}
