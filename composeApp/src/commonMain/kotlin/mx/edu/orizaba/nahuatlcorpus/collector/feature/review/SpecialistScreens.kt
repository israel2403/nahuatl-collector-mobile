package mx.edu.orizaba.nahuatlcorpus.collector.feature.review

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.time.Clock
import kotlin.time.Instant
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.REQUIRED_TAKES
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContributorsScreen(state: ContributorsState, scroll: LazyListState, onIntent: (ContributorsIntent) -> Unit) {
    val reload = { onIntent(ContributorsIntent.Refresh) }
    PullToRefreshBox(isRefreshing = state.loading && state.contributors.isNotEmpty(), onRefresh = reload) {
        TabPage(scroll) {
            item { TabHeading(stringResource(Res.string.specialist_contributors)) }
            item {
                FormInput(state.query, { onIntent(ContributorsIntent.Search(it)) },
                    hint = stringResource(Res.string.specialist_search), icon = Res.drawable.ms_search,
                    fill = TepetlColors.surfaceContainerLowest, login = true)
            }
            when {
                state.failure != null -> item { ReviewError(state.failure, reload, showing = state.contributors.isNotEmpty()) }
                state.loading && state.contributors.isEmpty() -> item { ReviewLoading() }
                state.contributors.isEmpty() -> item {
                    Panel {
                        Text(stringResource(if (state.query.isBlank()) Res.string.specialist_empty else Res.string.records_empty_search))
                    }
                }
            }
            items(state.contributors, key = { it.id }) { contributor ->
                ContributorCard(contributor, state.variants) { onIntent(ContributorsIntent.Open(contributor)) }
            }
        }
    }
}

@Composable
private fun ContributorCard(contributor: ContributorSummary, variants: Map<String, String>, onOpen: () -> Unit) {
    val value = contributor.attributes
    Panel(modifier = Modifier.clickable(role = Role.Button, onClick = onOpen), padding = 16.dp, spacing = 8.dp, elevation = 1.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).background(TepetlColors.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                SymbolIcon(Res.drawable.ms_person, tint = TepetlColors.onSecondaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(contributorName(value.name), style = MaterialTheme.typography.titleMedium)
                if (value.variantCodes.isNotEmpty()) {
                    Text(value.variantCodes.joinToString(", ") { variants[it] ?: it }, style = MaterialTheme.typography.bodySmall,
                        color = TepetlColors.onSurfaceVariant)
                }
            }
            SymbolIcon(Res.drawable.ms_arrow_forward, tint = TepetlColors.primary)
        }
        Totals(value.counts.sent, value.counts.notSent, value.counts.validated)
        value.lastActivityAt?.let { relativeActivity(it) }?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = TepetlColors.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContributorRecordsScreen(
    state: ContributorRecordsState, scroll: LazyListState, onBack: () -> Unit, onIntent: (ContributorRecordsIntent) -> Unit,
) {
    val reload = { onIntent(ContributorRecordsIntent.Refresh) }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        val name = contributorName(state.name)
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { SymbolIcon(Res.drawable.ms_arrow_back, stringResource(Res.string.back)) }
            Text(stringResource(Res.string.specialist_records_of, name), style = MaterialTheme.typography.titleMedium)
        }
        PullToRefreshBox(isRefreshing = state.loading && state.items.isNotEmpty(), onRefresh = reload,
            modifier = Modifier.weight(1f)) {
            TabPage(scroll) {
                item {
                    Panel(spacing = 8.dp, elevation = 1.dp) {
                        TabHeading(name)
                        Totals(state.sent, state.notSent, state.validated)
                    }
                }
                if (state.items.isNotEmpty()) item {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CategoryChip(stringResource(Res.string.specialist_all_categories), selected = state.selected == null) {
                            onIntent(ContributorRecordsIntent.Category(null))
                        }
                        for (section in state.allSections) {
                            CategoryChip(section.label, selected = state.selected == section.code) {
                                onIntent(ContributorRecordsIntent.Category(section.code))
                            }
                        }
                    }
                }
                when {
                    state.failure != null -> item { ReviewError(state.failure, reload, showing = state.items.isNotEmpty()) }
                    state.loading && state.items.isEmpty() -> item { ReviewLoading() }
                    state.items.isEmpty() -> item { Panel { Text(stringResource(Res.string.records_empty)) } }
                }
                for (section in state.sections) {
                    item(key = "category:${section.code}") {
                        Text(section.label, style = MaterialTheme.typography.titleLarge, color = TepetlColors.primary)
                    }
                    items(section.items, key = { it.id }) { item ->
                        ReviewRecordCard(item, showContributor = false) { onIntent(ContributorRecordsIntent.Open(item.id)) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) },
        modifier = Modifier.heightIn(min = 48.dp), shape = CircleShape, border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = TepetlColors.surfaceContainerLowest, labelColor = TepetlColors.onSurface,
            selectedContainerColor = TepetlColors.primary, selectedLabelColor = TepetlColors.onPrimary,
        ),
    )
}

