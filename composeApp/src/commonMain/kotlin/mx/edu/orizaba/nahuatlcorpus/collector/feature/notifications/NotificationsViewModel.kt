package mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationItem
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationRead
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationRepository
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

internal data class NotificationsState(
    val unread: Int = 0,
    /** False when the inbox service cannot be reached; the bell hides its badge then. */
    val available: Boolean = true,
    val items: List<NotificationItem> = emptyList(),
    val page: Int = 1,
    val totalPages: Int = 0,
    val total: Int = 0,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val loaded: Boolean = false,
    val markingAll: Boolean = false,
)

internal sealed interface NotificationsIntent {
    /** The app came to the foreground: refresh the badge, or the open inbox page. */
    data object Foreground : NotificationsIntent
    data object Background : NotificationsIntent
    /** The inbox screen was opened. */
    data object Visit : NotificationsIntent
    data object Refresh : NotificationsIntent
    data object MarkAllRead : NotificationsIntent
    data class Open(val item: NotificationItem) : NotificationsIntent
    data object Previous : NotificationsIntent
    data object Next : NotificationsIntent
}

/** A deep link the app understands; anything else only marks the notification read. */
internal sealed interface NotificationLink {
    data object Home : NotificationLink
    data class Record(val id: String) : NotificationLink
}

internal fun notificationLink(deepLink: String?): NotificationLink? = when {
    deepLink == "tepetl://inicio" -> NotificationLink.Home
    deepLink != null && deepLink.startsWith("tepetl://registros/") ->
        deepLink.removePrefix("tepetl://registros/")
            .takeIf { it.isNotEmpty() && '/' !in it }
            ?.let { NotificationLink.Record(it) }
    else -> null
}

/**
 * The bell badge and the inbox of one account, shared by both shells. The unread count loads at
 * start, on every foreground return and every [refreshEvery] while the app is open; a missing
 * service simply leaves the badge at zero and the inbox in its calm unavailable state.
 */
internal class NotificationsViewModel(
    private val repository: NotificationRepository,
    private val refreshEvery: Duration = 60.minutes,
) : ViewModel() {
    private val mutable = MutableStateFlow(NotificationsState())
    val state = mutable.asStateFlow()
    private val links = Channel<NotificationLink>(Channel.BUFFERED)
    val effects = links.receiveAsFlow()
    private var request: Job? = null
    private var badge: Job? = null
    private var targetPage = 1
    private var foreground = true

    init {
        refreshBadge()
        viewModelScope.launch {
            while (isActive) {
                delay(refreshEvery)
                if (foreground) refreshBadge()
            }
        }
    }

    fun onIntent(intent: NotificationsIntent) {
        when (intent) {
            NotificationsIntent.Foreground -> { foreground = true; refresh() }
            NotificationsIntent.Background -> foreground = false
            NotificationsIntent.Visit -> loadPage(1)
            NotificationsIntent.Refresh -> refresh()
            NotificationsIntent.MarkAllRead -> markAllRead()
            is NotificationsIntent.Open -> open(intent.item)
            NotificationsIntent.Previous ->
                if (!state.value.loading && state.value.page > 1) loadPage(state.value.page - 1)
            NotificationsIntent.Next ->
                if (!state.value.loading && state.value.page < state.value.totalPages) loadPage(state.value.page + 1)
        }
    }

    private fun refresh() {
        if (state.value.loaded) loadPage(targetPage) else refreshBadge()
    }

    private fun refreshBadge() {
        if (badge?.isActive == true) return
        badge = viewModelScope.launch {
            when (val result = repository.page(1, 1)) {
                is NotificationRead.Loaded ->
                    mutable.update { it.copy(unread = result.value.unread, available = true) }
                NotificationRead.Unavailable ->
                    mutable.update { it.copy(unread = 0, available = false) }
            }
        }
    }

    private fun loadPage(page: Int) {
        request?.cancel()
        targetPage = page
        mutable.update { it.copy(loading = it.items.isEmpty(), refreshing = it.items.isNotEmpty()) }
        request = viewModelScope.launch {
            var requested = page
            while (true) {
                when (val result = repository.page(requested, PAGE_SIZE)) {
                    is NotificationRead.Loaded -> {
                        val data = result.value
                        val last = data.totalPages.coerceAtLeast(1)
                        if (requested > last) {
                            requested = last
                            targetPage = last
                            continue
                        }
                        mutable.update { it.copy(
                            items = data.items, unread = data.unread, available = true,
                            page = data.number, total = data.total, totalPages = data.totalPages,
                            loading = false, refreshing = false, loaded = true,
                        ) }
                    }
                    NotificationRead.Unavailable -> mutable.update { it.copy(
                        items = emptyList(), unread = 0, available = false,
                        page = 1, total = 0, totalPages = 0,
                        loading = false, refreshing = false, loaded = true,
                    ) }
                }
                break
            }
        }
    }

    private fun open(item: NotificationItem) {
        val current = state.value.items.firstOrNull { it.id == item.id } ?: item
        notificationLink(current.deepLink)?.let { links.trySend(it) }
        if (current.read) return
        mutable.update { state -> state.copy(
            items = state.items.map { if (it.id == item.id) it.copy(read = true) else it },
            unread = (state.unread - 1).coerceAtLeast(0),
        ) }
        viewModelScope.launch {
            if (repository.markRead(item.id) is Outcome.Failure) {
                mutable.update { state -> state.copy(
                    items = state.items.map { if (it.id == item.id) it.copy(read = false) else it },
                ) }
            }
            refreshBadge()
        }
    }

    private fun markAllRead() {
        if (state.value.markingAll || state.value.unread == 0 || !state.value.available) return
        val before = state.value.items
        mutable.update { it.copy(markingAll = true, items = it.items.map { item -> item.copy(read = true) }, unread = 0) }
        viewModelScope.launch {
            if (repository.markAllRead() is Outcome.Failure) {
                mutable.update { it.copy(items = before) }
            }
            refreshBadge()
            mutable.update { it.copy(markingAll = false) }
        }
    }

    private companion object {
        const val PAGE_SIZE = 10
    }
}
