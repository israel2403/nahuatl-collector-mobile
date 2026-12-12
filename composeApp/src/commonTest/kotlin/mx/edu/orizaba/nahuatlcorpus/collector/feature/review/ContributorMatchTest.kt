package mx.edu.orizaba.nahuatlcorpus.collector.feature.review

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ContributorMatchTest {
    @Test
    fun matchesIgnoringCaseAndAccents() {
        assertTrue(matchesName("Ariel López Rodríguez", "lopez"))
        assertTrue(matchesName("Ariel López Rodríguez", "RODRÍ"))
        assertTrue(matchesName("Begoña Núñez", "nunez"))
        assertTrue(matchesName("Israel Huerta", "  huer "))
    }

    @Test
    fun blankQueryMatchesEveryoneAndOthersMustBeContained() {
        assertTrue(matchesName("Israel Huerta", ""))
        assertFalse(matchesName("Israel Huerta", "ariel"))
    }
}
