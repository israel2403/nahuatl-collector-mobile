package mx.edu.orizaba.nahuatlcorpus.collector.data.catalog

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.CatalogCacheDao
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.CatalogCacheEntity
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.shared.api.CategoryAttributes
import mx.edu.orizaba.nahuatlcorpus.shared.api.VariantAttributes
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiDocument
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiJson
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ResourceObject

/**
 * recording-service catalogs with a local copy: the form keeps working offline, and a fresh copy
 * (younger than [maxAgeMs]) is used without a request. Stale copies are revalidated with If-None-Match.
 */
class RemoteCatalogRepository(
    private val api: AuthorizedApi,
    private val cache: CatalogCacheDao,
    private val nowMs: () -> Long,
    private val maxAgeMs: Long = 5 * 60_000L,
) : CatalogRepository {
    override suspend fun categories() = load(Kind.CATEGORIES)

    override suspend fun variants() = load(Kind.VARIANTS)

    private suspend fun load(kind: Kind): Outcome<List<CatalogItem>, ApiFailure> {
        val cached = cache.find(kind.path)
        val cachedItems = cached?.let { parse(kind, it.body) }
        if (cachedItems != null && nowMs() - cached.fetchedAt < maxAgeMs) return Outcome.Success(cachedItems)
        val headers = cached?.etag?.takeIf { cachedItems != null }?.let { mapOf(HttpHeaders.IfNoneMatch to it) }.orEmpty()
        return when (val response = api.send(ApiRequest(HttpMethod.Get, "/api/v1/catalog/${kind.path}", headers = headers))) {
            is Outcome.Success -> {
                val value = response.value
                if (value.status == 304 && cached != null && cachedItems != null) {
                    cache.upsert(cached.copy(fetchedAt = nowMs()))
                    return Outcome.Success(cachedItems)
                }
                val document = value.document ?: return fallback(cachedItems, ApiFailure.Unexpected(value.status, null))
                val body = JsonApiJson.encodeToString(JsonApiDocument.serializer(), document)
                val items = parse(kind, body) ?: return fallback(cachedItems, ApiFailure.Unexpected(value.status, null))
                cache.upsert(CatalogCacheEntity(kind.path, value.etag, body, nowMs()))
                Outcome.Success(items)
            }
            is Outcome.Failure -> fallback(cachedItems, response.error)
        }
    }

    private fun fallback(cached: List<CatalogItem>?, error: ApiFailure): Outcome<List<CatalogItem>, ApiFailure> =
        cached?.let { Outcome.Success(it) } ?: Outcome.Failure(error)

    private fun parse(kind: Kind, body: String): List<CatalogItem>? = try {
        val data = JsonApiJson.decodeFromString(JsonApiDocument.serializer(), body).data as? JsonArray ?: return null
        data.mapNotNull { element ->
            val resource = JsonApiJson.decodeFromJsonElement<ResourceObject<JsonObject>>(element)
            val id = resource.id?.takeIf { resource.type == kind.path } ?: return@mapNotNull null
            val attributes = resource.attributes ?: return@mapNotNull null
            when (kind) {
                Kind.CATEGORIES -> JsonApiJson.decodeFromJsonElement<CategoryAttributes>(attributes)
                    .takeIf { it.active }?.let { Triple(it.sortOrder, id, it.labelEs) }
                Kind.VARIANTS -> JsonApiJson.decodeFromJsonElement<VariantAttributes>(attributes)
                    .takeIf { it.active }?.let { Triple(it.sortOrder, id, it.labelEs) }
            }
        }.sortedBy { it.first }.map { CatalogItem(it.second, it.third) }
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private enum class Kind(val path: String) { CATEGORIES("categories"), VARIANTS("variants") }
}
