package mx.edu.orizaba.nahuatlcorpus.collector.feature.profile

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Shared entry point for Settings and the grant notice, including the signed-out screen. */
internal class ExportEntry(val count: Int, val open: () -> Unit)
internal val LocalExport = compositionLocalOf { ExportEntry(0) {} }

@Composable
internal fun ExportSetting(entry: ExportEntry) {
    Column {
        OutlinedButton(onClick = entry.open, enabled = entry.count > 0, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.export_action, entry.count))
        }
        if (entry.count == 0) Text(stringResource(Res.string.export_empty), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun ExportScreen(state: ExportState, pick: () -> Unit, onIntent: (ExportIntent) -> Unit) {
    val close = { onIntent(ExportIntent.Close) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(Res.string.export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    state.total != null -> {
                        Text(stringResource(Res.string.export_progress, state.completed, state.total))
                        LinearProgressIndicator(progress = { state.completed.toFloat() / state.total.coerceAtLeast(1) })
                    }
                    state.saved != null -> Text(stringResource(Res.string.export_saved, state.saved))
                    else -> {
                        if (state.failed) Text(stringResource(Res.string.export_failed))
                        Text(if (state.count == 0) stringResource(Res.string.export_empty)
                            else stringResource(Res.string.export_scope, state.count))
                    }
                }
            }
        },
        confirmButton = {
            if (state.total != null) {
                TextButton(onClick = { onIntent(ExportIntent.Cancel) }) { Text(stringResource(Res.string.cancel)) }
            } else if (state.saved == null && state.count > 0) {
                TextButton(onClick = pick) { Text(stringResource(Res.string.export_pick)) }
            }
        },
        dismissButton = {
            if (state.total == null) TextButton(onClick = close) { Text(stringResource(Res.string.close)) }
        },
    )
}
