package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.MainTab
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoCatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.core.di.appModule
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlTheme
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogItem
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.ReviewRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.ReviewAudio
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.DemoReviewRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.DemoNotificationRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.*
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.AppVersion
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.*
import mx.edu.orizaba.nahuatlcorpus.collector.platform.*
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import org.jetbrains.compose.resources.vectorResource
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX")
class BottomNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    private var container: KoinApplication? = null
    private var dispatchBack: (() -> Unit)? = null
    private val network = MutableStateFlow(true)
    private val autoSend = MemoryAutoSendSettings()
    private val reachability = mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity.ServerReachability()
    private val monitorScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    @After
    fun close() {
        container?.close()
        monitorScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test
    fun loginShowsTabsInOrderAndBackRestoresInicio() {
        mount(signedIn = false)
        compose.onNodeWithContentDescription("Correo electrónico").performTextInput("ana@example.invalid")
        compose.onNodeWithContentDescription("Contraseña").performTextInput("correcta")
        compose.onAllNodesWithText("Iniciar sesión").filter(hasClickAction())[0].performScrollTo().performClick()

        val titles = listOf("Inicio", "Registros", "Sincronizar", "Perfil")
        compose.onAllNodes(tabRole).assertCountEquals(4)
        titles.forEachIndexed { i, name -> compose.onAllNodes(tabRole)[i].assertTextEquals(name) }
        tab("Inicio").assertIsSelected()
        compose.onNodeWithText("Bienvenido, Ana").assertExists()
        for (name in titles.drop(1)) {
            tab(name).performClick().assertIsSelected()
            compose.onNode(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        }
        tab("Registros").performClick()
        compose.onNodeWithText("Frase").performScrollTo().performClick().assertIsSelected()
        compose.runOnIdle { requireNotNull(dispatchBack).invoke() }
        tab("Inicio").assertIsSelected()
        tab("Registros").performClick()
        compose.onNodeWithText("Frase").assertIsSelected()
    }

    @Test
    fun offlineAndUnreachableServerShowABannerAndPendingRecordsABadge() {
        mount(submissions = listOf(Submission("1", "Ātl", SubmissionState.QUEUED, createdAt = 1),
            Submission("2", "Tepetl", SubmissionState.SAVED, createdAt = 2)))
        compose.onNodeWithText("Sin conexión", substring = true).assertDoesNotExist()
        tab("Sincronizar").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 registros por enviar"))

        network.value = false
        compose.waitForIdle()
        // Auto-send is off: the banner must not promise that records send themselves.
        compose.onNodeWithContentDescription("envíalos desde Sincronizar", substring = true).assertExists()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        compose.runOnIdle { kotlinx.coroutines.runBlocking { autoSend.set("account", true) } }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("se enviarán cuando vuelva la conexión", substring = true).assertExists()

        network.value = true
        compose.waitForIdle() // the reconnect clears failures counted while offline
        reachability.failed()
        reachability.failed()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Sin conexión", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("No se puede conectar con el servidor", substring = true).assertExists()

        reachability.succeeded()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("No se puede conectar", substring = true).assertDoesNotExist()
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE) // real text measurement
    fun fiveTabLabelsStayOnOneLineWithLargeSystemText() {
        compose.setContent {
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, fontScale = 2f),
            ) {
                TepetlTheme {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.width(320.dp)) {
                        val tabs = mx.edu.orizaba.nahuatlcorpus.collector.core.navigation.SpecialistTab.entries
                        mx.edu.orizaba.nahuatlcorpus.collector.core.components.BottomBar(tabs, tabs[1], {})
                    }
                }
            }
        }
        for (title in listOf("Inicio", "Colaboradores", "Pendientes", "Validados", "Perfil")) {
            val node = compose.onNode(hasText(title), useUnmergedTree = true).fetchSemanticsNode()
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            node.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            kotlin.test.assertEquals(1, layouts.single().lineCount, "\"$title\" must not be split across lines")
        }
    }

    @Test
    fun bellOpensTheInboxAndBackReturnsToTheTab() {
        mount()
        compose.onNodeWithContentDescription("Abrir notificaciones").performClick()
        compose.onNodeWithText("Notificaciones").assertExists()
        compose.onNodeWithText("Corrección solicitada").performScrollTo().assertExists()
        compose.onNodeWithText("Nueva").assertExists()
        compose.onAllNodes(tabRole).assertCountEquals(0)
        compose.runOnIdle { requireNotNull(dispatchBack).invoke() }
        tab("Inicio").assertIsSelected()
    }

    @Test
    fun specialistBellOpensTheSameInbox() {
        mount(specialist = true)
        compose.onNodeWithContentDescription("Abrir notificaciones").performClick()
        compose.onNodeWithText("Notificaciones").assertExists()
        compose.onNodeWithText("Corrección solicitada").performScrollTo().assertExists()
        compose.runOnIdle { requireNotNull(dispatchBack).invoke() }
        tab("Inicio").assertIsSelected()
    }

    @Test
    fun recordDetailsShowThreeTakesAndOpenSyncWithOnlyThatRecordSelected() {
        val target = Submission("wanted", "Tletl", SubmissionState.SAVED, createdAt = 2)
        val other = Submission("other", "Atl", SubmissionState.SAVED, createdAt = 1)
        mount(submissions = listOf(target, other))
        tab("Registros").performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Tletl"))
        val play = compose.onNodeWithContentDescription("Escuchar «Tletl»")
        play.performClick()
        compose.onNodeWithText("Detalle de Registro").assertDoesNotExist()
        compose.onNodeWithText("Tletl").performClick()
        compose.onNodeWithText("Detalle de Registro").assertIsDisplayed()
        for (number in 1..3) {
            compose.onNodeWithText("Toma $number").assertExists()
        }
        compose.onNodeWithText("Enviar desde Sincronizar").performScrollTo().performClick()
        tab("Sincronizar").assertIsSelected()
        compose.onNode(hasText("Tletl") and isToggleable()).assertIsOn()
        compose.onNode(hasText("Atl") and isToggleable()).assertIsOff()
        compose.onNodeWithText("Enviar 1 registro").performScrollTo().assertIsEnabled()
    }

    @Test
    fun specialistTabsAndContributorRecordsUseTheSpecialistShell() {
        mount(specialist = true)
        val titles = listOf("Inicio", "Colaboradores", "Pendientes", "Validados", "Perfil")
        compose.onAllNodes(tabRole).assertCountEquals(5)
        titles.forEachIndexed { index, name -> compose.onAllNodes(tabRole)[index].assertTextEquals(name) }
        tab("Perfil").performClick()
        compose.onNodeWithText("Especialista").assertExists()
        compose.onNodeWithText("Enviar automáticamente al guardar").assertDoesNotExist()
        compose.runOnIdle { requireNotNull(dispatchBack).invoke() }
        tab("Inicio").assertIsSelected()

        tab("Colaboradores").performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Ana García"))
        compose.onNodeWithText("Ana García").performClick()
        compose.onNodeWithText("Registros de Ana García").assertExists()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("No enviado"))
        compose.onNodeWithText("No enviado").assertHasNoClickAction()
        compose.onNodeWithText("Tletl").assertHasNoClickAction()

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Todas"))
        compose.onAllNodesWithText("Naturaleza").filter(hasClickAction()).onFirst().performClick()
        compose.onNodeWithText("Tletl").assertDoesNotExist()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Kuali tonali"))
        compose.onNodeWithText("Kuali tonali").performClick()
        compose.onNodeWithText("Revisión lingüística").assertExists()
        compose.onNodeWithText("Kuali tonali").assertExists()
    }

    @Test
    fun switchingBetweenContributorAndSpecialistReplacesTheTabs() {
        mount(twoAccounts = true, secondSpecialist = true)
        tab("Registros").assertExists()
        tab("Perfil").performClick()
        compose.onNodeWithText("Cambiar de cuenta").performScrollTo().performClick()
        compose.onNodeWithText("luis@example.invalid").performClick()
        tab("Inicio").assertIsSelected()
        tab("Colaboradores").assertExists()
        tab("Registros").assertDoesNotExist()

        tab("Perfil").performClick()
        compose.onNodeWithText("Cambiar de cuenta").performScrollTo().performClick()
        compose.onNodeWithText("ana@example.invalid").performClick()
        tab("Registros").assertExists()
        tab("Colaboradores").assertDoesNotExist()
    }

    @Test
    fun syncCopyFollowsTheCurrentAccountsAutoSendSetting() {
        mount(submissions = listOf(Submission("pending", "atl", SubmissionState.QUEUED)))
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Por enviar"))
        compose.onNodeWithText("Por enviar").assertIsDisplayed()
        tab("Sincronizar").performClick()
        val manual = "Tus registros se quedan en el teléfono hasta que los envíes. Al enviarlos, el especialista podrá revisarlos."
        val automatic = "Los registros se envían automáticamente cuando hay conexión a Internet."
        compose.onNodeWithText(manual).assertExists()

        tab("Perfil").performClick()
        val switch = compose.onNodeWithContentDescription("Enviar automáticamente al guardar")
        switch.performScrollTo().performClick()
        tab("Sincronizar").performClick()
        compose.onNodeWithText(automatic).assertExists()
        compose.onNodeWithText(manual).assertDoesNotExist()
    }

    @Test
    fun opensFullScreenRecordingAndBackReturnsToInicio() {
        mount()
        openRecording()
        compose.onNodeWithText("¿Qué deseas grabar?").assertExists()
        compose.onAllNodes(tabRole).assertCountEquals(0)
        compose.onNodeWithText("Continuar", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("Metadatos de audio").assertExists()
        compose.runOnIdle { requireNotNull(dispatchBack).invoke() }
        compose.onNodeWithText("¿Qué deseas grabar?").assertExists()
        compose.onAllNodes(tabRole).assertCountEquals(0)
        compose.runOnIdle { requireNotNull(dispatchBack).invoke() }
        tab("Inicio").assertIsSelected()
    }

    @Test
    fun finishingSavedRecordingReturnsToInicio() {
        val takes = (1..3).associateWith {
            DraftTake(it, "take-$it.wav", TakeState.CONFIRMED, 500,
                TakeAnalysis("hash-$it", 1600, -6.0, false, RecordingQuality.OPTIMAL))
        }
        mount(RecordingDraft("draft", step = FlowStep.Complete, takes = takes))
        openRecording()
        compose.onNodeWithText("Continuar", substring = false).performClick()
        compose.onNodeWithText("Guardar registro").performScrollTo().performClick()
        compose.onNodeWithText("Volver a Inicio").performScrollTo().performClick()
        tab("Inicio").assertIsSelected()
    }

    @Test
    fun profileSignOutClearsTheTabShell() {
        mount()
        tab("Perfil").performClick()
        compose.onNodeWithText("Cerrar sesión").performScrollTo().performClick()
        compose.onNodeWithText("Podrás continuar tu borrador al volver a iniciar sesión.").assertExists()
        compose.onAllNodesWithText("Cerrar sesión").filter(hasClickAction()).onLast().performClick()
        compose.onAllNodes(tabRole).assertCountEquals(0)
        compose.onNodeWithText("Correo electrónico").assertExists()
    }

    @Test
    fun profileAccountSheetShowsStoredAccountsAndSwitchesBackToInicio() {
        mount(twoAccounts = true)
        tab("Perfil").performClick()
        compose.onNodeWithText("Cambiar de cuenta").performScrollTo().performClick()
        compose.onNodeWithText("Agregar otra cuenta").assertExists()
        val selectedRadio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and
            hasText("ana@example.invalid")
        compose.onNode(selectedRadio).assertIsSelected()
        compose.onNodeWithText("luis@example.invalid").performClick()
        tab("Inicio").assertIsSelected()
        tab("Perfil").performClick()
        compose.onNodeWithText("Luis García").assertExists()
    }

    @Test
    fun addAccountOpensLoginAndCanReturnWithAStoredAccount() {
        mount(twoAccounts = true)
        tab("Perfil").performClick()
        compose.onNodeWithText("Cambiar de cuenta").performScrollTo().performClick()
        compose.onNodeWithText("Agregar otra cuenta").performClick()
        compose.onNodeWithText("Correo electrónico").assertExists()
        compose.onNodeWithText("Continuar como Luis García").performScrollTo().performClick()
        tab("Inicio").assertIsSelected()
        tab("Perfil").performClick()
        compose.onNodeWithText("Luis García").assertExists()
    }

    @Test
    fun prototypeVectorsLoadWithPaths() {
        compose.setContent {
            TepetlTheme {
                Row {
                    for (tab in MainTab.entries) {
                        val vector = vectorResource(tab.icon)
                        assertTrue(vector.root.size > 0)
                        Icon(vector, contentDescription = tab.name)
                    }
                }
            }
        }
        MainTab.entries.forEach { compose.onNodeWithContentDescription(it.name).assertExists() }
    }

    private fun tab(name: String) = compose.onNode(tabRole and hasText(name))

    private fun mount(
        draft: RecordingDraft? = null,
        signedIn: Boolean = true,
        twoAccounts: Boolean = false,
        submissions: List<Submission> = emptyList(),
        specialist: Boolean = false,
        secondSpecialist: Boolean = false,
    ) {
        val account = Session("account", "Ana García", "ana@example.invalid", setOf(if (specialist) mx.edu.orizaba.nahuatlcorpus.shared.domain.Role.SPECIALIST
            else mx.edu.orizaba.nahuatlcorpus.shared.domain.Role.CONTRIBUTOR))
        val other = account.copy(accountId = "other", fullname = "Luis García", email = "luis@example.invalid",
            roles = if (secondSpecialist) setOf(mx.edu.orizaba.nahuatlcorpus.shared.domain.Role.SPECIALIST) else account.roles)
        val auth = object : AuthRepository {
            override val session = MutableStateFlow<Session?>(account.takeIf { signedIn })
            override val accounts = MutableStateFlow(if (twoAccounts) listOf(account, other) else listOfNotNull(session.value))
            override suspend fun switchAccount(accountId: String): Boolean {
                session.value = accounts.value.firstOrNull { it.accountId == accountId } ?: return false
                return true
            }
            override suspend fun login(email: String, password: String): Outcome<Session, Nothing> {
                session.value = account
                return Outcome.Success(account)
            }
            override suspend fun logout() { session.value = null }
        }
        val store = object : DraftStore {
            private var stored = draft
            override suspend fun load(accountId: String) = stored
            override suspend fun save(accountId: String, draft: RecordingDraft) { stored = draft }
            override suspend fun delete(accountId: String) { stored = null }
        }
        val files = object : DraftFiles {
            override suspend fun delete(paths: Set<String>) = Unit
            override suspend fun deleteAllExcept(accountId: String, keep: Set<String>) = Unit
        }
        val queue = object : SubmissionQueue {
            override fun submissions(accountId: String) = MutableStateFlow(submissions)
            override suspend fun enqueue(accountId: String, draft: RecordingDraft) = Unit
            override suspend fun send(accountId: String, ids: Collection<String>) = Unit
            override suspend fun sendAll(accountId: String) = Unit
            override suspend fun retryNow(accountId: String, ids: Set<String>?) = Unit
        }
        val platform = module {
            single<DraftStore> { store }
            single<DraftFiles> { files }
            single<AuthRepository> { auth }
            single<ReviewRepository> { DemoReviewRepository() }
            single<NotificationRepository> { DemoNotificationRepository() }
            single<ReviewAudio> { ReviewAudio { _, _, _ -> Outcome.Failure(ApiFailure.NotFound) } }
            single<CatalogRepository> { DemoCatalogRepository(
                listOf(CatalogItem("saludos", "Saludos"), CatalogItem("naturaleza", "Naturaleza")), emptyList(),
            ) }
            single<AudioRecorder> {
                object : AudioRecorder {
                    override val levels = emptyFlow<Float>()
                    override val elapsedMs = MutableStateFlow(0L)
                    override val autoStops = emptyFlow<StopReason>()
                    override suspend fun start(filePath: String) = Outcome.Success(RecordingStarted(500))
                    override suspend fun stop() = Outcome.Success(Unit)
                }
            }
            single<AudioPlayer> {
                object : AudioPlayer {
                    override val positionMs = MutableStateFlow<Long?>(null)
                    override suspend fun play(filePath: String) = Unit
                    override fun stop() = Unit
                }
            }
            single<TakeAnalyzer> { TakeAnalyzer { null } }
            single<DraftAudioPaths> { DraftAudioPaths { _, _, _ -> "take.wav" } }
            single<MicrophonePermission> { MicrophonePermission { true } }
            single<PushRegistrar> { PushRegistrar.Disabled }
            single<SubmissionQueue> { queue }
            single<RecordAudio> { RecordAudio { _, _, _ -> null } }
            single<AutoSendSettings> { autoSend }
            single<SentLog> { MemorySentLog() }
            single {
                mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity.ConnectivityMonitor(network, reachability, monitorScope)
            }
            single { AppVersion("0.1.0") }
        }
        val application = koinApplication { modules(appModule, platform) }
        container = application
        compose.setContent {
            val owner = LocalOnBackPressedDispatcherOwner.current
            androidx.compose.runtime.SideEffect { dispatchBack = { requireNotNull(owner).onBackPressedDispatcher.onBackPressed() } }
            App(application, onExit = {}) { handler -> BackHandler(onBack = handler) }
        }
    }

    /** Inicio is a lazy list: bring "Registrar audio" into the viewport before tapping it. */
    private fun openRecording() {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Registrar audio"))
        compose.onNodeWithText("Registrar audio").performClick()
    }
}
