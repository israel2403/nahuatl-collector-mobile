package mx.edu.orizaba.nahuatlcorpus.collector.data.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StorageStatusTest {
    private val mb = 1024L * 1024

    @Test
    fun lowBelowFiveHundredMegabytes() {
        assertTrue(StorageStatus(499 * mb, 0).low)
        assertFalse(StorageStatus(500 * mb, 0).low)
    }

    @Test
    fun roundsToWholeMegabytesAndNeverShowsZeroForSomeAudio() {
        assertEquals(0, megabytes(0))
        assertEquals(1, megabytes(10_000))
        assertEquals(2, megabytes(mb + mb / 2))
        assertEquals(350, megabytes(350 * mb + 100))
    }
}
