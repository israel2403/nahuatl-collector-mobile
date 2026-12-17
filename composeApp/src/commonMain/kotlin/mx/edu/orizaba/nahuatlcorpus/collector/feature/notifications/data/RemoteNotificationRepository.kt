package mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data

import io.ktor.http.HttpMethod
import io.ktor.http.Parameters
import io.ktor.http.formUrlEncode
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.jsonApiBody
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiDocument
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiJson
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ResourceObject

/**
 * The inbox over the authorized JSON:API client, following notification-service's contract.
 * Reads fold every failure into [NotificationRead.Unavailable] so a missing service stays calm.
 */
internal class RemoteNotificationRepository(
    private val api: AuthorizedApi,
    private val accountId: String,
) : NotificationRepository {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Attributes(
        val title: String,
        val body: String,
        val deepLink: String? = null,
        val createdAt: String,
        val read: Boolean = false,
    )

    override suspend fun page(page: Int, size: Int): NotificationRead<NotificationPage> =
        when (val response = api.send(ApiRequest(HttpMethod.Get, listPath(page, size)), expectedAccountId = accountId)) {
            is Outcome.Failure -> NotificationRead.Unavailable
            is Outcome.Success -> parsePage(response.value.document)
                ?.let { NotificationRead.Loaded(it) } ?: NotificationRead.Unavailable
        }

    private fun parsePage(document: JsonApiDocument?): NotificationPage? {
        if (document == null) return null
        return try {
            val meta = document.meta ?: return null
            val unread = (meta["unread"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: return null
            val pageMeta = meta["page"] as? JsonObject ?: return null
            fun number(key: String): Int? =
                (pageMeta[key] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
            val number = number("number") ?: return null
            val size = number("size") ?: return null
            val total = number("total") ?: return null
            val totalPages = number("totalPages") ?: return null
            if (number < 1 || size !in 1..100 || total < 0 || unread < 0) return null
            if (totalPages.toLong() != (total.toLong() + size - 1) / size) return null
            val items = document.data?.jsonArray?.map { element ->
                val resource = json.decodeFromJsonElement<ResourceObject<Attributes>>(element)
                require(resource.type == "notifications")
                val id = requireNotNull(resource.id)
                val attributes = requireNotNull(resource.attributes)
                NotificationItem(id, attributes.title, attributes.body, attributes.deepLink,
                    attributes.createdAt, attributes.read)
            } ?: return null
            NotificationPage(items, unread, number, size, total, totalPages)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    override suspend fun markRead(id: String): Outcome<NotificationItem, ApiFailure> {
        val document = JsonApiDocument(data = JsonApiJson.encodeToJsonElement(
            ResourceObject("notifications", id, buildJsonObject { put("read", true) }),
        ))
        return when (val response = api.send(
            ApiRequest(HttpMethod.Patch, "$NOTIFICATIONS/$id", jsonApiBody(document)),
            expectedAccountId = accountId,
        )) {
            is Outcome.Failure -> response
            is Outcome.Success -> try {
                val resource = json.decodeFromJsonElement<ResourceObject<Attributes>>(
                    requireNotNull(response.value.document?.data),
                )
                require(resource.type == "notifications")
                val attributes = requireNotNull(resource.attributes)
                Outcome.Success(NotificationItem(requireNotNull(resource.id), attributes.title, attributes.body,
                    attributes.deepLink, attributes.createdAt, attributes.read))
            } catch (_: SerializationException) {
                Outcome.Failure(ApiFailure.Unexpected(response.value.status, null))
            } catch (_: IllegalArgumentException) {
                Outcome.Failure(ApiFailure.Unexpected(response.value.status, null))
            } catch (_: IllegalStateException) {
                Outcome.Failure(ApiFailure.Unexpected(response.value.status, null))
            }
        }
    }

    override suspend fun markAllRead(): Outcome<Int, ApiFailure> =
        when (val response = api.send(ApiRequest(HttpMethod.Post, "$NOTIFICATIONS/read-all"), expectedAccountId = accountId)) {
            is Outcome.Failure -> response
            is Outcome.Success -> {
                val updated = (response.value.document?.meta?.get("updated") as? JsonPrimitive)
                    ?.takeUnless { it.isString }?.intOrNull
                if (updated == null || updated < 0) Outcome.Failure(ApiFailure.Unexpected(response.value.status, null))
                else Outcome.Success(updated)
            }
        }

    override suspend fun reminders(): NotificationRead<Boolean> =
        when (val response = api.send(ApiRequest(HttpMethod.Get, PREFERENCES), expectedAccountId = accountId)) {
            is Outcome.Failure -> NotificationRead.Unavailable
            is Outcome.Success -> parseReminders(response.value.document)
                ?.let { NotificationRead.Loaded(it) } ?: NotificationRead.Unavailable
        }

    override suspend fun setReminders(enabled: Boolean): Outcome<Boolean, ApiFailure> {
        val document = JsonApiDocument(data = JsonApiJson.encodeToJsonElement(
            ResourceObject("notification-preferences", attributes = buildJsonObject { put("remindersEnabled", enabled) }),
        ))
        return when (val response = api.send(
            ApiRequest(HttpMethod.Patch, PREFERENCES, jsonApiBody(document)),
            expectedAccountId = accountId,
        )) {
            is Outcome.Failure -> response
            is Outcome.Success -> parseReminders(response.value.document)
                ?.let { Outcome.Success(it) }
                ?: Outcome.Failure(ApiFailure.Unexpected(response.value.status, null))
        }
    }

    private fun parseReminders(document: JsonApiDocument?): Boolean? = try {
        val resource = json.decodeFromJsonElement<ResourceObject<JsonObject>>(requireNotNull(document?.data))
        require(resource.type == "notification-preferences")
        (resource.attributes?.get("remindersEnabled") as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

    private fun listPath(page: Int, size: Int) = NOTIFICATIONS + "?" + Parameters.build {
        append("page[number]", page.toString())
        append("page[size]", size.toString())
    }.formUrlEncode()

    private companion object {
        const val NOTIFICATIONS = "/api/v1/notifications"
        const val PREFERENCES = "/api/v1/notification-preferences/me"
    }
}
