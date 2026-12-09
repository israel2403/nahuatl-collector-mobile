package mx.edu.orizaba.nahuatlcorpus.collector.feature.record

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import mx.edu.orizaba.nahuatlcorpus.shared.domain.REQUIRED_TAKES
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeStyle
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.TakeVariation
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val LIMIT_MS = 30_000L

@Composable
internal fun ReadyScreen(state: RecordState, draft: RecordingDraft, style: TakeStyle?, onIntent: (RecordIntent) -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Term(state, draft)
        Panel(padding = 24.dp, spacing = 4.dp, elevation = 1.dp) {
            Text(stringResource(Res.string.transcription).uppercase(), Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.labelSmall, color = TepetlColors.onSurfaceVariant, textAlign = TextAlign.Center)
            Text(draft.metadata.nahuatlText, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center)
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)) {
                Pill(stringResource(Res.string.ready), TepetlColors.primaryFixed, TepetlColors.onPrimaryFixed,
                    dot = TepetlColors.primary)
            }
        }
    }
    if (style != null) TakeInstruction(takeStyleInstruction(style))
    Panel(TepetlColors.surfaceContainerLow, padding = 24.dp) {
        Wave(emptyList(), Modifier.padding(vertical = 8.dp))
        Row(Modifier.align(Alignment.CenterHorizontally), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(clock(0), style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"))
            Text(stringResource(Res.string.remaining_time, clock(LIMIT_MS)),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), color = TepetlColors.onSurfaceVariant)
        }
    }
    BigAudioButton(stringResource(Res.string.start), ready = true, enabled = !state.busy) { onIntent(RecordIntent.Start) }
}

@Composable
internal fun RecordingScreen(state: RecordState, draft: RecordingDraft, style: TakeStyle?, onIntent: (RecordIntent) -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Term(state, draft)
        Text(draft.metadata.nahuatlText, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        if (state.elapsedMs < 500) TakeInstruction(stringResource(Res.string.room_tone))
        else if (style != null) TakeInstruction(takeStyleInstruction(style))
    }
    Panel(padding = 24.dp, spacing = 24.dp, elevation = 1.dp) {
        Box(Modifier.align(Alignment.CenterHorizontally)) {
            Pill(stringResource(Res.string.recording), TepetlColors.errorContainer, TepetlColors.onErrorContainer,
                dot = TepetlColors.error)
        }
        Wave(state.levels, Modifier.background(TepetlColors.surfaceContainerLow, MaterialTheme.shapes.extraLarge)
            .padding(horizontal = 16.dp), height = 112.dp, live = true)
        Column(Modifier.align(Alignment.CenterHorizontally), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.timer, clock(state.elapsedMs), clock(LIMIT_MS)),
                style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"))
            val announced = state.elapsedMs / 10_000L * 10_000L
            if (announced > 0) {
                val description = stringResource(Res.string.timer, clock(announced), clock(LIMIT_MS))
                Spacer(Modifier.size(1.dp).semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = description
                })
            }
            ProgressTrack(state.elapsedMs.toFloat() / LIMIT_MS, Modifier.width(192.dp), height = 6.dp,
                track = TepetlColors.surfaceContainerHigh)
        }
    }
    BigAudioButton(stringResource(Res.string.stop), ready = false, enabled = !state.busy) { onIntent(RecordIntent.Stop) }
    Panel(TepetlColors.surfaceContainerLow) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(36.dp).background(TepetlColors.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                SymbolIcon(Res.drawable.ms_mic, size = 20, tint = TepetlColors.onSecondaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.local_capture), style = MaterialTheme.typography.labelMedium)
                Text(stringResource(Res.string.offline), style = MaterialTheme.typography.bodySmall, color = TepetlColors.onSurfaceVariant)
            }
            SymbolIcon(Res.drawable.ms_check_circle_fill, size = 20, tint = TepetlColors.primary)
        }
    }
}

