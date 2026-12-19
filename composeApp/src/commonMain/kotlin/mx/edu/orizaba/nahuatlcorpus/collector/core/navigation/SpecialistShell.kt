package mx.edu.orizaba.nahuatlcorpus.collector.core.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.BannerAudience
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.ConnectivityBanner
import mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity.ConnectivityMonitor
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.ReviewRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.ReviewResult
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import org.koin.compose.koinInject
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
    inboxRequest: Int = 0,
) {
    val nav = rememberNavController()
    var lastInboxRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(inboxRequest) {
        if (inboxRequest > lastInboxRequest) {
            lastInboxRequest = inboxRequest
            nav.navigate(NotificationsDestination) { launchSingleTop = true }
        }
    }
    val entry by nav.currentBackStackEntryAsState()
    val current = SpecialistTab.entries.firstOrNull { it.name == entry?.destination?.route }
    val pending = koinViewModel<ReviewListViewModel>(key = "pending", parameters = { parametersOf(session.accountId, ReviewListMode.PENDING) })
    val validated = koinViewModel<ReviewListViewModel>(key = "validated", parameters = { parametersOf(session.accountId, ReviewListMode.VALIDATED) })
    val contributors = koinViewModel<ContributorsViewModel>(parameters = { parametersOf(session.accountId) })
    val notifications = koinViewModel<NotificationsViewModel>(parameters = { parametersOf(session.accountId) })
    val notificationState by notifications.state.collectAsStateWithLifecycle()
    val inInbox = entry?.destination?.hasRoute<NotificationsDestination>() == true
    val connectivity by koinInject<ConnectivityMonitor>().state.collectAsStateWithLifecycle()
    val review = koinInject<ReviewRepository> { parametersOf(session.accountId) }
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notifications.onIntent(NotificationsIntent.Foreground) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { notifications.onIntent(NotificationsIntent.Background) }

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
        topBar = {
            Column {
                if (current != null && !inInbox) ShellTopBar(notificationState.unread) {
                    nav.navigate(NotificationsDestination) { launchSingleTop = true }
                }
                ConnectivityBanner(connectivity, BannerAudience.REVIEW)
            }
        },
        bottomBar = { if (current != null && !inInbox) BottomBar(SpecialistTab.entries, current, ::select) },
    ) { padding ->
        NavHost(nav, startDestination = SpecialistTab.HOME.name, modifier = Modifier.padding(padding)) {
            composable(SpecialistTab.HOME.name) {
                val model = koinViewModel<SpecialistHomeViewModel>(parameters = { parametersOf(session) })
                val state by model.state.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.onIntent(SpecialistHomeIntent.Refresh) }
                SpecialistHomeScreen(state, rememberLazyListState()) { intent ->
                    when (intent) {
                        SpecialistHomeIntent.Pending -> {
                            pending.onIntent(ReviewListIntent.Result(ReviewResult.PENDING))
                            select(SpecialistTab.PENDING)
                        }
                        SpecialistHomeIntent.InReview -> {
                            pending.onIntent(ReviewListIntent.Result(ReviewResult.IN_REVIEW))
                            select(SpecialistTab.PENDING)
                        }
                        SpecialistHomeIntent.Validated -> {
                            validated.onIntent(ReviewListIntent.Result(null))
                            select(SpecialistTab.VALIDATED)
                        }
                        is SpecialistHomeIntent.Open -> nav.navigate(ReviewDestination(intent.id)) { launchSingleTop = true }
                        SpecialistHomeIntent.Refresh -> model.onIntent(intent)
                    }
                }
            }
            for ((tab, model) in listOf(SpecialistTab.PENDING to pending, SpecialistTab.VALIDATED to validated)) composable(tab.name) {
                val state by model.state.collectAsStateWithLifecycle()
                LaunchedEffect(model) { model.onIntent(ReviewListIntent.Visit) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.onIntent(ReviewListIntent.Refresh) }
                ReviewListScreen(state, rememberLazyListState()) { intent ->
                    when (intent) {
                        is ReviewListIntent.Open -> if (state.items.any { it.id == intent.id && it.canOpen }) {
                            nav.navigate(ReviewDestination(intent.id)) { launchSingleTop = true }
                        }
                        else -> model.onIntent(intent)
                    }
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
                        nav.navigate(ReviewDestination(item.id)) { launchSingleTop = true }
                    }
                }
                ContributorRecordsScreen(state, rememberLazyListState(), onBack = { nav.popBackStack() }, onIntent = model::onIntent)
            }
            composable<ReviewDestination> { entry ->
                val id = entry.toRoute<ReviewDestination>().id
                val model = koinViewModel<ReviewDetailViewModel>(parameters = { parametersOf(session.accountId, id) })
                val state by model.state.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.onIntent(ReviewDetailIntent.Refresh) }
                LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { model.onIntent(ReviewDetailIntent.StopPlayback) }
                DisposableEffect(model) { onDispose { model.onIntent(ReviewDetailIntent.StopPlayback) } }
                ReviewDetailScreen(state, rememberLazyListState(), onBack = {
                    model.onIntent(ReviewDetailIntent.StopPlayback)
                    nav.popBackStack()
                }, onIntent = model::onIntent)
            }
            composable(SpecialistTab.PROFILE.name) {
                val model = koinViewModel<ProfileViewModel>(parameters = { parametersOf(session) })
                val state by model.state.collectAsStateWithLifecycle()
                ProfileScreen(state, rememberLazyListState()) { intent ->
                    model.onIntent(intent)
                    if (intent == ProfileIntent.AddAccount) onAddAccount()
                }
            }
            composable<NotificationsDestination> {
                LaunchedEffect(notifications) { notifications.onIntent(NotificationsIntent.Visit) }
                LaunchedEffect(notifications) {
                    notifications.effects.collect { link ->
                        when (link) {
                            NotificationLink.Home -> {
                                nav.popBackStack()
                                select(SpecialistTab.HOME)
                            }
                            is NotificationLink.Record -> scope.launch {
                                if (review.item(link.id) is Outcome.Success) {
                                    nav.navigate(ReviewDestination(link.id)) { launchSingleTop = true }
                                }
                            }
                        }
                    }
                }
                NotificationsScreen(notificationState, rememberLazyListState(),
                    onBack = { nav.popBackStack() }, onIntent = notifications::onIntent)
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
