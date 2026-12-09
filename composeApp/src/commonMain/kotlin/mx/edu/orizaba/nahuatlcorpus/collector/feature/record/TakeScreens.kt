package mx.edu.orizaba.nahuatlcorpus.collector.feature.record

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import org.jetbrains.compose.resources.stringResource

private const val LIMIT_MS = 30_000L

@Composable
internal fun ReadyScreen(state: RecordState, draft: RecordingDraft, onIntent: (RecordIntent) -> Unit) {
    Term(state, draft)
    Panel {
        Text(stringResource(Res.string.transcription), style = MaterialTheme.typography.labelLarge)
        Text(draft.metadata.nahuatlText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (draft.metadata.spanishText.isNotBlank()) Text(draft.metadata.spanishText)
    }
    Panel(TepetlColors.surfaceContainerLow) {
        Box(Modifier.align(Alignment.CenterHorizontally)) { Pill(stringResource(Res.string.ready)) }
        Wave(emptyList(), active = false)
        Timer(0, LIMIT_MS, Modifier.align(Alignment.CenterHorizontally))
    }
    BigAudioButton(stringResource(Res.string.start), Symbol.MIC, ready = true, enabled = !state.busy) {
        onIntent(RecordIntent.Start)
    }
}

@Composable
internal fun RecordingScreen(state: RecordState, draft: RecordingDraft, onIntent: (RecordIntent) -> Unit) {
    Term(state, draft)
    Title(draft.metadata.nahuatlText,
        stringResource(if (state.elapsedMs < 500) Res.string.room_tone else Res.string.speak))
    Panel {
        Box(Modifier.align(Alignment.CenterHorizontally)) {
            Pill(stringResource(Res.string.recording), TepetlColors.errorContainer, TepetlColors.onErrorContainer)
        }
        Wave(state.levels, active = true,
            modifier = Modifier.background(TepetlColors.surfaceContainerLow, MaterialTheme.shapes.medium))
        Timer(state.elapsedMs, LIMIT_MS, Modifier.align(Alignment.CenterHorizontally))
        val announced = state.elapsedMs / 10_000L * 10_000L
        if (announced > 0) {
            val description = stringResource(Res.string.timer, clock(announced), clock(LIMIT_MS))
            Spacer(Modifier.size(1.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = description
            })
        }
        LinearProgressIndicator(
            progress = { (state.elapsedMs.toFloat() / LIMIT_MS).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    BigAudioButton(stringResource(Res.string.stop), Symbol.STOP, ready = false, enabled = !state.busy) {
        onIntent(RecordIntent.Stop)
    }
    Panel(TepetlColors.surfaceContainer) {
        Text(stringResource(Res.string.local_capture), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(Res.string.offline), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun ReviewScreen(state: RecordState, draft: RecordingDraft, step: FlowStep.Take, onIntent: (RecordIntent) -> Unit) {
    val analysis = draft.takes[step.number]?.analysis
    val quality = analysis?.quality
    val playable = analysis != null && !state.busy
    Panel(if (quality?.canConfirm == true) TepetlColors.secondaryContainer else TepetlColors.errorContainer) {
        Text(stringResource(Res.string.finished), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (quality != null) Text(stringResource(Res.string.quality, qualityText(quality)))
    }
    Panel {
        Text(stringResource(Res.string.listen), style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalIconButton(
                onClick = { onIntent(RecordIntent.PlayPause) }, enabled = playable,
                modifier = Modifier.size(48.dp),
            ) {
                val playing = state.positionMs != null
                SymbolIcon(if (playing) Symbol.STOP else Symbol.PLAY,
                    stringResource(if (playing) Res.string.pause else Res.string.play))
            }
            Column(Modifier.weight(1f)) {
                Wave(state.levels, active = state.positionMs != null)
                Timer(state.positionMs ?: 0, analysis?.durationMs ?: 0)
            }
        }
    }
    Panel(TepetlColors.surfaceContainer) {
        Text(stringResource(Res.string.registered_term), style = MaterialTheme.typography.labelLarge)
        Text(draft.metadata.nahuatlText, style = MaterialTheme.typography.headlineSmall)
        if (draft.metadata.spanishText.isNotBlank()) Text(draft.metadata.spanishText)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SummaryValue(stringResource(Res.string.kind), kindLabel(draft.kind), Modifier.weight(1f))
            SummaryValue(stringResource(Res.string.category), categoryLabel(state, draft), Modifier.weight(1f))
            val variant = state.variants.firstOrNull { it.code == draft.metadata.variantCode }?.label
            if (variant != null) SummaryValue(stringResource(Res.string.variant), variant, Modifier.weight(1f))
        }
    }
    val duplicate = state.flowError as? FlowError.DuplicateTake
    if (duplicate != null) Problem(stringResource(Res.string.duplicate, duplicate.sameAs))
    Text(stringResource(Res.string.check_audio), style = MaterialTheme.typography.titleMedium)
    Action(stringResource(Res.string.confirm), { onIntent(RecordIntent.ConfirmTake) },
        enabled = playable && quality?.canConfirm == true, symbol = Symbol.CHECK)
    Button(
        onClick = { onIntent(RecordIntent.RequestDeleteTake) }, enabled = !state.busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = MaterialTheme.shapes.large,
        colors = ButtonDefaults.buttonColors(containerColor = TepetlColors.errorContainer, contentColor = TepetlColors.onErrorContainer),
    ) {
        SymbolIcon(Symbol.DELETE)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(Res.string.delete_retry))
    }
    TextButton(onClick = { onIntent(RecordIntent.Back) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(Res.string.cancel))
    }
}

@Composable
internal fun SavedScreen(state: RecordState, onIntent: (RecordIntent) -> Unit) {
    val saved = state.saved ?: return
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(88.dp).background(TepetlColors.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            SymbolIcon(Symbol.CHECK, size = 44, tint = TepetlColors.primary)
        }
        Text(stringResource(Res.string.saved), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(stringResource(Res.string.saved_hint), textAlign = TextAlign.Center)
    }
    Panel {
        val status = stringResource(when (state.submission) {
            SubmissionState.QUEUED -> Res.string.queued
            SubmissionState.UPLOADING -> Res.string.uploading
            SubmissionState.SUBMITTED -> Res.string.submitted
            SubmissionState.NEEDS_ATTENTION -> Res.string.upload_failed
        })
        SummaryValue(stringResource(Res.string.identifier), saved.contributionId, Modifier.fillMaxWidth())
        Pill(status)
        HorizontalDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SummaryValue(stringResource(Res.string.kind), kindLabel(saved.kind), Modifier.weight(1f))
            SummaryValue(stringResource(Res.string.category), categoryLabel(state, saved), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SummaryValue(stringResource(Res.string.duration), clock(saved.confirmedTakes.sumOf { it.analysis?.durationMs ?: 0L }),
                Modifier.weight(1f))
            SummaryValue(stringResource(Res.string.sync), status, Modifier.weight(1f))
        }
        HorizontalDivider()
        Text(stringResource(Res.string.takes), style = MaterialTheme.typography.titleSmall)
        for (take in saved.confirmedTakes) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(Res.string.take_label, take.number))
            Text(clock(take.analysis?.durationMs ?: 0L))
        }
    }
    Action(stringResource(Res.string.another), { onIntent(RecordIntent.Another) }, symbol = Symbol.NEXT)
}

@Composable
private fun SummaryValue(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
internal fun RecordModal(dialog: RecordDialog, state: RecordState, onIntent: (RecordIntent) -> Unit) {
    val title: String
    val text: String
    val accept: String
    val cancel: String
    val acceptIntent: RecordIntent
    val cancelIntent: RecordIntent
    var destructive = true
    when (dialog) {
        RecordDialog.RESUME -> {
            title = stringResource(Res.string.resume_title)
            text = stringResource(Res.string.resume_hint, state.draft?.confirmedTakes?.size ?: 0)
            accept = stringResource(Res.string.continue_button)
            cancel = stringResource(Res.string.discard)
            acceptIntent = RecordIntent.ContinueDraft
            cancelIntent = RecordIntent.RequestDiscardDraft
            destructive = false
        }
        RecordDialog.DISCARD_DRAFT -> {
            title = stringResource(Res.string.discard_title)
            text = stringResource(Res.string.discard_hint)
            accept = stringResource(Res.string.discard)
            cancel = stringResource(Res.string.cancel)
            acceptIntent = RecordIntent.DiscardDraft
            cancelIntent = RecordIntent.DismissDialog
        }
        RecordDialog.DELETE_TAKE -> {
            title = stringResource(Res.string.delete_title)
            text = stringResource(Res.string.delete_hint)
            accept = stringResource(Res.string.delete)
            cancel = stringResource(Res.string.keep)
            acceptIntent = RecordIntent.DeleteTake
            cancelIntent = RecordIntent.DismissDialog
        }
        RecordDialog.SIGN_OUT -> {
            title = stringResource(Res.string.sign_out)
            text = stringResource(if (state.hasPendingSubmissions) Res.string.pending_logout else Res.string.sign_out_hint)
            accept = stringResource(Res.string.sign_out)
            cancel = stringResource(Res.string.cancel)
            acceptIntent = RecordIntent.SignOut
            cancelIntent = RecordIntent.DismissDialog
        }
    }
    Dialog(onDismissRequest = { onIntent(RecordIntent.DismissDialog) }) {
        Panel {
            val ink = if (destructive) TepetlColors.onErrorContainer else TepetlColors.primary
            val badge = if (destructive) TepetlColors.errorContainer else TepetlColors.secondaryContainer
            Box(Modifier.align(Alignment.CenterHorizontally).size(56.dp).background(badge, CircleShape),
                contentAlignment = Alignment.Center) {
                SymbolIcon(if (destructive) Symbol.DELETE else Symbol.INFO, tint = ink)
            }
            Text(title, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
            Text(text, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton(
                onClick = { onIntent(cancelIntent) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium,
            ) { Text(cancel) }
            FilledTonalButton(
                onClick = { onIntent(acceptIntent) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = badge, contentColor = ink),
            ) { Text(accept) }
        }
    }
}

@Composable
private fun BigAudioButton(label: String, symbol: Symbol, ready: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val color = if (ready) TepetlColors.primaryContainer else TepetlColors.error
    val halo = if (ready) TepetlColors.secondaryContainer else TepetlColors.errorContainer
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(104.dp).background(halo, CircleShape), contentAlignment = Alignment.Center) {
            FilledIconButton(
                onClick = onClick, enabled = enabled, modifier = Modifier.size(82.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = color,
                    contentColor = if (ready) TepetlColors.onPrimary else TepetlColors.onError),
            ) { SymbolIcon(symbol, label, 36) }
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Timer(elapsed: Long, duration: Long, modifier: Modifier = Modifier) {
    Text(stringResource(Res.string.timer, clock(elapsed), clock(duration)), modifier,
        style = MaterialTheme.typography.titleMedium)
}

private fun clock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${(seconds / 60).toString().padStart(2, '0')}:${(seconds % 60).toString().padStart(2, '0')}"
}

@Composable
private fun Term(state: RecordState, draft: RecordingDraft) {
    Pill(stringResource(Res.string.term_chip, kindLabel(draft.kind), categoryLabel(state, draft)))
}

@Composable
private fun categoryLabel(state: RecordState, draft: RecordingDraft): String =
    state.categories.firstOrNull { it.code == draft.metadata.categoryCode }?.label ?: kindLabel(draft.kind)

@Composable
private fun qualityText(quality: RecordingQuality) = stringResource(when (quality) {
    RecordingQuality.OPTIMAL -> Res.string.clear
    RecordingQuality.ACCEPTABLE -> Res.string.acceptable
    RecordingQuality.LOW_VOLUME -> Res.string.low_volume
    RecordingQuality.CLIPPED -> Res.string.clipped
    RecordingQuality.NOISY -> Res.string.noisy
    RecordingQuality.TOO_SHORT -> Res.string.short_audio
    RecordingQuality.SILENT -> Res.string.silent
})
