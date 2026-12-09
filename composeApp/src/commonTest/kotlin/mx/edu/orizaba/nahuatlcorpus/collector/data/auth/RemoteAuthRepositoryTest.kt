package mx.edu.orizaba.nahuatlcorpus.collector.data.auth

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.http.HttpMethod
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.runTest
import mx.edu.orizaba.nahuatlcorpus.collector.data.FakeBackend
import mx.edu.orizaba.nahuatlcorpus.collector.data.MemoryTokenStore
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Role
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

class RemoteAuthRepositoryTest {
    private val backend = FakeBackend()
    private val store = MemoryTokenStore()

    private fun repository(dispatcher: TestDispatcher) =
        RemoteAuthRepository(backend.http(), store, dispatcher, { backend.now })

    @Test
    fun loginExposesTheProfileAndKeepsTokensOutOfTheSession() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))

        val result = auth.login(" ana@example.org ", "correcta")

        val session = result.shouldBeInstanceOf<Outcome.Success<Session>>().value
        session shouldBe Session(backend.userId, "Ana López", "ana@example.org", setOf(Role.CONTRIBUTOR))
        auth.session.value shouldBe session
        store.value?.accessToken shouldBe "access-1"
        store.value.toString().contains("access-1") shouldBe false
    }

    @Test
    fun wrongPasswordIsUnauthenticatedAndStoresNothing() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))

        auth.login("ana@example.org", "otra") shouldBe Outcome.Failure(ApiFailure.Unauthenticated)

        auth.session.value shouldBe null
        store.value shouldBe null
    }

    @Test
    fun aRestartRestoresTheSessionWithoutNetwork() = runTest {
        repository(StandardTestDispatcher(testScheduler)).login("ana@example.org", "correcta")
        val requestsBefore = backend.requests.size

        val restarted = repository(StandardTestDispatcher(testScheduler))

        restarted.session.value?.accountId shouldBe backend.userId
        backend.requests.size shouldBe requestsBefore
    }

    @Test
    fun concurrentCallsWithAnExpiredTokenRefreshOnlyOnce() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")
        backend.now += 20.minutes

        val tokens = List(5) { async { auth.current() } }.awaitAll()

        backend.refreshCalls shouldBe 1
        tokens.toSet() shouldBe setOf(Outcome.Success("access-2"))
        store.value?.refreshToken shouldBe "refresh-2"
    }

    @Test
    fun aRejectedRefreshSignsOutLocally() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")
        backend.refreshToken = null // revoked on the server
        backend.now += 20.minutes

        auth.current() shouldBe Outcome.Failure(ApiFailure.Unauthenticated)

        auth.session.value shouldBe null
        store.value shouldBe null
    }

    @Test
    fun anOfflineRefreshKeepsTheSession() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")
        backend.now += 20.minutes
        backend.failures["POST /api/v1/sessions/refresh"] = ArrayDeque(listOf(503))

        auth.current().shouldBeInstanceOf<Outcome.Failure<ApiFailure>>().error.shouldBeInstanceOf<ApiFailure.Transient>()

        auth.session.value shouldNotBe null
        auth.current() shouldBe Outcome.Success("access-2")
    }

    @Test
    fun aTokenRejectedByTheApiIsRenewedAndTheRequestRepeated() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")
        backend.validAccess.clear() // e.g. roles changed: the server no longer accepts this token
        val api = AuthorizedApi(backend.http(), auth)

        val response = api.send(ApiRequest(HttpMethod.Get, "/api/v1/catalog/categories"))

        response.shouldBeInstanceOf<Outcome.Success<*>>()
        backend.requests.takeLast(3) shouldContainExactly listOf(
            "GET /api/v1/catalog/categories", "POST /api/v1/sessions/refresh", "GET /api/v1/catalog/categories",
        )
    }

    @Test
    fun logoutRevokesTheRefreshTokenAndForgetsEverything() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")

        auth.logout()

        backend.revoked shouldContainExactly listOf("refresh-1")
        auth.session.value shouldBe null
        store.value shouldBe null
    }

    @Test
    fun logoutOfflineStillForgetsTheSession() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")
        backend.failures["DELETE /api/v1/sessions/current"] = ArrayDeque(listOf(503))

        auth.logout()

        auth.session.value shouldBe null
        store.value shouldBe null
    }
}
