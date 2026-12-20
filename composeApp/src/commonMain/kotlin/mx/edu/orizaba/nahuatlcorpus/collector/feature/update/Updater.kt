package mx.edu.orizaba.nahuatlcorpus.collector.feature.update

import io.ktor.http.Url
import io.ktor.http.URLProtocol
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlinx.io.Source
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Sha256
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

@Serializable
internal data class UpdateHistory(
    val day: String = "",
    val release: Release? = null,
    val dismissed: String = "",
    val forced: Boolean = false,
)

internal interface UpdatePlatform {
    val versionCode: Int
    val apiBaseUrl: String
    var history: UpdateHistory
    suspend fun download(url: String, chunk: (Int) -> Unit)
    suspend fun verify(matches: (Long, Source) -> Boolean): Boolean
    fun delete()
    fun canInstall(): Boolean
    fun settings()
    fun install()
}

internal sealed interface UpdateState {
    data object UpToDate : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Required(val release: Release) : UpdateState
    data class Downloading(val progress: Float) : UpdateState
    data object ReadyToInstall : UpdateState
    data class Failed(val reason: Reason) : UpdateState
}

internal enum class Reason { Offline, HashMismatch, DownloadError, NotAllowed }

internal sealed interface UpdateIntent {
    data object Update : UpdateIntent
    data object Dismiss : UpdateIntent
    data object Settings : UpdateIntent
    data object Resume : UpdateIntent
}

/** Process-owned, serialized on Main. Only the file transfer and digest run on IO. */
internal class Updater(
    private val platform: UpdatePlatform,
    private val latest: suspend () -> Release?,
    val online: StateFlow<Boolean>,
    private val scope: CoroutineScope,
    private val today: () -> String = { Clock.System.todayIn(TimeZone.currentSystemDefault()).toString() },
) {
    private val mutable = MutableStateFlow<UpdateState>(UpdateState.UpToDate)
    val state = mutable.asStateFlow()
    private val forced = MutableStateFlow(platform.history.forced)
    val required = forced.asStateFlow()
    private var waiting = false
    private var checking = false
    private var recording = false
    private var verified = false

    fun requireUpdate() {
        if (forced.value) return
        platform.history = platform.history.copy(forced = true)
        forced.value = true
    }

    fun recording(active: Boolean) {
        recording = active
    }

    suspend fun check() {
        if (recording || !online.value || checking || mutable.value is UpdateState.Downloading || verified) return
        val day = today()
        if (platform.history.day != day) refresh(day)
        else if (mutable.value is UpdateState.Failed && !forced.value) return
        if (!recording && online.value) present()
    }

    private suspend fun refresh(day: String) {
        checking = true
        try {
            val release = latest()
            val history = platform.history
            platform.history = history.copy(day = day, release = release ?: history.release)
        } finally {
            checking = false
        }
    }

    private fun present() {
        val history = platform.history
        val release = history.release
        mutable.value = when {
            release == null || release.versionCode <= platform.versionCode ->
                if (history.forced) UpdateState.Failed(Reason.DownloadError) else UpdateState.UpToDate
            history.forced || platform.versionCode < release.minVersionCode -> UpdateState.Required(release)
            history.dismissed == today() -> UpdateState.UpToDate
            else -> UpdateState.Available(release)
        }
    }

    fun accept(intent: UpdateIntent) {
        if (recording || mutable.value is UpdateState.Downloading || (checking && intent == UpdateIntent.Update)) return
        try {
            when (intent) {
                UpdateIntent.Dismiss -> {
                    if (mutable.value is UpdateState.Available) {
                        platform.history = platform.history.copy(dismissed = today())
                        present()
                    }
                }
                UpdateIntent.Update -> if (verified) install() else download()
                UpdateIntent.Settings -> if (verified) {
                    platform.settings()
                    waiting = true
                }
                UpdateIntent.Resume -> if (waiting) {
                    waiting = false
                    install()
                }
            }
        } catch (_: Exception) {
            mutable.value = UpdateState.Failed(Reason.NotAllowed)
        }
    }

    private fun download() {
        if (!online.value) {
            mutable.value = UpdateState.Failed(Reason.Offline)
            return
        }
        val release = platform.history.release
        if (release == null || release.versionCode <= platform.versionCode) {
            // A 426 can arrive after today's check. Only an explicit tap retries stale metadata.
            if (forced.value) scope.launch {
                refresh(today())
                if (!recording) {
                    present()
                    if (mutable.value is UpdateState.Required) download()
                }
            }
            return
        }
        val url = try {
            Url(release.downloadUrl)
        } catch (_: Exception) {
            mutable.value = UpdateState.Failed(Reason.DownloadError)
            return
        }
        if (url.protocol != URLProtocol.HTTPS || url.host != Url(platform.apiBaseUrl).host ||
            url.user != null || url.password != null || !release.downloadUrl.startsWith("https://")) {
            mutable.value = UpdateState.Failed(Reason.DownloadError)
            return
        }
        mutable.value = UpdateState.Downloading(0f)
        scope.launch {
            try {
                var count = 0L
                platform.download(url.toString()) { length ->
                    count += length
                    if (count > release.size) throw VerificationFailure()
                    mutable.value = UpdateState.Downloading(count.toFloat() / release.size)
                }
                val matches = platform.verify { size, source ->
                    size == release.size && Sha256.compute(source).getOrNull()?.toHex() == release.sha256
                }
                if (!matches) throw VerificationFailure()
                verified = true
                mutable.value = UpdateState.ReadyToInstall
                if (!recording) install()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                mutable.value = UpdateState.Failed(when {
                    verified -> Reason.NotAllowed
                    failure is VerificationFailure -> Reason.HashMismatch
                    !online.value -> Reason.Offline
                    else -> Reason.DownloadError
                })
            } finally {
                if (!verified) platform.delete()
            }
        }
    }

    private fun install() {
        if (platform.canInstall()) {
            try {
                platform.install()
                mutable.value = UpdateState.ReadyToInstall
            } catch (_: Exception) {
                // Android may evict a cache file while the user is in Settings.
                verified = false
                mutable.value = UpdateState.Failed(Reason.DownloadError)
            }
        } else mutable.value = UpdateState.Failed(Reason.NotAllowed)
    }

    private class VerificationFailure : Exception()
}