@Composable
internal fun ReviewScreen(state: RecordState, draft: RecordingDraft, step: FlowStep.Take, onIntent: (RecordIntent) -> Unit) {
    val analysis = draft.takes[step.number]?.analysis
    val quality = analysis?.quality
    val playable = analysis != null && !state.busy
    val finished = quality?.canConfirm == true
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Pill(stringResource(Res.string.finished),
                if (finished) TepetlColors.secondaryContainer else TepetlColors.errorContainer,
                if (finished) TepetlColors.onSecondaryContainer else TepetlColors.onErrorContainer,
                symbol = Res.drawable.ms_check_circle_fill)
        }
        if (quality != null) Text(
            if (quality == RecordingQuality.OPTIMAL) stringResource(Res.string.optimal_quality)
            else stringResource(Res.string.quality, qualityText(quality)),
            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = TepetlColors.onSurfaceVariant, textAlign = TextAlign.End)
    }
    Panel(elevation = 1.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val playing = state.playingTake == step.number
            val label = stringResource(if (playing) Res.string.pause else Res.string.play)
            FilledIconButton(
                onClick = { onIntent(RecordIntent.PlayPause(step.number)) }, enabled = playable,
                modifier = Modifier.size(64.dp), colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = TepetlColors.primary, contentColor = TepetlColors.onPrimary),
            ) {
                if (playing) StopMark(label, size = 20, color = LocalContentColor.current)
                else SymbolIcon(Res.drawable.ms_play_arrow_fill, label, size = 34)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val duration = analysis?.durationMs ?: 0
                val position = state.positionMs ?: 0
                Wave(state.levels, height = 48.dp, playbackProgress = if (duration == 0L) 0f else position.toFloat() / duration)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(clock(position), style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = TepetlColors.primary)
                    Text(clock(duration), style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = TepetlColors.onSurfaceVariant)
                }
            }
        }
    }
    Panel(TepetlColors.surfaceContainerLow) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(64.dp).background(TepetlColors.surfaceContainerLowest, MaterialTheme.shapes.extraLarge),
                contentAlignment = Alignment.Center) {
                SymbolIcon(Res.drawable.ms_eco_fill, size = 32, tint = TepetlColors.primary)
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.registered_term).uppercase(), style = MaterialTheme.typography.labelSmall,
                    color = TepetlColors.onSurfaceVariant)
                Text(draft.metadata.nahuatlText, style = MaterialTheme.typography.headlineMedium, color = TepetlColors.primary)
                if (draft.metadata.spanishText.isNotBlank()) Text(stringResource(Res.string.spanish_value, draft.metadata.spanishText),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SummaryValue(stringResource(Res.string.kind), kindLabel(draft.kind), Modifier.weight(1f),
                    TepetlColors.surfaceContainerLowest, Res.drawable.ms_dictionary)
                SummaryValue(stringResource(Res.string.category), categoryLabel(state, draft), Modifier.weight(1f),
                    TepetlColors.surfaceContainerLowest, Res.drawable.ms_eco)
            }
            val variant = state.variants.firstOrNull { it.code == draft.metadata.variantCode }?.label
            if (variant != null) SummaryValue(stringResource(Res.string.variant_short), variant, Modifier.fillMaxWidth(),
                TepetlColors.surfaceContainerLowest, Res.drawable.ms_location_on, trailing = Res.drawable.ms_verified)
        }
    }
    val duplicate = state.flowError as? FlowError.DuplicateTake
    if (duplicate != null) Problem(stringResource(Res.string.duplicate, duplicate.sameAs))
    Text(stringResource(Res.string.check_audio), Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    TakeWarning(step.style, draft.takeVariation(step.number))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Action(stringResource(Res.string.confirm), { onIntent(RecordIntent.ConfirmTake) },
            enabled = playable && finished, symbol = Res.drawable.ms_check)
        Action(stringResource(Res.string.delete_retry), { onIntent(RecordIntent.RequestDeleteTake(step.number)) }, enabled = !state.busy,
            symbol = Res.drawable.ms_mic, color = TepetlColors.errorContainer, ink = TepetlColors.onErrorContainer)
        TextButton(onClick = { onIntent(RecordIntent.Back) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(Res.string.cancel), style = MaterialTheme.typography.labelMedium, color = TepetlColors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SavedScreen(state: RecordState, onIntent: (RecordIntent) -> Unit) {
    val saved = state.saved ?: return
    val status = when (state.submission) {
        SubmissionState.QUEUED -> SavedStatus(
            Res.string.saved, Res.string.saved_hint, Res.string.queued, Res.drawable.ms_save,
            TepetlColors.tertiaryFixed, TepetlColors.onTertiaryFixedVariant,
        )
        SubmissionState.UPLOADING -> SavedStatus(
            Res.string.sending_title, Res.string.sending_hint, Res.string.uploading, Res.drawable.ms_schedule,
            TepetlColors.surfaceContainer, TepetlColors.primary,
        )
        SubmissionState.SUBMITTED -> SavedStatus(
            Res.string.sent_title, Res.string.sent_hint, Res.string.submitted, Res.drawable.ms_check_circle_fill,
            TepetlColors.secondaryContainer, TepetlColors.primary,
        )
        SubmissionState.NEEDS_ATTENTION -> SavedStatus(
            Res.string.send_failed_title,
            if (state.submissionProblem == ErrorCode.DUPLICATE_EXPRESSION.name) Res.string.send_duplicate else Res.string.send_rejected,
            Res.string.upload_failed, Res.drawable.ms_tips_and_updates,
            TepetlColors.errorContainer, TepetlColors.onErrorContainer,
        )
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp).background(status.fill.copy(alpha = .6f), CircleShape),
            contentAlignment = Alignment.Center) {
            Spacer(Modifier.size(80.dp).background(status.fill, CircleShape))
            Box(Modifier.size(56.dp).shadow(3.dp, CircleShape).background(status.ink, CircleShape),
                contentAlignment = Alignment.Center) {
                SymbolIcon(status.icon, size = 34, tint = TepetlColors.onPrimary)
            }
            Spacer(Modifier.align(Alignment.TopEnd).size(12.dp).background(status.fill, CircleShape))
            Spacer(Modifier.align(Alignment.BottomStart).size(8.dp).background(status.ink, CircleShape))
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(status.title), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(status.message), style = MaterialTheme.typography.bodyMedium,
            color = TepetlColors.onSurfaceVariant, textAlign = TextAlign.Center)
    }
    Panel(elevation = 1.dp) {
        val label = stringResource(status.label)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(36.dp).background(TepetlColors.surfaceContainerLow, MaterialTheme.shapes.small),
                contentAlignment = Alignment.Center) {
                SymbolIcon(Res.drawable.ms_graphic_eq, size = 20, tint = TepetlColors.primary)
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.identifier).uppercase(), style = MaterialTheme.typography.labelSmall,
                    color = TepetlColors.onSurfaceVariant)
                Text(state.publicCode?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.identifier_pending),
                    style = MaterialTheme.typography.titleMedium)
            }
            Pill(label, status.fill, status.ink, symbol = status.icon, small = true)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SummaryValue(stringResource(Res.string.kind), kindLabel(saved.kind), Modifier.weight(1f))
                SummaryValue(stringResource(Res.string.category), categoryLabel(state, saved), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SummaryValue(stringResource(Res.string.duration), clock(saved.confirmedTakes.sumOf { it.analysis?.durationMs ?: 0L }),
                    Modifier.weight(1f))
                SummaryValue(stringResource(Res.string.sync), label, Modifier.weight(1f))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.takes), style = MaterialTheme.typography.labelLarge)
            for (take in saved.confirmedTakes) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(Res.string.take_label, take.number), style = MaterialTheme.typography.bodyMedium)
                Text(clock(take.analysis?.durationMs ?: 0L), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    Action(stringResource(Res.string.another), { onIntent(RecordIntent.Another) }, symbol = Res.drawable.ms_mic)
}

