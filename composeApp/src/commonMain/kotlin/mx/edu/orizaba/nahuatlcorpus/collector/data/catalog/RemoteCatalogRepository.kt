package mx.edu.orizaba.nahuatlcorpus.collector.data.catalog

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.SerializationException
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.Res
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

/** Reads never join a refresh. Each list has an independent in-flight request. */
class RemoteCatalogRepository(
    private val api: AuthorizedApi,
    private val cache: CatalogCacheDao,
    private val nowMs: () -> Long,
    private val scope: CoroutineScope,
    private val online: () -> Boolean,
    private val warn: (String) -> Unit,
) : CatalogRepository {
    private val locks = Kind.entries.associateWith { Mutex() }

    override suspend fun categories() = load(Kind.CATEGORIES)

    override suspend fun variants() = load(Kind.VARIANTS)

    fun prefetch() = Kind.entries.forEach(::refresh)

    private suspend fun load(kind: Kind): Outcome<List<CatalogItem>, ApiFailure> {
        val items = cache.find(kind.path)?.let { parse(kind, it.body) }
            ?: parse(kind, Res.readBytes("files/${kind.path}.json").decodeToString())
        refresh(kind)
        return items?.let { Outcome.Success(it) } ?: Outcome.Failure(ApiFailure.Unexpected(0, null))
    }

    private fun refresh(kind: Kind) {
        scope.launch {
            val lock = locks.getValue(kind)
            if (!lock.tryLock()) return@launch
            try {
                if (online() && !revalidate(kind)) warn(kind.path)
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                warn(kind.path)
            } finally {
                lock.unlock()
            }
        }
    }

    private suspend fun revalidate(kind: Kind): Boolean {
        val cached = cache.find(kind.path)?.takeIf { parse(kind, it.body) != null }
        val headers = cached?.etag?.let { mapOf(HttpHeaders.IfNoneMatch to it) }.orEmpty()
        val response = api.send(ApiRequest(HttpMethod.Get, "/api/v1/catalog/${kind.path}", headers = headers))
        if (response !is Outcome.Success) return false
        val value = response.value
        if (value.status == 304 && cached != null) {
            cache.upsert(cached.copy(fetchedAt = nowMs()))
        } else {
            val document = value.document ?: return false
            val body = JsonApiJson.encodeToString(JsonApiDocument.serializer(), document)
            if (parse(kind, body) == null) return false
            cache.upsert(CatalogCacheEntity(kind.path, value.etag, body, nowMs()))
        }
        return true
    }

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
        }.sortedBy { it.first }.map { CatalogItem(it.second, it.third) }.ifEmpty { null }
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private enum class Kind(val path: String) { CATEGORIES("categories"), VARIANTS("variants") }
}
