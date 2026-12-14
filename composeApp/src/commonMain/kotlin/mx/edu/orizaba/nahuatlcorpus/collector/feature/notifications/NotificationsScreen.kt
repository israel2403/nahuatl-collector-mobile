package mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.Panel
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.Pill
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.SymbolIcon
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.TabPage
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationItem
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.relativeActivity
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.Res
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.back
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.ms_arrow_back
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.notifications_empty
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.notifications_mark_all
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.notifications_new
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.notifications_title
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.notifications_unavailable
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.specialist_next_page
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.specialist_page
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.specialist_previous_page
import org.jetbrains.compose.resources.stringResource

/** The inbox: newest first, unread marked, paged like the records lists, pull to refresh. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotificationsScreen(
    state: NotificationsState,
    scroll: LazyListState,
    onBack: () -> Unit,
    onIntent: (NotificationsIntent) -> Unit,
) {
    var lastPage by rememberSaveable { mutableStateOf(state.page) }
    LaunchedEffect(state.page) {
        if (lastPage != state.page) {
            scroll.scrollToItem(0)
            lastPage = state.page
        }
    }
    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = { onIntent(NotificationsIntent.Refresh) },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = onBack) { SymbolIcon(Res.drawable.ms_arrow_back, stringResource(Res.string.back)) }
                Text(stringResource(Res.string.notifications_title), style = MaterialTheme.typography.titleLarge)
            }
            Box(Modifier.weight(1f)) {
                TabPage(scroll) {
                    if (state.available && state.unread > 0) item {
                        TextButton(
                            onClick = { onIntent(NotificationsIntent.MarkAllRead) },
                            enabled = !state.markingAll,
                        ) { Text(stringResource(Res.string.notifications_mark_all)) }
                    }
                    when {
                        !state.available -> item {
                            Panel { Text(stringResource(Res.string.notifications_unavailable)) }
                        }
                        state.loading && state.items.isEmpty() -> item {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                        state.loaded && state.items.isEmpty() -> item {
                            Panel { Text(stringResource(Res.string.notifications_empty)) }
                        }
                    }
                    items(state.items, key = { it.id }) { item ->
                        NotificationCard(item) { onIntent(NotificationsIntent.Open(item)) }
                    }
                    if (state.totalPages > 1) item {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            TextButton(
                                onClick = { onIntent(NotificationsIntent.Previous) },
                                enabled = !state.loading && state.page > 1,
                            ) { Text(stringResource(Res.string.specialist_previous_page)) }
                            Text(
                                stringResource(Res.string.specialist_page, state.page, state.totalPages),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            TextButton(
                                onClick = { onIntent(NotificationsIntent.Next) },
                                enabled = !state.loading && state.page < state.totalPages,
                            ) { Text(stringResource(Res.string.specialist_next_page)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationCard(item: NotificationItem, open: () -> Unit) {
    Panel(
        color = if (item.read) TepetlColors.surfaceContainerLow else TepetlColors.surfaceContainerLowest,
        modifier = Modifier.clickable(role = Role.Button, onClick = open),
        padding = 12.dp,
        spacing = 4.dp,
        elevation = if (item.read) 0.dp else 1.dp,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                item.title,
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (item.read) FontWeight.Normal else FontWeight.SemiBold,
            )
            if (!item.read) Pill(stringResource(Res.string.notifications_new), small = true)
        }
        Text(
            item.body,
            style = MaterialTheme.typography.bodyMedium,
            color = if (item.read) TepetlColors.onSurfaceVariant else TepetlColors.onSurface,
        )
        relativeActivity(item.createdAt)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = TepetlColors.onSurfaceVariant)
        }
    }
}
