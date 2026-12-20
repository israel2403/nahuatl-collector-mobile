package mx.edu.orizaba.nahuatlcorpus.collector.feature.home

import mx.edu.orizaba.nahuatlcorpus.collector.core.components.StorageNotice
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.update.LocalUpdate
import mx.edu.orizaba.nahuatlcorpus.collector.feature.update.UpdateCard
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionFilter
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun HomeScreen(state: HomeState, scroll: LazyListState, onIntent: (HomeIntent) -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(painterResource(Res.drawable.tepetl_logo), null, Modifier.size(38.dp))
            Text(stringResource(Res.string.corpus_short), Modifier.weight(1f), color = TepetlColors.primaryContainer,
                style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { onIntent(HomeIntent.Profile) }) {
                Box(Modifier.size(32.dp).background(TepetlColors.primary, CircleShape), contentAlignment = Alignment.Center) {
                    SymbolIcon(Res.drawable.nav_profile, stringResource(Res.string.open_profile), size = 20, tint = TepetlColors.onPrimary)
                }
            }
        }
        val update = LocalUpdate.current
        TabPage(scroll) {
            if (update != null) item { UpdateCard(update.state, update.onIntent) }
            item {
                Panel(elevation = 1.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Box(
                            Modifier.size(width = 72.dp, height = 64.dp)
                                .background(TepetlColors.surfaceContainerLow, MaterialTheme.shapes.medium),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(painterResource(Res.drawable.tepetl_logo), null, Modifier.padding(8.dp))
                        }
                        Column {
                            Text(stringResource(Res.string.corpus_overline), color = TepetlColors.secondary,
                                style = MaterialTheme.typography.labelSmall)
                            TabHeading(if (state.firstName.isBlank()) stringResource(Res.string.welcome)
                                else stringResource(Res.string.welcome_named, state.firstName))
                        }
                    }
                }
            }
            if (state.grant.ended || state.grant.deadlines.isNotEmpty()) item {
                Panel(elevation = 1.dp) { GrantNotice(state.grant) }
            }
            item { DailyGoalPanel(state.goal) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StorageNotice(state.storage, showUsage = false)
                    Action(stringResource(Res.string.register_audio), { onIntent(HomeIntent.Record) },
                        symbol = Res.drawable.ms_mic_fill, height = 56.dp)
                    Action(stringResource(Res.string.my_records), { onIntent(HomeIntent.Records(SubmissionFilter.ALL)) },
                        symbol = Res.drawable.nav_records, color = TepetlColors.secondaryContainer, ink = TepetlColors.onSecondaryContainer)
                }
            }
            item {
                Panel(elevation = 1.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(36.dp).background(TepetlColors.primaryFixed, MaterialTheme.shapes.small),
                            contentAlignment = Alignment.Center) {
                            SymbolIcon(Res.drawable.nav_sync, size = 20, tint = TepetlColors.onPrimaryFixed)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(Res.string.sending_status), style = MaterialTheme.typography.titleMedium)
                            if (state.summary.total > 0) Text(stringResource(Res.string.sent_percentage, "${state.summary.sentPercent}%"),
                                style = MaterialTheme.typography.bodySmall, color = TepetlColors.onSurfaceVariant)
                        }
                        if (state.summary.total > 0) CircularProgressIndicator(
                            progress = { state.summary.sentPercent / 100f },
                            modifier = Modifier.size(36.dp), color = TepetlColors.primary, trackColor = TepetlColors.surfaceContainer,
                        )
                    }
                    if (state.summary.total == 0) Text(stringResource(Res.string.records_empty))
                    else SubmissionCounts(state.summary, home = true) { onIntent(HomeIntent.Records(it)) }
                }
            }
            item {
                Action(stringResource(Res.string.send_pending), { onIntent(HomeIntent.SendPending) },
                    enabled = state.summary.saved > 0, symbol = Res.drawable.nav_sync)
                if (state.sendFailed) Problem(stringResource(Res.string.sync_retry_failed))
            }
        }
    }
}

@Composable
private fun DailyGoalPanel(goal: DailyGoal) {
    Panel(elevation = 1.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.daily_goal), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (goal.reached) Text(
                stringResource(Res.string.daily_goal_reached),
                Modifier.background(TepetlColors.secondaryContainer, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
                color = TepetlColors.onSecondaryContainer, style = MaterialTheme.typography.labelMedium,
            )
        }
        GoalProgress(stringResource(Res.string.daily_goal_words), goal.words, goal.wordsTarget)
        GoalProgress(stringResource(Res.string.daily_goal_phrases), goal.phrases, goal.phrasesTarget)
    }
}

@Composable
private fun GoalProgress(label: String, count: Int, target: Int) {
    val progress = if (count >= target) stringResource(Res.string.daily_goal_row_done, count)
        else stringResource(Res.string.daily_goal_progress, count, target)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(progress, style = MaterialTheme.typography.bodyMedium)
        }
        LinearProgressIndicator(
            progress = { (count.coerceAtMost(target)).toFloat() / target },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = TepetlColors.primary, trackColor = TepetlColors.surfaceContainer,
            drawStopIndicator = {},
        )
    }
}
