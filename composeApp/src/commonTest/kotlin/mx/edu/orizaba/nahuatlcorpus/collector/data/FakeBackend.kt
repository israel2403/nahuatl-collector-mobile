package mx.edu.orizaba.nahuatlcorpus.collector.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.io.Buffer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.StoredAccounts
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.TokenStore
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Sha256
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JSON_API_MEDIA_TYPE
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiJson
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

/**
 * A small in-memory stand-in for identity-service and recording-service behind the gateway, following
 * their documented behaviour: JSON:API bodies, rotating refresh tokens, idempotent contribution steps.
 */
class FakeBackend(var now: Instant = Instant.parse("2026-12-08T12:00:00Z")) {
    val userId = "0b6f3f8e-8d4f-4a39-9a56-5b0b8b0c1d11"
    val secondUserId = "0b6f3f8e-8d4f-4a39-9a56-5b0b8b0c1d12"
    var roles = listOf("CONTRIBUTOR")
    val requests = mutableListOf<String>()

    /** Statuses to answer instead of handling, consumed one per matching request ("PUT /api/v1/…"). */
    val failures = mutableMapOf<String, ArrayDeque<Int>>()

    /** Custom JSON:API refusals for tests that need the error code or conflict metadata. */
    data class Refusal(val status: Int, val code: String, val meta: String? = null)
    val refusals = mutableMapOf<String, ArrayDeque<Refusal>>()
    val disconnected = mutableSetOf<String>()

    private var issued = 0
    val validAccess = mutableSetOf<String>()
    private val accessOwners = mutableMapOf<String, String>()
    private val refreshTokens = mutableMapOf<String, String>()
    val recordingAccounts = mutableListOf<String>()
    var refreshToken: String?
        get() = refreshTokens[userId]
        set(value) {
            if (value == null) refreshTokens.remove(userId) else refreshTokens[userId] = value
        }
    var releaseSecret = kotlin.io.encoding.Base64.encode(ByteArray(32) { it.toByte() })
    var grantAttributes: JsonObject? = null
    var recordedBefore = now + 1.minutes
    var sessionAttributes: JsonObject? = null
    var refreshCalls = 0
    var revoked = mutableListOf<String>()

    class Contribution(var status: String, var version: Int, val publicCode: String, val attributes: JsonObject) {
        val takes = mutableMapOf<Int, String>()
        val audio = mutableMapOf<Int, ByteArray>()
    }

    val contributions = mutableMapOf<String, Contribution>()
    var defaultVariant: String? = null
    private val variants = """[
        {"type":"variants","id":"otra","attributes":{"region":null,"labelEs":"Otra","sortOrder":1,"active":true}}]"""
    var categories = """[
        {"type":"categories","id":"familia","attributes":{"labelEs":"Familia","sortOrder":2,"active":true}},
        {"type":"categories","id":"viejo","attributes":{"labelEs":"Viejo","sortOrder":0,"active":false}},
        {"type":"categories","id":"naturaleza","attributes":{"labelEs":"Naturaleza","sortOrder":1,"active":true}}]"""

    fun http(): JsonApiHttp = JsonApiHttp(HttpClient(MockEngine { handle(it) }) { expectSuccess = false }, "https://api.test/")

    private suspend fun MockRequestHandleScope.handle(request: HttpRequestData): HttpResponseData {
        val path = request.url.encodedPath
        val key = "${request.method.value} $path"
        requests += key
        if (key in disconnected) throw kotlinx.io.IOException("Test transport failure")
        refusals[key]?.removeFirstOrNull()?.let { return error(it.status, it.code, it.meta) }
        failures[key]?.removeFirstOrNull()?.let { return error(it, "SERVICE_UNAVAILABLE") }
        val body = request.body.toByteArray()
        val auth = request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")
        if (key == "POST /api/v1/upload-grants") {
            if (auth != null) return error(400, "UNEXPECTED_BEARER")
            val resource = JsonApiJson.parseToJsonElement(body.decodeToString()).jsonObject.getValue("data").jsonObject
            if (resource.getValue("type").jsonPrimitive.content != "upload-grants") return error(400, "INVALID_TYPE")
            val attrs = attributes(body)
            grantAttributes = attrs
            val token = "grant-${++issued}"
            validAccess += token
            accessOwners[token] = attrs.getValue("userId").jsonPrimitive.content
            return json(201, """{"data":{"type":"upload-grants","attributes":{
                "accessToken":"$token","accessTokenExpiresAt":"${now + 15.minutes}",
                "recordedBefore":"$recordedBefore","uploadsUntil":"${recordedBefore + 90.days}"}}}""")
        }
        if (auth?.startsWith("grant-") == true && !path.startsWith("/api/v1/contributions")) {
            return error(403, "INSUFFICIENT_ROLE")
        }
        if (path.startsWith("/api/v1/sessions")) return sessions(request.method, path, body, auth)
        if (auth == null || auth !in validAccess) return error(401, "AUTHENTICATION_REQUIRED")
        if (path.startsWith("/api/v1/contributions")) recordingAccounts += accessOwners.getValue(auth)
        return recordings(request, path, body)
    }

