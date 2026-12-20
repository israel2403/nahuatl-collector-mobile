package mx.edu.orizaba.nahuatlcorpus.collector.data.auth

import io.ktor.http.HttpMethod
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.jsonApiBody
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiDocument
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

internal sealed interface GrantResult {
    class Granted(val token: String, val expires: Instant, val before: Instant, val until: Instant) : GrantResult
    data object Ended : GrantResult
    data object NeedSession : GrantResult
    data object Retry : GrantResult
    class Pause(val untilMs: Long) : GrantResult
}

internal suspend fun JsonApiHttp.requestGrant(id: String, signer: DeviceSigner, now: Instant): GrantResult {
    val device = signer.deviceId
    val signedAt = now.toString()
    val proof = signer.sign("tepetl-upload-grant\n$id\n$device\n$signedAt".encodeToByteArray())
    val body = JsonApiDocument(data = buildJsonObject {
        put("type", "upload-grants")
        put("attributes", buildJsonObject {
            put("userId", id)
            put("deviceId", device)
            put("signedAt", signedAt)
            put("proof", Base64.encode(proof))
        })
    })
    var ended = false
    val result = send(ApiRequest(HttpMethod.Post, "/api/v1/upload-grants", jsonApiBody(body))) { status, doc ->
        ended = status == 403 && doc?.errors.orEmpty().any { it.code == "UPLOAD_PERIOD_ENDED" }
    }
    if (ended) return GrantResult.Ended
    return when (result) {
        is Outcome.Failure -> when (val error = result.error) {
            ApiFailure.Unauthenticated -> GrantResult.Pause(Long.MAX_VALUE)
            is ApiFailure.RateLimited -> GrantResult.Pause((now + (error.retryAfter ?: 30.seconds)).toEpochMilliseconds())
            is ApiFailure.Transient -> GrantResult.Retry
            is ApiFailure.Unexpected -> if (error.status >= 500 || error.status == 408) GrantResult.Retry
                else GrantResult.NeedSession
            // Includes 409 INVALID_STATE_TRANSITION. Only the normal session can upload.
            else -> GrantResult.NeedSession
        }
        is Outcome.Success -> {
            if (result.value.status != 201) return GrantResult.Retry
            val data = result.value.document?.data as? JsonObject
            if ((data?.get("type") as? JsonPrimitive)?.content != "upload-grants") return GrantResult.Retry
            val attrs = data["attributes"] as? JsonObject ?: return GrantResult.Retry
            fun field(name: String) = (attrs[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
            fun instant(name: String) = field(name)?.let {
                try {
                    Instant.parse(it)
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            GrantResult.Granted(
                field("accessToken")?.takeIf { it.isNotBlank() } ?: return GrantResult.Retry,
                instant("accessTokenExpiresAt") ?: return GrantResult.Retry,
                instant("recordedBefore") ?: return GrantResult.Retry,
                instant("uploadsUntil") ?: return GrantResult.Retry,
            )
        }
    }
}
