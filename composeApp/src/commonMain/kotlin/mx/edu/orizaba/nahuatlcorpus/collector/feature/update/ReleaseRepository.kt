package mx.edu.orizaba.nahuatlcorpus.collector.feature.update

import mx.edu.orizaba.nahuatlcorpus.shared.domain.Sha256
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.HttpMethod
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

internal fun HttpClientConfig<*>.appVersion(code: Int) {
    defaultRequest { headers.append("X-App-Version", code.toString()) }
}

@Serializable
internal data class Release(
    val versionCode: Int,
    val versionName: String,
    val minVersionCode: Int,
    val sha256: String,
    val size: Long,
    val downloadUrl: String,
    val notes: String = "",
) {
    init {
        require(versionCode > 0 && minVersionCode in 0..versionCode && size > 0)
        require(sha256 == sha256.lowercase() && Sha256.fromHex(sha256) is Outcome.Success)
    }
}

internal class ReleaseRepository(private val http: JsonApiHttp) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun latest(): Release? {
        val response = http.send(ApiRequest(HttpMethod.Get, "/api/v1/app-releases/latest"))
        if (response !is Outcome.Success) return null
        val data = response.value.document?.data as? JsonObject ?: return null
        if (data["type"] != JsonPrimitive("app-releases")) return null
        val attributes = data["attributes"] as? JsonObject ?: return null
        if (listOf("size", "versionCode", "minVersionCode").any {
                (attributes[it] as? JsonPrimitive)?.isString != false
            }) return null
        return try {
            json.decodeFromJsonElement<Release>(attributes)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
