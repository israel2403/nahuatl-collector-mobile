package mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlin.test.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AccessTokens
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.*

class RemoteReviewRepositoryTest {
    private val id = "00000000-0000-4000-8000-000000000016"
    private val item = """{"type":"review-items","id":"$id","attributes":{
      "publicCode":"REG-000016","contributorId":"owner","contributorName":"Ana","kind":"WORD",
      "nahuatlText":"Tlētl","spanishText":"Fuego","translationState":"COMPLETE","knownWord":null,
      "knownWordMeaning":null,"categoryCode":"naturaleza","variantCode":"zongolica-ver","notes":null,
      "recordedAt":null,"createdAt":"2026-12-10T12:00:00Z","submittedAt":null,"result":"FUTURE_RESULT",
      "reviewedTakes":0,"correctTakes":0,"completedAt":null,"takes":[
        {"number":1,"style":"NORMAL","durationMs":500,"peakDbfs":-3.0,"clipped":false,"verdict":"FUTURE_VERDICT",
         "reasonCategory":null,"reason":null,"decidedAt":null,"specialistName":null,
         "correction":{"checks":["AUDIO_QUALITY","FUTURE_CHECK"],"observations":null,"requestedAt":"2026-12-10T12:00:00Z","specialistName":null}},
        {"number":2,"style":"FUTURE_STYLE","durationMs":null,"verdict":"PENDING"}
      ]},"meta":{"version":3},"links":{"self":"/api/v1/review-items/$id"}}"""

    @Test
    fun readsResourcesWithSafeEnumFallbacksAndEncodesFilters() = runTest {
        val client = HttpClient(MockEngine { request ->
            val query = request.url.parameters
            assertEquals("Bearer current", request.headers[HttpHeaders.Authorization])
            when (request.url.encodedPath) {
                "/api/v1/contributors" -> {
                    assertEquals("Ána & María", query["filter[q]"])
                    respond("""{"data":[{"type":"contributors","id":"owner","attributes":{
                        "name":null,"variantCodes":["zongolica-ver"],"counts":{"notSent":1,"pending":2,"inReview":0,
                        "complete":1,"partial":0,"incorrect":0,"correctionRequested":0,"total":4},
                        "lastActivityAt":"2026-12-10T13:00:00Z"}}]}""")
                }
                "/api/v1/review-items" -> {
                    assertEquals("owner", query["filter[contributor]"])
                    assertEquals("PENDING,IN_REVIEW", query["filter[result]"])
                    assertEquals("-submittedAt", query["sort"])
                    respond("""{"data":[$item]}""")
                }
                "/api/v1/review-items/$id" -> respond("""{"data":$item}""")
                "/api/v1/review-stats/me" -> respond("""{"data":{"id":"me","type":"review-stats","attributes":{
                    "goal":{"date":"2026-12-10","words":{"done":1,"target":5},"phrases":{"done":0,"target":3},"met":false},
                    "counts":{"pending":1},"recent":[]}}}""")
                else -> error("Unexpected test request")
            }
        })
        client.use {
            val repo = repository(it)
            val contributor = requireNotNull(repo.contributors("Ána & María").getOrNull()).single()
            assertNull(contributor.attributes.name)
            assertEquals(3L, contributor.attributes.counts.sent)
            val record = requireNotNull(repo.items(ReviewFilter("owner", results = setOf(ReviewResult.PENDING, ReviewResult.IN_REVIEW),
                sort = ReviewSort.SUBMITTED_DESC)).getOrNull()).single()
            assertEquals(3, record.version)
            assertEquals(ReviewResult.UNKNOWN, record.attributes.result)
            assertFalse(record.canOpen)
            assertEquals(TakeVerdict.UNKNOWN, record.attributes.takes.first().verdict)
            assertEquals(listOf(CorrectionCheck.AUDIO_QUALITY, CorrectionCheck.UNKNOWN),
                record.attributes.takes.first().correction?.requestedChecks)
            assertNull(record.attributes.takes[1].style)
            assertEquals(record, repo.item(id).getOrNull())
            assertEquals(5, repo.stats().getOrNull()?.goal?.words?.target)
        }
    }

