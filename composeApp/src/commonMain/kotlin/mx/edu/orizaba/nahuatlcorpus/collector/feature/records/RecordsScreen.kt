package mx.edu.orizaba.nahuatlcorpus.collector.feature.records

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun RecordsScreen(state: RecordsState, scroll: LazyListState, onIntent: (RecordsIntent) -> Unit) {
    TabPage(scroll) {
        item { TabHeading(stringResource(Res.string.tab_records)) }
        item { SyncBanner(state, onIntent) }
        if (state.sendFailed) item { Problem(stringResource(Res.string.sync_retry_failed)) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.records_search_label), style = MaterialTheme.typography.labelLarge)
                FormInput(
                    value = state.query, onChange = { onIntent(RecordsIntent.Search(it)) },
                    hint = stringResource(Res.string.records_search_hint), icon = Res.drawable.ms_search,
                    fill = TepetlColors.surfaceContainerLowest, login = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            }
        }
        item { FilterChips(state, onIntent) }
        if (state.audioUnavailable) {
            item {
                Panel(color = TepetlColors.errorContainer, spacing = 8.dp) {
                    Text(stringResource(Res.string.records_audio_unavailable), color = TepetlColors.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { onIntent(RecordsIntent.DismissAudioMessage) }) { Text(stringResource(Res.string.dismiss)) }
                }
            }
        }
        if (state.items.isEmpty()) {
            item {
                Panel {
                    Text(stringResource(emptyMessage(state)))
                    if (!state.hasRecords) {
                        Action(stringResource(Res.string.register_audio), { onIntent(RecordsIntent.Record) }, symbol = Res.drawable.ms_mic_fill)
                    }
                }
            }
        }
        items(state.items, key = { it.contributionId }) { item ->
            RecordCard(item, { onIntent(RecordsIntent.Send(item.contributionId)) },
                { onIntent(RecordsIntent.Open(item.contributionId)) }, loading = state.loading == item.contributionId, playing = state.playing == item.contributionId) {
                onIntent(RecordsIntent.Play(item))
            }
        }
    }
}

@Composable
private fun SyncBanner(state: RecordsState, onIntent: (RecordsIntent) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(TepetlColors.surfaceContainerLow, MaterialTheme.shapes.large).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(Res.string.saved_banner, state.unsynced), Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium, color = TepetlColors.onSurfaceVariant)
        Button(
            onClick = { onIntent(RecordsIntent.SyncNow) }, enabled = state.unsynced > 0 && !state.syncing,
            colors = ButtonDefaults.buttonColors(containerColor = TepetlColors.secondaryContainer,
                contentColor = TepetlColors.onSecondaryContainer),
            shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = 48.dp),
        ) {
            if (state.syncing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = TepetlColors.primary)
            else SymbolIcon(Res.drawable.nav_sync, size = 20)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.send_now), fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun FilterChips(state: RecordsState, onIntent: (RecordsIntent) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (filter in RecordsFilter.entries) {
            if (filter == RecordsFilter.PROBLEMS && !state.hasProblems && state.filter != filter) continue
            val selected = state.filter == filter
            FilterChip(
                selected = selected, onClick = { onIntent(RecordsIntent.Filter(filter)) },
                label = { Text(stringResource(filter.label)) },
                modifier = Modifier.heightIn(min = 48.dp), shape = CircleShape,
                border = null,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = TepetlColors.surfaceContainerLowest, labelColor = TepetlColors.onSurface,
                    selectedContainerColor = TepetlColors.primary, selectedLabelColor = TepetlColors.onPrimary,
                ),
            )
        }
    }
}

@Composable
private fun RecordCard(item: Submission, onSend: () -> Unit, onOpen: () -> Unit, loading: Boolean, playing: Boolean, onPlay: () -> Unit) {
    val status = submissionPresentation(item.state, item.problem)
    Panel(elevation = 1.dp, spacing = 0.dp, padding = 12.dp,
        modifier = Modifier.clickable(role = Role.Button, onClick = onOpen)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val description = stringResource(if (playing) Res.string.records_stop else Res.string.records_play, item.nahuatlText)
            FilledIconButton(
                onClick = onPlay, modifier = Modifier.size(48.dp).semantics { contentDescription = description },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = TepetlColors.surfaceContainerLow,
                    contentColor = TepetlColors.primary),
            ) {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = TepetlColors.primary)
                    playing -> SymbolIcon(Res.drawable.ms_stop_fill, size = 22)
                    else -> SymbolIcon(Res.drawable.ms_play_arrow, size = 22)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.nahuatlText, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val code = item.publicCode?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.no_public_code)
                Text(listOfNotNull(item.spanishText, code).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = TepetlColors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.takeCount > 0) Text(pluralStringResource(Res.plurals.records_takes, item.takeCount, item.takeCount),
                    style = MaterialTheme.typography.bodySmall, color = TepetlColors.onSurfaceVariant)
            }
            Pill(stringResource(status.label), status.fill, status.ink, small = true)
        }
        if (item.state == SubmissionState.SAVED) {
            TextButton(onClick = onSend, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) {
                Text(stringResource(Res.string.send_one))
            }
        }
    }
}

internal val RecordsFilter.label: StringResource get() = when (this) {
    RecordsFilter.SAVED -> Res.string.saved_count_label
    RecordsFilter.ALL -> Res.string.filter_all
    RecordsFilter.PENDING -> Res.string.filter_pending
    RecordsFilter.SENT -> Res.string.filter_sent
    RecordsFilter.WORD -> Res.string.records_filter_word
    RecordsFilter.PHRASE -> Res.string.records_filter_phrase
    RecordsFilter.PROBLEMS -> Res.string.filter_problems
}

private fun emptyMessage(state: RecordsState): StringResource = when {
    !state.hasRecords -> Res.string.records_empty
    state.query.isNotBlank() -> Res.string.records_empty_search
    else -> when (state.filter) {
        RecordsFilter.SAVED -> Res.string.no_saved_to_send
        RecordsFilter.ALL -> Res.string.records_empty
        RecordsFilter.PENDING -> Res.string.records_empty_pending
        RecordsFilter.SENT -> Res.string.records_empty_sent
        RecordsFilter.WORD -> Res.string.records_empty_words
        RecordsFilter.PHRASE -> Res.string.records_empty_phrases
        RecordsFilter.PROBLEMS -> Res.string.records_empty_problems
    }
}
