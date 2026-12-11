package mx.edu.orizaba.nahuatlcorpus.collector.core.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.ReviewItem
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

internal enum class SpecialistTab(override val title: StringResource, override val icon: DrawableResource) : NavigationTab {
    HOME(Res.string.tab_home, Res.drawable.nav_home),
    CONTRIBUTORS(Res.string.specialist_contributors, Res.drawable.ms_person),
    PENDING(Res.string.specialist_pending, Res.drawable.ms_schedule),
    VALIDATED(Res.string.specialist_validated, Res.drawable.ms_verified),
    PROFILE(Res.string.tab_profile, Res.drawable.nav_profile),
}

@Serializable
@SerialName("contributor")
private data class ContributorDestination(val id: String)

@Serializable
@SerialName("review")
private data class ReviewDestination(val id: String)

@Composable
internal fun SpecialistShell(
    session: Session,
    onExit: () -> Unit,
    back: @Composable (() -> Unit) -> Unit,
    onAddAccount: () -> Unit,
) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val current = SpecialistTab.entries.firstOrNull { it.name == entry?.destination?.route }
    var preview by remember { mutableStateOf<ReviewItem?>(null) }
    val contributors = koinViewModel<ContributorsViewModel>(parameters = { parametersOf(session.accountId) })

    fun select(tab: SpecialistTab) {
        if (nav.currentDestination?.route == tab.name) return
        nav.navigate(tab.name) {
            popUpTo(SpecialistTab.HOME.name) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
        containerColor = TepetlColors.surface,
        contentWindowInsets = WindowInsets(0),
        bottomBar = { if (current != null) BottomBar(SpecialistTab.entries, current, ::select) },
    ) { padding ->
        NavHost(nav, startDestination = SpecialistTab.HOME.name, modifier = Modifier.padding(padding)) {
            for (tab in listOf(SpecialistTab.HOME, SpecialistTab.PENDING, SpecialistTab.VALIDATED)) composable(tab.name) {
                TabPage(rememberLazyListState()) {
                    item { TabHeading(stringResource(tab.title)) }
                    item { Panel { Text(stringResource(Res.string.specialist_coming_soon)) } }
                }
            }
            composable(SpecialistTab.CONTRIBUTORS.name) {
                val state by contributors.state.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { contributors.onIntent(ContributorsIntent.Refresh) }
                ContributorsScreen(state, rememberLazyListState()) { intent ->
                    when (intent) {
                        is ContributorsIntent.Open -> nav.navigate(ContributorDestination(intent.contributor.id)) { launchSingleTop = true }
                        else -> contributors.onIntent(intent)
                    }
                }
            }
            composable<ContributorDestination> { entry ->
                val id = entry.toRoute<ContributorDestination>().id
                val name = contributors.state.value.contributors.firstOrNull { it.id == id }?.attributes?.name
                val model = koinViewModel<ContributorRecordsViewModel>(parameters = { parametersOf(session.accountId, id, name.orEmpty()) })
                val state by model.state.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.onIntent(ContributorRecordsIntent.Refresh) }
                LaunchedEffect(model) {
                    model.effects.collect { item ->
                        preview = item
                        nav.navigate(ReviewDestination(item.id)) { launchSingleTop = true }
                    }
                }
                ContributorRecordsScreen(state, rememberLazyListState(), onBack = { nav.popBackStack() }, onIntent = model::onIntent)
            }
            composable<ReviewDestination> { entry ->
                val id = entry.toRoute<ReviewDestination>().id
                val text = preview?.takeIf { it.id == id }?.attributes?.nahuatlText.orEmpty()
                val model = koinViewModel<ReviewPreviewViewModel>(parameters = { parametersOf(session.accountId, id, text) })
                val state by model.state.collectAsStateWithLifecycle()
                Page(stringResource(Res.string.specialist_review_title), back = { nav.popBackStack() }) {
                    val failure = state.failure
                    val recording = state.text
                    when {
                        failure != null -> ReviewError(failure, model::refresh)
                        recording != null -> TabHeading(recording)
                        else -> ReviewLoading()
                    }
                }
            }
            composable(SpecialistTab.PROFILE.name) {
                val model = koinViewModel<ProfileViewModel>(parameters = { parametersOf(session) })
                val state by model.state.collectAsStateWithLifecycle()
                ProfileScreen(state, rememberLazyListState()) { intent ->
                    model.onIntent(intent)
                    if (intent == ProfileIntent.AddAccount) onAddAccount()
                }
            }
        }
        back {
            when (nav.currentDestination?.route) {
                SpecialistTab.HOME.name -> onExit()
                in SpecialistTab.entries.map { it.name } -> select(SpecialistTab.HOME)
                else -> nav.popBackStack()
            }
        }
    }
}
