package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.compose.runtime.Composable
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlTheme
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.ThemePreviewScreen

/** Root composable shared by Android and iOS. */
@Composable
fun App() {
    TepetlTheme {
        ThemePreviewScreen()
    }
}