    private fun MockRequestHandleScope.sessions(method: HttpMethod, path: String, body: ByteArray, auth: String?): HttpResponseData {
        val attributes = attributes(body)
        sessionAttributes = attributes
        if (attributes["releaseCode"]?.jsonPrimitive?.content == "00000000") {
            return json(422, """{"errors":[{"status":"422","source":{"pointer":"/data/attributes/releaseCode"}}]}""")
        }
        return when {
            method == HttpMethod.Post && path == "/api/v1/sessions" ->
                if (attributes["password"]?.jsonPrimitive?.content != "correcta") error(401, "INVALID_CREDENTIALS")
                else issue(201, if (attributes["email"]?.jsonPrimitive?.content == "luis@example.org") secondUserId else userId)
            method == HttpMethod.Post && path == "/api/v1/sessions/refresh" -> {
                refreshCalls++
                val token = attributes["refreshToken"]?.jsonPrimitive?.content
                val id = refreshTokens.entries.firstOrNull { it.value == token }?.key
                if (id == null) error(401, "INVALID_REFRESH_TOKEN") else issue(200, id)
            }
            method == HttpMethod.Delete && path == "/api/v1/sessions/current" -> {
                if (auth == null || auth !in validAccess) return error(401, "AUTHENTICATION_REQUIRED")
                val id = accessOwners.getValue(auth)
                val token = attributes["refreshToken"]?.jsonPrimitive?.content
                if (token == null || refreshTokens[id] != token) return error(401, "INVALID_REFRESH_TOKEN")
                revoked += token
                refreshTokens.remove(id)
                respond("", HttpStatusCode.NoContent)
            }
            else -> error(404, "RESOURCE_NOT_FOUND")
        }
    }

    private fun MockRequestHandleScope.issue(status: Int, id: String): HttpResponseData {
        issued++
        val access = "access-$issued"
        validAccess.removeAll { accessOwners[it] == id }
        validAccess += access
        accessOwners[access] = id
        val refresh = "refresh-$issued"
        refreshTokens[id] = refresh
        val (name, email) = if (id == userId) "Ana López" to "ana@example.org" else "Luis García" to "luis@example.org"
        return json(status, """{"data":{"type":"sessions","id":"family","attributes":{
            ${if (status == 201) """"deviceReleaseSecret":"$releaseSecret",""" else ""}
            "accessToken":"$access","accessTokenExpiresAt":"${now + 15.minutes}",
            "refreshToken":"$refresh","refreshTokenExpiresAt":"${now + 30.days}"},
            "relationships":{"user":{"data":{"type":"users","id":"$id"}}}},
            "included":[{"type":"users","id":"$id","attributes":{"fullname":"$name","defaultVariant":${JsonApiJson.encodeToString(defaultVariant)},"email":"$email","roles":${JsonApiJson.encodeToString(roles)}}}]}""")
    }

