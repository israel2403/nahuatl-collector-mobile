package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.compose.ui.graphics.Color
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColorScheme
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import kotlin.test.Test
import kotlin.test.assertEquals

class ThemeTokensTest {
    @Test
    fun primaryMatchesTheMockups() {
        assertEquals(Color(0xFF064223), TepetlColors.primary)
        assertEquals(TepetlColors.primary, TepetlColorScheme.primary)
    }

    @Test
    fun surfaceMatchesTheMockups() {
        assertEquals(Color(0xFFF8F9FF), TepetlColorScheme.surface)
    }
}
