package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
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
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Role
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
internal fun App(container: KoinApplication, onExit: () -> Unit, back: @Composable (() -> Unit) -> Unit) {
    KoinIsolatedContext(container) {
        TepetlTheme { CollectorNavigation(onExit, back) }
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
private fun CollectorNavigation(onExit: () -> Unit, back: @Composable (() -> Unit) -> Unit) {
    val auth = koinInject<AuthRepository>()
    val session by auth.session.collectAsStateWithLifecycle()
    val contributor = session?.takeIf { Role.CONTRIBUTOR in it.roles }
    // Session changes replace the whole navigation state, including saved tab stacks.
    key(contributor?.accountId) {
        val nav = rememberNavController()
        NavHost(nav, startDestination = if (contributor == null) LoginDestination else MainDestination) {
            composable<LoginDestination> {
                val close = { if (contributor == null) onExit() else { nav.popBackStack(); Unit } }
                LoginRoute(koinViewModel(), onBack = close, onSignedIn = {
                    if (contributor != null) nav.popBackStack()
                })
            }
            composable<MainDestination> {
                if (contributor != null) MainShell(
                    contributor, onRecord = { nav.navigate(RecordDestination) { launchSingleTop = true } },
                    onExit = onExit, back = back,
                    onAddAccount = { nav.navigate(LoginDestination) { launchSingleTop = true } },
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
