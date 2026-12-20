package mx.edu.orizaba.nahuatlcorpus.collector.data.auth

import io.ktor.http.HttpMethod
import kotlin.time.Instant
import kotlin.io.encoding.Base64
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AccessTokens
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiResponse
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.jsonApiBody
import mx.edu.orizaba.nahuatlcorpus.shared.api.SessionAttributes
import mx.edu.orizaba.nahuatlcorpus.shared.api.UserAttributes
import mx.edu.orizaba.nahuatlcorpus.shared.api.sessionUserId
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiDocument
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiJson
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ResourceObject
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

/**
 * identity-service sessions: login, refresh-token rotation and logout. The tokens never leave this
 * class except as a bearer header; the UI only sees [Session].
 *
 * Refreshes are serialized: the server rotates the refresh token and revokes the whole family when an
 * old one is reused, so two concurrent refreshes would sign the contributor out.
 */
class RemoteAuthRepository(
    private val http: JsonApiHttp,
    private val store: TokenStore,
    private val io: CoroutineDispatcher,
    private val signer: DeviceSigner,
    private val pendingUploads: suspend (String) -> Int,
    private val logoutDevice: () -> ApiRequest? = { null },
    private val background: CoroutineScope? = null,
    private val now: () -> Instant,
) : AuthRepository {
    private val lock = Mutex()
    private val grants = MutableStateFlow(emptyMap<String, GrantResult.Granted>())
    private val accountLocks = mutableMapOf<String, Mutex>()
    private val stored = MutableStateFlow((store.load() ?: StoredAccounts.empty).withoutExpired())
    private val current = MutableStateFlow(stored.value.currentSession())
    private var loginGeneration = 0L
    private val starts = MutableStateFlow(stored.value.sessions.filterValues { it.roles.accountProfile() == AccountProfile.CONTRIBUTOR }
        .keys.associateWith { loginGeneration })
    internal val sessionStarts = starts.asStateFlow()
    private val savedAccounts = MutableStateFlow(stored.value.profiles())
    override val session: StateFlow<Session?> = current.asStateFlow()
    override val accounts: StateFlow<List<Session>> = savedAccounts.asStateFlow()
    val accountId: String? get() = current.value?.accountId

    fun hasSession(accountId: String): Boolean = stored.value.sessions[accountId]?.let { it.refreshExpiresAtMs > now().toEpochMilliseconds() } == true

    internal fun canUpload(accountId: String): Boolean = hasSession(accountId) &&
        stored.value.sessions[accountId]?.roles?.accountProfile() == AccountProfile.CONTRIBUTOR

    internal fun contributorTokensFor(accountId: String): AccessTokens = tokensFor(accountId, AccountProfile.CONTRIBUTOR)

    internal fun specialistTokensFor(accountId: String): AccessTokens = tokensFor(accountId, AccountProfile.SPECIALIST)

    fun tokensFor(accountId: String): AccessTokens = tokensFor(accountId, null)

    private fun tokensFor(accountId: String, profile: AccountProfile?): AccessTokens = object : AccessTokens {
        override val accountId: String = accountId
        override suspend fun current() = access(accountId, rejected = null, profile)
        override suspend fun renew(rejected: String) = access(accountId, rejected, profile)
    }

    override suspend fun switchAccount(accountId: String): Boolean = lock.withLock {
        val accounts = stored.value
        if (!hasSession(accountId)) {
            return@withLock false
        }
        persist(accounts.copy(current = accountId))
        true
    }

    override suspend fun currentReleaseCode(accountId: String): String? = withContext(io) {
        val accounts = stored.value
        if (accounts.current != accountId) return@withContext null
        val secret = accounts.sessions[accountId]?.deviceReleaseSecret ?: return@withContext null
        releaseCode(Base64.decode(secret), signer.deviceId, now().epochSeconds.floorDiv(3600L))
    }

    override suspend fun login(email: String, password: String): Outcome<Session, ApiFailure> =
        signIn(email, password, null) {}

    override suspend fun deviceLogin(email: String, password: String, releaseCode: String?): Outcome<Session, LoginFailure> {
        var conflict: LoginFailure.DeviceInUse? = null
        return when (val result = signIn(email, password, releaseCode) { conflict = it }) {
            is Outcome.Success -> result
            is Outcome.Failure -> Outcome.Failure(conflict ?: LoginFailure.Other(result.error))
        }
    }

    private suspend fun signIn(
        email: String,
        password: String,
        code: String?,
        onConflict: (LoginFailure.DeviceInUse) -> Unit,
    ): Outcome<Session, ApiFailure> {
        val address = email.trim()
        val body = withContext(io) {
            val id = signer.deviceId
            val signedAt = now().toString()
            val proof = signer.sign(proofMessage(id, address, signedAt))
            document {
                put("email", address)
                put("password", password)
                put("deviceId", id)
                put("deviceName", signer.name.take(80))
                put("devicePublicKey", Base64.encode(signer.publicKey))
                put("deviceSignedAt", signedAt)
                put("deviceProof", Base64.encode(proof))
                code?.let { put("releaseCode", it) }
            }
        }
        val response = http.send(ApiRequest(HttpMethod.Post, "/api/v1/sessions", jsonApiBody(body))) { status, doc ->
            // The shared error catalog currently discards unknown conflict codes.
            if (status == 409) doc?.errors?.firstOrNull { it.code == "DEVICE_IN_USE" }?.let {
                onConflict(deviceInUse(it.meta))
            }
        }
        val document = when (response) {
            is Outcome.Success -> response.value.document
            is Outcome.Failure -> return response
        }
        val signedIn = parse(document) ?: return Outcome.Failure(ApiFailure.Unexpected(201, null))
        if (signedIn.roles.accountProfile() == null) {
            revoke(signedIn)
            return Outcome.Failure(ApiFailure.Forbidden(ErrorCode.INSUFFICIENT_ROLE))
        }
        mutexFor(signedIn.accountId).withLock {
            lock.withLock {
                val accounts = stored.value
                val id = signedIn.accountId
                persist(StoredAccounts(id, accounts.sessions + (id to signedIn), accounts.grantPauses - id))
                grants.update { it - id }
                updateUploadStart(signedIn)
            }
        }
        return Outcome.Success(signedIn.toSession())
    }

    override suspend fun logout() {
        val id = accountId ?: return
        mutexFor(id).withLock {
            val ending = lock.withLock state@{
                val previous = stored.value.sessions[id] ?: return@state null
                forget(id)
                previous
            }
            if (ending != null) {
                if (ending.accessExpiresAtMs > now().toEpochMilliseconds()) {
                    logoutDevice()?.let { request ->
                        background?.launch { http.send(request, ending.accessToken) }
                    }
                }
                withContext(NonCancellable) { revoke(ending) }
            }
        }
    }

    private suspend fun revoke(ending: StoredSession) {
        val nowMs = now().toEpochMilliseconds()
        // A phone may have been idle past access expiry. Renew for DELETE without restoring local state.
        val valid = when {
            ending.accessExpiresAtMs > nowMs -> ending
            ending.refreshExpiresAtMs <= nowMs -> return
            else -> {
                val renewed = requestRefresh(ending).getOrNull() ?: return
                parse(renewed.document)?.takeIf { it.accountId == ending.accountId } ?: return
            }
        }
        val body = document { put("refreshToken", valid.refreshToken) }
        http.send(ApiRequest(HttpMethod.Delete, "/api/v1/sessions/current", jsonApiBody(body)), valid.accessToken)
    }

    private suspend fun mutexFor(id: String) = lock.withLock { accountLocks.getOrPut(id) { Mutex() } }

    private suspend fun access(id: String, rejected: String?, profile: AccountProfile?): Outcome<String, ApiFailure> =
        mutexFor(id).withLock {
            val session = stored.value.sessions[id] ?: return@withLock Outcome.Failure(ApiFailure.Unauthenticated)
            val nowMs = now().toEpochMilliseconds()
            when {
                session.refreshExpiresAtMs <= nowMs -> {
                    lock.withLock { forget(id) }
                    Outcome.Failure(ApiFailure.Unauthenticated)
                }
                profile != null && profile != session.roles.accountProfile() -> Outcome.Failure(ApiFailure.Unauthenticated)
                rejected != null && session.accessToken != rejected -> Outcome.Success(session.accessToken)
                rejected == null && session.accessExpiresAtMs - nowMs > EARLY_REFRESH_MS -> Outcome.Success(session.accessToken)
                else -> refresh(session, profile)
            }
        }

    /** Wait for logout (including DELETE) and serialize grant requests with login and refresh. */
    internal suspend fun uploadGrant(id: String, rejected: GrantResult.Granted?): GrantResult =
        mutexFor(id).withLock {
            if (hasSession(id)) return@withLock GrantResult.NeedSession
            val time = now()
            val pause = stored.value.grantPauses[id]
            if (pause == Long.MAX_VALUE) return@withLock GrantResult.NeedSession
            if (pause != null && pause > time.toEpochMilliseconds()) return@withLock GrantResult.Retry
            val cached = grants.value[id]
            if (cached != null && cached !== rejected && time < cached.expires && time < cached.until) {
                return@withLock cached
            }
            grants.update { it - id }
            when (val result = withContext(io) { http.requestGrant(id, signer, now()) }) {
                is GrantResult.Granted -> {
                    if (result.expires <= now() || result.until <= now()) return@withLock GrantResult.Retry
                    grants.update { it + (id to result) }
                    result
                }
                is GrantResult.Pause -> {
                    lock.withLock {
                        val accounts = stored.value
                        persist(accounts.copy(grantPauses = accounts.grantPauses + (id to result.untilMs)))
                    }
                    if (result.untilMs == Long.MAX_VALUE) GrantResult.NeedSession else GrantResult.Retry
                }
                else -> result
            }
        }

    private suspend fun requestRefresh(session: StoredSession): Outcome<ApiResponse, ApiFailure> {
        val count = pendingUploads(session.accountId)
        val body = document {
            put("refreshToken", session.refreshToken)
            put("pendingUploads", count.coerceAtLeast(0))
        }
        return http.send(ApiRequest(HttpMethod.Post, "/api/v1/sessions/refresh", jsonApiBody(body)))
    }

    /** Must hold the account mutex through the network call and update. */
    private suspend fun refresh(session: StoredSession, profile: AccountProfile?): Outcome<String, ApiFailure> {
        val id = session.accountId
        val response = requestRefresh(session)
        return withContext(NonCancellable) {
            when (response) {
                is Outcome.Success -> {
                    val renewed = parse(response.value.document)?.copy(deviceReleaseSecret = session.deviceReleaseSecret)
                        ?: return@withContext Outcome.Failure(ApiFailure.Unexpected(response.value.status, null))
                    if (renewed.accountId != id || renewed.roles.accountProfile() == null) {
                        lock.withLock { forget(id) }
                        Outcome.Failure(ApiFailure.Unauthenticated)
                    } else {
                        lock.withLock {
                            val accounts = stored.value
                            persist(accounts.copy(sessions = accounts.sessions + (id to renewed)))
                            if (renewed.roles.accountProfile() != session.roles.accountProfile()) updateUploadStart(renewed)
                        }
                        if (profile != null && profile != renewed.roles.accountProfile()) {
                            Outcome.Failure(ApiFailure.Unauthenticated)
                        } else Outcome.Success(renewed.accessToken)
                    }
                }
                is Outcome.Failure -> {
                    if (response.error == ApiFailure.Unauthenticated || response.error is ApiFailure.Forbidden) {
                        lock.withLock { forget(id) }
                        Outcome.Failure(ApiFailure.Unauthenticated)
                    } else response
                }
            }
        }
    }

    /** Must hold the state mutex. Only contributor accounts schedule uploads and announcements. */
    private fun updateUploadStart(session: StoredSession) {
        val id = session.accountId
        starts.value = if (session.roles.accountProfile() == AccountProfile.CONTRIBUTOR) {
            starts.value + (id to ++loginGeneration)
        } else starts.value - id
    }

    /** Must hold the state mutex. */
    private suspend fun forget(id: String) {
        val accounts = stored.value
        val remaining = accounts.sessions - id
        val next = accounts.current?.takeUnless { it == id } ?: remaining.keys.firstOrNull { hasSession(it) }
        persist(accounts.copy(current = next, sessions = remaining))
        starts.value = starts.value - id
    }

    private suspend fun persist(accounts: StoredAccounts) {
        if (stored.value == accounts) return
        withContext(NonCancellable) {
            withContext(io) { store.save(accounts) }
            stored.value = accounts
            savedAccounts.value = accounts.profiles()
            current.value = accounts.currentSession()
        }
    }

    private fun StoredAccounts.withoutExpired(): StoredAccounts {
        val nowMs = now().toEpochMilliseconds()
        val valid = sessions.filterValues { it.refreshExpiresAtMs > nowMs && it.roles.accountProfile() != null }
        return copy(current = current?.takeIf { it in valid } ?: valid.keys.firstOrNull(), sessions = valid)
    }

    private fun StoredAccounts.profiles() =
        sessions.values.filter { it.refreshExpiresAtMs > now().toEpochMilliseconds() }.map(StoredSession::toSession)

    private fun StoredAccounts.currentSession() = sessions[current]?.toSession()

    private fun parse(document: JsonApiDocument?): StoredSession? {
        val data = document?.data ?: return null
        return try {
            val resource = sessionJson.decodeFromJsonElement<ResourceObject<SessionAttributes>>(data)
            val tokens = resource.attributes ?: return null
            val userId = resource.sessionUserId().getOrNull()?.value ?: return null
            val user = document.included.orEmpty().firstOrNull { it.type == "users" && it.id == userId }
                ?.attributes?.let { JsonApiJson.decodeFromJsonElement<UserAttributes>(it as JsonElement) }
                ?: return null
            val attributes = (data as? JsonObject)?.get("attributes") as? JsonObject
            StoredSession(
                deviceReleaseSecret = (attributes?.get("deviceReleaseSecret") as? JsonPrimitive)?.contentOrNull,
                accountId = userId,
                fullname = user.fullname,
                defaultVariant = user.defaultVariant,
                email = user.email,
                roles = user.roles.orEmpty().toSet(),
                accessToken = tokens.accessToken,
                accessExpiresAtMs = Instant.parse(tokens.accessTokenExpiresAt).toEpochMilliseconds(),
                refreshToken = tokens.refreshToken,
                refreshExpiresAtMs = Instant.parse(tokens.refreshTokenExpiresAt).toEpochMilliseconds(),
            )
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun document(attributes: JsonObjectBuilder.() -> Unit): JsonApiDocument {
        val resource = buildJsonObject {
            put("type", "sessions")
            put("attributes", buildJsonObject(attributes))
        }
        return JsonApiDocument(data = resource)
    }

    private companion object {
        // The shared SessionAttributes model predates deviceReleaseSecret.
        val sessionJson = Json(JsonApiJson) { ignoreUnknownKeys = true }

        /** Refresh a little before expiry so a token does not expire on its way to the server. */
        const val EARLY_REFRESH_MS = 30_000L
    }
}
