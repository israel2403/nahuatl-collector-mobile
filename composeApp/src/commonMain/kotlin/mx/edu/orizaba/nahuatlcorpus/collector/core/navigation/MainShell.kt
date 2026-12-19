package mx.edu.orizaba.nahuatlcorpus.collector.core.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.BottomBar
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.BannerAudience
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.ConnectivityBanner
import mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity.ConnectivityMonitor
import org.koin.compose.koinInject
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.MainTab
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.ShellTopBar
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.feature.home.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.records.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.sync.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Serializable
private data class RecordDetailDestination(val contributionId: String)

/** The inbox, opened from the bell of either shell. */
@Serializable
internal data object NotificationsDestination

@Composable
internal fun MainShell(
    session: Session,
    onRecord: () -> Unit,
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
    val current = MainTab.entries.firstOrNull { it.name == entry?.destination?.route } ?: MainTab.HOME
    val inDetail = entry?.destination?.hasRoute<RecordDetailDestination>() == true
    val inInbox = entry?.destination?.hasRoute<NotificationsDestination>() == true
    val records = koinViewModel<RecordsViewModel>(parameters = { parametersOf(session.accountId) })
    val sync = koinViewModel<SyncViewModel>(parameters = { parametersOf(session.accountId) })
    val notifications = koinViewModel<NotificationsViewModel>(parameters = { parametersOf(session.accountId) })
    val notificationState by notifications.state.collectAsStateWithLifecycle()
    val syncState by sync.state.collectAsStateWithLifecycle()
    val connectivity by koinInject<ConnectivityMonitor>().state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notifications.onIntent(NotificationsIntent.Foreground) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { notifications.onIntent(NotificationsIntent.Background) }
    var focusId by rememberSaveable { mutableStateOf<String?>(null) }
    val scrolls = listOf(rememberLazyListState(), rememberLazyListState(), rememberLazyListState(), rememberLazyListState())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    fun select(tab: MainTab) {
        records.stopPlayback()
        if (nav.currentDestination?.route == tab.name) {
            scope.launch { scrolls[tab.ordinal].scrollToItem(0) }
            return
        }
        nav.navigate(tab.name) {
            popUpTo(MainTab.HOME.name) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun record() {
        if (nav.currentDestination?.route != MainTab.HOME.name) select(MainTab.HOME)
        snackbar.currentSnackbarData?.dismiss()
        onRecord()
    }

    Scaffold(
        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
        containerColor = TepetlColors.surface,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            Column {
                if (!inDetail && !inInbox) ShellTopBar(notificationState.unread) {
                    nav.navigate(NotificationsDestination) { launchSingleTop = true }
                }
                ConnectivityBanner(connectivity, if (syncState.autoSend) BannerAudience.AUTO_SEND else BannerAudience.MANUAL_SEND)
            }
        },
        bottomBar = { if (!inDetail && !inInbox) BottomBar(current, ::select, syncState.summary.pending) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        NavHost(nav, startDestination = MainTab.HOME.name, modifier = Modifier.padding(padding)) {
            composable(MainTab.HOME.name) {
                val vm = koinViewModel<HomeViewModel>(parameters = { parametersOf(session) })
                val state by vm.state.collectAsStateWithLifecycle()
                HomeScreen(state, scrolls[MainTab.HOME.ordinal]) { intent ->
                    when (intent) {
                        HomeIntent.Record -> record()
                        HomeIntent.Profile -> select(MainTab.PROFILE)
                        HomeIntent.SendPending -> { vm.sendPending() }
                        is HomeIntent.Records -> {
                            records.onIntent(RecordsIntent.Filter(RecordsFilter.of(intent.filter)))
                            select(MainTab.RECORDS)
                            scope.launch { scrolls[MainTab.RECORDS.ordinal].scrollToItem(0) }
                        }
                    }
                }
            }
            composable(MainTab.RECORDS.name) {
                val state by records.state.collectAsStateWithLifecycle()
                RecordsScreen(state, scrolls[MainTab.RECORDS.ordinal]) { intent ->
                    when (intent) {
                        RecordsIntent.Record -> record()
                        is RecordsIntent.Open -> {
                            records.stopPlayback()
                            nav.navigate(RecordDetailDestination(intent.contributionId)) { launchSingleTop = true }
                        }
                        is RecordsIntent.Filter -> {
                            records.onIntent(intent)
                            scope.launch { scrolls[MainTab.RECORDS.ordinal].scrollToItem(0) }
                        }
                        else -> records.onIntent(intent)
                    }
                }
            }
            composable<RecordDetailDestination> { detail ->
                val id = detail.toRoute<RecordDetailDestination>().contributionId
                val vm = koinViewModel<RecordDetailViewModel>(parameters = { parametersOf(session.accountId, id) })
                val state by vm.state.collectAsStateWithLifecycle()
                DisposableEffect(vm, inDetail) { onDispose { vm.stopPlayback() } }
                LaunchedEffect(vm) {
                    vm.effects.collect { request ->
                        vm.stopPlayback()
                        sync.onIntent(if (request.retry) SyncIntent.FocusRetry(request.id) else SyncIntent.Preselect(setOf(request.id)))
                        focusId = request.id
                        nav.popBackStack()
                        select(MainTab.SYNC)
                    }
                }
                RecordDetailScreen(state, onBack = {
                    vm.stopPlayback()
                    nav.popBackStack()
                }, onIntent = vm::onIntent)
            }
            composable(MainTab.SYNC.name) {
                val state by sync.state.collectAsStateWithLifecycle()
                val retrying = stringResource(Res.string.sync_retrying)
                val failed = stringResource(Res.string.sync_retry_failed)
                LaunchedEffect(sync, retrying, failed) {
                    sync.effects.collect { effect ->
                        snackbar.showSnackbar(if (effect == SyncEffect.RETRYING) retrying else failed)
                    }
                }
                SyncScreen(state, scrolls[MainTab.SYNC.ordinal], sync::onIntent, focusId) { focusId = null }
            }
            composable(MainTab.PROFILE.name) {
                val vm = koinViewModel<ProfileViewModel>(parameters = { parametersOf(session) })
                val state by vm.state.collectAsStateWithLifecycle()
                ProfileScreen(state, scrolls[MainTab.PROFILE.ordinal]) { intent ->
                    vm.onIntent(intent)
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
                                select(MainTab.HOME)
                            }
                            is NotificationLink.Record ->
                                if (records.state.value.items.any { it.contributionId == link.id }) {
                                    nav.navigate(RecordDetailDestination(link.id)) { launchSingleTop = true }
                                }
                        }
                    }
                }
                NotificationsScreen(notificationState, rememberLazyListState(),
                    onBack = { nav.popBackStack() }, onIntent = notifications::onIntent)
            }
        }
        // Own tab back navigation in the same content as the nested NavHost so it saves the outgoing tab.
        back {
            when {
                nav.currentDestination?.hasRoute<RecordDetailDestination>() == true -> nav.popBackStack()
                nav.currentDestination?.hasRoute<NotificationsDestination>() == true -> nav.popBackStack()
                nav.currentDestination?.route == MainTab.HOME.name -> onExit()
                else -> select(MainTab.HOME)
            }
        }
    }
}
