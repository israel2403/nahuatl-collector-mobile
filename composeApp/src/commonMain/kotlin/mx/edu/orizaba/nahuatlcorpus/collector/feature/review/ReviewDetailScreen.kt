package mx.edu.orizaba.nahuatlcorpus.collector.feature.review

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.clock
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.kindLabel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.takeStyleLabel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import mx.edu.orizaba.nahuatlcorpus.shared.domain.REQUIRED_TAKES
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeNumber
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeStyle
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TranslationState
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReviewDetailScreen(
    state: ReviewDetailState,
    scroll: LazyListState,
    onBack: () -> Unit,
    onIntent: (ReviewDetailIntent) -> Unit,
) {
    val record = state.item
    val refresh = { onIntent(ReviewDetailIntent.Refresh) }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { SymbolIcon(Res.drawable.ms_arrow_back, stringResource(Res.string.back)) }
            Text(stringResource(Res.string.specialist_review_title), style = MaterialTheme.typography.titleMedium)
        }
        state.notice?.let { notice ->
            Box(Modifier.padding(horizontal = 20.dp)) {
                Panel(color = TepetlColors.surfaceContainerLow, spacing = 4.dp) {
                    Text(noticeText(notice), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { onIntent(ReviewDetailIntent.DismissNotice) }) {
                        Text(stringResource(Res.string.dismiss))
                    }
                }
            }
        }
        PullToRefreshBox(isRefreshing = state.loading && record != null, onRefresh = refresh, modifier = Modifier.weight(1f)) {
            TabPage(scroll) {
                if (state.failure != null) item { ReviewError(state.failure, refresh) }
                if (record == null && state.loading) item { ReviewLoading() }
                if (record != null) {
                    val value = record.attributes
                    item { ReviewHeader(state, value) }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.record_detail_takes), style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.weight(1f))
                            Text(stringResource(Res.string.specialist_correct_takes, value.correctTakes, REQUIRED_TAKES),
                                style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    val takes = value.takes.associateBy { it.number }
                    for (number in 1..REQUIRED_TAKES) item(key = "take-$number") {
                        ReviewTakeCard(number, takes[number], state, onIntent)
                    }
                }
            }
        }
    }
    state.form?.let { ReviewDecisionForm(it, state, onIntent) }
}

