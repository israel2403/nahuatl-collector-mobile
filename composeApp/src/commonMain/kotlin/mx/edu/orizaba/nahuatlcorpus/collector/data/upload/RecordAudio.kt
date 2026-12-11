package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import io.ktor.http.HttpMethod
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mx.edu.orizaba.nahuatlcorpus.shared.domain.REQUIRED_TAKES
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

/** Finds a playable file for a take owned by the current account. */
fun interface RecordAudio {
    /** Local path, or null when the audio is neither on the phone nor downloadable right now. */
    suspend fun take(accountId: String, item: Submission, number: Int): String?
}

/** Uses queued audio when it is still on the device and downloads submitted audio otherwise. */
class CachedRecordAudio(
    private val api: AuthorizedApi,
    cacheDir: String,
    private val io: CoroutineDispatcher,
) : RecordAudio {
    private val downloader = CachedTakeDownloader(api, cacheDir, io)

    override suspend fun take(accountId: String, item: Submission, number: Int): String? = withContext(io) {
        if (api.accountId != accountId || number !in 1..REQUIRED_TAKES) return@withContext null
        val local = item.takes.firstOrNull { it.number == number }?.filePath
            ?: item.takeFiles.getOrNull(number - 1).takeIf { item.takes.isEmpty() }
        local?.takeIf { SystemFileSystem.exists(Path(it)) }?.let { return@withContext it }
        if (item.state != SubmissionState.SUBMITTED) return@withContext null
        downloader.take(accountId, item.contributionId, number).getOrNull()
    }
}

/** Cached originals are isolated by account, including when a specialist and contributor share a phone. */
internal class CachedTakeDownloader(
    private val api: AuthorizedApi,
    private val cacheDir: String,
    private val io: CoroutineDispatcher,
) {
    private val cacheWrites = Mutex()

    suspend fun take(accountId: String, contributionId: String, number: Int): Outcome<String, ApiFailure> = withContext(io) {
        if (api.accountId != accountId) return@withContext Outcome.Failure(ApiFailure.Unauthenticated)
        if (number !in 1..REQUIRED_TAKES || !pathSegment.matches(contributionId) || !pathSegment.matches(accountId)) {
            return@withContext Outcome.Failure(ApiFailure.NotFound)
        }
        val cached = Path(cacheDir, "takes", accountId, "$contributionId-$number.wav")
        if (SystemFileSystem.exists(cached)) return@withContext Outcome.Success(cached.toString())
        val response = api.send(
            ApiRequest(HttpMethod.Get, "/api/v1/contributions/$contributionId/takes/$number/audio", accept = "audio/wav"),
            expectedAccountId = accountId,
        )
        val bytes = when (response) {
            is Outcome.Failure -> return@withContext response
            is Outcome.Success -> response.value.bytes?.takeIf { it.isNotEmpty() }
                ?: return@withContext Outcome.Failure(ApiFailure.Unexpected(response.value.status, null))
        }
        cacheWrites.withLock {
            if (api.accountId != accountId) return@withLock Outcome.Failure(ApiFailure.Unauthenticated)
            if (SystemFileSystem.exists(cached)) return@withLock Outcome.Success(cached.toString())
            try {
                cached.parent?.let { SystemFileSystem.createDirectories(it) }
                val partial = Path("$cached.part")
                try {
                    SystemFileSystem.sink(partial).buffered().use { it.write(bytes) }
                    SystemFileSystem.atomicMove(partial, cached)
                } finally {
                    SystemFileSystem.delete(partial, mustExist = false)
                }
                Outcome.Success(cached.toString())
            } catch (_: IOException) {
                Outcome.Failure(ApiFailure.Transient("audio cache"))
            }
        }
    }

    private companion object { val pathSegment = Regex("[A-Za-z0-9_-]{1,64}") }
}
