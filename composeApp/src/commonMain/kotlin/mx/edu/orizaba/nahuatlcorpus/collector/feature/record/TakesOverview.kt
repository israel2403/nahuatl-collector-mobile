package mx.edu.orizaba.nahuatlcorpus.collector.feature.record

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import mx.edu.orizaba.nahuatlcorpus.shared.domain.REQUIRED_TAKES
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TakesOverview(state: RecordState, draft: RecordingDraft, onIntent: (RecordIntent) -> Unit) {
    for (number in 1..REQUIRED_TAKES) {
        val take = draft.takes[number]
        val style = FlowStep.Take(number, TakePhase.READY).style
        Panel(elevation = 1.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.take_label, number), style = MaterialTheme.typography.titleMedium)
                if (style != null) Pill(takeStyleLabel(style), small = true)
            }
            if (take == null) {
                Text(stringResource(Res.string.take_pending), style = MaterialTheme.typography.bodyMedium,
                    color = TepetlColors.onSurfaceVariant)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val playing = state.playingTake == number
                    val label = stringResource(if (playing) Res.string.stop_take else Res.string.play_take, number)
                    FilledIconButton(
                        onClick = { onIntent(RecordIntent.PlayPause(number)) },
                        modifier = Modifier.size(48.dp),
                        enabled = !state.busy,
                    ) {
                        if (playing) Box(Modifier.size(16.dp).background(LocalContentColor.current, MaterialTheme.shapes.extraSmall)
                            .semantics { contentDescription = label })
                        else SymbolIcon(Res.drawable.ms_play_arrow_fill, label)
                    }
                    take.analysis?.let { analysis ->
                        Column {
                            Text(clock(analysis.durationMs), style = MaterialTheme.typography.labelMedium)
                            Text(stringResource(Res.string.quality, qualityText(analysis.quality)),
                                style = MaterialTheme.typography.bodySmall, color = TepetlColors.onSurfaceVariant)
                        }
                    }
                }
                if (take.analysis?.clipped == true) {
                    Pill(stringResource(Res.string.clipped_badge),
                        TepetlColors.errorContainer, TepetlColors.onErrorContainer, small = true)
                }
                TakeWarning(style, draft.takeVariation(number))
                Action(
                    stringResource(Res.string.delete_retry), { onIntent(RecordIntent.RequestDeleteTake(number)) },
                    enabled = !state.busy, symbol = Res.drawable.ms_mic,
                    color = TepetlColors.errorContainer, ink = TepetlColors.onErrorContainer,
                )
            }
        }
    }
    if (draft.allTakesConfirmed) {
        Action(stringResource(Res.string.save), { onIntent(RecordIntent.Save) }, enabled = !state.busy)
    } else {
        val next = RecordingFlow.nextTake(draft) ?: return
        Action(stringResource(Res.string.continue_take, next), { onIntent(RecordIntent.ContinueTakes) }, enabled = !state.busy)
    }
}
