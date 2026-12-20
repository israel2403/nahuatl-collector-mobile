package mx.edu.orizaba.nahuatlcorpus.collector.data.auth

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.http.HttpMethod
import kotlin.test.Test
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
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
    private val signer = FakeSigner()
    private val store = MemoryTokenStore()

    private fun repository(dispatcher: TestDispatcher) =
        RemoteAuthRepository(backend.http(), store, dispatcher, signer, { 3 }) { backend.now }

    @Test
    fun signsWireEmailAndRotatesOnlyTheSigningAccountsSecret() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val auth = repository(dispatcher)
        auth.login(" Ana@example.org ", "correcta")
        val attrs = requireNotNull(backend.sessionAttributes)
        attrs.getValue("email").jsonPrimitive.content shouldBe "Ana@example.org"
        attrs.getValue("deviceId").jsonPrimitive.content shouldBe signer.deviceId
        attrs.getValue("deviceName").jsonPrimitive.content shouldBe signer.name
        attrs.getValue("devicePublicKey").jsonPrimitive.content shouldBe "//4="
        attrs.getValue("deviceProof").jsonPrimitive.content shouldBe "+w=="
        attrs.getValue("deviceSignedAt").jsonPrimitive.content shouldBe backend.now.toString()
        signer.signed shouldBe "tepetl-device-login\n${signer.deviceId}\nAna@example.org\n${backend.now}"
        attrs.containsKey("releaseCode") shouldBe false
        val first = backend.releaseSecret
        store.value?.sessions?.get(backend.userId)?.deviceReleaseSecret shouldBe first
        auth.login("luis@example.org", "correcta")
        backend.releaseSecret = Base64.encode(ByteArray(32) { 42 })
        auth.login("ana@example.org", "correcta")
        backend.now += 20.minutes
        auth.tokensFor(backend.userId).current()
        backend.sessionAttributes?.get("pendingUploads")?.jsonPrimitive?.content shouldBe "3"
        val restored = requireNotNull(StoredAccounts.decode(StoredAccounts.encode(requireNotNull(store.value))))
        restored.sessions.getValue(backend.userId).deviceReleaseSecret shouldBe backend.releaseSecret
        restored.sessions.getValue(backend.secondUserId).deviceReleaseSecret shouldBe first
        repository(dispatcher).currentReleaseCode(backend.userId) shouldBe
            releaseCode(ByteArray(32) { 42 }, signer.deviceId, backend.now.epochSeconds / 3600)
        auth.logout()
        store.value?.sessions?.containsKey(backend.userId) shouldBe false
        auth.currentReleaseCode(backend.userId) shouldBe null
        auth.currentReleaseCode(backend.secondUserId) shouldNotBe null
    }

    @Test
    fun loginExposesTheProfileAndKeepsTokensOutOfTheSession() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))

        backend.defaultVariant = "otra"
        val result = auth.login(" ana@example.org ", "correcta")

        val session = result.shouldBeInstanceOf<Outcome.Success<Session>>().value
        session shouldBe Session(backend.userId, "Ana López", "ana@example.org", setOf(Role.CONTRIBUTOR), "otra")
        repository(StandardTestDispatcher(testScheduler)).session.value?.defaultVariant shouldBe "otra"
        auth.session.value shouldBe session
        store.value?.sessions?.get(backend.userId)?.accessToken shouldBe "access-1"
        store.value.toString().contains("access-1") shouldBe false
    }

    @Test
    fun specialistsCanRenewAndSwitchAccountsWithoutStartingContributorWork() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")
        val contributor = backend.userId
        auth.canUpload(contributor) shouldBe true
        backend.roles = listOf("SPECIALIST", "CONTRIBUTOR")
        auth.login("luis@example.org", "correcta")
        val specialist = backend.secondUserId

        auth.session.value?.profile shouldBe AccountProfile.SPECIALIST
        auth.sessionStarts.value.keys shouldBe setOf(contributor)
        auth.canUpload(specialist) shouldBe false
        auth.contributorTokensFor(specialist).current() shouldBe Outcome.Failure(ApiFailure.Unauthenticated)
        backend.roles = listOf("SPECIALIST")
        backend.now += 20.minutes
        auth.specialistTokensFor(specialist).current() shouldBe Outcome.Success("access-3")
        auth.switchAccount(contributor) shouldBe true
        auth.session.value?.profile shouldBe AccountProfile.CONTRIBUTOR
        auth.switchAccount(specialist) shouldBe true
        auth.session.value?.profile shouldBe AccountProfile.SPECIALIST
    }

    @Test
    fun accountWithoutEitherRoleIsRejected() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        backend.roles = listOf("ADMIN")
        auth.login("ana@example.org", "correcta") shouldBe Outcome.Failure(ApiFailure.Forbidden(
            mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode.INSUFFICIENT_ROLE))
        auth.session.value shouldBe null
        auth.sessionStarts.value shouldBe emptyMap()
    }

    @Test
    fun changingFromContributorToSpecialistOnRefreshStopsUploadCredentials() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")
        backend.roles = listOf("SPECIALIST")
        backend.now += 20.minutes
        auth.contributorTokensFor(backend.userId).current() shouldBe Outcome.Failure(ApiFailure.Unauthenticated)
        auth.canUpload(backend.userId) shouldBe false
        auth.sessionStarts.value shouldBe emptyMap()
        auth.session.value?.profile shouldBe AccountProfile.SPECIALIST
    }

    @Test
    fun wrongPasswordIsUnauthenticatedAndStoresNothing() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))

        auth.login("ana@example.org", "otra") shouldBe Outcome.Failure(ApiFailure.Unauthenticated)

        auth.session.value shouldBe null
        store.value?.sessions.orEmpty() shouldBe emptyMap()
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

        val tokens = List(5) { async { auth.tokensFor(backend.userId).current() } }.awaitAll()

        backend.refreshCalls shouldBe 1
        tokens.toSet() shouldBe setOf(Outcome.Success("access-2"))
        store.value?.sessions?.get(backend.userId)?.refreshToken shouldBe "refresh-2"
    }

    @Test
    fun aRejectedRefreshSignsOutLocally() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")
        backend.refreshToken = null // revoked on the server
        backend.now += 20.minutes

        auth.tokensFor(backend.userId).current() shouldBe Outcome.Failure(ApiFailure.Unauthenticated)

        auth.session.value shouldBe null
        store.value?.sessions.orEmpty() shouldBe emptyMap()
    }

    @Test
    fun anOfflineRefreshKeepsTheSession() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")
        backend.now += 20.minutes
        backend.failures["POST /api/v1/sessions/refresh"] = ArrayDeque(listOf(503))

        auth.tokensFor(backend.userId).current().shouldBeInstanceOf<Outcome.Failure<ApiFailure>>().error.shouldBeInstanceOf<ApiFailure.Transient>()

        auth.session.value shouldNotBe null
        auth.tokensFor(backend.userId).current() shouldBe Outcome.Success("access-2")
    }

    @Test
    fun aTokenRejectedByTheApiIsRenewedAndTheRequestRepeated() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")
        backend.validAccess.clear() // e.g. roles changed: the server no longer accepts this token
        val api = AuthorizedApi(backend.http(), { auth.accountId }, auth::tokensFor)

        val response = api.send(ApiRequest(HttpMethod.Get, "/api/v1/catalog/categories"))

        response.shouldBeInstanceOf<Outcome.Success<*>>()
        backend.requests.takeLast(3) shouldContainExactly listOf(
            "GET /api/v1/catalog/categories", "POST /api/v1/sessions/refresh", "GET /api/v1/catalog/categories",
        )
    }

    @Test
    fun logoutAfterAccessExpiryStillFreesThePhone() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")
        backend.now += 20.minutes
        auth.logout()
        backend.revoked shouldContainExactly listOf("refresh-2")
        store.value?.sessions.orEmpty() shouldBe emptyMap()
        auth.session.value shouldBe null
    }

    @Test
    fun logoutRevokesTheRefreshTokenAndForgetsEverything() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")

        auth.logout()

        backend.revoked shouldContainExactly listOf("refresh-1")
        auth.session.value shouldBe null
        store.value?.sessions.orEmpty() shouldBe emptyMap()
    }

    @Test
    fun storesTwoAccountsAndLogoutKeepsTheOtherAcrossRestart() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val auth = repository(dispatcher)
        auth.login("ana@example.org", "correcta")
        auth.login("luis@example.org", "correcta")

        auth.accountId shouldBe backend.secondUserId
        auth.accounts.value.map { it.accountId } shouldContainExactly listOf(backend.userId, backend.secondUserId)
        auth.switchAccount(backend.userId) shouldBe true
        repository(dispatcher).accountId shouldBe backend.userId
        auth.logout()

        backend.revoked shouldContainExactly listOf("refresh-1")
        auth.accountId shouldBe backend.secondUserId
        val restored = repository(dispatcher)
        restored.accountId shouldBe backend.secondUserId
        restored.tokensFor(backend.secondUserId).current() shouldBe Outcome.Success("access-2")
        restored.tokensFor(backend.userId).current() shouldBe Outcome.Failure(ApiFailure.Unauthenticated)
    }

    @Test
    fun refreshRefusalForBackgroundAccountKeepsTheActiveAccount() = runTest {
        for (status in listOf(401, 403)) {
            val auth = repository(StandardTestDispatcher(testScheduler))
            auth.login("ana@example.org", "correcta")
            auth.login("luis@example.org", "correcta")
            backend.now += 20.minutes
            backend.failures["POST /api/v1/sessions/refresh"] = ArrayDeque(listOf(status))

            auth.tokensFor(backend.userId).current() shouldBe Outcome.Failure(ApiFailure.Unauthenticated)

            auth.accountId shouldBe backend.secondUserId
            store.value?.sessions?.keys shouldBe setOf(backend.secondUserId)
            auth.tokensFor(backend.secondUserId).current().shouldBeInstanceOf<Outcome.Success<String>>()
        }
    }

    @Test
    fun migratesLegacySingleSessionPayloadAndRedactsAccountStore() {
        val legacy = """{"accountId":"old","fullname":"Ana","email":"ana@example.org","roles":["CONTRIBUTOR"],
            "accessToken":"old-access","accessExpiresAtMs":100,"refreshToken":"old-refresh","refreshExpiresAtMs":200}"""
        var rewritten: StoredAccounts? = null
        val accounts = requireNotNull(StoredAccounts.decode(legacy) { rewritten = it })

        rewritten shouldBe accounts
        accounts.current shouldBe "old"
        accounts.sessions.getValue("old").refreshToken shouldBe "old-refresh"
        val encoded = StoredAccounts.encode(accounts)
        StoredAccounts.decode(encoded) { error("already migrated") } shouldBe accounts
        accounts.toString().contains("old-refresh") shouldBe false
    }

    @Test
    fun logoutOfflineStillForgetsTheSession() = runTest {
        val auth = repository(StandardTestDispatcher(testScheduler))
        auth.login("ana@example.org", "correcta")
        backend.failures["DELETE /api/v1/sessions/current"] = ArrayDeque(listOf(503))

        auth.logout()

        auth.session.value shouldBe null
        store.value?.sessions.orEmpty() shouldBe emptyMap()
    }
}