private data class SavedStatus(
    val title: StringResource,
    val message: StringResource,
    val label: StringResource,
    val icon: DrawableResource,
    val fill: Color,
    val ink: Color,
)

@Composable
internal fun SilenceDialog(prompt: SilencePrompt, onKeepRecording: () -> Unit) {
    val noSpeech = prompt.kind == SilenceKind.NO_SPEECH
    AlertDialog(
        onDismissRequest = onKeepRecording,
        title = { Text(stringResource(if (noSpeech) Res.string.no_voice_title else Res.string.finished_speaking_title)) },
        text = {
            Text(
                stringResource(if (noSpeech) Res.string.no_voice_countdown else Res.string.finished_speaking_countdown,
                    prompt.seconds),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        },
        confirmButton = {
            TextButton(onClick = onKeepRecording, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(Res.string.keep_recording))
            }
        },
    )
}

@Composable
private fun SummaryValue(
    label: String,
    value: String,
    modifier: Modifier,
    background: Color = TepetlColors.surfaceContainerLow,
    symbol: DrawableResource? = null,
    trailing: DrawableResource? = null,
) {
    Row(modifier.background(background, MaterialTheme.shapes.small).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TepetlColors.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (symbol != null) SymbolIcon(symbol, size = 16, tint = TepetlColors.primary)
                Text(value, style = if (symbol == null) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium)
            }
        }
        if (trailing != null) SymbolIcon(trailing, size = 20, tint = TepetlColors.onSurfaceVariant)
    }
}

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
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
            val name = state.draft?.metadata?.nahuatlText?.trim().orEmpty()
            val confirmed = state.draft?.confirmedTakes?.size ?: 0
            text = if (name.isEmpty()) stringResource(Res.string.resume_hint_unnamed, confirmed, REQUIRED_TAKES)
                else stringResource(Res.string.resume_hint_named, name, confirmed, REQUIRED_TAKES)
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
            val number = state.deletingTake ?: return
            title = stringResource(Res.string.delete_number_title, number)
            text = stringResource(Res.string.delete_number_hint)
            accept = stringResource(Res.string.delete_take_accept)
            cancel = stringResource(Res.string.cancel)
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
    Dialog(onDismissRequest = { onIntent(RecordIntent.DismissDialog) },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
            Panel(modifier = Modifier.widthIn(max = 384.dp).verticalScroll(rememberScrollState()), padding = 24.dp, elevation = 8.dp) {
                val ink = if (destructive) TepetlColors.onErrorContainer else TepetlColors.onPrimary
                val badge = if (destructive) TepetlColors.errorContainer else TepetlColors.secondaryContainer
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(48.dp).background(badge, CircleShape), contentAlignment = Alignment.Center) {
                        SymbolIcon(if (destructive) Res.drawable.ms_delete else Res.drawable.ms_replay,
                            tint = if (destructive) ink else TepetlColors.primary)
                    }
                    Text(title, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall)
                    Text(text, Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium, color = TepetlColors.onSurfaceVariant)
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action(accept, { onIntent(acceptIntent) }, color = if (destructive) badge else TepetlColors.primary, ink = ink)
                    Action(cancel, { onIntent(cancelIntent) }, color = TepetlColors.surfaceContainer, ink = TepetlColors.onSurface)
                }
            }
        }
    }
}

