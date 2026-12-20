package mx.edu.orizaba.nahuatlcorpus.collector.core.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal val SubmissionFilter.label: StringResource get() = when (this) {
    SubmissionFilter.SAVED -> Res.string.saved_count_label
    SubmissionFilter.ALL -> Res.string.filter_all
    SubmissionFilter.PENDING -> Res.string.filter_pending
    SubmissionFilter.SENT -> Res.string.filter_sent
    SubmissionFilter.PROBLEMS -> Res.string.filter_problems
}

@Composable
internal fun SubmissionCounts(summary: SubmissionSummary, home: Boolean = false, onFilter: ((SubmissionFilter) -> Unit)? = null) {
    val saved: @Composable RowScope.() -> Unit = {
        CountTile(summary.saved, SubmissionFilter.SAVED, TepetlColors.surfaceContainerLow, Modifier.weight(1f), onFilter)
    }
    val sending: @Composable RowScope.() -> Unit = {
        CountTile(summary.pending - summary.saved, SubmissionFilter.PENDING, TepetlColors.surfaceContainerLow,
            Modifier.weight(1f), onFilter, Res.string.sending_count_label)
    }
    val pending: @Composable RowScope.() -> Unit = {
        CountTile(summary.pending, SubmissionFilter.PENDING, TepetlColors.surfaceContainerLow, Modifier.weight(1f), onFilter)
    }
    val problems: @Composable RowScope.() -> Unit = {
        CountTile(summary.withProblems, SubmissionFilter.PROBLEMS, TepetlColors.tertiaryFixed, Modifier.weight(1f), onFilter)
    }
    val sent: @Composable RowScope.() -> Unit = {
        CountTile(summary.sent, SubmissionFilter.SENT, TepetlColors.secondaryContainer, Modifier.weight(1f), onFilter)
    }
    // Never more than three tiles in a row, so labels are not split mid-word.
    val rows: List<List<@Composable RowScope.() -> Unit>> = when {
        !home -> listOf(listOf(pending, problems, sent))
        // Inicio never hides a record with a problem: it needs the contributor.
        summary.withProblems > 0 -> listOf(listOf(saved, sending), listOf(problems, sent))
        else -> listOf(listOf(saved, sending, sent))
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { tiles ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { tiles.forEach { it() } }
        }
    }
}

@Composable
private fun CountTile(
    count: Int, filter: SubmissionFilter, fill: Color, modifier: Modifier, onFilter: ((SubmissionFilter) -> Unit)?,
    label: StringResource = filter.label,
) {
    Column(
        modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).background(fill)
            .then(if (onFilter == null) Modifier else Modifier.clickable(role = Role.Button) { onFilter(filter) })
            .padding(8.dp),
    ) {
        Text(count.toString(), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = TepetlColors.onSurfaceVariant)
    }
}

@Composable
internal fun SubmissionRow(item: Submission) {
    val status = submissionPresentation(item.state, item.problem)
    Panel(elevation = 1.dp, spacing = 8.dp) {
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.nahuatlText, style = MaterialTheme.typography.titleMedium)
                Text(item.publicCode?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.no_public_code),
                    color = TepetlColors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Pill(stringResource(status.label), status.fill, status.ink, symbol = status.icon, small = true)
        }
        if (item.state == SubmissionState.NEEDS_ATTENTION) {
            Text(stringResource(status.message), color = status.ink, style = MaterialTheme.typography.bodySmall)
            if (status.message == Res.string.grant_ended) ExportHint()
        }
    }
}
