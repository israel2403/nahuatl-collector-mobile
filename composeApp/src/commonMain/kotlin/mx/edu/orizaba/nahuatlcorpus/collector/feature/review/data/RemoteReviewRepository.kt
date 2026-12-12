package mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data

import io.ktor.http.HttpMethod
import io.ktor.http.Parameters
import io.ktor.http.formUrlEncode
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.jsonApiBody
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionId
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeNumber
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.*

internal class RemoteReviewRepository(private val api: AuthorizedApi, private val accountId: String) : ReviewRepository {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    override suspend fun contributors(q: String?): Outcome<List<ContributorSummary>, ApiFailure> =
        request(ApiRequest(HttpMethod.Get, path("/api/v1/contributors", Parameters.build {
            q?.trim()?.takeIf(String::isNotEmpty)?.let { append("filter[q]", it) }
        }))) { element ->
            element.jsonArray.map {
                val resource = decode<ContributorAttributes>(it, "contributors")
                ContributorSummary(requireNotNull(resource.id), requireNotNull(resource.attributes))
            }
        }

    override suspend fun items(filter: ReviewFilter): Outcome<List<ReviewItem>, ApiFailure> =
        request(itemsRequest(filter)) { it.jsonArray.map(::reviewItem) }

    override suspend fun itemsPage(filter: ReviewFilter, page: Int, size: Int): Outcome<ReviewPage, ApiFailure> =
        requestDocument(itemsRequest(filter, page, size)) { document ->
            val meta = document.meta?.get("page") as? JsonObject ?: errorPage()
            fun number(key: String): Int = (meta[key] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: errorPage()
            val items = requireNotNull(document.data).jsonArray.map(::reviewItem)
            val result = ReviewPage(items, number("number"), number("size"), number("total"), number("totalPages"))
            require(page >= 1 && size in 1..100 && result.number == page && result.size == size && result.total >= 0)
            require(result.totalPages.toLong() == (result.total.toLong() + size - 1) / size)
            result
        }

    private fun errorPage(): Nothing = throw IllegalArgumentException("Invalid page metadata")

    private fun itemsRequest(filter: ReviewFilter, page: Int? = null, size: Int? = null) =
        ApiRequest(HttpMethod.Get, path(ITEMS, Parameters.build {
            filter.contributor?.let { append("filter[contributor]", it) }
            filter.category?.let { append("filter[category]", it) }
            filter.kind?.let { append("filter[kind]", it.name) }
            val results = filter.results.filterNot { it == ReviewResult.UNKNOWN }
            if (results.isNotEmpty()) append("filter[result]", results.joinToString(",") { it.name })
            filter.query?.trim()?.takeIf(String::isNotEmpty)?.let { append("filter[q]", it) }
            filter.sort?.let { append("sort", it.wire) }
            if (page != null && size != null) {
                append("page[number]", page.toString())
                append("page[size]", size.toString())
            }
        }))

    override suspend fun item(id: String): Outcome<ReviewItem, ApiFailure> {
        val resource = resourcePath(id) ?: return Outcome.Failure(ApiFailure.NotFound)
        return request(ApiRequest(HttpMethod.Get, resource), ::reviewItem)
    }

    override suspend fun giveVerdict(
        id: String, n: Int, verdict: TakeVerdict, reasonCategory: ReviewReason?, reason: String?, version: Int,
    ): Outcome<ReviewItem, ApiFailure> {
        if (verdict != TakeVerdict.CORRECT && verdict != TakeVerdict.INCORRECT) {
            return Outcome.Failure(ApiFailure.Validation(listOf(FieldError(ErrorCode.INVALID_VALUE,
                ErrorSource(pointer = "/data/attributes/verdict")))))
        }
        return mutate(id, n, HttpMethod.Put, "verdict", "take-verdicts", version) {
            put("verdict", verdict.name)
            if (verdict == TakeVerdict.INCORRECT) {
                reasonCategory?.let { put("reasonCategory", it.name) }
                reason?.let { put("reason", it) }
            }
        }
    }

    override suspend fun requestCorrection(
        id: String, n: Int, checks: List<CorrectionCheck>, observations: String?, version: Int,
    ) = mutate(id, n, HttpMethod.Post, "correction-request", "correction-requests", version) {
        putJsonArray("checks") { checks.filterNot { it == CorrectionCheck.UNKNOWN }.forEach { add(it.name) } }
        observations?.let { put("observations", it) }
    }

    override suspend fun stats() = request(ApiRequest(HttpMethod.Get, "/api/v1/review-stats/me")) {
        requireNotNull(decode<ReviewStats>(it, "review-stats").attributes)
    }

    private suspend fun mutate(
        id: String, n: Int, method: HttpMethod, action: String, type: String, version: Int,
        attributes: JsonObjectBuilder.() -> Unit,
    ): Outcome<ReviewItem, ApiFailure> {
        val resource = resourcePath(id) ?: return Outcome.Failure(ApiFailure.NotFound)
        if (TakeNumber.of(n).getOrNull() == null) return Outcome.Failure(ApiFailure.NotFound)
        val document = JsonApiDocument(
            data = JsonApiJson.encodeToJsonElement(ResourceObject(type, attributes = buildJsonObject(attributes))),
            meta = buildJsonObject { put("version", version) },
        )
        return request(ApiRequest(method, "$resource/takes/$n/$action", jsonApiBody(document)), ::reviewItem)
    }

    private inline fun <reified T> decode(element: JsonElement, type: String): ResourceObject<T> =
        json.decodeFromJsonElement<ResourceObject<T>>(element).also { require(it.type == type) }

    private fun reviewItem(element: JsonElement): ReviewItem {
        val resource = decode<ReviewItemAttributes>(element, "review-items")
        val version = (resource.meta?.get("version") as? JsonPrimitive)?.intOrNull
        return ReviewItem(requireNotNull(resource.id), requireNotNull(resource.attributes), requireNotNull(version))
    }

    private suspend fun <T> request(request: ApiRequest, parse: (JsonElement) -> T): Outcome<T, ApiFailure> =
        requestDocument(request) { parse(requireNotNull(it.data)) }

    private suspend fun <T> requestDocument(request: ApiRequest, parse: (JsonApiDocument) -> T): Outcome<T, ApiFailure> =
        when (val response = api.send(request, expectedAccountId = accountId)) {
            is Outcome.Failure -> response
            is Outcome.Success -> try {
                Outcome.Success(parse(requireNotNull(response.value.document)))
            } catch (_: SerializationException) {
                Outcome.Failure(ApiFailure.Unexpected(response.value.status, null))
            } catch (_: IllegalArgumentException) {
                Outcome.Failure(ApiFailure.Unexpected(response.value.status, null))
            }
        }

    private fun resourcePath(id: String) = ContributionId.parse(id).getOrNull()?.let { "$ITEMS/${it.value}" }

    private fun path(path: String, params: Parameters) =
        if (params.isEmpty()) path else "$path?${params.formUrlEncode()}"

    private companion object { const val ITEMS = "/api/v1/review-items" }
}
