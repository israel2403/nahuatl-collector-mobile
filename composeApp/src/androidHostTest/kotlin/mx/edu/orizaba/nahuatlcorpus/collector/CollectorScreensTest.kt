package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlTheme
import mx.edu.orizaba.nahuatlcorpus.collector.feature.login.LoginIntent
import mx.edu.orizaba.nahuatlcorpus.collector.feature.login.LoginProblem
import mx.edu.orizaba.nahuatlcorpus.collector.feature.login.LoginScreen
import mx.edu.orizaba.nahuatlcorpus.collector.feature.login.LoginState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.RecordIntent
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.RecordScreen
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.RecordState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.*
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX")
class CollectorScreensTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun loginShowsErrorAndDispatchesSubmit() {
        var intent: LoginIntent? = null
        compose.setContent {
            TepetlTheme { LoginScreen(LoginState(problem = LoginProblem.Disabled)) { intent = it } }
        }
        compose.onNodeWithText("Tu cuenta está deshabilitada. Contacta al equipo del corpus.").assertExists()
        compose.onNodeWithContentDescription("Mostrar contraseña").assertHasClickAction()
        compose.onAllNodesWithText("Iniciar sesión").filter(hasClickAction())[0].performScrollTo().performClick()
        compose.runOnIdle { assertEquals(LoginIntent.Submit, intent) }
    }

    @Test
    fun silentReviewDisablesConfirmationButAllowsDelete() {
        val draft = RecordingDraft(
            "draft", step = FlowStep.Take(1, TakePhase.REVIEWING), metadata = DraftMetadata(nahuatlText = "atl"),
            takes = mapOf(1 to DraftTake(1, "first.wav", TakeState.UNREVIEWED, 500,
                TakeAnalysis("hash", 1300, -60.0, false, RecordingQuality.SILENT))),
        )
        var intent: RecordIntent? = null
        compose.setContent {
            TepetlTheme { RecordScreen(RecordState(draft = draft, initialLoading = false)) { intent = it } }
        }
        compose.onNodeWithText("Calidad del audio: Sin voz detectada").assertExists()
        compose.onNodeWithText("Confirmar audio").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Eliminar y volver a grabar").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(RecordIntent.RequestDeleteTake, intent) }
    }
}
