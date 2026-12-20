package mx.edu.orizaba.nahuatlcorpus.collector.feature.login

import app.cash.turbine.test
import kotlinx.serialization.json.jsonPrimitive
import mx.edu.orizaba.nahuatlcorpus.collector.data.FakeBackend
import mx.edu.orizaba.nahuatlcorpus.collector.data.MemoryTokenStore
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.FakeSigner
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.RemoteAuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.LoginFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Role
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {
    @Test
    fun conflictRetryHandlesMissingMetadataWrongCodeAndSuccess() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val backend = FakeBackend()
            val auth = RemoteAuthRepository(backend.http(), MemoryTokenStore(), dispatcher, FakeSigner(), { 0 }) { backend.now }
            val model = LoginViewModel(auth)
            backend.refusals["POST /api/v1/sessions"] = ArrayDeque(listOf(
                FakeBackend.Refusal(409, "DEVICE_IN_USE"),
                FakeBackend.Refusal(409, "DEVICE_IN_USE",
                    """{"deviceName":"Moto","lastSeenAt":"${backend.now}","pendingUploads":2}"""),
            ))
            suspend fun submit() {
                model.onIntent(LoginIntent.Submit)
                model.state.first { !it.busy }
            }
            suspend fun login() {
                model.onIntent(LoginIntent.Email("ana@example.org"))
                model.onIntent(LoginIntent.Password("correcta"))
                submit()
            }
            login()
            assertEquals(LoginFailure.DeviceInUse(null, null, 0), model.state.value.otherDevice)
            model.onIntent(LoginIntent.CancelTransfer)
            assertEquals("", model.state.value.password)
            assertEquals("", model.state.value.email)
            login()
            val device = LoginFailure.DeviceInUse("Moto", backend.now, 2)
            assertEquals(device, model.state.value.otherDevice)
            model.onIntent(LoginIntent.Code("0000-0000"))
            submit()
            assertEquals(LoginProblem.InvalidCode, model.state.value.problem)
            assertEquals(device, model.state.value.otherDevice)
            model.onIntent(LoginIntent.Code(" mebd-sxej "))
            submit()
            assertEquals("MEBDSXEJ", backend.sessionAttributes?.get("releaseCode")?.jsonPrimitive?.content)
            assertEquals(backend.userId, auth.accountId)
            assertNull(model.state.value.otherDevice)
            assertEquals("", model.state.value.password)
            assertEquals("", model.state.value.releaseCode)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun successClearsPasswordAndExposesSession() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val session = Session("account", "Demo", "demo@example.invalid", setOf(Role.CONTRIBUTOR))
            val auth = StubAuth(Outcome.Success(session))
            val model = LoginViewModel(auth)
            model.state.test {
                awaitItem()
                model.enterCredentials()
                model.onIntent(LoginIntent.Submit)
                assertEquals(true, expectMostRecentItem().busy)
                runCurrent()
                val state = expectMostRecentItem()
                assertFalse(state.busy)
                assertEquals("", state.password)
                assertNull(state.problem)
                assertEquals(session, auth.session.value)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun acceptsSpecialistOnlyAccountsAndRejectsAccountsWithoutEitherRole() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for (role in listOf(Role.SPECIALIST, Role.ADMIN)) {
                val session = Session("account", "Demo", "demo@example.invalid", setOf(role))
                val auth = StubAuth(Outcome.Success(session))
                val model = LoginViewModel(auth)
                model.enterCredentials()
                model.onIntent(LoginIntent.Submit)
                runCurrent()
                if (role == Role.SPECIALIST) {
                    assertEquals(session, auth.session.value)
                    assertNull(model.state.value.problem)
                } else {
                    assertNull(auth.session.value)
                    assertEquals(LoginProblem.ContributorOnly, model.state.value.problem)
                }
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun countsUnsentRecordsWhoseAccountIsNoLongerSignedIn() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val saved = Session("saved", "Ana", "ana@example.invalid", setOf(Role.CONTRIBUTOR))
            val signedIn = MutableStateFlow(listOf(saved))
            val auth = object : AuthRepository {
                override val session = MutableStateFlow<Session?>(null)
                override val accounts = signedIn
                override suspend fun login(email: String, password: String): Outcome<Session, ApiFailure> = error("unused")
                override suspend fun logout() = Unit
            }
            val status = MutableStateFlow(mx.edu.orizaba.nahuatlcorpus.collector.data.upload.GrantStatus())
            val owners = MutableStateFlow(listOf("expired", "expired", "saved"))
            val queue = object : SubmissionQueue {
                override fun grantStatus() = status
                override fun unsentOwners() = owners
                override suspend fun enqueue(accountId: String, draft: RecordingDraft) = Unit
                override fun submissions(accountId: String) = MutableStateFlow(emptyList<Submission>())
                override suspend fun retryNow(accountId: String, ids: Set<String>?) = Unit
                override suspend fun send(accountId: String, ids: Collection<String>) = Unit
                override suspend fun sendAll(accountId: String) = Unit
            }
            val model = LoginViewModel(auth, queue)
            runCurrent()
            status.value = status.value.copy(ended = true)
            runCurrent()
            assertEquals(true, model.state.value.grant.ended)
            assertEquals(2, model.state.value.unsentWithoutSession, "the signed-in account's record is not counted")

            signedIn.value = emptyList()
            runCurrent()
            assertEquals(3, model.state.value.unsentWithoutSession)
            owners.value = emptyList()
            runCurrent()
            assertEquals(0, model.state.value.unsentWithoutSession)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun offersStoredAccountsAndContinuesWithoutSubmittingCredentials() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val saved = Session("saved", "Ana", "ana@example.invalid", setOf(Role.CONTRIBUTOR))
            val auth = object : AuthRepository {
                override val session = MutableStateFlow<Session?>(null)
                override val accounts = MutableStateFlow(listOf(saved))
                override suspend fun login(email: String, password: String): Outcome<Session, ApiFailure> =
                    error("A stored account does not need a password")
                override suspend fun switchAccount(accountId: String): Boolean {
                    session.value = accounts.value.singleOrNull { it.accountId == accountId }
                    return session.value != null
                }
                override suspend fun logout() = Unit
            }
            val model = LoginViewModel(auth)
            runCurrent()
            assertEquals(listOf(saved), model.state.value.accounts)
            model.onIntent(LoginIntent.ContinueAs(saved.accountId))
            runCurrent()
            assertEquals(saved, auth.session.value)
            assertFalse(model.state.value.busy)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun mapsLoginFailures() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val cases = mapOf(
                ApiFailure.Unauthenticated to LoginProblem.InvalidCredentials,
                ApiFailure.Forbidden(ErrorCode.ACCOUNT_DISABLED) to LoginProblem.Disabled,
                ApiFailure.Forbidden(ErrorCode.INSUFFICIENT_ROLE) to LoginProblem.ContributorOnly,
                ApiFailure.RateLimited(61.seconds) to LoginProblem.RateLimited(2),
                ApiFailure.RateLimited(null) to LoginProblem.RateLimited(null),
                ApiFailure.Transient("offline") to LoginProblem.Offline,
                ApiFailure.Unexpected(418, null) to LoginProblem.Unexpected,
            )
            for ((failure, expected) in cases) {
                val model = LoginViewModel(StubAuth(Outcome.Failure(failure)))
                model.enterCredentials()
                model.onIntent(LoginIntent.Submit)
                runCurrent()
                assertEquals(expected, model.state.value.problem)
            }
            val model = LoginViewModel(StubAuth(Outcome.Failure(ApiFailure.Unauthenticated)))
            model.onIntent(LoginIntent.Submit)
            assertEquals(LoginProblem.MissingFields, model.state.value.problem)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun LoginViewModel.enterCredentials() {
        onIntent(LoginIntent.Email("demo@example.invalid"))
        onIntent(LoginIntent.Password("demo-password"))
    }
}

internal class StubAuth(private val outcome: Outcome<Session, ApiFailure>) : AuthRepository {
    override val session = MutableStateFlow<Session?>(null)
    override suspend fun login(email: String, password: String): Outcome<Session, ApiFailure> {
        if (outcome is Outcome.Success) session.value = outcome.value
        return outcome
    }
    override suspend fun logout() { session.value = null }
}
