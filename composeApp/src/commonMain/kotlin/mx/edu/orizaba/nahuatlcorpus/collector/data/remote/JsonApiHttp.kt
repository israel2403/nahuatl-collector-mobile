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
class JsonApiHttp(private val client: HttpClient, baseUrl: String) {
    private val root = baseUrl.trimEnd('/')

    suspend fun send(request: ApiRequest, bearer: String? = null): Outcome<ApiResponse, ApiFailure> {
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
            return Outcome.Failure(ApiFailure.Transient(failure::class.simpleName ?: "network"))
        }
        return classify(response, binary = request.accept != JSON_API_MEDIA_TYPE)
    }

    private suspend fun classify(response: HttpResponse, binary: Boolean): Outcome<ApiResponse, ApiFailure> {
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
        if (status in 200..299 || status == 304) {
            if (text.isNotBlank() && document == null) return Outcome.Failure(ApiFailure.Unexpected(status, null))
            return Outcome.Success(ApiResponse(status, document, response.headers[HttpHeaders.ETag]))
        }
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

/** Supplies the signed-in account's access token, renewing it with the refresh token when needed. */
interface AccessTokens {
    /** The account the tokens belong to, or null when signed out. */
    val accountId: String?

    /** A token that is not about to expire, or [ApiFailure.Unauthenticated] when signed out. */
    suspend fun current(): Outcome<String, ApiFailure>

    /** Called after the API rejected [rejected]; returns a renewed token (or a newer one already renewed). */
    suspend fun renew(rejected: String): Outcome<String, ApiFailure>
}

/** Sends requests with the access token, renewing it once when the API answers 401. */
class AuthorizedApi(private val http: JsonApiHttp, private val tokens: AccessTokens) {
    val accountId: String? get() = tokens.accountId

    suspend fun send(request: ApiRequest, expectedAccountId: String? = null): Outcome<ApiResponse, ApiFailure> {
        if (expectedAccountId != null && tokens.accountId != expectedAccountId) return Outcome.Failure(ApiFailure.Unauthenticated)
        val token = when (val current = tokens.current()) {
            is Outcome.Success -> current.value
            is Outcome.Failure -> return current
        }
        if (expectedAccountId != null && tokens.accountId != expectedAccountId) return Outcome.Failure(ApiFailure.Unauthenticated)
        val first = http.send(request, token)
        if (first !is Outcome.Failure || first.error != ApiFailure.Unauthenticated) return first
        val renewed = when (val next = tokens.renew(token)) {
            is Outcome.Success -> next.value
            is Outcome.Failure -> return next
        }
        if (expectedAccountId != null && tokens.accountId != expectedAccountId) return Outcome.Failure(ApiFailure.Unauthenticated)
        return http.send(request, renewed)
    }
}