@Composable
internal fun ReviewRecordCard(item: ReviewItem, showContributor: Boolean, open: () -> Unit) {
    val value = item.attributes
    Panel(color = if (item.canOpen) TepetlColors.surfaceContainerLowest else TepetlColors.surfaceContainerLow,
        modifier = if (item.canOpen) Modifier.clickable(role = Role.Button, onClick = open) else Modifier,
        padding = 12.dp, spacing = 8.dp, elevation = if (item.canOpen) 1.dp else 0.dp) {
        val ink = if (item.canOpen) TepetlColors.onSurface else TepetlColors.onSurfaceVariant
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(value.nahuatlText, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = ink)
            ReviewResultPill(value.result)
        }
        Text(value.spanishText?.takeIf(String::isNotBlank) ?: stringResource(Res.string.specialist_no_translation),
            style = MaterialTheme.typography.bodyMedium, color = ink)
        if (showContributor) Text(contributorName(value.contributorName), style = MaterialTheme.typography.labelMedium,
            color = TepetlColors.onSurfaceVariant)
        val kind = when (value.kind) {
            ContributionKind.WORD -> stringResource(Res.string.word)
            ContributionKind.PHRASE -> stringResource(Res.string.phrase)
            null -> null
        }
        Text(if (kind == null) value.publicCode else stringResource(Res.string.specialist_record_meta, kind, value.publicCode),
            style = MaterialTheme.typography.bodySmall, color = TepetlColors.onSurfaceVariant)
        Text(stringResource(Res.string.specialist_correct_takes, value.correctTakes, REQUIRED_TAKES),
            style = MaterialTheme.typography.labelMedium, color = ink)
        if (value.result == ReviewResult.NOT_SENT) {
            Text(stringResource(Res.string.specialist_unsent_hint), style = MaterialTheme.typography.bodySmall, color = ink)
        }
    }
}

@Composable
internal fun ReviewResultPill(result: ReviewResult) {
    val title = when (result) {
        ReviewResult.NOT_SENT -> Res.string.specialist_not_sent
        ReviewResult.PENDING -> Res.string.specialist_pending_review
        ReviewResult.IN_REVIEW -> Res.string.specialist_in_review
        ReviewResult.COMPLETE -> Res.string.specialist_complete
        ReviewResult.PARTIAL -> Res.string.specialist_partial
        ReviewResult.INCORRECT -> Res.string.specialist_incorrect
        ReviewResult.CORRECTION_REQUESTED -> Res.string.specialist_correction
        ReviewResult.UNKNOWN -> Res.string.specialist_unknown_result
    }
    val (fill, ink) = when (result) {
        ReviewResult.PENDING, ReviewResult.PARTIAL, ReviewResult.CORRECTION_REQUESTED -> TepetlColors.tertiaryFixed to TepetlColors.onTertiaryFixedVariant
        ReviewResult.COMPLETE -> TepetlColors.secondaryContainer to TepetlColors.onSecondaryContainer
        ReviewResult.INCORRECT -> TepetlColors.errorContainer to TepetlColors.onErrorContainer
        ReviewResult.NOT_SENT, ReviewResult.UNKNOWN -> TepetlColors.surfaceContainerHigh to TepetlColors.onSurfaceVariant
        ReviewResult.IN_REVIEW -> TepetlColors.surfaceContainer to TepetlColors.primary
    }
    Pill(stringResource(title), fill, ink, symbol = Res.drawable.login_lock.takeIf { result == ReviewResult.NOT_SENT }, small = true)
}