@Composable
private fun BigAudioButton(label: String, ready: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val color = if (ready) TepetlColors.primary else TepetlColors.error
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(if (ready) 112.dp else 80.dp)
            .then(if (ready) Modifier.background(TepetlColors.primary.copy(alpha = .1f), CircleShape) else Modifier),
            contentAlignment = Alignment.Center) {
            FilledIconButton(
                onClick = onClick, enabled = enabled, modifier = Modifier.size(if (ready) 96.dp else 80.dp)
                    .shadow(4.dp, CircleShape),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = color,
                    contentColor = if (ready) TepetlColors.onPrimary else TepetlColors.onError),
            ) {
                if (ready) SymbolIcon(Res.drawable.ms_mic_fill, label, 40)
                else StopMark(label, size = 28, color = LocalContentColor.current)
            }
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun StopMark(label: String, size: Int, color: Color) {
    Box(Modifier.size(size.dp).background(color, MaterialTheme.shapes.small).semantics { contentDescription = label })
}

internal fun clock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${(seconds / 60).toString().padStart(2, '0')}:${(seconds % 60).toString().padStart(2, '0')}"
}

@Composable
private fun Term(state: RecordState, draft: RecordingDraft) {
    val kind = kindLabel(draft.kind)
    val category = state.categories.firstOrNull { it.code == draft.metadata.categoryCode }?.label
    Pill(if (category == null) kind else stringResource(Res.string.term_chip, kind, category), symbol = Res.drawable.ms_eco_fill)
}

@Composable
private fun categoryLabel(state: RecordState, draft: RecordingDraft): String =
    state.categories.firstOrNull { it.code == draft.metadata.categoryCode }?.label ?: kindLabel(draft.kind)

@Composable
internal fun qualityText(quality: RecordingQuality) = stringResource(when (quality) {
    RecordingQuality.OPTIMAL -> Res.string.clear
    RecordingQuality.ACCEPTABLE -> Res.string.acceptable
    RecordingQuality.LOW_VOLUME -> Res.string.low_volume
    RecordingQuality.CLIPPED -> Res.string.clipped
    RecordingQuality.NOISY -> Res.string.noisy
    RecordingQuality.TOO_SHORT -> Res.string.short_audio
    RecordingQuality.SILENT -> Res.string.silent
})

@Composable
internal fun takeStyleLabel(style: TakeStyle): String = stringResource(when (style) {
    TakeStyle.NORMAL -> Res.string.take_normal
    TakeStyle.SLOWER -> Res.string.take_slower
    TakeStyle.EXPRESSIVE -> Res.string.take_expressive
})

@Composable
private fun takeStyleInstruction(style: TakeStyle): String = stringResource(when (style) {
    TakeStyle.NORMAL -> Res.string.take_normal_instruction
    TakeStyle.SLOWER -> Res.string.take_slower_instruction
    TakeStyle.EXPRESSIVE -> Res.string.take_expressive_instruction
})

@Composable
private fun TakeInstruction(text: String) {
    Text(text, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium,
        color = TepetlColors.onSurfaceVariant, textAlign = TextAlign.Center)
}

@Composable
internal fun TakeWarning(style: TakeStyle?, variation: TakeVariation) {
    if (variation != TakeVariation.TOO_SIMILAR) return
    val warning = when (style) {
        TakeStyle.SLOWER -> Res.string.take_slower_warning
        TakeStyle.EXPRESSIVE -> Res.string.take_expressive_warning
        else -> return
    }
    Panel(TepetlColors.tertiaryFixed) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SymbolIcon(Res.drawable.ms_tips_and_updates, size = 20, tint = TepetlColors.onTertiaryFixedVariant)
            Text(stringResource(warning), color = TepetlColors.onTertiaryFixedVariant,
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}
