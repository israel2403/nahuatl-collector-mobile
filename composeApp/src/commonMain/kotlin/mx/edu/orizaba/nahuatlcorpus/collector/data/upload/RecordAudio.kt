package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import io.ktor.http.HttpMethod
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

/** Finds a playable file for a saved record's first take (the "Ritmo normal" one). */
fun interface RecordAudio {
    /** Local path, or null when the audio is neither on the phone nor downloadable right now. */
    suspend fun firstTake(accountId: String, item: Submission): String?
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
    override suspend fun firstTake(accountId: String, item: Submission): String? = withContext(io) {
        if (api.accountId != accountId) return@withContext null
        item.takeFiles.firstOrNull()?.takeIf { SystemFileSystem.exists(Path(it)) }?.let { return@withContext it }
        if (item.state != SubmissionState.SUBMITTED) return@withContext null
        val cached = Path(cacheDir, "takes", accountId, "${item.contributionId}-1.wav")
        if (SystemFileSystem.exists(cached)) return@withContext cached.toString()
        val response = api.send(
            ApiRequest(HttpMethod.Get, "$CONTRIBUTIONS/${item.contributionId}/takes/1/audio", accept = WAV),
            expectedAccountId = accountId,
        )
        val bytes = (response as? Outcome.Success)?.value?.bytes ?: return@withContext null
        try {
            cached.parent?.let { SystemFileSystem.createDirectories(it) }
            val partial = Path("$cached.part")
            SystemFileSystem.sink(partial).buffered().use { it.write(bytes) }
            SystemFileSystem.atomicMove(partial, cached)
            cached.toString()
        } catch (_: IOException) {
            null
        }
    }

    private companion object {
        const val CONTRIBUTIONS = "/api/v1/contributions"
        const val WAV = "audio/wav"
    }
}