@Composable
internal fun contributorName(name: String?) = name?.takeIf(String::isNotBlank) ?: stringResource(Res.string.specialist_unnamed)

@Composable
private fun Totals(sent: Long, unsent: Long, validated: Long) {
    val sentText = pluralStringResource(Res.plurals.specialist_sent_count, quantity(sent), sent)
    val unsentText = pluralStringResource(Res.plurals.specialist_unsent_count, quantity(unsent), unsent)
    val validatedText = pluralStringResource(Res.plurals.specialist_validated_count, quantity(validated), validated)
    Text(stringResource(Res.string.specialist_totals, sentText, unsentText, validatedText),
        style = MaterialTheme.typography.bodyMedium, color = TepetlColors.onSurfaceVariant)
}

@Composable
internal fun relativeActivity(value: String): String? {
    val instant = runCatching { Instant.parse(value) }.getOrNull() ?: return null
    val elapsed = Clock.System.now() - instant
    val minutes = elapsed.inWholeMinutes.coerceAtLeast(0)
    val days = elapsed.inWholeDays
    val hours = elapsed.inWholeHours
    return when {
        days >= 1 -> days.coerceAtMost(Int.MAX_VALUE.toLong()).toInt().let {
            pluralStringResource(Res.plurals.specialist_days_ago, it, it)
        }
        hours >= 1 -> pluralStringResource(Res.plurals.specialist_hours_ago, hours.toInt(), hours.toInt())
        minutes >= 1 -> stringResource(Res.string.specialist_minutes_ago, minutes)
        else -> stringResource(Res.string.specialist_just_now)
    }
}

@Composable
internal fun ReviewError(error: ApiFailure, retry: () -> Unit, showing: Boolean = false) {
    // Offline with data already on screen: say it is the last download instead of a full error.
    // The connectivity banner already says why; one short line is enough here.
    if (showing && error is ApiFailure.Transient) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.specialist_offline_showing_last), Modifier.weight(1f),
                color = TepetlColors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = retry) { Text(stringResource(Res.string.retry)) }
        }
        return
    }
    Panel {
        Problem(reviewErrorText(error))
        Action(stringResource(Res.string.retry), retry)
    }
}

@Composable
internal fun reviewErrorText(error: ApiFailure): String {
    val code = when (error) {
        is ApiFailure.Conflict -> error.code
        is ApiFailure.Forbidden -> error.code
        else -> null
    }
    val message = when (code) {
        ErrorCode.CONTRIBUTION_NOT_SENT -> Res.string.specialist_unsent_hint
        ErrorCode.TAKE_ALREADY_REVIEWED -> Res.string.specialist_already_reviewed
        ErrorCode.VERSION_CONFLICT -> Res.string.specialist_version_conflict
        ErrorCode.CORRECTION_NEEDS_INCORRECT_TAKE -> Res.string.specialist_correction_unavailable
        ErrorCode.SELF_REVIEW_FORBIDDEN -> Res.string.specialist_self_review
        else -> if (error is ApiFailure.Transient) Res.string.offline_error else Res.string.specialist_load_error
    }
    return stringResource(message)
}

@Composable
internal fun ReviewLoading() {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

private fun quantity(value: Long): Int = value.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

internal fun Modifier.reviewClick(open: () -> Unit) = clickable(role = Role.Button, onClick = open)
