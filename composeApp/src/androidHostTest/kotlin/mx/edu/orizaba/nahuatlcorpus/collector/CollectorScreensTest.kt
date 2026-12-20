package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.compose.runtime.mutableStateOf
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.*
import androidx.compose.foundation.lazy.rememberLazyListState
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.LoginFailure
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionSummary
import mx.edu.orizaba.nahuatlcorpus.collector.feature.records.RecordDetailIntent
import mx.edu.orizaba.nahuatlcorpus.collector.feature.records.RecordDetailScreen
import mx.edu.orizaba.nahuatlcorpus.collector.feature.records.RecordDetailState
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
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Prosody
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX")
class CollectorScreensTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun otherPhoneShowsPendingUploadsAndAcceptsACode() {
        var intent: LoginIntent? = null
        val state = LoginState(otherDevice = LoginFailure.DeviceInUse("Moto", null, 2),
            problem = LoginProblem.InvalidCode)
        compose.setContent { TepetlTheme { LoginScreen(state) { intent = it } } }
        compose.onNodeWithText("Tu cuenta está abierta en otro teléfono: Moto").assertExists()
        compose.onNodeWithText("Ese teléfono tiene 2 grabaciones sin enviar.").assertExists()
        compose.onNodeWithText("El código no es válido", substring = true).assertExists()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("mebd-sxej")
        assertEquals(LoginIntent.Code("mebd-sxej"), intent)
        compose.onNodeWithText("Iniciar sesión").performScrollTo().performClick()
        assertEquals(LoginIntent.Submit, intent)
    }

    @Test
    fun releaseDialogGroupsCodeAndExplainsLegacySessions() {
        val state = mutableStateOf(ProfileState("Ana", "ana@example.org", null, showRelease = true,
            releaseCode = "MEBDSXEJ", unsent = 2))
        compose.setContent { TepetlTheme { ProfileScreen(state.value, rememberLazyListState()) {} } }
        compose.onNodeWithText("MEBD-SXEJ").assertExists()
        compose.onNodeWithText("Este teléfono tiene 2 grabaciones sin enviar.", substring = true).assertExists()
        compose.runOnIdle { state.value = state.value.copy(releaseCode = null) }
        compose.onNodeWithText("Cierra sesión y vuelve a iniciar sesión", substring = true).assertExists()
    }

    @Test
    fun homeShowsPreviousSessionUploadsAndExpiredRecordings() {
        val deadline = kotlin.time.Instant.parse("2026-12-09T12:00:00Z")
        val grant = mx.edu.orizaba.nahuatlcorpus.collector.data.upload.GrantStatus(listOf(deadline), ended = true)
        compose.setContent {
            TepetlTheme {
                mx.edu.orizaba.nahuatlcorpus.collector.feature.home.HomeScreen(
                    mx.edu.orizaba.nahuatlcorpus.collector.feature.home.HomeState("Ana", grant = grant),
                    androidx.compose.foundation.lazy.rememberLazyListState(),
                ) {}
            }
        }
        compose.onNodeWithText("Enviando grabaciones pendientes de una sesión anterior").assertExists()
        compose.onNodeWithText("Puedes enviarlas hasta el ", substring = true).assertExists()
        compose.onNodeWithText("Estas grabaciones ya no se pueden enviar.").assertExists()
        compose.onNodeWithText("Exporta una copia desde Ajustes si las necesitas.").assertExists()
        compose.onNodeWithText("Exportar grabaciones sin enviar").assertHasClickAction()
    }

    @Test
    fun exportSettingExplainsZeroAndShowsProgressAndSavedCount() {
        val state = mutableStateOf(ExportState())
        compose.setContent {
            TepetlTheme {
                val current = state.value
                ExportSetting(ExportEntry(current.count) { state.value = current.copy(visible = true) })
                if (current.visible) ExportScreen(current, pick = {}) {}
            }
        }
        compose.onNodeWithText("Exportar grabaciones sin enviar (0)").assertIsNotEnabled()
        compose.onNodeWithText("No hay grabaciones sin enviar en este teléfono.").assertExists()
        compose.runOnIdle { state.value = ExportState(count = 2) }
        compose.onNodeWithText("Exportar grabaciones sin enviar (2)").performClick()
        compose.onNodeWithText("Elegir dónde guardar").assertExists()
        compose.runOnIdle { state.value = state.value.copy(total = 2, completed = 1) }
        compose.onNodeWithText("Guardando 1 de 2 grabaciones…").assertExists()
        compose.onNodeWithText("Cancelar").assertHasClickAction()
        compose.runOnIdle { state.value = state.value.copy(total = null, saved = 2) }
        compose.onNodeWithText("Copia guardada: 2 grabaciones.").assertExists()
    }

    @Test
    fun homeShowsRecordsWithAProblemAndAGoalPastItsTarget() {
        val items = listOf(
            Submission("1", "a", SubmissionState.SAVED), Submission("2", "b", SubmissionState.SAVED),
            Submission("3", "c", SubmissionState.NEEDS_ATTENTION, problem = "UNKNOWN_VARIANT"),
            Submission("4", "d", SubmissionState.SUBMITTED),
        )
        compose.setContent {
            TepetlTheme {
                mx.edu.orizaba.nahuatlcorpus.collector.feature.home.HomeScreen(
                    mx.edu.orizaba.nahuatlcorpus.collector.feature.home.HomeState(
                        "Ana", SubmissionSummary.of(items), mx.edu.orizaba.nahuatlcorpus.collector.feature.home.DailyGoal(words = 1, phrases = 5),
                    ),
                    androidx.compose.foundation.lazy.rememberLazyListState(),
                ) {}
            }
        }
        compose.onNodeWithText("1 de 5").assertExists()
        compose.onNodeWithText("Cumplida: 5").assertExists()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Con problema"))
        compose.onNodeWithText("Con problema").assertIsDisplayed()
        // Four tiles go in two rows, so the problem tile starts below "Guardados".
        val first = compose.onNodeWithText("Guardados").getUnclippedBoundsInRoot()
        val problem = compose.onNodeWithText("Con problema").getUnclippedBoundsInRoot()
        assertTrue(problem.top >= first.bottom, "problem tile should be on the second row")
    }

    @Test
    fun rejectedVariantOffersReplacementInDetails() {
        val state = RecordDetailState(
            record = Submission("id", "atl", SubmissionState.NEEDS_ATTENTION, problem = "UNKNOWN_VARIANT",
                metadata = DraftMetadata(variantCode = "old")),
            variants = mapOf("otra" to "Otra variante"),
        )
        var intent: RecordDetailIntent? = null
        compose.setContent {
            TepetlTheme { RecordDetailScreen(state, {}) { intent = it } }
        }
        compose.onNodeWithText("Esta variante ya no está disponible", substring = true).assertExists()
        compose.onNodeWithText("Otra variante").performScrollTo().performClick()
        assertEquals(RecordDetailIntent.ReplaceVariant("otra"), intent)
    }

    @Test
    fun lowSpaceIsWarnedOnInicioAndSincronizarShowsWhatTheAudioUses() {
        val mb = 1024L * 1024
        val screen = mutableStateOf("home")
        val storage = mutableStateOf(mx.edu.orizaba.nahuatlcorpus.collector.data.storage.StorageStatus(350 * mb, 120 * mb))
        compose.setContent {
            TepetlTheme {
                val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
                if (screen.value == "home") mx.edu.orizaba.nahuatlcorpus.collector.feature.home.HomeScreen(
                    mx.edu.orizaba.nahuatlcorpus.collector.feature.home.HomeState("Ana", storage = storage.value), scroll,
                ) {} else mx.edu.orizaba.nahuatlcorpus.collector.feature.sync.SyncScreen(
                    mx.edu.orizaba.nahuatlcorpus.collector.feature.sync.SyncState(storage = storage.value), scroll, {},
                )
            }
        }
        compose.onNodeWithText("Queda poco espacio en este teléfono: 350 MB libres", substring = true).assertExists()
        compose.onNodeWithText("El audio sin enviar ocupa", substring = true).assertDoesNotExist()

        compose.runOnIdle { screen.value = "sync" }
        compose.onNodeWithText("Queda poco espacio", substring = true).assertExists()
        compose.onNodeWithText("El audio sin enviar ocupa 120 MB en este teléfono.").assertExists()

        compose.runOnIdle { storage.value = storage.value.copy(freeBytes = 8_000 * mb) }
        compose.onNodeWithText("Queda poco espacio", substring = true).assertDoesNotExist()
        compose.onNodeWithText("El audio sin enviar ocupa 120 MB en este teléfono.").assertExists()
    }

    @Test
    fun loginExplainsHowToSendRecordsLeftOnThePhone() {
        val state = mutableStateOf(LoginState(unsentWithoutSession = 4))
        compose.setContent { TepetlTheme { LoginScreen(state.value) {} } }
        compose.onNodeWithText("Hay 4 registros sin enviar en este teléfono. Inicia sesión con la misma cuenta para enviarlos.")
            .assertExists()
        compose.runOnIdle { state.value = LoginState(unsentWithoutSession = 1) }
        compose.onNodeWithText("Hay 1 registro sin enviar", substring = true).assertExists()
        compose.runOnIdle { state.value = LoginState() }
        compose.onNodeWithText("sin enviar en este teléfono", substring = true).assertDoesNotExist()
    }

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
        compose.runOnIdle { assertEquals(RecordIntent.RequestDeleteTake(1), intent) }
    }
    @Test
    fun clippedReviewShowsWarningAndOffersRetryOrConfirmation() {
        val draft = RecordingDraft(
            "draft", step = FlowStep.Take(1, TakePhase.REVIEWING),
            takes = mapOf(1 to DraftTake(1, "clipped.wav", TakeState.UNREVIEWED, 500,
                TakeAnalysis("hash", 1300, 0.0, true, RecordingQuality.CLIPPED))),
        )
        var intent: RecordIntent? = null
        compose.setContent {
            TepetlTheme { RecordScreen(RecordState(draft = draft, initialLoading = false)) { intent = it } }
        }
        compose.onNodeWithText("La toma salió saturada").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Tu voz se grabó demasiado fuerte y se distorsionó. Aleja un poco el teléfono o habla más bajo y vuelve a grabarla.").assertExists()
        compose.onNodeWithText("Volver a grabar").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(RecordIntent.RetryClippedTake, intent) }
        compose.onNodeWithText("Usar de todos modos").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(RecordIntent.ConfirmTake, intent) }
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

    @Test
    fun eachTakeDisplaysItsOwnStyleAndInstruction() {
        val state = mutableStateOf(RecordState(initialLoading = false))
        compose.setContent { TepetlTheme { RecordScreen(state.value) {} } }
        val labels = listOf("Ritmo normal", "Más despacio", "Otra entonación")
        val instructions = listOf("Dila a tu ritmo y con tu entonación de siempre.",
            "Ahora dila más despacio que en la toma 1.",
            "Ahora cambia la entonación: como pregunta, con emoción o con otro tono.")
        for (phase in listOf(TakePhase.READY, TakePhase.RECORDING)) {
            for (index in labels.indices) {
                compose.runOnIdle {
                    state.value = state.value.copy(
                        draft = RecordingDraft("draft", step = FlowStep.Take(index + 1, phase)),
                        elapsedMs = 550,
                    )
                }
                compose.onNodeWithText(labels[index]).assertExists()
                compose.onNodeWithText(instructions[index]).assertExists()
            }
        }
    }

    @Test
    fun similarTakesShowTheirWarningAndCanStillBeConfirmed() {
        val state = mutableStateOf(RecordState(initialLoading = false))
        compose.setContent { TepetlTheme { RecordScreen(state.value) {} } }
        val prosody = Prosody(1200, 150.0, 1.0, 80)
        val first = DraftTake(1, "one.wav", TakeState.CONFIRMED, 500,
            TakeAnalysis("one", 1800, -6.0, false, RecordingQuality.OPTIMAL, prosody))
        val cases = listOf(
            "Más despacio" to "Suena casi igual de rápida que la toma 1. Para entrenar el modelo, intenta decirla más despacio.",
            "Otra entonación" to "Suena con la misma entonación que la toma 1. Prueba como pregunta, con emoción o con otro tono.",
        )
        for ((index, case) in cases.withIndex()) {
            val number = index + 2
            val reviewing = first.copy(number = number, state = TakeState.UNREVIEWED,
                analysis = first.analysis?.copy(sha256Hex = "take-$number"))
            val draft = RecordingDraft("draft", step = FlowStep.Take(number, TakePhase.REVIEWING),
                takes = mapOf(1 to first, number to reviewing))
            compose.runOnIdle { state.value = state.value.copy(draft = draft) }
            compose.onNodeWithText(case.first).assertExists()
            compose.onNodeWithText(case.second).performScrollTo().assertExists()
            compose.onNodeWithText("Confirmar audio").performScrollTo().assertIsEnabled()
            compose.runOnIdle {
                val unknown = reviewing.copy(analysis = reviewing.analysis?.copy(prosody = null))
                state.value = state.value.copy(draft = draft.copy(takes = draft.takes + (number to unknown)))
            }
            compose.onNodeWithText(case.second).assertDoesNotExist()
        }
    }

    @Test
    fun takesOverviewShowsPendingRowsAndNumberedDeleteDialog() {
        val first = DraftTake(1, "one.wav", TakeState.CONFIRMED, 500,
            TakeAnalysis("one", 1800, 0.0, true, RecordingQuality.CLIPPED))
        val draft = RecordingDraft("draft", step = FlowStep.Overview(FlowStep.Take(2, TakePhase.READY)), takes = mapOf(1 to first))
        val state = mutableStateOf(RecordState(draft = draft, initialLoading = false))
        var intent: RecordIntent? = null
        compose.setContent {
            TepetlTheme {
                RecordScreen(state.value) {
                    intent = it
                    if (it is RecordIntent.RequestDeleteTake) state.value =
                        state.value.copy(dialog = RecordDialog.DELETE_TAKE, deletingTake = it.number)
                }
            }
        }
        compose.onNodeWithText("Tus tomas").assertExists()
        compose.onNodeWithText("Saturada").assertExists()
        for (number in 1..3) compose.onNodeWithText("Toma $number").assertExists()
        compose.onAllNodesWithText("Pendiente").assertCountEquals(2)
        compose.onNodeWithContentDescription("Reproducir toma 2").assertDoesNotExist()
        compose.onNodeWithText("Guardar registro").assertDoesNotExist()
        compose.onNodeWithText("Continuar con la toma 2").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("Eliminar y volver a grabar").performScrollTo().performClick()
        compose.onNodeWithText("¿Eliminar la toma 1?").assertExists()
        compose.onNodeWithText("Tendrás que grabarla de nuevo.").assertExists()
        compose.onNodeWithText("Eliminar").performClick()
        compose.runOnIdle { assertEquals(RecordIntent.DeleteTake, intent) }

        val complete = draft.copy(step = FlowStep.Complete, takes = (1..3).associateWith { first.copy(number = it) })
        compose.runOnIdle { state.value = RecordState(draft = complete, initialLoading = false) }
        compose.onNodeWithText("Guardar registro").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(RecordIntent.Save, intent) }
    }

    @Test
    fun savedHeaderUpdatesWithEachUploadStatusAndFailureReason() {
        val state = mutableStateOf(RecordState(saved = RecordingDraft("draft"), initialLoading = false))
        compose.setContent { TepetlTheme { RecordScreen(state.value) {} } }
        fun show(status: SubmissionState, title: String, message: String, problem: String? = null) {
            compose.runOnIdle { state.value = state.value.copy(submission = status, submissionProblem = problem) }
            compose.onNodeWithText(title).assertExists()
            compose.onNodeWithText(message).assertExists()
        }
        show(SubmissionState.SAVED, "Registro guardado en el teléfono",
            "Envíalo desde Sincronizar cuando quieras que el especialista lo revise.")
        compose.onNodeWithText("Enviar ahora").assertExists()
        show(SubmissionState.QUEUED, "Registro guardado", "Se enviará automáticamente en cuanto haya conexión a Internet.")
        show(SubmissionState.UPLOADING, "Enviando registro…", "Estamos subiendo tus 3 tomas. Puedes seguir usando la app.")
        show(SubmissionState.SUBMITTED, "Registro enviado", "Tu grabación ya forma parte del corpus. ¡Gracias por tu aporte!")
        show(SubmissionState.NEEDS_ATTENTION, "Esta expresión ya está registrada",
            "Ya registraste esta expresión en esta variante, así que no se enviará. Si es otra palabra, revisa cómo la escribiste o la variante y grábala de nuevo.",
            "DUPLICATE_EXPRESSION")
        compose.onAllNodesWithText("Duplicado").assertCountEquals(2)
        compose.onNodeWithText("Enviar ahora").assertDoesNotExist()
        show(SubmissionState.NEEDS_ATTENTION, "No se pudo enviar", "El servidor rechazó este registro. Contacta al administrador.")
    }

}
