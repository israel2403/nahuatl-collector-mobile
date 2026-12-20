package mx.edu.orizaba.nahuatlcorpus.collector.feature.sync

import mx.edu.orizaba.nahuatlcorpus.collector.core.components.StorageNotice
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
import androidx.compose.runtime.LaunchedEffect
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SyncScreen(
    state: SyncState,
    scroll: LazyListState,
    onIntent: (SyncIntent) -> Unit,
    focusId: String? = null,
    onFocused: () -> Unit = {},
) {
    val focusedRetry = state.focusedRetry
    val savedIndex = state.saved.indexOfFirst { it.contributionId == focusId }
    LaunchedEffect(focusId, focusedRetry?.contributionId, savedIndex) {
        if (focusId != null) {
            when {
                focusedRetry?.contributionId == focusId -> scroll.scrollToItem(3)
                savedIndex >= 0 -> scroll.scrollToItem(4 + savedIndex + if (focusedRetry != null) 1 else 0)
                else -> return@LaunchedEffect
            }
            onFocused()
        }
    }
    TabPage(scroll) {
        item { TabHeading(stringResource(Res.string.tab_sync)) }
        item { Text(stringResource(if (state.autoSend) Res.string.sync_info else Res.string.sync_info_manual)) }
        // One item, so the focus scroll positions above stay the same.
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GrantNotice(state.grant)
                SubmissionCounts(state.summary)
                state.sending?.let { Text(stringResource(Res.string.sync_sending, it.current, it.total)) }
                state.lastSentMs?.let { Text(lastSentText(it)) }
                StorageNotice(state.storage, showUsage = true)
            }
        }
        if (focusedRetry != null) item(key = focusedRetry.contributionId) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SubmissionRow(focusedRetry)
                Action(pluralStringResource(Res.plurals.send_count, 1, 1), { onIntent(SyncIntent.SendFocusedRetry) },
                    enabled = !state.requesting, symbol = Res.drawable.nav_sync)
            }
        }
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
        items(state.unsent.filterNot { it.contributionId == focusedRetry?.contributionId }, key = { it.contributionId }) { SubmissionRow(it) }
    }
}

@Composable
private fun lastSentText(sentMs: Long): String =
    when (val at = SentAt.of(sentMs, Clock.System.now().toEpochMilliseconds(), TimeZone.currentSystemDefault())) {
        is SentAt.Today -> stringResource(Res.string.sync_last_sent_today, at.time)
        is SentAt.Yesterday -> stringResource(Res.string.sync_last_sent_yesterday, at.time)
        is SentAt.Earlier -> stringResource(Res.string.sync_last_sent_date, at.date, at.time)
    }
