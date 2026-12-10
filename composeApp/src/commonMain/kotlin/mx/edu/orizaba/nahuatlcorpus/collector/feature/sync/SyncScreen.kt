package mx.edu.orizaba.nahuatlcorpus.collector.feature.sync

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SyncScreen(state: SyncState, scroll: LazyListState, onIntent: (SyncIntent) -> Unit) {
    TabPage(scroll) {
        item { TabHeading(stringResource(Res.string.tab_sync)) }
        item { Text(stringResource(if (state.autoSend) Res.string.sync_info else Res.string.sync_info_manual)) }
        item { SubmissionCounts(state.summary) }
        if (state.saved.isNotEmpty()) {
            item { TabHeading(stringResource(Res.string.saved_count_label)) }
            items(state.saved, key = { it.contributionId }) { item ->
                val checked = item.contributionId in state.selectedIds
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                    value = checked, enabled = !state.requesting, role = Role.Checkbox,
                    onValueChange = { onIntent(SyncIntent.Toggle(item.contributionId, it)) },
                ), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked, onCheckedChange = null, modifier = Modifier.padding(end = 8.dp))
                    Box(Modifier.weight(1f)) { SubmissionRow(item) }
                }
            }
            item {
                Action(pluralStringResource(Res.plurals.send_count, state.selectedIds.size, state.selectedIds.size), { onIntent(SyncIntent.Send) },
                    enabled = !state.requesting && state.selectedIds.isNotEmpty(), symbol = Res.drawable.nav_sync)
            }
        }
        if (state.unsent.isEmpty() && state.saved.isEmpty()) item {
            Panel { Text(stringResource(Res.string.all_sent)) }
        }
        item {
            Action(stringResource(Res.string.sync_now), { onIntent(SyncIntent.Retry) },
                enabled = state.canRetry, symbol = Res.drawable.nav_sync)
        }
        items(state.unsent, key = { it.contributionId }) { SubmissionRow(it) }
    }
}
