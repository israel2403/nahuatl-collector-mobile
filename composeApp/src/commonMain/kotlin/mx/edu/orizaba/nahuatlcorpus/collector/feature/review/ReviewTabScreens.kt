package mx.edu.orizaba.nahuatlcorpus.collector.feature.review

import mx.edu.orizaba.nahuatlcorpus.collector.feature.update.LocalUpdate
import mx.edu.orizaba.nahuatlcorpus.collector.feature.update.UpdateCard
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReviewListScreen(state: ReviewListState, scroll: LazyListState, onIntent: (ReviewListIntent) -> Unit) {
    var lastPage by rememberSaveable { mutableStateOf(state.page) }
    LaunchedEffect(state.page) {
        if (lastPage != state.page) {
            scroll.scrollToItem(0)
            lastPage = state.page
        }
    }
    val pending = state.mode == ReviewListMode.PENDING
    val refresh = { onIntent(ReviewListIntent.Refresh) }
    PullToRefreshBox(isRefreshing = state.loading && state.items.isNotEmpty(), onRefresh = refresh) {
        TabPage(scroll) {
            item { TabHeading(stringResource(if (pending) Res.string.specialist_pending else Res.string.specialist_validated)) }
            item {
                FormInput(state.query, { onIntent(ReviewListIntent.Search(it)) }, stringResource(Res.string.specialist_record_search),
                    icon = Res.drawable.ms_search, fill = TepetlColors.surfaceContainerLowest, login = true)
            }
            item { ContributorFilter(state.contributor, state.contributors) { onIntent(ReviewListIntent.Contributor(it)) } }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pending) {
                        CategoryChip(stringResource(Res.string.specialist_all_categories), state.kind == null) {
                            onIntent(ReviewListIntent.Kind(null))
                        }
                        CategoryChip(stringResource(Res.string.daily_goal_words), state.kind == ContributionKind.WORD) {
                            onIntent(ReviewListIntent.Kind(ContributionKind.WORD))
                        }
                        CategoryChip(stringResource(Res.string.daily_goal_phrases), state.kind == ContributionKind.PHRASE) {
                            onIntent(ReviewListIntent.Kind(ContributionKind.PHRASE))
                        }
                    } else {
                        CategoryChip(stringResource(Res.string.specialist_all_results), state.result == null) {
                            onIntent(ReviewListIntent.Result(null))
                        }
                        for ((result, label) in listOf(
                            ReviewResult.COMPLETE to Res.string.specialist_completed_list,
                            ReviewResult.PARTIAL to Res.string.specialist_partial_list,
                            ReviewResult.INCORRECT to Res.string.specialist_incorrect_list,
                            ReviewResult.CORRECTION_REQUESTED to Res.string.specialist_correction,
                        )) CategoryChip(stringResource(label), state.result == result) { onIntent(ReviewListIntent.Result(result)) }
                    }
                }
            }
            if (pending && state.result != null) item {
                TextButton(onClick = { onIntent(ReviewListIntent.Result(null)) }) {
                    Text(stringResource(if (state.result == ReviewResult.IN_REVIEW) Res.string.specialist_filter_in_review
                        else Res.string.specialist_filter_pending))
                }
            }
            when {
                state.failure != null -> item { ReviewError(state.failure, refresh, showing = state.items.isNotEmpty()) }
                state.loading && state.items.isEmpty() -> item { ReviewLoading() }
                state.items.isEmpty() -> item {
                    Panel { Text(stringResource(if (pending) Res.string.specialist_empty_pending else Res.string.specialist_empty_validated)) }
                }
            }
            if (state.items.isNotEmpty()) item {
                Text(pluralStringResource(Res.plurals.specialist_record_total, state.total, state.total),
                    style = MaterialTheme.typography.labelLarge)
            }
            items(state.items, key = { it.id }) { item ->
                ReviewRecordCard(item, showContributor = true) { onIntent(ReviewListIntent.Open(item.id)) }
            }
            if (state.totalPages > 1) item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { onIntent(ReviewListIntent.Previous) }, enabled = !state.loading && state.page > 1) {
                        Text(stringResource(Res.string.specialist_previous_page))
                    }
                    Text(stringResource(Res.string.specialist_page, state.page, state.totalPages),
                        style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { onIntent(ReviewListIntent.Next) },
                        enabled = !state.loading && state.page < state.totalPages) {
                        Text(stringResource(Res.string.specialist_next_page))
                    }
                }
            }
        }
    }
}

