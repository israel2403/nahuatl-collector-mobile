package mx.edu.orizaba.nahuatlcorpus.collector.platform

import io.ktor.http.HttpMethod
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.jsonApiBody
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiDocument
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiJson
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ResourceObject

internal fun interface PushRegistrar {
    fun requestPermission()

    companion object {
        val Disabled = PushRegistrar {}
    }
}

internal suspend fun registerActiveDevice(
    accounts: Flow<String?>,
    tokens: Flow<String?>,
    register: suspend (account: String, token: String) -> Unit,
) {
    // Serialize requests so an older account cannot finish registering after a newer account.
    combine(accounts, tokens, ::Pair).collect { (account, token) ->
        if (account != null && token != null) register(account, token)
    }
}

internal fun deviceRequest(method: HttpMethod, token: String) = ApiRequest(
    method, "/api/v1/devices/current", jsonApiBody(JsonApiDocument(data = JsonApiJson.encodeToJsonElement(
        ResourceObject("devices", attributes = buildJsonObject {
            put("token", token)
            if (method == HttpMethod.Put) put("platform", "android")
        }),
    ))),
)
