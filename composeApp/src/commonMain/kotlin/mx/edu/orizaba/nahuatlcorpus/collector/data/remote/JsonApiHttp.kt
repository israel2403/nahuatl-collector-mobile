package mx.edu.orizaba.nahuatlcorpus.collector.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.call.body
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.SerializationException
import mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity.ServerReachability
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JSON_API_MEDIA_TYPE
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiDocument
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiJson
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

/** A successful response: its status, parsed JSON:API body (null when empty) and ETag. */
data class ApiResponse(
    val status: Int,
    val document: JsonApiDocument?,
    val etag: String? = null,
    /** Body of a successful non-JSON response (for example `audio/wav`). */
    val bytes: ByteArray? = null,
)

/** One request to the API gateway. [body] is a factory so the request can be sent again after a token renewal. */
data class ApiRequest(
    val method: HttpMethod,
    val path: String,
    val body: (() -> OutgoingContent)? = null,
    val headers: Map<String, String> = emptyMap(),
    val accept: String = JSON_API_MEDIA_TYPE,
)

internal val jsonApiContentType = ContentType.parse(JSON_API_MEDIA_TYPE)

/** Encodes a JSON:API document as a request body. */
fun jsonApiBody(document: JsonApiDocument): () -> OutgoingContent {
    val text = JsonApiJson.encodeToString(document)
    return { TextContent(text, jsonApiContentType) }
}

/**
 * Sends requests to the API gateway and classifies every outcome: 2xx and 304 succeed, error statuses
 * become an [ApiFailure], and network problems become [ApiFailure.Transient]. Never throws except
 * for cancellation.
 */
class JsonApiHttp(
    private val client: HttpClient,
    baseUrl: String,
    /** Told about every call, for the offline indicator. */
    private val reachability: ServerReachability? = null,
    private val onUpdateRequired: () -> Unit = {},
) {
    private val root = baseUrl.trimEnd('/')

    suspend fun send(request: ApiRequest, bearer: String? = null, onError: ((Int, JsonApiDocument?) -> Unit)? = null): Outcome<ApiResponse, ApiFailure> {
        val response = try {
            client.request(root + request.path) {
                method = request.method
                header(HttpHeaders.Accept, request.accept)
                bearer?.let { header(HttpHeaders.Authorization, "Bearer $it") }
                request.headers.forEach { (name, value) -> header(name, value) }
                request.body?.let { setBody(it()) }
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            // Offline, DNS, TLS, timeouts: all worth a later retry; the message is not shown to users.
            reachability?.failed()
            return Outcome.Failure(ApiFailure.Transient(failure::class.simpleName ?: "network"))
        }
        if (ServerReachability.isGatewayFailure(response.status.value)) reachability?.failed() else reachability?.succeeded()
        return classify(response, onError, binary = request.accept != JSON_API_MEDIA_TYPE)
    }

    private suspend fun classify(response: HttpResponse, onError: ((Int, JsonApiDocument?) -> Unit)?, binary: Boolean): Outcome<ApiResponse, ApiFailure> {
        val status = response.status.value
        if (binary && status in 200..299) {
            return try {
                Outcome.Success(ApiResponse(status, null, response.headers[HttpHeaders.ETag], response.body<ByteArray>()))
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                Outcome.Failure(ApiFailure.Transient(failure::class.simpleName ?: "network"))
            }
        }
        val text = try {
            response.bodyAsText()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            return Outcome.Failure(ApiFailure.Transient(failure::class.simpleName ?: "network"))
        }
        val document = parse(text)
        if (status == 426 && document?.errors.orEmpty().any { it.code == "APP_UPDATE_REQUIRED" }) {
            onUpdateRequired()
            return Outcome.Failure(ApiFailure.Transient("HTTP 426"))
        }
        if (status in 200..299 || status == 304) {
            if (text.isNotBlank() && document == null) return Outcome.Failure(ApiFailure.Unexpected(status, null))
            return Outcome.Success(ApiResponse(status, document, response.headers[HttpHeaders.ETag]))
        }
        onError?.invoke(status, document)
        val retryAfter = response.headers[HttpHeaders.RetryAfter]?.trim()?.toLongOrNull()?.seconds
        return Outcome.Failure(ApiFailure.from(status, document, retryAfter))
    }

    private fun parse(text: String): JsonApiDocument? {
        if (text.isBlank()) return null
        return try {
            JsonApiJson.decodeFromString(JsonApiDocument.serializer(), text)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

/** Supplies credentials for a single account, renewing with that account's refresh token. */
interface AccessTokens {
    val accountId: String
    suspend fun current(): Outcome<String, ApiFailure>
    suspend fun renew(rejected: String): Outcome<String, ApiFailure>
}

/** Pins the token source for the whole request, including any retry after a 401. */
class AuthorizedApi(
    private val http: JsonApiHttp,
    private val activeAccount: () -> String?,
    private val tokensFor: (String) -> AccessTokens,
) {
    constructor(http: JsonApiHttp, tokens: AccessTokens) : this(http, { tokens.accountId }, { tokens })

    val accountId: String? get() = activeAccount()

    suspend fun send(request: ApiRequest, expectedAccountId: String? = null): Outcome<ApiResponse, ApiFailure> {
        val id = accountId ?: return Outcome.Failure(ApiFailure.Unauthenticated)
        if (expectedAccountId != null && id != expectedAccountId) return Outcome.Failure(ApiFailure.Unauthenticated)
        val tokens = tokensFor(id)
        val token = when (val current = tokens.current()) {
            is Outcome.Success -> current.value
            is Outcome.Failure -> return current
        }
        if (accountId != id) return Outcome.Failure(ApiFailure.Unauthenticated)
        val first = http.send(request, token)
        if (first !is Outcome.Failure || first.error != ApiFailure.Unauthenticated) return first
        if (accountId != id) return Outcome.Failure(ApiFailure.Unauthenticated)
        val renewed = when (val next = tokens.renew(token)) {
            is Outcome.Success -> next.value
            is Outcome.Failure -> return next
        }
        if (accountId != id) return Outcome.Failure(ApiFailure.Unauthenticated)
        return http.send(request, renewed)
    }
}