@Composable
private fun ReviewHeader(state: ReviewDetailState, value: ReviewItemAttributes) {
    Panel(elevation = 1.dp, spacing = 12.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(value.publicCode, style = MaterialTheme.typography.labelLarge, color = TepetlColors.primary)
            ReviewResultPill(value.result)
        }
        Text(stringResource(Res.string.record_detail_linguistic), style = MaterialTheme.typography.titleMedium)
        Panel(TepetlColors.surfaceContainerLow, padding = 12.dp, spacing = 4.dp) {
            Text(value.nahuatlText, style = MaterialTheme.typography.headlineMedium, color = TepetlColors.primary)
            Text(value.spanishText?.takeIf(String::isNotBlank) ?: stringResource(Res.string.specialist_no_translation),
                style = MaterialTheme.typography.bodyLarge)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ReviewField(stringResource(Res.string.kind), value.kind?.let { kindLabel(it) }, Modifier.weight(1f))
            ReviewField(stringResource(Res.string.category), state.categories[value.categoryCode] ?: value.categoryCode, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ReviewField(stringResource(Res.string.variant), state.variants[value.variantCode] ?: value.variantCode, Modifier.weight(1f))
            ReviewField(stringResource(Res.string.contributor_role), contributorName(value.contributorName), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ReviewField(stringResource(Res.string.specialist_recorded_at), reviewDate(value.recordedAt), Modifier.weight(1f))
            ReviewField(stringResource(Res.string.specialist_submitted_at), reviewDate(value.submittedAt), Modifier.weight(1f))
        }
        val translation = when (value.translationState) {
            TranslationState.COMPLETE -> Res.string.specialist_complete_translation
            TranslationState.PARTIAL -> Res.string.specialist_partial_translation
            TranslationState.PENDING -> Res.string.specialist_pending_translation
            null -> null
        }
        if (translation != null) ReviewField(stringResource(Res.string.translation), stringResource(translation))
        if (value.translationState == TranslationState.PARTIAL) {
            val partial = listOfNotNull(value.knownWord, value.knownWordMeaning).filter(String::isNotBlank)
            if (partial.isNotEmpty()) ReviewField(stringResource(Res.string.known_word), partial.joinToString(" · "))
        }
        value.notes?.takeIf(String::isNotBlank)?.let { ReviewField(stringResource(Res.string.record_detail_notes), it) }
    }
}

@Composable
private fun ReviewField(label: String, value: String?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TepetlColors.onSurfaceVariant)
        Text(value ?: stringResource(Res.string.record_detail_unspecified), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ReviewTakeCard(number: Int, take: ReviewTake?, state: ReviewDetailState, onIntent: (ReviewDetailIntent) -> Unit) {
    val style = TakeNumber.of(number).getOrNull()?.let { TakeStyle.forTake(it) }
    Panel(elevation = 1.dp, spacing = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (take?.durationMs != null) {
                val playing = state.playing == number
                val loading = state.loadingAudio == number
                val label = stringResource(when {
                    playing -> Res.string.specialist_pause_take
                    loading -> Res.string.stop_take
                    else -> Res.string.play_take
                }, number)
                FilledIconButton(onClick = { onIntent(ReviewDetailIntent.Play(number)) },
                    modifier = Modifier.size(48.dp).semantics { contentDescription = label },
                    enabled = !state.submitting) {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = TepetlColors.onPrimary)
                    else SymbolIcon(if (playing) Res.drawable.ms_pause_fill else Res.drawable.ms_play_arrow_fill)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.take_label, number), style = MaterialTheme.typography.labelMedium)
                if (style != null) Text(takeStyleLabel(style), style = MaterialTheme.typography.titleMedium)
            }
            if (take?.durationMs != null) {
                Text(clock(take.durationMs), style = MaterialTheme.typography.labelMedium)
            }
        }
        if (take?.durationMs == null) {
            Text(stringResource(Res.string.specialist_take_unavailable), color = TepetlColors.onSurfaceVariant)
            return@Panel
        }
        if (take.clipped == true) Pill(stringResource(Res.string.clipped_badge), TepetlColors.errorContainer, TepetlColors.onErrorContainer)
        VerdictPill(take.verdict)
        if (take.verdict == TakeVerdict.CORRECT || take.verdict == TakeVerdict.INCORRECT) {
            take.reasonCategory?.let { Text(reasonLabel(it), style = MaterialTheme.typography.labelLarge) }
            take.reason?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            val author = listOfNotNull(take.specialistName, reviewDate(take.decidedAt, includeTime = true))
            if (author.isNotEmpty()) Text(author.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = TepetlColors.onSurfaceVariant)
        }
        take.correction?.let { correction ->
            Panel(TepetlColors.surfaceContainerLow, padding = 12.dp, spacing = 6.dp) {
                Text(stringResource(Res.string.specialist_correction), style = MaterialTheme.typography.titleSmall)
                for (check in correction.requestedChecks) Text(checkLabel(check), style = MaterialTheme.typography.bodySmall)
                correction.observations?.takeIf(String::isNotBlank)?.let { Text(it) }
                val author = listOfNotNull(correction.specialistName, reviewDate(correction.requestedAt, includeTime = true))
                if (author.isNotEmpty()) Text(author.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = TepetlColors.onSurfaceVariant)
            }
        }

        val actions = state.actions(number)
        val enabled = !state.submitting && state.form == null
        if (ReviewAction.CORRECT in actions) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onIntent(ReviewDetailIntent.OpenForm(number, ReviewAction.CORRECT)) },
                    enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(Res.string.specialist_take_correct))
                }
                Button(onClick = { onIntent(ReviewDetailIntent.OpenForm(number, ReviewAction.INCORRECT)) },
                    enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TepetlColors.errorContainer,
                        contentColor = TepetlColors.onErrorContainer)) {
                    Text(stringResource(Res.string.specialist_take_incorrect))
                }
            }
        }
        if (ReviewAction.CORRECTION in actions) {
            Action(stringResource(Res.string.specialist_request_correction),
                { onIntent(ReviewDetailIntent.OpenForm(number, ReviewAction.CORRECTION)) }, enabled)
        }
    }
}

