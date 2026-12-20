package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlTheme
import mx.edu.orizaba.nahuatlcorpus.collector.feature.home.HomeScreen
import mx.edu.orizaba.nahuatlcorpus.collector.feature.home.HomeState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.update.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX")
class UpdateScreenTest {
    @get:Rule val compose = createComposeRule()
    private val release = Release(12, "0.2.0", 10, "a".repeat(64), 3, "https://api.test/app.apk", "Mejoras de audio")

    @Test fun homeCardShowsNotesAndActions() {
        var intent: UpdateIntent? = null
        val ui = UpdateUi(UpdateState.Available(release)) { intent = it }
        compose.setContent {
            TepetlTheme {
                CompositionLocalProvider(LocalUpdate provides ui) {
                    HomeScreen(HomeState(""), rememberLazyListState()) {}
                }
            }
        }
        compose.onNodeWithText("Hay una versión nueva de Tepetl").assertExists()
        compose.onNodeWithText("Mejoras de audio").assertExists()
        compose.onNodeWithText("Actualizar").performClick()
        assertEquals<UpdateIntent?>(UpdateIntent.Update, intent)
        compose.onNodeWithText("Ahora no").performClick()
        assertEquals<UpdateIntent?>(UpdateIntent.Dismiss, intent)
    }

    @Test fun requiredScreenAllowsReturn() {
        var returned = false
        compose.setContent {
            TepetlTheme {
                RequiredUpdateScreen(UpdateState.Required(release), {}) { returned = true }
            }
        }
        compose.onNodeWithText("Actualiza la app para seguir enviando grabaciones").assertExists()
        compose.onNodeWithText("Actualizar").assertExists()
        compose.onNodeWithText("Volver a la app").performClick()
        assertTrue(returned)
    }
}
