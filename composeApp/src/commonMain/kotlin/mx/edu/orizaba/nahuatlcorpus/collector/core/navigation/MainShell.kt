package mx.edu.orizaba.nahuatlcorpus.collector.core.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.BottomBar
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.MainTab
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.feature.home.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.records.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.sync.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun MainShell(
    session: Session,
    onRecord: () -> Unit,
    onExit: () -> Unit,
    back: @Composable (() -> Unit) -> Unit,
    onAddAccount: () -> Unit,
) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val current = MainTab.entries.firstOrNull { it.name == entry?.destination?.route } ?: MainTab.HOME
    val records = koinViewModel<RecordsViewModel>(parameters = { parametersOf(session.accountId) })
    val scrolls = listOf(rememberLazyListState(), rememberLazyListState(), rememberLazyListState(), rememberLazyListState())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    fun select(tab: MainTab) {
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
        bottomBar = { BottomBar(current, ::select) },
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
                        is RecordsIntent.Filter -> {
                            records.onIntent(intent)
                            scope.launch { scrolls[MainTab.RECORDS.ordinal].scrollToItem(0) }
                        }
                        else -> records.onIntent(intent)
                    }
                }
            }
            composable(MainTab.SYNC.name) {
                val vm = koinViewModel<SyncViewModel>(parameters = { parametersOf(session.accountId) })
                val state by vm.state.collectAsStateWithLifecycle()
                val retrying = stringResource(Res.string.sync_retrying)
                val failed = stringResource(Res.string.sync_retry_failed)
                LaunchedEffect(vm, retrying, failed) {
                    vm.effects.collect { effect ->
                        snackbar.showSnackbar(if (effect == SyncEffect.RETRYING) retrying else failed)
                    }
                }
                SyncScreen(state, scrolls[MainTab.SYNC.ordinal], vm::onIntent)
            }
            composable(MainTab.PROFILE.name) {
                val vm = koinViewModel<ProfileViewModel>(parameters = { parametersOf(session) })
                val state by vm.state.collectAsStateWithLifecycle()
                ProfileScreen(state, scrolls[MainTab.PROFILE.ordinal]) { intent ->
                    vm.onIntent(intent)
                    if (intent == ProfileIntent.AddAccount) onAddAccount()
                }
            }
        }
        // Own tab back navigation in the same content as the nested NavHost so it saves the outgoing tab.
        back { if (nav.currentDestination?.route == MainTab.HOME.name) onExit() else select(MainTab.HOME) }
    }
}