    private fun MockRequestHandleScope.recordings(request: HttpRequestData, path: String, body: ByteArray): HttpResponseData {
        val parts = path.removePrefix("/api/v1/").split('/')
        return when {
            parts.first() == "catalog" -> json(200, """{"data":${if (parts[1] == "categories") categories else variants}}""", "\"v1\"")
            request.method == HttpMethod.Post && parts == listOf("contributions") -> {
                val data = JsonApiJson.parseToJsonElement(body.decodeToString()).jsonObject["data"]!!.jsonObject
                val id = data["id"]!!.jsonPrimitive.content
                val attributes = data["attributes"]!!.jsonObject
                contributions[id]?.let {
                    return error(409, "RESOURCE_ALREADY_EXISTS", """{"sameContent":${it.attributes == attributes}}""")
                }
                if (attributes["nahuatlText"]?.jsonPrimitive?.content == "repetido") {
                    return error(409, "DUPLICATE_EXPRESSION")
                }
                val created = Contribution("RECEIVING", 0, "REG-" + (contributions.size + 1).toString().padStart(6, '0'), attributes)
                contributions[id] = created
                json(201, contribution(id, created))
            }
            parts.size == 2 && request.method == HttpMethod.Get -> contributions[parts[1]]?.let { json(200, contribution(parts[1], it)) }
                ?: error(404, "RESOURCE_NOT_FOUND")
            parts.size == 2 && request.method == HttpMethod.Patch -> {
                val found = contributions[parts[1]] ?: return error(404, "RESOURCE_NOT_FOUND")
                val version = JsonApiJson.parseToJsonElement(body.decodeToString()).jsonObject["data"]!!.jsonObject["meta"]!!
                    .jsonObject["version"]!!.jsonPrimitive.content.toInt()
                if (found.status == "RECEIVING") {
                    if (version != found.version) return error(409, "VERSION_CONFLICT")
                    if (found.takes.size < 3) return error(409, "TAKES_INCOMPLETE")
                    found.status = "SUBMITTED"
                    found.version++
                }
                json(200, contribution(parts[1], found))
            }
            parts.size == 5 && request.method == HttpMethod.Put -> {
                val found = contributions[parts[1]] ?: return error(404, "RESOURCE_NOT_FOUND")
                val number = parts[3].toInt()
                val expectedStyle = when (number) {
                    1 -> "NORMAL"
                    2 -> "SLOWER"
                    3 -> "EXPRESSIVE"
                    else -> return error(400, "INVALID_VALUE")
                }
                if (request.url.parameters.getAll("style") != listOf(expectedStyle)) {
                    return error(400, "INVALID_VALUE")
                }
                val expected = Sha256.parseContentDigest(request.headers["Content-Digest"]).getOrNull()
                    ?: return error(400, "INVALID_VALUE")
                val actual = Sha256.compute(Buffer().apply { write(body) }).getOrNull()
                if (actual != expected) return error(422, "DIGEST_MISMATCH")
                if (found.takes[number] != expected.toHex()) {
                    if (found.status != "RECEIVING") return error(409, "INVALID_STATE_TRANSITION")
                    found.takes[number] = expected.toHex()
                    found.audio[number] = body
                    found.version++
                }
                json(200, """{"data":{"type":"takes","id":"${parts[1]}-$number"}}""")
            }
            else -> error(404, "RESOURCE_NOT_FOUND")
        }
    }

    private fun contribution(id: String, value: Contribution): String {
        val included = value.takes.entries.joinToString(",") { (number, sha) ->
            """{"type":"takes","id":"$id-$number","attributes":{"number":$number,"sha256":"$sha","durationMs":1500,
               "sampleRate":48000,"peakDbfs":-6.0,"clipped":false,"uploadedAt":"$now","cleaned":null}}"""
        }
        val attributes = JsonObject(value.attributes + mapOf("status" to JsonPrimitive(value.status),
            "publicCode" to JsonPrimitive(value.publicCode)))
        return """{"data":{"type":"contributions","id":"$id","attributes":$attributes,"meta":{"version":${value.version}}},
            "included":[$included]}"""
    }

    private fun attributes(body: ByteArray): JsonObject =
        JsonApiJson.parseToJsonElement(body.decodeToString()).jsonObject["data"]!!.jsonObject["attributes"]!!.jsonObject

    private fun MockRequestHandleScope.json(status: Int, body: String, etag: String? = null): HttpResponseData {
        val headers = listOfNotNull(if (status == 429) HttpHeaders.RetryAfter to listOf("120") else null,
            HttpHeaders.ContentType to listOf(JSON_API_MEDIA_TYPE), etag?.let { HttpHeaders.ETag to listOf(it) })
        return respond(body, HttpStatusCode.fromValue(status), headersOf(*headers.toTypedArray()))
    }

    private fun MockRequestHandleScope.error(status: Int, code: String, meta: String? = null): HttpResponseData {
        val metaPart = meta?.let { ""","meta":$it""" }.orEmpty()
        return json(status, """{"errors":[{"status":"$status","code":"$code"$metaPart}]}""")
    }
}

class MemoryTokenStore(var value: StoredAccounts? = null) : TokenStore {
    override fun load() = value
    override fun save(accounts: StoredAccounts) { value = accounts }
}
