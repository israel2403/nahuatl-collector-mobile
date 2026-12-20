package mx.edu.orizaba.nahuatlcorpus.collector.feature.update

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.Panel
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal class UpdateUi(val state: UpdateState, val onIntent: (UpdateIntent) -> Unit)
internal val LocalUpdate = compositionLocalOf<UpdateUi?> { null }

@Composable
internal fun rememberUpdateUi(updater: Updater?, recording: Boolean): UpdateUi? {
    if (updater == null) return null
    val state by updater.state.collectAsStateWithLifecycle()
    val online by updater.online.collectAsStateWithLifecycle()
    val forced by updater.required.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    SideEffect { updater.recording(recording) }
    LaunchedEffect(owner, updater, online, recording, forced) {
        if (!recording) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            updater.accept(UpdateIntent.Resume)
            while (online) {
                updater.check()
                delay(60_000)
            }
        }
    }
    var closed by rememberSaveable { mutableStateOf(false) }
    if (recording || state == UpdateState.UpToDate) return null
    if (!online && (state is UpdateState.Available || state is UpdateState.Required)) return null
    val ui = UpdateUi(state, updater::accept)
    if (!closed && state !is UpdateState.Available) {
        Dialog(onDismissRequest = { closed = true }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            RequiredUpdateScreen(state, ui.onIntent, forced) { closed = true }
        }
    }
    return ui
}

@Composable
internal fun UpdateCard(state: UpdateState, onIntent: (UpdateIntent) -> Unit) {
    Panel(color = TepetlColors.surfaceContainerLow, spacing = 8.dp) {
        if (state is UpdateState.Available) {
            Text(stringResource(Res.string.update_available), style = MaterialTheme.typography.titleMedium)
            val notes = state.release.notes.trim()
            if (notes.length in 1..160) Text(notes)
        }
        UpdateControls(state, onIntent)
        if (state is UpdateState.Available) {
            TextButton(onClick = { onIntent(UpdateIntent.Dismiss) }) {
                Text(stringResource(Res.string.update_later))
            }
        }
    }
}

@Composable
internal fun RequiredUpdateScreen(state: UpdateState, onIntent: (UpdateIntent) -> Unit, forced: Boolean = false, onBack: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = TepetlColors.surface) {
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp, androidx.compose.ui.Alignment.CenterVertically)) {
            if (forced && state is UpdateState.Failed) {
                Text(stringResource(Res.string.update_required), style = MaterialTheme.typography.headlineSmall)
            }
            UpdateControls(state, onIntent)
            TextButton(onClick = onBack) { Text(stringResource(Res.string.update_back)) }
        }
    }
}

@Composable
private fun UpdateControls(state: UpdateState, onIntent: (UpdateIntent) -> Unit) {
    when (state) {
        UpdateState.UpToDate -> return
        is UpdateState.Available -> Unit
        is UpdateState.Required -> Text(stringResource(Res.string.update_required),
            style = MaterialTheme.typography.headlineSmall, color = TepetlColors.primary)
        is UpdateState.Downloading -> {
            Text(stringResource(Res.string.update_progress, (state.progress * 100).toInt()))
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            return
        }
        UpdateState.ReadyToInstall -> Text(stringResource(Res.string.update_ready))
        is UpdateState.Failed -> Text(stringResource(when (state.reason) {
            Reason.Offline -> Res.string.update_offline
            Reason.DownloadError -> Res.string.update_error
            Reason.HashMismatch -> Res.string.update_mismatch
            Reason.NotAllowed -> Res.string.update_permission
        }))
    }
    val settings = state == UpdateState.Failed(Reason.NotAllowed)
    Button(onClick = { onIntent(if (settings) UpdateIntent.Settings else UpdateIntent.Update) }) {
        Text(stringResource(if (settings) Res.string.update_settings else Res.string.update_action))
    }
}
