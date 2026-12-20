package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.jsonApiBody
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.shared.api.ContributionAttributes
import mx.edu.orizaba.nahuatlcorpus.shared.api.TakeAttributes
import mx.edu.orizaba.nahuatlcorpus.shared.api.toResource
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionId
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionStatus
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Sha256
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeNumber
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeStyle
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiDocument
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.JsonApiJson
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ResourceObject
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

/** What one upload attempt achieved. */
sealed interface UploadResult {
    /** The server has the contribution with all takes and marked it submitted. */
    data class Submitted(val publicCode: String?) : UploadResult

    /** Offline, server busy or rate limited: try again later. */
    data object RetryLater : UploadResult

    /** No usable session: try again after the contributor signs in. */
    data object SignedOut : UploadResult
    data object PeriodEnded : UploadResult

    /** The server refused the content; retrying cannot help. */
    data class Rejected(val code: ErrorCode?) : UploadResult
}

internal sealed interface AnnouncementResult {
    data object Announced : AnnouncementResult
    data object Retry : AnnouncementResult

    /** Nothing to do now: a draft that cannot be announced, or no usable session. */
    data object Stop : AnnouncementResult

    /** The server refused the record for good (e.g. a duplicate); sending it would fail the same way. */
    data class Refused(val code: ErrorCode?) : AnnouncementResult
}

/**
 * Sends one completed draft to recording-service. Every step is idempotent, so an attempt can be
 * repeated after any interruption: the client-chosen contribution id makes "create" safe to resend,
 * takes already stored with the same digest are skipped, and submitting twice is accepted.
 */