/**
 * Contributor filter that can be typed into: the list narrows as the specialist writes (accents and case
 * ignored), so it stays usable with many contributors. Leaving the field without picking restores the
 * current selection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContributorFilter(
    selected: ContributorSummary?,
    contributors: List<ContributorSummary>,
    onSelect: (ContributorSummary?) -> Unit,
) {
    val all = stringResource(Res.string.specialist_all_contributors)
    val selectedName = selected?.let { contributorName(it.attributes.name) }
    var expanded by remember { mutableStateOf(false) }
    var query by remember(selected?.id) { mutableStateOf(selectedName.orEmpty()) }
    val focus = LocalFocusManager.current
    val names = contributors.map { it to contributorName(it.attributes.name) }
    // Typing narrows the list; showing the current selection's name must not hide the others.
    val matches = if (query == selectedName.orEmpty()) names else names.filter { (_, name) -> matchesName(name, query) }
    fun close() {
        expanded = false
        query = selectedName.orEmpty()
        focus.clearFocus()
    }
    fun pick(contributor: ContributorSummary?) {
        expanded = false
        query = names.firstOrNull { it.first.id == contributor?.id }?.second.orEmpty()
        focus.clearFocus()
        if (contributor?.id != selected?.id) onSelect(contributor)
    }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { if (it) expanded = true else close() }) {
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                expanded = true
            },
            singleLine = true,
            label = { Text(stringResource(Res.string.contributor_role)) },
            placeholder = { Text(if (expanded) stringResource(Res.string.specialist_contributor_search_hint) else all) },
            leadingIcon = { Icon(painterResource(Res.drawable.ms_search), contentDescription = null) },
            trailingIcon = {
                if (selected != null || query.isNotEmpty()) {
                    IconButton(onClick = { pick(null) }) {
                        Icon(painterResource(Res.drawable.ms_close), stringResource(Res.string.specialist_contributor_clear))
                    }
                } else {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded)
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { matches.singleOrNull()?.let { pick(it.first) } }),
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
            shape = MaterialTheme.shapes.small,
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { close() }) {
            DropdownMenuItem(text = { Text(all) }, onClick = { pick(null) })
            matches.forEach { (contributor, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { pick(contributor) })
            }
            if (matches.isEmpty()) {
                DropdownMenuItem(text = { Text(stringResource(Res.string.specialist_contributor_no_match)) }, onClick = {}, enabled = false)
            }
        }
    }
}

/** Case- and accent-insensitive "contains", so "lopez" finds "López". */
internal fun matchesName(name: String, query: String): Boolean {
    val wanted = query.searchKey()
    return wanted.isEmpty() || wanted in name.searchKey()
}

private fun String.searchKey(): String = trim().lowercase().map { ACCENTS[it] ?: it }.joinToString("")

