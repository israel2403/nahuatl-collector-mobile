package mx.edu.orizaba.nahuatlcorpus.collector.feature.records

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.clock
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.kindLabel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.qualityText
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.takeStyleLabel
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import mx.edu.orizaba.nahuatlcorpus.shared.domain.REQUIRED_TAKES
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeNumber
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeStyle
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TranslationState
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun RecordDetailScreen(state: RecordDetailState, onBack: () -> Unit, onIntent: (RecordDetailIntent) -> Unit) {
    Page(stringResource(Res.string.record_detail), onBack, spacing = 16.dp) {
        val record = state.record
        if (record == null) {
            if (state.loading) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            else Text(stringResource(Res.string.record_detail_missing))
            return@Page
        }
        val status = submissionPresentation(record.state, record.problem)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(record.publicCode?.takeIf(String::isNotBlank) ?: stringResource(Res.string.no_public_code),
                Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Pill(stringResource(status.label), status.fill, status.ink, small = true)
        }
        if (record.takes.any { it.analysis?.clipped == true }) {
            Pill(stringResource(Res.string.clipped_badge), TepetlColors.errorContainer, TepetlColors.onErrorContainer, small = true)
        }
        if (record.state == SubmissionState.NEEDS_ATTENTION) Problem(stringResource(status.message))
        if (status.message == Res.string.grant_ended) ExportHint()
        if (state.replacements.isNotEmpty()) {
            Panel(elevation = 1.dp) {
                DetailTitle(Res.drawable.ms_location_on, stringResource(Res.string.select_variant))
                for ((code, label) in state.replacements) {
                    TextButton(onClick = { onIntent(RecordDetailIntent.ReplaceVariant(code)) }) { Text(label) }
                }
            }
        }
        Panel(elevation = 1.dp) {
            DetailTitle(Res.drawable.ms_graphic_eq, stringResource(Res.string.record_detail_takes))
            for (number in 1..REQUIRED_TAKES) {
                if (number > 1) HorizontalDivider(color = TepetlColors.surfaceContainerHigh)
                DetailTake(state, record, number) { onIntent(RecordDetailIntent.Play(number)) }
            }
        }
        LinguisticDetails(state, record)
        if (state.canSend) {
            Action(stringResource(Res.string.record_detail_send), { onIntent(RecordDetailIntent.Send) }, symbol = Res.drawable.nav_sync)
        }
    }
}

@Composable
private fun DetailTake(state: RecordDetailState, record: Submission, number: Int, onPlay: () -> Unit) {
    val playing = state.playing == number
    val description = stringResource(if (playing) Res.string.stop_take else Res.string.play_take, number)
    val analysis = record.takes.firstOrNull { it.number == number }?.analysis
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledIconButton(onClick = onPlay, enabled = state.audio[number] == true, modifier = Modifier.size(48.dp)) {
            SymbolIcon(if (playing) Res.drawable.ms_stop_fill else Res.drawable.ms_play_arrow_fill, description, size = 24)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val style = TakeNumber.of(number).getOrNull()?.let(TakeStyle::forTake)
            Text(stringResource(Res.string.take_label, number), style = MaterialTheme.typography.labelMedium)
            if (style != null) Text(takeStyleLabel(style), style = MaterialTheme.typography.titleSmall)
            if (analysis != null) Text(qualityText(analysis.quality), style = MaterialTheme.typography.bodySmall,
                color = TepetlColors.onSurfaceVariant)
            if (state.audio[number] == false) Text(stringResource(Res.string.record_detail_no_audio),
                style = MaterialTheme.typography.bodySmall, color = TepetlColors.onSurfaceVariant)
        }
        if (analysis != null) Text(clock(analysis.durationMs), style = MaterialTheme.typography.labelMedium)
        if (state.audio[number] == null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
    }
}

@Composable
private fun LinguisticDetails(state: RecordDetailState, record: Submission) {
    val metadata = record.metadata
    val unknown = stringResource(Res.string.record_detail_unspecified)
    Panel(elevation = 1.dp) {
        DetailTitle(Res.drawable.ms_dictionary, stringResource(Res.string.record_detail_linguistic))
        Panel(TepetlColors.surfaceContainerLow, padding = 12.dp, spacing = 8.dp) {
            Text(stringResource(Res.string.transcription), style = MaterialTheme.typography.labelSmall)
            Text(record.nahuatlText, style = MaterialTheme.typography.headlineMedium, color = TepetlColors.primary)
            Text(stringResource(Res.string.spanish), style = MaterialTheme.typography.labelSmall)
            Text(record.spanishText?.takeIf(String::isNotBlank) ?: stringResource(Res.string.record_detail_no_translation),
                style = MaterialTheme.typography.bodyLarge)
        }
        val translation = when (metadata?.translationState) {
            TranslationState.COMPLETE -> stringResource(Res.string.record_detail_complete)
            TranslationState.PARTIAL -> stringResource(Res.string.record_detail_partial)
            TranslationState.PENDING -> stringResource(Res.string.record_detail_pending)
            null -> unknown
        }
        DetailField(stringResource(Res.string.translation), translation)
        DetailField(stringResource(Res.string.kind), record.kind?.let { kindLabel(it) } ?: unknown)
        DetailField(stringResource(Res.string.category),
            metadata?.categoryCode?.takeIf(String::isNotBlank)?.let { state.categories[it] ?: it } ?: unknown)
        DetailField(stringResource(Res.string.variant),
            metadata?.variantCode?.takeIf(String::isNotBlank)?.let { state.variants[it] ?: it } ?: unknown)
        metadata?.notes?.trim()?.takeIf(String::isNotBlank)?.let {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.record_detail_notes), style = MaterialTheme.typography.labelMedium)
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun DetailTitle(symbol: DrawableResource, title: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        SymbolIcon(symbol, size = 20, tint = TepetlColors.primary)
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun DetailField(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = TepetlColors.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium)
    }
}