@Composable
internal fun VerdictPill(verdict: TakeVerdict) {
    val (label, fill, ink) = when (verdict) {
        TakeVerdict.CORRECT -> Triple(Res.string.specialist_verdict_correct, TepetlColors.secondaryContainer, TepetlColors.onSecondaryContainer)
        TakeVerdict.INCORRECT -> Triple(Res.string.specialist_verdict_incorrect, TepetlColors.errorContainer, TepetlColors.onErrorContainer)
        TakeVerdict.PENDING -> Triple(Res.string.specialist_verdict_pending, TepetlColors.tertiaryFixed, TepetlColors.onTertiaryFixedVariant)
        TakeVerdict.UNKNOWN -> Triple(Res.string.specialist_unknown_result, TepetlColors.surfaceContainerHigh, TepetlColors.onSurfaceVariant)
    }
    Pill(stringResource(label), fill, ink, small = true)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewDecisionForm(form: ReviewForm, state: ReviewDetailState, onIntent: (ReviewDetailIntent) -> Unit) {
    val dismiss = { onIntent(ReviewDetailIntent.DismissForm) }
    val submit = { onIntent(ReviewDetailIntent.Submit) }
    val failure = state.formFailure
    if (form is ReviewForm.Correct) {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(Res.string.specialist_confirm_correct)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.specialist_confirm_take, form.number))
                    if (failure != null) Problem(reviewErrorText(failure))
                }
            },
            confirmButton = {
                TextButton(onClick = submit, enabled = !state.submitting) {
                    Text(stringResource(if (failure == null) Res.string.specialist_confirm_correct else Res.string.retry))
                }
            },
            dismissButton = { TextButton(onClick = dismiss, enabled = !state.submitting) { Text(stringResource(Res.string.cancel)) } },
        )
        return
    }
    ModalBottomSheet(onDismissRequest = dismiss, containerColor = TepetlColors.surface,
        contentColor = TepetlColors.onSurface, sheetGesturesEnabled = !state.submitting) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(if (form is ReviewForm.Incorrect) Res.string.specialist_mark_incorrect
                else Res.string.specialist_request_correction), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(Res.string.take_label, form.number), style = MaterialTheme.typography.labelMedium)
            when (form) {
                is ReviewForm.Incorrect -> {
                    Text(stringResource(Res.string.specialist_reason_category), style = MaterialTheme.typography.titleMedium)
                    Column(Modifier.selectableGroup()) {
                        for (category in ReviewReason.entries) {
                            val selected = form.category == category
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, enabled = !state.submitting,
                                role = Role.RadioButton, onClick = { onIntent(ReviewDetailIntent.SelectReason(category)) }),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                RadioButton(selected, onClick = null, enabled = !state.submitting)
                                Text(reasonLabel(category))
                            }
                        }
                    }
                    DecisionText(form.reason, stringResource(Res.string.specialist_reason_hint), !state.submitting, onIntent)
                }
                is ReviewForm.Correction -> {
                    Text(stringResource(Res.string.specialist_checks_heading), style = MaterialTheme.typography.titleMedium)
                    for (check in CorrectionCheck.entries.filterNot { it == CorrectionCheck.UNKNOWN }) {
                        val checked = check in form.checks
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled = !state.submitting,
                            role = Role.Checkbox, onValueChange = { onIntent(ReviewDetailIntent.Check(check, it)) }),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Checkbox(checked, onCheckedChange = null, enabled = !state.submitting)
                            Text(checkLabel(check))
                        }
                    }
                    DecisionText(form.observations, stringResource(Res.string.specialist_observations), !state.submitting, onIntent)
                }
                is ReviewForm.Correct -> Unit
            }
            if (failure != null) Problem(reviewErrorText(failure))
            val action = when {
                failure != null -> Res.string.retry
                form is ReviewForm.Incorrect -> Res.string.specialist_confirm_incorrect
                else -> Res.string.specialist_send_correction
            }
            Action(stringResource(action), submit, enabled = form.valid && !state.submitting)
            TextButton(onClick = dismiss, modifier = Modifier.align(Alignment.CenterHorizontally), enabled = !state.submitting) {
                Text(stringResource(Res.string.cancel))
            }
        }
    }
}

@Composable
private fun DecisionText(text: String, label: String, enabled: Boolean, onIntent: (ReviewDetailIntent) -> Unit) {
    OutlinedTextField(value = text, onValueChange = { onIntent(ReviewDetailIntent.Edit(it)) }, modifier = Modifier.fillMaxWidth(),
        label = { Text(label) }, enabled = enabled, minLines = 2, maxLines = 4,
        supportingText = { Text(stringResource(Res.string.specialist_character_count, text.characterCount(), 600)) })
}

@Composable
private fun reasonLabel(category: ReviewReason) = stringResource(when (category) {
    ReviewReason.AUDIO_NOT_VERIFIABLE -> Res.string.specialist_audio_reason
    ReviewReason.LINGUISTIC_INCONSISTENCY -> Res.string.specialist_language_reason
    ReviewReason.DUPLICATE -> Res.string.specialist_duplicate_reason
    ReviewReason.OTHER -> Res.string.specialist_other_reason
})

@Composable
private fun checkLabel(check: CorrectionCheck) = stringResource(when (check) {
    CorrectionCheck.TRANSCRIPTION -> Res.string.specialist_check_transcription
    CorrectionCheck.TRANSLATION -> Res.string.specialist_check_translation
    CorrectionCheck.AUDIO_QUALITY -> Res.string.specialist_check_quality
    CorrectionCheck.MORPHOLOGY -> Res.string.specialist_check_morphology
    CorrectionCheck.UNKNOWN -> Res.string.specialist_unknown_result
})

@Composable
private fun noticeText(notice: ReviewNotice) = stringResource(when (notice) {
    ReviewNotice.CONFLICT -> Res.string.specialist_updated_after_conflict
    ReviewNotice.NOT_SENT -> Res.string.specialist_record_not_sent
    ReviewNotice.SELF_REVIEW -> Res.string.specialist_self_review
    ReviewNotice.AUDIO -> Res.string.play_error
})

@Composable
private fun reviewDate(value: String?, includeTime: Boolean = false): String? {
    val instant = value?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
    val local = instant.toLocalDateTime(TimeZone.currentSystemDefault())
    val day = local.day.twoDigits()
    val month = (local.month.ordinal + 1).twoDigits()
    return if (includeTime) stringResource(Res.string.specialist_date_time, day, month,
        local.year, local.hour.twoDigits(), local.minute.twoDigits())
    else stringResource(Res.string.specialist_date, day, month, local.year)
}

private fun Int.twoDigits(): String = toString().padStart(2, '0')
