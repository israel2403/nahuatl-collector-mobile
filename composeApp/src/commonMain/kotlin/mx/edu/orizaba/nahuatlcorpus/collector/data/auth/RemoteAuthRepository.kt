package mx.edu.orizaba.nahuatlcorpus.collector.data.auth

import io.ktor.http.HttpMethod
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.jsonApiBody
import mx.edu.orizaba.nahuatlcorpus.shared.api.SessionAttributes
import mx.edu.orizaba.nahuatlcorpus.shared.api.UserAttributes
import mx.edu.orizaba.nahuatlcorpus.shared.api.sessionUserId
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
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
    private val now: () -> Instant,
) : AuthRepository, AccessTokens {
    private val lock = Mutex()
    private var stored: StoredSession? = store.load()?.takeIf { it.refreshExpiresAtMs > now().toEpochMilliseconds() }
    private val current = MutableStateFlow(stored?.toSession())
    override val session: StateFlow<Session?> = current.asStateFlow()
    override val accountId: String? get() = current.value?.accountId

    override suspend fun login(email: String, password: String): Outcome<Session, ApiFailure> {
        val body = document { put("email", email.trim()); put("password", password) }
        val response = http.send(ApiRequest(HttpMethod.Post, "/api/v1/sessions", jsonApiBody(body)))
        val document = when (response) {
            is Outcome.Success -> response.value.document
            is Outcome.Failure -> return response
        }
        val signedIn = parse(document) ?: return Outcome.Failure(ApiFailure.Unexpected(201, null))
        lock.withLock { remember(signedIn) }
        return Outcome.Success(signedIn.toSession())
    }

    override suspend fun logout() {
        val ending = lock.withLock {
            val previous = stored
            forget()
            previous
        } ?: return
        // Best effort: the refresh token is useless once forgotten here; revoking it also ends the family.
        if (ending.accessExpiresAtMs > now().toEpochMilliseconds()) {
            val body = document { put("refreshToken", ending.refreshToken) }
            http.send(ApiRequest(HttpMethod.Delete, "/api/v1/sessions/current", jsonApiBody(body)), ending.accessToken)
        }
    }

    override suspend fun current(): Outcome<String, ApiFailure> = lock.withLock {
        val session = stored ?: return@withLock Outcome.Failure(ApiFailure.Unauthenticated)
        if (session.accessExpiresAtMs - now().toEpochMilliseconds() > EARLY_REFRESH_MS) {
            Outcome.Success(session.accessToken)
        } else refresh(session)
    }

    override suspend fun renew(rejected: String): Outcome<String, ApiFailure> = lock.withLock {
        val session = stored ?: return@withLock Outcome.Failure(ApiFailure.Unauthenticated)
        if (session.accessToken != rejected) Outcome.Success(session.accessToken) else refresh(session)
    }

    /** Must hold [lock]. */
    private suspend fun refresh(session: StoredSession): Outcome<String, ApiFailure> {
        val body = document { put("refreshToken", session.refreshToken) }
        return when (val response = http.send(ApiRequest(HttpMethod.Post, "/api/v1/sessions/refresh", jsonApiBody(body)))) {
            is Outcome.Success -> {
                val renewed = parse(response.value.document)
                    ?: return Outcome.Failure(ApiFailure.Unexpected(response.value.status, null))
                if (renewed.accountId != session.accountId) {
                    forget()
                    return Outcome.Failure(ApiFailure.Unauthenticated)
                }
                remember(renewed)
                Outcome.Success(renewed.accessToken)
            }
            is Outcome.Failure -> {
                // 401: expired, revoked or reused refresh token. 403: the account was disabled.
                if (response.error == ApiFailure.Unauthenticated || response.error is ApiFailure.Forbidden) {
                    forget()
                    Outcome.Failure(ApiFailure.Unauthenticated)
                } else response
            }
        }
    }

    private suspend fun remember(session: StoredSession) {
        withContext(io) { store.save(session) }
        stored = session
        current.value = session.toSession()
    }

    private suspend fun forget() {
        stored = null
        current.value = null
        withContext(io) { store.clear() }
    }

    private fun parse(document: JsonApiDocument?): StoredSession? {
        val data = document?.data ?: return null
        return try {
            val resource = JsonApiJson.decodeFromJsonElement<ResourceObject<SessionAttributes>>(data)
            val tokens = resource.attributes ?: return null
            val userId = resource.sessionUserId().getOrNull()?.value ?: return null
            val user = document.included.orEmpty().firstOrNull { it.type == "users" && it.id == userId }
                ?.attributes?.let { JsonApiJson.decodeFromJsonElement<UserAttributes>(it as JsonElement) }
                ?: return null
            StoredSession(
                accountId = userId,
                fullname = user.fullname,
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
        /** Refresh a little before expiry so a token does not expire on its way to the server. */
        const val EARLY_REFRESH_MS = 30_000L
    }
}
