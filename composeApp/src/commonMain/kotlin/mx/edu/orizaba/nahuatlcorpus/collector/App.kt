package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.update.*
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.serialization.Serializable
import mx.edu.orizaba.nahuatlcorpus.collector.core.di.appModule
import mx.edu.orizaba.nahuatlcorpus.collector.core.di.demoModule
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlTheme
import mx.edu.orizaba.nahuatlcorpus.collector.core.navigation.MainShell
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogItem
import mx.edu.orizaba.nahuatlcorpus.collector.feature.login.LoginRoute
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.RecordRoute
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.RecordViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.profile
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AccountProfile
import mx.edu.orizaba.nahuatlcorpus.collector.core.navigation.SpecialistShell
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.KoinIsolatedContext
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.KoinApplication
import org.koin.core.module.Module
import org.koin.core.parameter.parametersOf

@Serializable
internal data object LoginDestination

@Serializable
internal data object MainDestination

@Serializable
internal data object RecordDestination

@Composable
internal fun App(container: KoinApplication, onExit: () -> Unit,
    inboxRequests: Flow<String> = emptyFlow(), back: @Composable (() -> Unit) -> Unit) {
    KoinIsolatedContext(container) {
        TepetlTheme { CollectorNavigation(onExit, back, inboxRequests, container.koin.getOrNull()) }
    }
}

@Composable
internal fun collectorModules(platform: Module): List<Module> {
    val name = stringResource(Res.string.demo_name)
    val categories = listOf(
        CatalogItem("naturaleza", stringResource(Res.string.nature)),
        CatalogItem("familia", stringResource(Res.string.family)),
        CatalogItem("cuerpo", stringResource(Res.string.body)),
        CatalogItem("comida", stringResource(Res.string.food)),
        CatalogItem("saludos", stringResource(Res.string.greetings)),
        CatalogItem("numeros", stringResource(Res.string.numbers)),
        CatalogItem("otros", stringResource(Res.string.other)),
    )
    val variants = listOf(
        CatalogItem("zongolica-ver", stringResource(Res.string.zongolica)),
        CatalogItem("huasteca-hgo", stringResource(Res.string.huasteca)),
        CatalogItem("sierra-pue", stringResource(Res.string.puebla)),
        CatalogItem("otra", stringResource(Res.string.other_variant)),
    )
    // Platform last: its real implementations override the demo ones they replace.
    return listOf(appModule, demoModule(name, categories, variants), platform)
}

@Composable
private fun CollectorNavigation(onExit: () -> Unit, back: @Composable (() -> Unit) -> Unit,
    inboxRequests: Flow<String>,
    updater: Updater?,
) {
    val auth = koinInject<AuthRepository>()
    val session by auth.session.collectAsStateWithLifecycle()
    val active = session?.takeIf { it.profile != null }
    val contributor = active?.takeIf { it.profile == AccountProfile.CONTRIBUTOR }
    // Session changes replace the whole navigation state, including saved tab stacks.
    key(active?.accountId, active?.profile) {
        val nav = rememberNavController()
        var inboxRequest by rememberSaveable { mutableIntStateOf(0) }
        if (active != null) LaunchedEffect(nav, inboxRequests, active.accountId) {
            inboxRequests.collect { account ->
                if (account == active.accountId) {
                    nav.popBackStack<MainDestination>(inclusive = false)
                    inboxRequest++
                }
            }
        }
        val entry by nav.currentBackStackEntryAsState()
        val recording = entry?.destination?.hasRoute<RecordDestination>() != false
        val update = rememberUpdateUi(updater, recording)
        CompositionLocalProvider(LocalUpdate provides update) {
            NavHost(nav, startDestination = if (active == null) LoginDestination else MainDestination) {
                composable<LoginDestination> {
                    val close = { if (active == null) onExit() else { nav.popBackStack(); Unit } }
                    LoginRoute(koinViewModel(), back = back, onBack = close, onSignedIn = {
                        if (active != null) nav.popBackStack()
                    })
                }
                composable<MainDestination> {
                    val add = { nav.navigate(LoginDestination) { launchSingleTop = true } }
                    if (active?.profile == AccountProfile.SPECIALIST) {
                        SpecialistShell(active, onExit, back, onAddAccount = add, inboxRequest = inboxRequest)
                    } else if (contributor != null) MainShell(
                        contributor, onRecord = { nav.navigate(RecordDestination) { launchSingleTop = true } },
                        onExit = onExit, back = back,
                        onAddAccount = add, inboxRequest = inboxRequest,
                    )
                }
                composable<RecordDestination> {
                    if (contributor != null) {
                        val model = koinViewModel<RecordViewModel>(key = contributor.accountId,
                            parameters = { parametersOf(contributor) })
                        RecordRoute(model, onExit = { nav.popBackStack() }, back = back)
                    }
                }
            }
        }
    }
}
