package mx.edu.orizaba.nahuatlcorpus.collector.feature.records

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionFilter
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecordsScreen(state: RecordsState, scroll: LazyListState, onIntent: (RecordsIntent) -> Unit) {
    TabPage(scroll) {
        item { TabHeading(stringResource(Res.string.tab_records)) }
        item {
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (filter in SubmissionFilter.entries) {
                    FilterChip(
                        selected = state.filter == filter, onClick = { onIntent(RecordsIntent.Filter(filter)) },
                        label = { Text(stringResource(filter.label)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TepetlColors.secondaryContainer,
                            selectedLabelColor = TepetlColors.primaryContainer),
                    )
                }
            }
        }
        if (state.items.isEmpty()) {
            item {
                Panel {
                    Text(stringResource(when (state.filter) {
                        SubmissionFilter.ALL -> Res.string.records_empty
                        SubmissionFilter.PENDING -> Res.string.records_empty_pending
                        SubmissionFilter.SENT -> Res.string.records_empty_sent
                        SubmissionFilter.PROBLEMS -> Res.string.records_empty_problems
                    }))
                    if (state.filter == SubmissionFilter.ALL) {
                        Action(stringResource(Res.string.register_audio), { onIntent(RecordsIntent.Record) }, symbol = Res.drawable.ms_mic_fill)
                    }
                }
            }
        }
        items(state.items, key = { it.contributionId }) { SubmissionRow(it) }
    }
}