private val ACCENTS = mapOf(
    'á' to 'a', 'à' to 'a', 'ä' to 'a', 'â' to 'a', 'é' to 'e', 'è' to 'e', 'ë' to 'e', 'ê' to 'e',
    'í' to 'i', 'ì' to 'i', 'ï' to 'i', 'î' to 'i', 'ó' to 'o', 'ò' to 'o', 'ö' to 'o', 'ô' to 'o',
    'ú' to 'u', 'ù' to 'u', 'ü' to 'u', 'û' to 'u', 'ñ' to 'n',
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpecialistHomeScreen(state: SpecialistHomeState, scroll: LazyListState, onIntent: (SpecialistHomeIntent) -> Unit) {
    val stats = state.stats
    val refresh = { onIntent(SpecialistHomeIntent.Refresh) }
    PullToRefreshBox(isRefreshing = state.loading && stats != null, onRefresh = refresh) {
        val update = LocalUpdate.current
        TabPage(scroll) {
            if (update != null) item { UpdateCard(update.state, update.onIntent) }
            item {
                Panel(elevation = 1.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Image(painterResource(Res.drawable.tepetl_logo), null, Modifier.size(48.dp))
                        Column {
                            Text(stringResource(Res.string.specialist_review_title), style = MaterialTheme.typography.labelSmall,
                                color = TepetlColors.primary)
                            TabHeading(if (state.firstName.isBlank()) stringResource(Res.string.welcome)
                                else stringResource(Res.string.welcome_named, state.firstName))
                        }
                    }
                }
            }
            if (state.failure != null) item { ReviewError(state.failure, refresh, showing = stats != null) }
            if (stats == null && state.loading) item { ReviewLoading() }
            if (stats != null) {
                item { ReviewGoalCard(stats.goal) }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReviewCount(stats.counts.pending, stringResource(Res.string.specialist_pending), Modifier.weight(1f)) {
                            onIntent(SpecialistHomeIntent.Pending)
                        }
                        ReviewCount(stats.counts.inReview, stringResource(Res.string.specialist_in_review), Modifier.weight(1f)) {
                            onIntent(SpecialistHomeIntent.InReview)
                        }
                        ReviewCount(stats.counts.validated, stringResource(Res.string.specialist_validated), Modifier.weight(1f)) {
                            onIntent(SpecialistHomeIntent.Validated)
                        }
                    }
                }
                item { TabHeading(stringResource(Res.string.specialist_recent)) }
                if (stats.recent.isEmpty()) item { Panel { Text(stringResource(Res.string.specialist_no_recent)) } }
                items(stats.recent, key = { "${it.contributionId}:${it.number}" }) { recent ->
                    Panel(modifier = Modifier.reviewClick { onIntent(SpecialistHomeIntent.Open(recent.contributionId)) },
                        elevation = 1.dp, spacing = 4.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(recent.nahuatlText, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            VerdictPill(recent.verdict)
                        }
                        Text(stringResource(Res.string.take_label, recent.number), style = MaterialTheme.typography.labelMedium)
                        val activity = listOfNotNull(recent.specialistName, relativeActivity(recent.decidedAt))
                        if (activity.isNotEmpty()) Text(activity.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                            color = TepetlColors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewGoalCard(goal: ReviewGoal) {
    Panel(elevation = 1.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.daily_goal), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (goal.met) Pill(stringResource(Res.string.specialist_goal_met), small = true)
        }
        GoalLine(stringResource(Res.string.daily_goal_words), goal.words)
        GoalLine(stringResource(Res.string.daily_goal_phrases), goal.phrases)
        Text(stringResource(Res.string.specialist_goal_explanation), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun GoalLine(label: String, count: ReviewGoalCount) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(Res.string.daily_goal_progress, count.done, count.target), style = MaterialTheme.typography.bodyMedium)
        }
        LinearProgressIndicator(progress = { if (count.target <= 0) 0f else (count.done.toFloat() / count.target).coerceIn(0f, 1f) },
            Modifier.fillMaxWidth().height(8.dp), color = TepetlColors.primary, trackColor = TepetlColors.surfaceContainer,
            drawStopIndicator = {})
    }
}

@Composable
private fun ReviewCount(count: Long, label: String, modifier: Modifier, open: () -> Unit) {
    Panel(color = TepetlColors.surfaceContainerLow, modifier = modifier.reviewClick(open), padding = 12.dp, spacing = 4.dp) {
        Text(count.toString(), style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}
