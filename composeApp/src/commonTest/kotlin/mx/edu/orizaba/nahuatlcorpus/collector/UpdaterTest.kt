package mx.edu.orizaba.nahuatlcorpus.collector.feature.update

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp
import kotlin.test.*
import kotlinx.io.Buffer
import kotlinx.io.Source

class UpdaterTest {
    private val apk = Release(12, "0.2.0", 10,
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", 3, "https://api.test/app.apk")
    private val device = object : UpdatePlatform {
        override val versionCode = 10
        override val apiBaseUrl = "https://api.test"
        override var history = UpdateHistory()
        var allowed = true
        var installs = 0
        var downloads = 0
        var settingsOpened = false
        var deleted = false
        override suspend fun download(url: String, chunk: (Int) -> Unit) {
            downloads++
            chunk(1)
            chunk(2)
        }
        override suspend fun verify(matches: (Long, Source) -> Boolean) =
            matches(3, Buffer().apply { write("abc".encodeToByteArray()) })

        override fun delete() { deleted = true }
        override fun canInstall() = allowed
        override fun settings() { settingsOpened = true }
        override fun install() { installs++ }
    }
    private val online = MutableStateFlow(true)
    private var calls = 0
    private var day = "Monday"
    private var release = apk

    private fun scenario(block: suspend Updater.() -> Unit) = runTest {
        Updater(device, { calls++; release }, online, this) { day }.block()
    }

    @Test fun current() = scenario {
        release = apk.copy(versionCode = 10)
        check()
        assertEquals(UpdateState.UpToDate, state.value)
    }

    @Test fun availableOncePerDay() = scenario {
        check()
        assertEquals(UpdateState.Available(apk), state.value)
        accept(UpdateIntent.Dismiss)
        check()
        assertEquals(UpdateState.UpToDate, state.value)
        assertEquals(1, calls)
        day = "Tuesday"
        check()
        assertEquals(2, calls)
        assertEquals(UpdateState.Available(apk), state.value)
    }

    @Test fun minimum() = scenario {
        release = apk.copy(minVersionCode = 11)
        check()
        assertEquals(UpdateState.Required(release), state.value)
    }

    @Test fun otherApiRequiresUpgrade() = scenario {
        check()
        val engine = MockEngine {
            respond("""{"errors":[{"status":"426","code":"APP_UPDATE_REQUIRED"}]}""", HttpStatusCode.UpgradeRequired)
        }
        HttpClient(engine).use {
            JsonApiHttp(it, device.apiBaseUrl, onUpdateRequired = ::requireUpdate)
                .send(ApiRequest(HttpMethod.Get, "/api/v1/catalog/variants"))
        }
        check()
        assertEquals(UpdateState.Required(apk), state.value)
        assertEquals(1, calls)
    }

    @Test fun staleMetadataAfter426WaitsForExplicitRetry() = scenario {
        release = apk.copy(versionCode = 10)
        check()
        requireUpdate()
        check()
        assertEquals(1, calls)
        assertEquals(UpdateState.Failed(Reason.DownloadError), state.value)
        release = apk
        accept(UpdateIntent.Update)
        kotlinx.coroutines.yield()
        kotlinx.coroutines.yield()
        assertEquals(1, device.installs)
    }

    @Test fun offlineDownloadDoesNotTouchCache() = scenario {
        check()
        this@UpdaterTest.online.value = false
        accept(UpdateIntent.Update)
        assertEquals(UpdateState.Failed(Reason.Offline), state.value)
        assertEquals(0, device.downloads)
    }

    @Test fun offline() = scenario {
        this@UpdaterTest.online.value = false
        check()
        assertEquals(0, calls)
    }

    @Test fun recordingSkipsCheck() = scenario {
        recording(true)
        check()
        assertEquals(0, calls)
    }

    @Test fun wrongHost() = scenario {
        release = apk.copy(downloadUrl = "https://api.test.example/app.apk")
        check()
        accept(UpdateIntent.Update)
        assertEquals(UpdateState.Failed(Reason.DownloadError), state.value)
        assertEquals(0, device.downloads)
    }

    @Test fun badDigest() = mismatch(apk.copy(sha256 = "0".repeat(64)))
    @Test fun shortFile() = mismatch(apk.copy(size = 4))
    @Test fun oversizedFile() = mismatch(apk.copy(size = 2))

    private fun mismatch(bad: Release) = scenario {
        release = bad
        check()
        accept(UpdateIntent.Update)
        kotlinx.coroutines.yield()
        assertEquals(UpdateState.Failed(Reason.HashMismatch), state.value)
        assertTrue(device.deleted)
        assertEquals(0, device.installs)
    }

    @Test fun resumesAfterPermission() = scenario {
        device.allowed = false
        check()
        accept(UpdateIntent.Update)
        kotlinx.coroutines.yield()
        assertEquals(UpdateState.Failed(Reason.NotAllowed), state.value)
        accept(UpdateIntent.Settings)
        assertTrue(device.settingsOpened)
        device.allowed = true
        accept(UpdateIntent.Resume)
        accept(UpdateIntent.Resume)
        assertEquals(1, device.installs)
        assertEquals(UpdateState.ReadyToInstall, state.value)
    }

    @Test fun publicReleaseAndVersionHeader() = runTest {
        assertEquals(apk, parse())
    }

    @Test fun malformedMetadata() = runTest {
        assertNull(parse(hash = "abc"))
        assertNull(parse(hash = "G".repeat(64)))
        assertNull(parse(size = "0"))
        assertNull(parse(size = "\"3\""))
        assertNull(parse(code = "-1"))
        assertNull(parse(code = "1.2"))
    }

    private suspend fun parse(hash: String = apk.sha256, size: String = "3", code: String = "12"): Release? {
        val engine = MockEngine { request ->
            assertEquals("/api/v1/app-releases/latest", request.url.encodedPath)
            assertEquals("10", request.headers["X-App-Version"])
            assertEquals("application/vnd.api+json", request.headers["Accept"])
            assertNull(request.headers["Authorization"])
            respond("""{"data":{"type":"app-releases","id":"12","attributes":{
                "versionCode":$code,"versionName":"0.2.0","minVersionCode":10,"sha256":"$hash",
                "size":$size,"downloadUrl":"${apk.downloadUrl}","notes":""}},"jsonapi":{"version":"1.1"}}""")
        }
        return HttpClient(engine) { appVersion(10) }.use {
            ReleaseRepository(JsonApiHttp(it, device.apiBaseUrl)).latest()
        }
    }
}
