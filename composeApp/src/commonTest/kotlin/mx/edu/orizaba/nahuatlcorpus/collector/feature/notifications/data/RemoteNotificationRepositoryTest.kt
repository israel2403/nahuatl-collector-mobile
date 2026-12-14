package mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AccessTokens
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

class RemoteNotificationRepositoryTest {
    private val id = "00000000-0000-4000-8000-000000000021"
    private val item = """{"type":"notifications","id":"$id","attributes":{
        "rule":"C5","title":"Corrección solicitada","body":"Revisa la toma 2.","deepLink":"tepetl://registros/abc",
        "createdAt":"2026-12-08T15:00:00Z","read":false,"readAt":null}}"""

    @Test
    fun mapsItemsUnreadAndPageAndSendsBothPagingParameters() = runTest {
        HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/notifications", request.url.encodedPath)
            assertEquals("2", request.url.parameters["page[number]"])
            assertEquals("10", request.url.parameters["page[size]"])
            assertEquals("Bearer current", request.headers["Authorization"])
            respond("""{"data":[$item],"meta":{"unread":3,"page":{"number":2,"size":10,"total":23,"totalPages":3}}}""")
        }).use { client ->
            val page = assertIs<NotificationRead.Loaded<NotificationPage>>(repository(client).page(2, 10)).value
            assertEquals(NotificationPage(listOf(NotificationItem(id, "Corrección solicitada", "Revisa la toma 2.",
                "tepetl://registros/abc", "2026-12-08T15:00:00Z", false)), 3, 2, 10, 23, 3), page)
        }
    }

    @Test
    fun nullDeepLinkAndReadFlagAreMapped() = runTest {
        HttpClient(MockEngine {
            respond("""{"data":[{"type":"notifications","id":"$id","attributes":{
                "title":"Aviso","body":"Texto","deepLink":null,"createdAt":"2026-12-08T15:00:00Z","read":true}}],
                "meta":{"unread":0,"page":{"number":1,"size":10,"total":1,"totalPages":1}}}""")
        }).use { client ->
            val page = assertIs<NotificationRead.Loaded<NotificationPage>>(repository(client).page(1, 10)).value
            assertNull(page.items.single().deepLink)
            assertTrue(page.items.single().read)
            assertEquals(0, page.unread)
        }
    }

    @Test
    fun missingOrMalformedMetadataIsUnavailable() = runTest {
        val bodies = listOf(
            """{"data":[]}""",
            """{"data":[],"meta":{"page":{"number":1,"size":10,"total":0,"totalPages":0}}}""",
            """{"data":[],"meta":{"unread":"3","page":{"number":1,"size":10,"total":0,"totalPages":0}}}""",
            """{"data":[],"meta":{"unread":0,"page":{"number":1,"size":10,"total":5,"totalPages":9}}}""",
            """{"data":{},"meta":{"unread":0,"page":{"number":1,"size":10,"total":0,"totalPages":0}}}""",
        )
        for (body in bodies) {
            HttpClient(MockEngine { respond(body) }).use { client ->
                assertEquals(NotificationRead.Unavailable, repository(client).page(1, 10), body)
            }
        }
    }

    @Test
    fun errors404And5xxAndTransportFailuresAreUnavailable() = runTest {
        for (status in listOf(404, 500, 503)) {
            HttpClient(MockEngine {
                respond("""{"errors":[{"status":"$status","code":"RESOURCE_NOT_FOUND"}]}""", HttpStatusCode.fromValue(status))
            }).use { client ->
                assertEquals(NotificationRead.Unavailable, repository(client).page(1, 10))
                assertEquals(NotificationRead.Unavailable, repository(client).reminders())
            }
        }
        HttpClient(MockEngine { throw kotlinx.io.IOException("Test transport failure") }).use { client ->
            assertEquals(NotificationRead.Unavailable, repository(client).page(1, 10))
        }
    }

    @Test
    fun markReadSendsJsonApiPatchAndMapsTheStoredItem() = runTest {
        HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Patch, request.method)
            assertEquals("/api/v1/notifications/$id", request.url.encodedPath)
            val data = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject.getValue("data").jsonObject
            assertEquals("notifications", data.getValue("type").jsonPrimitive.content)
            assertEquals(id, data.getValue("id").jsonPrimitive.content)
            assertEquals("true", data.getValue("attributes").jsonObject.getValue("read").jsonPrimitive.content)
            respond("""{"data":{"type":"notifications","id":"$id","attributes":{
                "title":"Aviso","body":"Texto","deepLink":null,"createdAt":"2026-12-08T15:00:00Z","read":true}}}""")
        }).use { client ->
            val updated = assertIs<Outcome.Success<NotificationItem>>(repository(client).markRead(id)).value
            assertTrue(updated.read)
        }
    }

    @Test
    fun markReadKeepsServerFailuresForTheCalmFallback() = runTest {
        HttpClient(MockEngine {
            respond("""{"errors":[{"status":"404","code":"RESOURCE_NOT_FOUND"}]}""", HttpStatusCode.NotFound)
        }).use { client ->
            assertEquals(ApiFailure.NotFound, assertIs<Outcome.Failure<ApiFailure>>(repository(client).markRead(id)).error)
        }
    }

    @Test
    fun readAllPostsBodylessAndReturnsTheUpdatedCount() = runTest {
        HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/notifications/read-all", request.url.encodedPath)
            assertEquals(0, request.body.toByteArray().size)
            respond("""{"meta":{"updated":4}}""")
        }).use { client ->
            assertEquals(Outcome.Success(4), repository(client).markAllRead())
        }
    }

    @Test
    fun preferencesRoundTripTheRemindersFlag() = runTest {
        var patched: String? = null
        HttpClient(MockEngine { request ->
            assertEquals("/api/v1/notification-preferences/me", request.url.encodedPath)
            if (request.method == HttpMethod.Patch) {
                val data = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject.getValue("data").jsonObject
                assertEquals("notification-preferences", data.getValue("type").jsonPrimitive.content)
                patched = data.getValue("attributes").jsonObject.getValue("remindersEnabled").jsonPrimitive.content
                respond("""{"data":{"type":"notification-preferences","id":"me","attributes":{"remindersEnabled":false}}}""")
            } else {
                respond("""{"data":{"type":"notification-preferences","id":"me","attributes":{"remindersEnabled":true}}}""")
            }
        }).use { client ->
            val repo = repository(client)
            assertEquals(NotificationRead.Loaded(true), repo.reminders())
            assertEquals(Outcome.Success(false), repo.setReminders(false))
            assertEquals("false", patched)
        }
    }

    private fun repository(client: HttpClient): NotificationRepository {
        val tokens = object : AccessTokens {
            override val accountId = "account"
            override suspend fun current() = Outcome.Success("current")
            override suspend fun renew(rejected: String) = current()
        }
        return RemoteNotificationRepository(AuthorizedApi(JsonApiHttp(client, "https://api.test"), tokens), "account")
    }
}
