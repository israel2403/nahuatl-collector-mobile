package mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlin.random.Random
import kotlin.test.*
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.io.buffered
import kotlinx.io.readByteArray
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.*
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.CachedTakeDownloader
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.*

class ReviewAudioTest {
    @Test
    fun usesTheSpecialistTokenRenewsOnceAndCachesEachTakeForThatAccount() = runTest {
        val id = "00000000-0000-4000-8000-000000000042"
        val root = Path(SystemTemporaryDirectory, "review-audio-${Random.nextLong()}")
        var active = "specialist"
        var renewed = false
        val paths = mutableListOf<String>()
        val bytes = byteArrayOf(1, 2, 3)
        val client = HttpClient(MockEngine { request ->
            paths += request.url.encodedPath
            assertEquals("audio/wav", request.headers[HttpHeaders.Accept])
            if (!renewed) {
                assertEquals("Bearer old-specialist", request.headers[HttpHeaders.Authorization])
                respond("{}", HttpStatusCode.Unauthorized)
            } else {
                assertEquals("Bearer new-$active", request.headers[HttpHeaders.Authorization])
                respond(bytes)
            }
        })
        val api = AuthorizedApi(JsonApiHttp(client, "https://api.test"), { active }) {
            object : AccessTokens {
                override val accountId = it
                override suspend fun current() = Outcome.Success(if (renewed) "new-$accountId" else "old-specialist")
                override suspend fun renew(rejected: String): Outcome<String, ApiFailure> {
                    assertEquals("old-specialist", rejected)
                    renewed = true
                    return current()
                }
            }
        }
        val audio = RemoteReviewAudio(CachedTakeDownloader(api, root.toString(), StandardTestDispatcher(testScheduler)))
        val files = mutableListOf<Path>()
        try {
            for (n in 1..2) {
                val file = Path(requireNotNull(audio.take(active, id, n).getOrNull())).also(files::add)
                assertEquals(Path(root, "takes", active, "$id-$n.wav"), file)
                assertContentEquals(bytes, SystemFileSystem.source(file).buffered().use { it.readByteArray() })
                assertEquals(file.toString(), audio.take(active, id, n).getOrNull())
            }
            assertEquals(listOf(1, 1, 2).map { "/api/v1/contributions/$id/takes/$it/audio" }, paths)
            active = "other"
            assertEquals(Outcome.Failure(ApiFailure.Unauthenticated), audio.take("specialist", id, 1))
            val other = Path(requireNotNull(audio.take(active, id, 1).getOrNull())).also(files::add)
            assertNotEquals(files.first(), other)
            assertEquals(4, paths.size)
            assertIs<Outcome.Failure<ApiFailure>>(audio.take(active, "../escape", 1))
        } finally {
            client.close()
            files.forEach { SystemFileSystem.delete(it, mustExist = false) }
            listOf(Path(root, "takes", "specialist"), Path(root, "takes", "other"), Path(root, "takes"), root)
                .forEach { SystemFileSystem.delete(it, mustExist = false) }
        }
    }
}
