package mx.edu.orizaba.nahuatlcorpus.collector.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationItem
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationPage
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationRead
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Role
import mx.edu.orizaba.nahuatlcorpus.collector.platform.PushRegistrar
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileRemindersTest {
    private val session = Session("owner", "Ana", "ana@example.invalid", setOf(Role.CONTRIBUTOR))

    @Test
    fun loadsTheReminderPreferenceOnInit() = withMain { store ->
        val inbox = FakeInbox()
        inbox.remindersResult = NotificationRead.Loaded(false)
        val model = profile(inbox).stored(store)
        runCurrent()
        assertEquals(false, model.state.value.reminders)
    }

    @Test
    fun hidesTheSwitchWhenTheNotificationServiceIsNotThere() = withMain { store ->
        val inbox = FakeInbox()
        inbox.remindersResult = NotificationRead.Unavailable
        val model = profile(inbox).stored(store)
        runCurrent()
        assertNull(model.state.value.reminders)
        model.onIntent(ProfileIntent.SetReminders(false))
        runCurrent()
        assertNull(model.state.value.reminders)
        assertEquals(0, inbox.setCalls)
    }

    @Test
    fun togglesOptimisticallyAndRevertsWithAMessageOnError() = withMain { store ->
        val inbox = FakeInbox()
        val gate = CompletableDeferred<Outcome<Boolean, ApiFailure>>()
        inbox.setResult = { gate.await() }
        val model = profile(inbox).stored(store)
        runCurrent()
        assertEquals(true, model.state.value.reminders)

        model.onIntent(ProfileIntent.SetReminders(false))
        runCurrent()
        assertEquals(false, model.state.value.reminders)
        assertTrue(model.state.value.changingReminders)
        assertFalse(model.state.value.remindersFailed)

        gate.complete(Outcome.Failure(ApiFailure.Transient("offline")))
        runCurrent()
        assertEquals(true, model.state.value.reminders)
        assertTrue(model.state.value.remindersFailed)
        assertFalse(model.state.value.changingReminders)
    }

    @Test
    fun keepsTheServerAnswerOnSuccess() = withMain { store ->
        val inbox = FakeInbox()
        val model = profile(inbox).stored(store)
        runCurrent()
        model.onIntent(ProfileIntent.SetReminders(false))
        runCurrent()
        assertEquals(false, model.state.value.reminders)
        assertFalse(model.state.value.remindersFailed)
        assertEquals(listOf(false), inbox.setValues)
        // Setting the same value again does not call the server.
        model.onIntent(ProfileIntent.SetReminders(false))
        runCurrent()
        assertEquals(1, inbox.setCalls)
    }

    @Test
    fun permissionIsRequestedOnlyWhenEnablingSucceeds() = withMain { store ->
        val inbox = FakeInbox().apply {
            remindersResult = NotificationRead.Loaded(false)
            setResult = { Outcome.Failure(ApiFailure.Transient("offline")) }
        }
        var requests = 0
        val model = profile(inbox, PushRegistrar { requests++ }).stored(store)
        runCurrent()
        model.onIntent(ProfileIntent.SetReminders(true))
        runCurrent()
        assertEquals(0, requests)
        inbox.setResult = { Outcome.Success(true) }
        model.onIntent(ProfileIntent.SetReminders(true))
        runCurrent()
        assertEquals(1, requests)
        inbox.setResult = { Outcome.Success(false) }
        model.onIntent(ProfileIntent.SetReminders(false))
        runCurrent()
        assertEquals(1, requests)
    }

    @Test
    fun releaseDialogLoadsAndClearsOnlyTheCurrentAccountsCode() = withMain { store ->
        val model = profile(FakeInbox(), code = "MEBDSXEJ").stored(store)
        model.onIntent(ProfileIntent.OpenRelease)
        runCurrent()
        assertEquals("MEBDSXEJ", model.state.value.releaseCode)
        model.onIntent(ProfileIntent.CloseRelease)
        assertNull(model.state.value.releaseCode)
        assertFalse(model.state.value.showRelease)
    }

    private fun profile(inbox: NotificationRepository, push: PushRegistrar = PushRegistrar.Disabled, code: String? = null): ProfileViewModel {
        val auth = object : AuthRepository {
            override val session = MutableStateFlow<Session?>(this@ProfileRemindersTest.session)
            override suspend fun login(email: String, password: String) = Outcome.Success(this@ProfileRemindersTest.session)
            override suspend fun currentReleaseCode(accountId: String) = code.takeIf { accountId == "owner" }
            override suspend fun logout() = Unit
        }
        val queue = object : SubmissionQueue {
            override fun submissions(accountId: String) = MutableStateFlow(emptyList<Nothing>())
            override suspend fun enqueue(accountId: String, draft: RecordingDraft) = Unit
            override suspend fun send(accountId: String, ids: Collection<String>) = Unit
            override suspend fun sendAll(accountId: String) = Unit
            override suspend fun retryNow(accountId: String, ids: Set<String>?) = Unit
        }
        return ProfileViewModel(session, auth, queue, AppVersion("0.1.0"), notifications = inbox, push = push)
    }

    private class FakeInbox : NotificationRepository {
        var remindersResult: NotificationRead<Boolean> = NotificationRead.Loaded(true)
        var setResult: suspend () -> Outcome<Boolean, ApiFailure> = { Outcome.Success(false) }
        val setValues = mutableListOf<Boolean>()
        var setCalls = 0

        override suspend fun page(page: Int, size: Int): NotificationRead<NotificationPage> =
            NotificationRead.Loaded(NotificationPage(emptyList(), 0, page, size, 0, 0))

        override suspend fun markRead(id: String): Outcome<NotificationItem, ApiFailure> =
            Outcome.Failure(ApiFailure.NotFound)

        override suspend fun markAllRead(): Outcome<Int, ApiFailure> = Outcome.Success(0)

        override suspend fun reminders(): NotificationRead<Boolean> = remindersResult

        override suspend fun setReminders(enabled: Boolean): Outcome<Boolean, ApiFailure> {
            setCalls++
            setValues += enabled
            return setResult()
        }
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
