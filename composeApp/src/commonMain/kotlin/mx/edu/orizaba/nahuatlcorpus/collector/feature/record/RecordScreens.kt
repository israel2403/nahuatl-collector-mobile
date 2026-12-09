package mx.edu.orizaba.nahuatlcorpus.collector.feature.record

import androidx.compose.foundation.layout.*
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
internal fun RecordRoute(viewModel: RecordViewModel, back: @Composable (() -> Unit) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(viewModel, keyboard) { viewModel.effects.collect { keyboard?.hide() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onIntent(RecordIntent.Background) }
    back { viewModel.onIntent(RecordIntent.Back) }
    RecordScreen(state, viewModel::onIntent)
}

@Composable
internal fun RecordScreen(state: RecordState, onIntent: (RecordIntent) -> Unit) {
    val draft = state.draft
    val step = draft?.step
    val title = when {
        state.saved != null -> stringResource(Res.string.new_record)
        step == FlowStep.EditingMetadata -> stringResource(Res.string.metadata)
        else -> stringResource(Res.string.new_record)
    }
    Page(title, { onIntent(RecordIntent.Back) }) {
        state.problem?.let { Problem(recordError(it)) }
        when {
            state.initialLoading -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            state.saved != null -> SavedScreen(state, onIntent)
            draft == null -> Action(stringResource(Res.string.retry), { onIntent(RecordIntent.RetryDraft) })
            step == FlowStep.ChoosingKind -> KindScreen(state, onIntent)
            step == FlowStep.EditingMetadata -> MetadataScreen(state, onIntent)
            step is FlowStep.Take -> {
                Text(stringResource(Res.string.take, step.number, REQUIRED_TAKES), style = MaterialTheme.typography.labelLarge)
                when (step.phase) {
                    TakePhase.READY -> ReadyScreen(state, draft, onIntent)
                    TakePhase.RECORDING -> RecordingScreen(state, draft, onIntent)
                    TakePhase.REVIEWING -> ReviewScreen(state, draft, step, onIntent)
                }
            }
            step == FlowStep.Complete -> Action(stringResource(Res.string.save), { onIntent(RecordIntent.Save) })
        }
    }
    state.dialog?.let { RecordModal(it, state, onIntent) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KindScreen(state: RecordState, onIntent: (RecordIntent) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(Res.string.kind_progress), style = MaterialTheme.typography.labelLarge)
        Text(stringResource(Res.string.kind_stage), style = MaterialTheme.typography.labelLarge)
    }
    LinearProgressIndicator(progress = { 1f / 3 }, modifier = Modifier.fillMaxWidth())
    Title(stringResource(Res.string.kind_title), stringResource(Res.string.kind_hint))
    for (kind in ContributionKind.entries) {
        val word = kind == ContributionKind.WORD
        val selected = state.chosenKind == kind
        Surface(
            selected = selected, onClick = { onIntent(RecordIntent.SelectKind(kind)) },
            shape = MaterialTheme.shapes.extraLarge,
            color = if (selected) TepetlColors.secondaryContainer else TepetlColors.surfaceContainerLowest,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.heightIn(min = 100.dp).padding(20.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SymbolIcon(if (word) Symbol.MIC else Symbol.WAVE, size = 32)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(kindLabel(kind), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(if (word) Res.string.word_hint else Res.string.phrase_hint))
                }
                if (selected) SymbolIcon(Symbol.CHECK)
            }
        }
    }
    Panel(TepetlColors.surfaceContainer) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SymbolIcon(Symbol.INFO)
            Column {
                Text(stringResource(Res.string.quiet_hint), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    Action(stringResource(Res.string.continue_button), { onIntent(RecordIntent.ContinueKind) }, symbol = Symbol.NEXT)
}

@Composable
private fun MetadataScreen(state: RecordState, onIntent: (RecordIntent) -> Unit) {
    val metadata = state.draft?.metadata ?: return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Pill(stringResource(Res.string.metadata_type, kindLabel(state.draft.kind)))
        Text(stringResource(Res.string.metadata_progress), style = MaterialTheme.typography.labelLarge)
    }
    Title(stringResource(Res.string.metadata), stringResource(Res.string.metadata_hint))
    MetadataText(state, MetadataField.NAHUATL, metadata.nahuatlText, onIntent, TepetlColors.secondaryContainer)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.translation), style = MaterialTheme.typography.titleSmall)
        TranslationState.entries.forEach { option ->
            FilterChip(
                selected = metadata.translationState == option,
                onClick = { onIntent(RecordIntent.Translation(option)) },
                label = { Text(stringResource(when (option) {
                    TranslationState.COMPLETE -> Res.string.complete
                    TranslationState.PARTIAL -> Res.string.partial
                    TranslationState.PENDING -> Res.string.unknown
                })) },
                leadingIcon = if (metadata.translationState == option) ({ SymbolIcon(Symbol.CHECK, size = 18) }) else null,
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
    when (metadata.translationState) {
        TranslationState.COMPLETE -> MetadataText(state, MetadataField.SPANISH, metadata.spanishText, onIntent)
        TranslationState.PARTIAL -> Panel(TepetlColors.tertiaryFixed) {
            Text(stringResource(Res.string.partial_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(Res.string.partial_hint))
            MetadataText(state, MetadataField.KNOWN_WORD, metadata.knownWord, onIntent)
            MetadataText(state, MetadataField.WORD_MEANING, metadata.knownWordMeaning, onIntent)
        }
        TranslationState.PENDING -> Unit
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
    Action(stringResource(Res.string.metadata_continue), { onIntent(RecordIntent.ContinueMetadata) }, symbol = Symbol.MIC)
}

@Composable
private fun MetadataText(
    state: RecordState, field: MetadataField, value: String, onIntent: (RecordIntent) -> Unit,
    fill: androidx.compose.ui.graphics.Color = TepetlColors.surfaceContainerLow,
) {
    val error = fieldError(state, field)
    OutlinedTextField(
        value, { onIntent(RecordIntent.Edit(field, it)) },
        modifier = Modifier.fillMaxWidth(), label = { Text(fieldLabel(field)) },
        singleLine = field != MetadataField.NOTES, minLines = if (field == MetadataField.NOTES) 3 else 1,
        isError = error != null, supportingText = error?.let { message -> { Text(message) } },
        shape = MaterialTheme.shapes.medium,
        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = fill, focusedContainerColor = fill,
            unfocusedBorderColor = TepetlColors.outlineVariant),
    )
}

@Composable
private fun CatalogField(
    state: RecordState, field: MetadataField, items: List<CatalogItem>, value: String?, onIntent: (RecordIntent) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(fieldLabel(field), style = MaterialTheme.typography.titleSmall)
        Box {
            FilledTonalButton(
                onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                enabled = items.isNotEmpty(), shape = MaterialTheme.shapes.medium,
            ) {
                Text(items.firstOrNull { it.code == value }?.label ?: stringResource(Res.string.select), Modifier.weight(1f))
                SymbolIcon(Symbol.DOWN)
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
    MetadataField.CATEGORY -> Res.string.category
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
})
