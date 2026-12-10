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

/** Finds a playable file for a take owned by the current account. */
fun interface RecordAudio {
    /** Local path, or null when the audio is neither on the phone nor downloadable right now. */
    suspend fun take(accountId: String, item: Submission, number: Int): String?
}

/**
 * Pending records still have their audio on the phone. Sent records do not (it is deleted once the server
 * has it), so their first take is downloaded once from recording-service and kept in [cacheDir].
 */
class CachedRecordAudio(
    private val api: AuthorizedApi,
    private val cacheDir: String,
    private val io: CoroutineDispatcher,
) : RecordAudio {
    private val cacheWrites = Mutex()

    override suspend fun take(accountId: String, item: Submission, number: Int): String? = withContext(io) {
        if (api.accountId != accountId || number !in 1..REQUIRED_TAKES) return@withContext null
        val local = item.takes.firstOrNull { it.number == number }?.filePath
            ?: item.takeFiles.getOrNull(number - 1).takeIf { item.takes.isEmpty() }
        local?.takeIf { SystemFileSystem.exists(Path(it)) }?.let { return@withContext it }
        if (item.state != SubmissionState.SUBMITTED) return@withContext null
        val cached = Path(cacheDir, "takes", accountId, "${item.contributionId}-$number.wav")
        if (SystemFileSystem.exists(cached)) return@withContext cached.toString()
        val response = api.send(
            ApiRequest(HttpMethod.Get, "$CONTRIBUTIONS/${item.contributionId}/takes/$number/audio", accept = WAV),
            expectedAccountId = accountId,
        )
        val bytes = (response as? Outcome.Success)?.value?.bytes ?: return@withContext null
        cacheWrites.withLock {
            if (api.accountId != accountId) return@withLock null
            try {
                cached.parent?.let { SystemFileSystem.createDirectories(it) }
                val partial = Path("$cached.part")
                try {
                    SystemFileSystem.sink(partial).buffered().use { it.write(bytes) }
                    SystemFileSystem.atomicMove(partial, cached)
                } finally {
                    SystemFileSystem.delete(partial, mustExist = false)
                }
                cached.toString()
            } catch (_: IOException) {
                null
            }
        }
    }

    private companion object {
        const val CONTRIBUTIONS = "/api/v1/contributions"
        const val WAV = "audio/wav"
    }
}