class ContributionUploader(
    private val api: AuthorizedApi,
    private val io: CoroutineDispatcher,
    private val deviceInfo: String,
) {
    /** Creates the RECEIVING record with metadata only. No WAV or submit request is sent. */
    internal suspend fun announce(draft: RecordingDraft, recordedAt: String): AnnouncementResult {
        val kind = draft.kind ?: return AnnouncementResult.Stop
        val id = ContributionId.parse(draft.contributionId).getOrNull() ?: return AnnouncementResult.Stop
        return when (val result = create(draft, kind, id, recordedAt)) {
            is Outcome.Success -> AnnouncementResult.Announced
            is Outcome.Failure -> {
                if (result.error.sameContent() == true) return AnnouncementResult.Announced
                when (val outcome = result.error.asResult()) {
                    UploadResult.RetryLater -> AnnouncementResult.Retry
                    is UploadResult.Rejected -> AnnouncementResult.Refused(outcome.code)
                    else -> AnnouncementResult.Stop
                }
            }
        }
    }

    private suspend fun create(draft: RecordingDraft, kind: ContributionKind, id: ContributionId, recordedAt: String?) = run {
        val resource = draft.metadata.toContributionDraft(kind).toResource(id, recordedAt, deviceInfo)
        val body = JsonApiDocument(data = JsonApiJson.encodeToJsonElement(resource))
        api.send(ApiRequest(HttpMethod.Post, CONTRIBUTIONS, jsonApiBody(body)))
    }

    private fun ApiFailure.sameContent(): Boolean? =
        (this as? ApiFailure.Conflict)?.takeIf { it.code == ErrorCode.RESOURCE_ALREADY_EXISTS }
            ?.meta?.get("sameContent")?.let { (it as? JsonPrimitive)?.booleanOrNull }

    suspend fun upload(draft: RecordingDraft, recordedAt: String?): UploadResult {
        val kind = draft.kind ?: return UploadResult.Rejected(ErrorCode.REQUIRED_FIELD)
        val id = ContributionId.parse(draft.contributionId).getOrNull() ?: return UploadResult.Rejected(ErrorCode.INVALID_VALUE)
        val takes = draft.confirmedTakes
        if (takes.isEmpty()) return UploadResult.Rejected(ErrorCode.TAKES_INCOMPLETE)

        var remote = when (val created = create(draft, kind, id, recordedAt)) {
            is Outcome.Success -> created.value.document?.let(::contribution) ?: return UploadResult.RetryLater
            is Outcome.Failure -> {
                val error = created.error
                val sameContent = error.sameContent()
                when (sameContent) {
                    // An earlier attempt created it and the answer was lost.
                    true -> when (val found = fetch(id)) {
                        is Outcome.Success -> found.value
                        is Outcome.Failure -> return found.error
                    }
                    false -> return UploadResult.Rejected(ErrorCode.RESOURCE_ALREADY_EXISTS)
                    null -> return error.asResult()
                }
            }
        }
        if (remote.status == ContributionStatus.RECEIVING) {
            for (take in takes) {
                val digest = take.analysis?.sha256Hex?.let { Sha256.fromHex(it).getOrNull() }
                    ?: return UploadResult.Rejected(ErrorCode.INVALID_VALUE)
                if (remote.takes[take.number] == digest.toHex()) continue
                val path = Path(take.filePath)
                val size = withContext(io) { SystemFileSystem.metadataOrNull(path)?.size?.takeIf { it > 0 } }
                    ?: return UploadResult.Rejected(ErrorCode.INVALID_VALUE)
                val number = TakeNumber.of(take.number).getOrNull() ?: return UploadResult.Rejected(ErrorCode.INVALID_VALUE)
                val style = TakeStyle.forTake(number)
                val request = ApiRequest(
                    method = HttpMethod.Put,
                    path = "$CONTRIBUTIONS/${id.value}/takes/${take.number}/audio?style=${style.name}",
                    body = { WavFileContent(path, size, io) },
                    headers = mapOf("Content-Digest" to digest.toContentDigest()),
                )
                when (val uploaded = api.send(request)) {
                    is Outcome.Success -> Unit
                    is Outcome.Failure -> return uploaded.error.asResult()
                }
            }
            remote = when (val found = fetch(id)) {
                is Outcome.Success -> found.value
                is Outcome.Failure -> return found.error
            }
        }
        if (remote.status == ContributionStatus.RECEIVING) {
            val submit = buildJsonObject {
                put("type", "contributions")
                put("id", id.value)
                put("attributes", buildJsonObject { put("status", ContributionStatus.SUBMITTED.name) })
                put("meta", buildJsonObject { put("version", remote.version) })
            }
            val request = ApiRequest(HttpMethod.Patch, "$CONTRIBUTIONS/${id.value}", jsonApiBody(JsonApiDocument(data = submit)))
            remote = when (val submitted = api.send(request)) {
                is Outcome.Success -> submitted.value.document?.let(::contribution) ?: return UploadResult.RetryLater
                // Someone else changed it in between (another attempt): the next attempt reads it again.
                is Outcome.Failure -> return if ((submitted.error as? ApiFailure.Conflict)?.code == ErrorCode.VERSION_CONFLICT) {
                    UploadResult.RetryLater
                } else submitted.error.asResult()
            }
        }
        return if (remote.status == ContributionStatus.RECEIVING) UploadResult.RetryLater
        else UploadResult.Submitted(remote.publicCode)
    }

    private suspend fun fetch(id: ContributionId): Outcome<RemoteContribution, UploadResult> =
        when (val found = api.send(ApiRequest(HttpMethod.Get, "$CONTRIBUTIONS/${id.value}?include=takes"))) {
            is Outcome.Success -> found.value.document?.let(::contribution)?.let { Outcome.Success(it) }
                ?: Outcome.Failure(UploadResult.RetryLater)
            is Outcome.Failure -> Outcome.Failure(found.error.asResult())
        }

    private fun contribution(document: JsonApiDocument): RemoteContribution? = try {
        val data = document.data ?: return null
        val resource = JsonApiJson.decodeFromJsonElement<ResourceObject<ContributionAttributes>>(data)
        val attributes = resource.attributes ?: return null
        val version = (resource.meta?.get("version") as? JsonPrimitive)?.intOrNull ?: return null
        val takes = document.included.orEmpty().filter { it.type == "takes" }.mapNotNull { take ->
            take.attributes?.let { JsonApiJson.decodeFromJsonElement<TakeAttributes>(JsonObject(it - "cleaned")) }
        }.associate { it.number to it.sha256.lowercase() }
        RemoteContribution(attributes.status ?: return null, version, attributes.publicCode, takes)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun ApiFailure.asResult(): UploadResult = when (this) {
        ApiFailure.Unauthenticated -> UploadResult.SignedOut
        is ApiFailure.Transient, is ApiFailure.RateLimited -> UploadResult.RetryLater
        is ApiFailure.Unexpected -> if (status >= 500 || status == 408) UploadResult.RetryLater else UploadResult.Rejected(code)
        is ApiFailure.Forbidden -> UploadResult.Rejected(code)
        is ApiFailure.Validation -> UploadResult.Rejected(errors.firstOrNull()?.code)
        is ApiFailure.Conflict -> UploadResult.Rejected(code)
        ApiFailure.NotFound -> UploadResult.Rejected(ErrorCode.RESOURCE_NOT_FOUND)
    }

    private data class RemoteContribution(
        val status: ContributionStatus,
        val version: Int,
        val publicCode: String?,
        /** Take number to stored SHA-256 (hex). */
        val takes: Map<Int, String>,
    )

    private companion object {
        const val CONTRIBUTIONS = "/api/v1/contributions"
    }
}

/** Streams a WAV file as the request body without loading it into memory. */
private class WavFileContent(
    private val path: Path,
    override val contentLength: Long,
    private val io: CoroutineDispatcher,
) : OutgoingContent.WriteChannelContent() {
    override val contentType: ContentType = ContentType("audio", "wav")

    override suspend fun writeTo(channel: ByteWriteChannel) {
        val buffer = ByteArray(64 * 1024)
        withContext(io) { SystemFileSystem.source(path).buffered() }.use { source ->
            while (true) {
                val read = withContext(io) { source.readAtMostTo(buffer) }
                if (read <= 0) break
                channel.writeFully(buffer, 0, read)
            }
        }
    }
}
