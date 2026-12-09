package mx.edu.orizaba.nahuatlcorpus.collector.feature.sync

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SyncScreen(state: SyncState, scroll: LazyListState, onIntent: (SyncIntent) -> Unit) {
    TabPage(scroll) {
        item { TabHeading(stringResource(Res.string.tab_sync)) }
        item { Text(stringResource(Res.string.sync_info)) }
        item { SubmissionCounts(state.summary) }
        if (state.unsent.isEmpty()) item {
            Panel { Text(stringResource(Res.string.all_sent)) }
        }
        item {
            Action(stringResource(Res.string.sync_now), { onIntent(SyncIntent.Retry) },
                enabled = state.canRetry, symbol = Res.drawable.nav_sync)
        }
        items(state.unsent, key = { it.contributionId }) { SubmissionRow(it) }
    }
}
