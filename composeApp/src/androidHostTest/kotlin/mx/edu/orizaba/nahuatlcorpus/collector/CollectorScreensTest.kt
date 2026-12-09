package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlTheme
import mx.edu.orizaba.nahuatlcorpus.collector.feature.login.LoginIntent
import mx.edu.orizaba.nahuatlcorpus.collector.feature.login.LoginProblem
import mx.edu.orizaba.nahuatlcorpus.collector.feature.login.LoginScreen
import mx.edu.orizaba.nahuatlcorpus.collector.feature.login.LoginState
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.RecordDialog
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
    @Test
    fun savedShowsPlaceholderThenPublicCodeWithoutExposingUuid() {
        val uuid = "54c3855a-7319-4b8c-a833-bd5831888bdf"
        val state = mutableStateOf(RecordState(saved = RecordingDraft(uuid), initialLoading = false))
        compose.setContent { TepetlTheme { RecordScreen(state.value) {} } }
        compose.onNodeWithText("Se asignará al sincronizar").assertExists()
        compose.onNodeWithText(uuid, substring = true).assertDoesNotExist()
        compose.runOnIdle {
            state.value = state.value.copy(submission = SubmissionState.SUBMITTED, publicCode = "REG-000015")
        }
        compose.onNodeWithText("REG-000015").assertExists()
        compose.onNodeWithText("Se asignará al sincronizar").assertDoesNotExist()
        compose.onNodeWithText(uuid, substring = true).assertDoesNotExist()
    }

    @Test
    fun resumeNamesDraftAndShowsConfirmedTakeCount() {
        val draft = RecordingDraft("draft", metadata = DraftMetadata(nahuatlText = "Kuali tonali"),
            takes = mapOf(1 to DraftTake(1, "first.wav", TakeState.CONFIRMED, 500)))
        val state = mutableStateOf(RecordState(draft = draft, initialLoading = false, dialog = RecordDialog.RESUME))
        compose.setContent { TepetlTheme { RecordScreen(state.value) {} } }
        compose.onNodeWithText("Tienes un borrador de «Kuali tonali» con 1 de 3 tomas confirmadas.").assertExists()
        compose.runOnIdle {
            state.value = state.value.copy(draft = draft.copy(metadata = DraftMetadata(nahuatlText = "  "), takes = emptyMap()))
        }
        compose.onNodeWithText("Tienes un borrador sin texto con 0 de 3 tomas confirmadas.").assertExists()
    }

}
