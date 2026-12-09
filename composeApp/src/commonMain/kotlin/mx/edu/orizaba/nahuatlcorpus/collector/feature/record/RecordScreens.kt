package mx.edu.orizaba.nahuatlcorpus.collector.feature.record

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogItem
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TranslationState
import mx.edu.orizaba.nahuatlcorpus.shared.domain.REQUIRED_TAKES
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import org.jetbrains.compose.resources.stringResource

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun RecordRoute(viewModel: RecordViewModel, onExit: () -> Unit, back: @Composable (() -> Unit) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val exit by rememberUpdatedState(onExit)
    LaunchedEffect(viewModel, keyboard) {
        viewModel.effects.collect {
            when (it) {
                RecordEffect.HideKeyboard -> keyboard?.hide()
                RecordEffect.Exit -> exit()
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onIntent(RecordIntent.Background) }
    back { viewModel.onIntent(RecordIntent.Back) }
    RecordScreen(state, viewModel::onIntent)
}

@Composable
internal fun RecordScreen(state: RecordState, onIntent: (RecordIntent) -> Unit) {
    val draft = state.draft
    val step = draft?.step
    val metadata = step == FlowStep.EditingMetadata
    val choosing = step == FlowStep.ChoosingKind
    val overview = step == FlowStep.Complete || step is FlowStep.Overview
    val title = when {
        choosing -> null
        overview -> stringResource(Res.string.takes_overview)
        metadata -> stringResource(Res.string.metadata)
        else -> stringResource(Res.string.new_record)
    }
    val footer: (@Composable () -> Unit)? = if (metadata) ({
        Action(stringResource(Res.string.metadata_continue), { onIntent(RecordIntent.ContinueMetadata) },
            enabled = !state.busy, symbol = Res.drawable.ms_mic_fill)
    }) else null
    key(step, state.saved?.contributionId) {
        Page(title, { onIntent(RecordIntent.Back) }, spacing = if (metadata || step is FlowStep.Take &&
            step.phase == TakePhase.REVIEWING) 16.dp else 24.dp, footer = footer) {
            state.problem?.let { Problem(recordError(it)) }
            when {
                state.initialLoading -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                state.saved != null -> SavedScreen(state, onIntent)
                draft == null -> Action(stringResource(Res.string.retry), { onIntent(RecordIntent.RetryDraft) })
                choosing -> KindScreen(state, onIntent)
                metadata -> MetadataScreen(state, onIntent)
                step is FlowStep.Take -> {
                    if (step.phase != TakePhase.RECORDING) {
                        TextButton(
                            onClick = { onIntent(RecordIntent.OpenTakes) },
                            enabled = !state.busy,
                            modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(Res.string.view_takes, draft.confirmedTakes.size, REQUIRED_TAKES))
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(Res.string.take, step.number, REQUIRED_TAKES),
                            style = MaterialTheme.typography.labelSmall, color = TepetlColors.onSurfaceVariant)
                        step.style?.let { Pill(takeStyleLabel(it), small = true) }
                    }
                    when (step.phase) {
                        TakePhase.READY -> ReadyScreen(state, draft, step.style, onIntent)
                        TakePhase.RECORDING -> RecordingScreen(state, draft, step.style, onIntent)
                        TakePhase.REVIEWING -> ReviewScreen(state, draft, step, onIntent)
                    }
                }
                overview -> TakesOverview(state, draft, onIntent)
                step == FlowStep.Saving -> if (state.busy) {
                    CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                } else {
                    Action(stringResource(Res.string.retry), { onIntent(RecordIntent.Save) })
                }
            }
        }
    }
    state.dialog?.let { RecordModal(it, state, onIntent) }
    if (step is FlowStep.Take && step.phase == TakePhase.RECORDING) {
        state.silencePrompt?.let { SilenceDialog(it) { onIntent(RecordIntent.KeepRecording) } }
    }
}

@Composable
private fun KindScreen(state: RecordState, onIntent: (RecordIntent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(Res.string.kind_progress), color = TepetlColors.primary,
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = .55.sp))
            Text(stringResource(Res.string.kind_stage), color = TepetlColors.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall)
        }
        ProgressTrack(1f / 3, Modifier.fillMaxWidth())
    }
    Title(stringResource(Res.string.kind_title), stringResource(Res.string.kind_hint))
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for (kind in ContributionKind.entries) {
            val word = kind == ContributionKind.WORD
            val selected = state.chosenKind == kind
            val shape = MaterialTheme.shapes.extraLarge
            val fill = if (selected) TepetlColors.secondaryContainer.copy(alpha = .5f) else TepetlColors.surfaceContainerLowest
            Row(
                Modifier.fillMaxWidth().shadow(if (selected) 3.dp else 1.dp, shape)
                    .background(fill, shape).selectable(selected, role = Role.RadioButton,
                        onClick = { onIntent(RecordIntent.SelectKind(kind)) }).padding(24.dp),
                verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(Modifier.size(56.dp).background(if (selected) TepetlColors.primary else TepetlColors.surfaceContainer, shape),
                    contentAlignment = Alignment.Center) {
                    SymbolIcon(if (word) Res.drawable.ms_mic_fill else Res.drawable.ms_graphic_eq, size = 28,
                        tint = if (selected) TepetlColors.onPrimary else TepetlColors.onSurfaceVariant)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(kindLabel(kind), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(if (word) Res.string.word_hint else Res.string.phrase_hint),
                        color = TepetlColors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                if (selected) SymbolIcon(Res.drawable.ms_check_circle_fill, size = 28, tint = TepetlColors.primary)
                else Spacer(Modifier.width(28.dp))
            }
        }
    }
    Panel(TepetlColors.surfaceContainerLow) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SymbolIcon(Res.drawable.ms_tips_and_updates, size = 20, tint = TepetlColors.primary)
            Text(stringResource(Res.string.quiet_hint), color = TepetlColors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
    Action(stringResource(Res.string.continue_button), { onIntent(RecordIntent.ContinueKind) },
        symbol = Res.drawable.ms_arrow_forward, leading = false, height = 52.dp)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetadataScreen(state: RecordState, onIntent: (RecordIntent) -> Unit) {
    val draft = state.draft ?: return
    val metadata = draft.metadata
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Pill(stringResource(Res.string.metadata_type, kindLabel(draft.kind)), symbol = Res.drawable.ms_chat_bubble_fill)
        Text(stringResource(Res.string.metadata_progress), style = MaterialTheme.typography.labelSmall, color = TepetlColors.onSurfaceVariant)
    }
    Panel(spacing = 24.dp, elevation = 1.dp) {
        MetadataText(state, MetadataField.NAHUATL, metadata.nahuatlText, onIntent)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldHeading(stringResource(Res.string.translation), stringResource(Res.string.translation_helper))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TranslationState.entries.forEach { option ->
                    val selected = metadata.translationState == option
                    val color = if (selected) TepetlColors.primary else TepetlColors.surfaceContainerLow
                    val ink = if (selected) TepetlColors.onPrimary else TepetlColors.onSurfaceVariant
                    Box(
                        Modifier.heightIn(min = 48.dp).selectable(selected, enabled = !state.busy, role = Role.RadioButton,
                            onClick = { onIntent(RecordIntent.Translation(option)) }), contentAlignment = Alignment.Center,
                    ) {
                        Row(Modifier.background(color, CircleShape).padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (selected) SymbolIcon(Res.drawable.ms_check_circle_fill, size = 16, tint = ink)
                            Text(stringResource(when (option) {
                                TranslationState.COMPLETE -> Res.string.complete
                                TranslationState.PARTIAL -> Res.string.partial
                                TranslationState.PENDING -> Res.string.unknown
                            }), color = ink, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        MetadataText(state, MetadataField.SPANISH, metadata.spanishText, onIntent)
        if (metadata.translationState == TranslationState.PARTIAL) {
            Panel(TepetlColors.tertiaryFixed.copy(alpha = .4f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SymbolIcon(Res.drawable.ms_lightbulb_fill, size = 20, tint = TepetlColors.onTertiaryFixedVariant)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(Res.string.partial_title), color = TepetlColors.onTertiaryFixed,
                            style = MaterialTheme.typography.labelLarge)
                        Text(stringResource(Res.string.partial_hint), color = TepetlColors.onTertiaryFixedVariant,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                MetadataText(state, MetadataField.KNOWN_WORD, metadata.knownWord, onIntent)
                MetadataText(state, MetadataField.WORD_MEANING, metadata.knownWordMeaning, onIntent)
            }
        }
        if (state.catalogLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.catalogFailed) {
            Problem(stringResource(Res.string.catalog_failed))
            OutlinedButton(onClick = { onIntent(RecordIntent.RetryCatalog) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(Res.string.retry))
            }
        }
        CatalogField(state, MetadataField.CATEGORY, state.categories, metadata.categoryCode, onIntent)
        CatalogField(state, MetadataField.VARIANT, state.variants, metadata.variantCode, onIntent)
        MetadataText(state, MetadataField.NOTES, metadata.notes, onIntent)
    }
}

@Composable
private fun FieldHeading(label: String, helper: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = if (helper == null) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge)
        if (helper != null) Text(helper, style = MaterialTheme.typography.bodySmall, color = TepetlColors.onSurfaceVariant)
    }
}

@Composable
private fun MetadataText(state: RecordState, field: MetadataField, value: String, onIntent: (RecordIntent) -> Unit) {
    val error = fieldError(state, field)
    val label = fieldLabel(field)
    val hint = stringResource(when (field) {
        MetadataField.NAHUATL -> Res.string.nahuatl_hint
        MetadataField.SPANISH -> Res.string.spanish_hint
        MetadataField.KNOWN_WORD -> Res.string.known_word_hint
        MetadataField.WORD_MEANING -> Res.string.meaning_hint
        else -> Res.string.notes_hint
    })
    val partial = field == MetadataField.KNOWN_WORD || field == MetadataField.WORD_MEANING
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldHeading(label, fieldHelper(field))
        FormInput(value, { onIntent(RecordIntent.Edit(field, it)) }, hint,
            modifier = Modifier.semantics { contentDescription = label },
            icon = when (field) {
                MetadataField.NAHUATL -> Res.drawable.ms_record_voice_over
                MetadataField.SPANISH -> Res.drawable.ms_translate
                else -> null
            }, enabled = !state.busy, multiline = field == MetadataField.NOTES, invalid = error != null,
            fill = if (partial) TepetlColors.surfaceContainerLowest else TepetlColors.surfaceContainerLow)
        if (error != null) Problem(error)
    }
}

@Composable
private fun CatalogField(
    state: RecordState, field: MetadataField, items: List<CatalogItem>, value: String?, onIntent: (RecordIntent) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val category = field == MetadataField.CATEGORY
    val label = fieldLabel(field)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldHeading(label, fieldHelper(field))
        Box {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).background(TepetlColors.surfaceContainerLow, MaterialTheme.shapes.extraLarge)
                .clickable(enabled = items.isNotEmpty() && !state.busy, role = Role.Button) { expanded = true }
                .semantics { contentDescription = label }.padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SymbolIcon(if (category) Res.drawable.ms_category else Res.drawable.ms_location_on, size = 20, tint = TepetlColors.outline)
                Text(items.firstOrNull { it.code == value }?.label
                    ?: stringResource(if (category) Res.string.select_category else Res.string.select_variant),
                    modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                SymbolIcon(Res.drawable.ms_expand_more, size = 20, tint = TepetlColors.outline)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (item in items) DropdownMenuItem(
                    text = { Text(item.label) },
                    onClick = { expanded = false; onIntent(RecordIntent.Edit(field, item.code)) },
                )
            }
        }
        fieldError(state, field)?.let { Problem(it) }
    }
}

@Composable
private fun fieldHelper(field: MetadataField): String? {
    val resource = when (field) {
        MetadataField.NAHUATL -> Res.string.nahuatl_helper
        MetadataField.SPANISH -> Res.string.spanish_helper
        MetadataField.CATEGORY -> Res.string.category_helper
        MetadataField.VARIANT -> Res.string.variant_helper
        MetadataField.NOTES -> Res.string.notes_helper
        else -> null
    }
    return if (resource == null) null else stringResource(resource)
}

@Composable
private fun fieldError(state: RecordState, field: MetadataField): String? {
    val pointer = when (field) {
        MetadataField.NAHUATL -> "nahuatlText"
        MetadataField.SPANISH -> "spanishText"
        MetadataField.KNOWN_WORD -> "knownWord"
        MetadataField.WORD_MEANING -> "knownWordMeaning"
        MetadataField.CATEGORY -> "categoryCode"
        MetadataField.VARIANT -> "variantCode"
        MetadataField.NOTES -> "notes"
    }
    val violation = (state.flowError as? FlowError.InvalidMetadata)?.violations
        ?.firstOrNull { it.pointer.substringAfterLast('/') == pointer } ?: return null
    return stringResource(if (violation.code == ErrorCode.REQUIRED_FIELD) Res.string.required else Res.string.field_invalid)
}

@Composable
private fun fieldLabel(field: MetadataField) = stringResource(when (field) {
    MetadataField.NAHUATL -> Res.string.nahuatl
    MetadataField.SPANISH -> Res.string.spanish
    MetadataField.KNOWN_WORD -> Res.string.known_word
    MetadataField.WORD_MEANING -> Res.string.meaning
    MetadataField.CATEGORY -> Res.string.category_long
    MetadataField.VARIANT -> Res.string.variant
    MetadataField.NOTES -> Res.string.notes
})

@Composable
internal fun kindLabel(kind: ContributionKind?) =
    stringResource(if (kind == ContributionKind.PHRASE) Res.string.phrase else Res.string.word)

@Composable
private fun recordError(problem: RecordProblem) = stringResource(when (problem) {
    RecordProblem.STORAGE -> Res.string.storage_error
    RecordProblem.PERMISSION -> Res.string.permission_error
    RecordProblem.RECORDING -> Res.string.record_error
    RecordProblem.ANALYSIS -> Res.string.analysis_error
    RecordProblem.PLAYBACK -> Res.string.play_error
    RecordProblem.NO_SPEECH -> Res.string.silence_discarded
})
