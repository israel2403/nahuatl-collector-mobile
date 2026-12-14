package mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationItem
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationPage
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationRead
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationRepository
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationsViewModelTest {
    @Test
    fun loadsTheUnreadBadgeOnInitAndHidesItWhenTheServiceIsMissing() = withMain { store ->
        val inbox = FakeInbox()
        inbox.pages = { page, size -> NotificationRead.Loaded(pageOf(emptyList(), unread = 3, number = page, size = size)) }
        val model = NotificationsViewModel(inbox).stored(store)
        runCurrent()
        assertEquals(3, model.state.value.unread)
        assertTrue(model.state.value.available)

        inbox.pages = { _, _ -> NotificationRead.Unavailable }
        model.onIntent(NotificationsIntent.Refresh)
        runCurrent()
        assertEquals(0, model.state.value.unread)
        assertTrue(!model.state.value.available)
    }

    @Test
    fun visitLoadsTheFirstPageAndPagingStaysWithinBounds() = withMain { store ->
        val inbox = FakeInbox()
        val all = (1..12).map { item("n$it") }
        inbox.pages = { page, size ->
            val from = (page - 1) * size
            NotificationRead.Loaded(pageOf(all.drop(from).take(size), unread = 2, number = page, size = size,
                total = all.size, totalPages = 2))
        }
        val model = NotificationsViewModel(inbox).stored(store)
        runCurrent()
        model.onIntent(NotificationsIntent.Visit)
        runCurrent()
        assertEquals(10, model.state.value.items.size)
        assertEquals(1, model.state.value.page)
        assertEquals(2, model.state.value.totalPages)
        assertTrue(model.state.value.loaded)

        model.onIntent(NotificationsIntent.Next)
        runCurrent()
        assertEquals(2, model.state.value.page)
        assertEquals(2, model.state.value.items.size)
        model.onIntent(NotificationsIntent.Next)
        runCurrent()
        assertEquals(2, model.state.value.page)
        model.onIntent(NotificationsIntent.Previous)
        runCurrent()
        assertEquals(1, model.state.value.page)
        model.onIntent(NotificationsIntent.Previous)
        runCurrent()
        assertEquals(1, model.state.value.page)

        // A foreground refresh reloads the current page, not page 1.
        model.onIntent(NotificationsIntent.Next)
        runCurrent()
        model.onIntent(NotificationsIntent.Foreground)
        runCurrent()
        assertEquals(2, model.state.value.page)
        assertEquals(listOf(1 to 1, 1 to 10, 2 to 10, 1 to 10, 2 to 10, 2 to 10), inbox.pageCalls)
    }

    @Test
    fun refreshPastTheEndFallsBackToTheLastPage() = withMain { store ->
        val inbox = FakeInbox()
        var totalPages = 3
        inbox.pages = { page, size ->
            NotificationRead.Loaded(pageOf(listOf(item("n$page")), unread = 1, number = page, size = size,
                total = totalPages * 10, totalPages = totalPages))
        }
        val model = NotificationsViewModel(inbox).stored(store)
        runCurrent()
        model.onIntent(NotificationsIntent.Visit)
        runCurrent()
        model.onIntent(NotificationsIntent.Next)
        runCurrent()
        model.onIntent(NotificationsIntent.Next)
        runCurrent()
        assertEquals(3, model.state.value.page)
        totalPages = 1
        model.onIntent(NotificationsIntent.Refresh)
        runCurrent()
        assertEquals(1, model.state.value.page)
    }

    @Test
    fun openMarksReadOptimisticallyEmitsTheLinkAndRevertsOnFailure() = withMain { store ->
        val inbox = FakeInbox()
        val unread = item("n1", read = false, link = "tepetl://registros/abc")
        inbox.pages = { page, size -> NotificationRead.Loaded(pageOf(listOf(unread), unread = 1, number = page, size = size)) }
        val gate = CompletableDeferred<Outcome<NotificationItem, ApiFailure>>()
        inbox.readResult = { gate.await() }
        val model = NotificationsViewModel(inbox).stored(store)
        runCurrent()
        model.onIntent(NotificationsIntent.Visit)
        runCurrent()

        model.effects.test {
            model.onIntent(NotificationsIntent.Open(unread))
            assertEquals(NotificationLink.Record("abc"), awaitItem())
        }
        runCurrent()
        assertTrue(model.state.value.items.single().read)
        assertEquals(0, model.state.value.unread)
        assertEquals(listOf("n1"), inbox.marked)

        gate.complete(Outcome.Failure(ApiFailure.Transient("offline")))
        runCurrent()
        assertTrue(!model.state.value.items.single().read)
    }

    @Test
    fun unknownLinksOnlyMarkReadAndReadItemsStillNavigate() = withMain { store ->
        val inbox = FakeInbox()
        val stranger = item("n1", link = "https://example.org/other")
        val already = item("n2", read = true, link = "tepetl://inicio")
        inbox.pages = { page, size -> NotificationRead.Loaded(pageOf(listOf(stranger, already), unread = 1, number = page, size = size)) }
        val model = NotificationsViewModel(inbox).stored(store)
        runCurrent()
        model.onIntent(NotificationsIntent.Visit)
        runCurrent()
        model.effects.test {
            model.onIntent(NotificationsIntent.Open(stranger))
            expectNoEvents()
            // A read item is not marked again, but its link still opens.
            model.onIntent(NotificationsIntent.Open(already))
            assertEquals(NotificationLink.Home, awaitItem())
        }
        runCurrent()
        assertEquals(listOf("n1"), inbox.marked)
        assertTrue(model.state.value.items.first().read)
    }

    @Test
    fun markAllReadIsOptimisticAndRevertsOnFailure() = withMain { store ->
        val inbox = FakeInbox()
        val items = listOf(item("n1"), item("n2", read = true))
        inbox.pages = { page, size -> NotificationRead.Loaded(pageOf(items, unread = 1, number = page, size = size)) }
        val gate = CompletableDeferred<Outcome<Int, ApiFailure>>()
        inbox.allResult = { gate.await() }
        val model = NotificationsViewModel(inbox).stored(store)
        runCurrent()
        model.onIntent(NotificationsIntent.Visit)
        runCurrent()

        model.onIntent(NotificationsIntent.MarkAllRead)
        runCurrent()
        assertTrue(model.state.value.items.all { it.read })
        assertEquals(0, model.state.value.unread)
        assertTrue(model.state.value.markingAll)
        model.onIntent(NotificationsIntent.MarkAllRead)
        runCurrent()
        assertEquals(1, inbox.allCalls)

        gate.complete(Outcome.Failure(ApiFailure.Transient("offline")))
        runCurrent()
        assertEquals(items, model.state.value.items)
        assertTrue(!model.state.value.markingAll)
    }

    @Test
    fun theBadgeRefreshesEveryHourWhileOpenAndPausesInBackground() = withMain { store ->
        val inbox = FakeInbox()
        val model = NotificationsViewModel(inbox).stored(store)
        runCurrent()
        assertEquals(1, inbox.pageCalls.size)
        advanceTimeBy(60.minutes)
        runCurrent()
        assertEquals(2, inbox.pageCalls.size)
        model.onIntent(NotificationsIntent.Background)
        advanceTimeBy(120.minutes)
        runCurrent()
        assertEquals(2, inbox.pageCalls.size)
        model.onIntent(NotificationsIntent.Foreground)
        runCurrent()
        assertEquals(3, inbox.pageCalls.size)
    }

    @Test
    fun onlyKnownDeepLinksAreFollowed() {
        assertEquals(NotificationLink.Home, notificationLink("tepetl://inicio"))
        assertEquals(NotificationLink.Record("abc"), notificationLink("tepetl://registros/abc"))
        assertNull(notificationLink("tepetl://registros/"))
        assertNull(notificationLink("tepetl://registros/a/b"))
        assertNull(notificationLink("tepetl://otra"))
        assertNull(notificationLink("https://example.org"))
        assertNull(notificationLink(null))
    }

    private fun item(id: String, read: Boolean = false, link: String? = null) =
        NotificationItem(id, "Título $id", "Cuerpo $id", link, "2026-12-08T12:00:00Z", read)

    private fun pageOf(
        items: List<NotificationItem>, unread: Int, number: Int, size: Int,
        total: Int = items.size, totalPages: Int = if (total == 0) 0 else (total - 1) / size + 1,
    ) = NotificationPage(items, unread, number, size, total, totalPages)

    private class FakeInbox : NotificationRepository {
        var pages: (Int, Int) -> NotificationRead<NotificationPage> = { page, size ->
            NotificationRead.Loaded(NotificationPage(emptyList(), 0, page, size, 0, 0))
        }
        var readResult: suspend () -> Outcome<NotificationItem, ApiFailure> =
            { Outcome.Success(NotificationItem("n1", "T", "C", null, "2026-12-08T12:00:00Z", true)) }
        var allResult: suspend () -> Outcome<Int, ApiFailure> = { Outcome.Success(1) }
        val pageCalls = mutableListOf<Pair<Int, Int>>()
        val marked = mutableListOf<String>()
        var allCalls = 0

        override suspend fun page(page: Int, size: Int): NotificationRead<NotificationPage> {
            pageCalls += page to size
            return pages(page, size)
        }

        override suspend fun markRead(id: String): Outcome<NotificationItem, ApiFailure> {
            marked += id
            return readResult()
        }

        override suspend fun markAllRead(): Outcome<Int, ApiFailure> {
            allCalls++
            return allResult()
        }

        override suspend fun reminders(): NotificationRead<Boolean> = NotificationRead.Loaded(true)
        override suspend fun setReminders(enabled: Boolean): Outcome<Boolean, ApiFailure> = Outcome.Success(enabled)
    }

    private fun <T : ViewModel> T.stored(owner: ViewModelStore): T = also { owner.put("model", it) }

    private fun withMain(block: suspend TestScope.(ViewModelStore) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try { block(owner) } finally {
            owner.clear()
            Dispatchers.resetMain()
        }
    }
}
