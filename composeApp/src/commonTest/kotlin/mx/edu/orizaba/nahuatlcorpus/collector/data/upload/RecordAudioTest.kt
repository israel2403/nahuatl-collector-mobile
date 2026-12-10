package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AccessTokens
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

class RecordAudioTest {
    @Test
    fun resolvesLocalAndCachedTakesWithTheOwnersSession() = runTest {
        val parent = Path(SystemTemporaryDirectory, "record-audio-${Random.nextLong()}")
        val local = Path(parent, "local.wav")
        SystemFileSystem.createDirectories(parent)
        SystemFileSystem.sink(local).buffered().close()
        val requests = mutableListOf<Pair<String, String?>>()
        var offline = false
        val client = HttpClient(MockEngine { request ->
            requests += request.url.encodedPath to request.headers[HttpHeaders.Authorization]
            if (offline) throw kotlinx.io.IOException("offline")
            respond(byteArrayOf(1, 2))
        })
        var active = "owner"
        val api = AuthorizedApi(JsonApiHttp(client, "https://api.test"), { active }) { id ->
            object : AccessTokens {
                override val accountId = id
                override suspend fun current() = Outcome.Success("token-$id")
                override suspend fun renew(rejected: String) = current()
            }
        }
        val audio = CachedRecordAudio(api, parent.toString(), StandardTestDispatcher(testScheduler))
        val record = Submission("record", "atl", SubmissionState.SUBMITTED,
            takeFiles = listOf(local.toString()))
        val directory = Path(parent, "takes", "owner")
        try {
            assertEquals(local.toString(), audio.take("owner", record, 1))
            assertTrue(requests.isEmpty())
            for (number in 2..3) {
                val expected = Path(directory, "record-$number.wav")
                assertEquals(expected.toString(), audio.take("owner", record, number))
                assertTrue(SystemFileSystem.exists(expected))
                assertEquals(expected.toString(), audio.take("owner", record, number))
            }
            assertEquals<List<Pair<String, String?>>>(listOf(2, 3).map { "/api/v1/contributions/record/takes/$it/audio" to "Bearer token-owner" }, requests)
            active = "other"
            assertNull(audio.take("owner", record, 1))
            assertNull(audio.take("owner", record, 2))
            assertEquals(2, requests.size)
            active = "owner"
            offline = true
            assertNull(audio.take("owner", record.copy(takeFiles = emptyList()), 1))
        } finally {
            client.close()
            for (number in 2..3) SystemFileSystem.delete(Path(directory, "record-$number.wav"), mustExist = false)
            SystemFileSystem.delete(directory, mustExist = false)
            SystemFileSystem.delete(Path(parent, "takes"), mustExist = false)
            SystemFileSystem.delete(local, mustExist = false)
            SystemFileSystem.delete(parent, mustExist = false)
        }
    }
}
