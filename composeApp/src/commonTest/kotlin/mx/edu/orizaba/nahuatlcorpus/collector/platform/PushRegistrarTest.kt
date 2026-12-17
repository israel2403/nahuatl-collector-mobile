package mx.edu.orizaba.nahuatlcorpus.collector.platform

import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@OptIn(ExperimentalCoroutinesApi::class)
class PushRegistrarTest {
    @Test
    fun registersOnLoginRefreshAndSwitchButNotWhenSignedOut() = runTest {
        val accounts = MutableStateFlow<String?>(null)
        val tokens = MutableStateFlow<String?>(null)
        val registered = mutableListOf<Pair<String, String>>()
        backgroundScope.launch { registerActiveDevice(accounts, tokens) { a, t -> registered += a to t } }
        runCurrent()
        tokens.value = "first-fixture"
        runCurrent()
        assertEquals(emptyList(), registered)
        accounts.value = "first-account"
        runCurrent()
        tokens.value = "refreshed-fixture"
        runCurrent()
        accounts.value = "other-account"
        runCurrent()
        accounts.value = null
        runCurrent()
        tokens.value = "signed-out-fixture"
        runCurrent()
        assertEquals(listOf(
            "first-account" to "first-fixture",
            "first-account" to "refreshed-fixture",
            "other-account" to "refreshed-fixture",
        ), registered)
    }

    @Test
    fun tokenIsOnlyInTheJsonApiBody() {
        for (method in listOf(HttpMethod.Put, HttpMethod.Delete)) {
            val token = "fixture-token"
            val request = deviceRequest(method, token)
            assertEquals("/api/v1/devices/current", request.path)
            assertEquals(emptyMap(), request.headers)
            val body = assertIs<TextContent>(request.body?.invoke()).text
            val data = Json.parseToJsonElement(body).jsonObject.getValue("data").jsonObject
            val attributes = data.getValue("attributes").jsonObject
            assertEquals("devices", data.getValue("type").jsonPrimitive.content)
            assertEquals(token, attributes.getValue("token").jsonPrimitive.content)
            assertEquals(if (method == HttpMethod.Put) setOf("token", "platform") else setOf("token"), attributes.keys)
        }
    }
}