    @Test
    fun mutationsSendTopLevelMetaRenewAfter401AndPreserveReviewErrors() = runTest {
        val expected = listOf(ErrorCode.CONTRIBUTION_NOT_SENT, ErrorCode.TAKE_ALREADY_REVIEWED, ErrorCode.VERSION_CONFLICT,
            ErrorCode.CORRECTION_NEEDS_INCORRECT_TAKE, ErrorCode.SELF_REVIEW_FORBIDDEN)
        var attempts = 0
        var renewals = 0
        val client = HttpClient(MockEngine { request ->
            attempts++
            val body = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
            val data = body.getValue("data").jsonObject
            assertEquals("3", body.getValue("meta").jsonObject.getValue("version").jsonPrimitive.content)
            assertFalse("meta" in data)
            if (request.method.value == "PUT") {
                assertEquals("/api/v1/review-items/$id/takes/1/verdict", request.url.encodedPath)
                assertEquals("take-verdicts", data.getValue("type").jsonPrimitive.content)
                assertEquals("INCORRECT", data.getValue("attributes").jsonObject.getValue("verdict").jsonPrimitive.content)
            } else {
                assertEquals("/api/v1/review-items/$id/takes/2/correction-request", request.url.encodedPath)
                assertEquals("correction-requests", data.getValue("type").jsonPrimitive.content)
            }
            if (attempts == 1) {
                assertEquals("Bearer old", request.headers[HttpHeaders.Authorization])
                respond("{}", HttpStatusCode.Unauthorized)
            } else {
                assertEquals("Bearer current", request.headers[HttpHeaders.Authorization])
                val code = expected[attempts - 2]
                respond("""{"errors":[{"status":"${code.httpStatus}","code":"${code.name}","title":"Error"}]}""",
                    HttpStatusCode.fromValue(code.httpStatus))
            }
        })
        client.use {
            val tokens = object : AccessTokens {
                override val accountId = "specialist"
                override suspend fun current() = Outcome.Success(if (renewals == 0) "old" else "current")
                override suspend fun renew(rejected: String): Outcome<String, ApiFailure> {
                    assertEquals("old", rejected)
                    renewals++
                    return Outcome.Success("current")
                }
            }
            val repo = RemoteReviewRepository(AuthorizedApi(JsonApiHttp(it, "https://api.test"), tokens), "specialist")
            for ((index, code) in expected.withIndex()) {
                val result = if (index < 3) repo.giveVerdict(id, 1, TakeVerdict.INCORRECT, ReviewReason.OTHER, "Detalle", 3)
                    else repo.requestCorrection(id, 2, listOf(CorrectionCheck.AUDIO_QUALITY), "Detalle", 3)
                val failure = assertIs<Outcome.Failure<ApiFailure>>(result).error
                if (code == ErrorCode.SELF_REVIEW_FORBIDDEN) assertEquals(code, assertIs<ApiFailure.Forbidden>(failure).code)
                else assertEquals(code, assertIs<ApiFailure.Conflict>(failure).code)
            }
            assertEquals(1, renewals)
        }
    }

    @Test
    fun sendsPagingWithFiltersAndRejectsMissingOrMalformedMetadata() = runTest {
        var body = """{"data":[$item],"meta":{"page":{"number":2,"size":5,"total":23,"totalPages":5}}}"""
        HttpClient(MockEngine { request ->
            val params = request.url.parameters
            assertEquals("2", params["page[number]"])
            assertEquals("5", params["page[size]"])
            assertEquals("ana", params["filter[contributor]"])
            assertEquals("atl", params["filter[q]"])
            assertEquals("PENDING", params["filter[result]"])
            assertEquals("submittedAt", params["sort"])
            respond(body)
        }).use { client ->
            val repo = repository(client)
            val filter = ReviewFilter(contributor = "ana", query = "atl", results = setOf(ReviewResult.PENDING),
                sort = ReviewSort.SUBMITTED)
            val page = requireNotNull(repo.itemsPage(filter, 2, 5).getOrNull())
            assertEquals(ReviewPage(page.items, 2, 5, 23, 5), page)
            assertEquals(1, page.items.size)
            body = """{"data":[]}"""
            assertEquals(Outcome.Failure(ApiFailure.Unexpected(200, null)), repo.itemsPage(filter, 2, 5))
            body = """{"data":[],"meta":{"page":{"number":"2","size":5,"total":23,"totalPages":5}}}"""
            assertEquals(Outcome.Failure(ApiFailure.Unexpected(200, null)), repo.itemsPage(filter, 2, 5))
        }
    }

    private fun repository(client: HttpClient): ReviewRepository {
        val tokens = object : AccessTokens {
            override val accountId = "specialist"
            override suspend fun current() = Outcome.Success("current")
            override suspend fun renew(rejected: String) = current()
        }
        return RemoteReviewRepository(AuthorizedApi(JsonApiHttp(client, "https://api.test"), tokens), "specialist")
    }
}
