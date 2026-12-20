package mx.edu.orizaba.nahuatlcorpus.collector.platform

import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import mx.edu.orizaba.nahuatlcorpus.collector.feature.update.*
import android.app.NotificationManager
import android.util.Log
import io.ktor.http.HttpMethod
import mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity.Connectivity
import mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity.ConnectivityMonitor
import mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity.ServerReachability
import mx.edu.orizaba.nahuatlcorpus.collector.data.storage.StorageInfo
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SentLog
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationRead
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.RemoteNotificationRepository
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import android.content.Context
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.RemoteReviewAudio
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.CachedTakeDownloader
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.RemoteAuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AccountProfile
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.profile
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.RemoteCatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftFiles
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.CollectorDatabase
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.createCollectorDatabase
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.CachedRecordAudio
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.ContributionUploader
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.GrantUploader
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.AutoSendSettings
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.PersistentSubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionFiles
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft

/**
 * Process-wide services. The upload worker runs without any screen, so the session, database and
 * queue live here rather than in the screen's Koin container (which binds these same instances).
 */
internal class CollectorServices private constructor(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val now = { Clock.System.now() }

    val database: CollectorDatabase = createCollectorDatabase(app)
    val files = AndroidFiles(app)

    val updatePlatform: AndroidUpdate = AndroidUpdate(app, apiBaseUrl(app)) { client }
    private val client: HttpClient = HttpClient(OkHttp) {
        appVersion(updatePlatform.versionCode)
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            requestTimeoutMillis = 120_000
            socketTimeoutMillis = 60_000
        }
    }
    private val reachability = ServerReachability()
    val storage: StorageInfo = AndroidStorage(app)
    private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http = JsonApiHttp(client, updatePlatform.apiBaseUrl, reachability) {
        updateScope.launch { updater.requireUpdate() }
    }
    val updater: Updater = Updater(
        updatePlatform, ReleaseRepository(http)::latest,
        validatedNetwork(app).stateIn(scope, SharingStarted.Eagerly, false), updateScope,
    )

    /** Offline banner state. The probe is any answer from the gateway (an anonymous call gets 401). */
    val connectivity = ConnectivityMonitor(validatedNetwork(app), reachability, scope, probe = {
        http.send(ApiRequest(HttpMethod.Get, "/api/v1/catalog/variants"))
    })

    val push = AndroidPush(app)
    val auth = RemoteAuthRepository(
        http, KeystoreTokenStore(app), Dispatchers.IO, AndroidDeviceSigner(app),
        pendingUploads = { id -> database.submissionDao().unsentOwners().first().count { it == id } },
        logoutDevice = push::logoutRequest, background = scope, now = now,
    )
    private val api = AuthorizedApi(http, { auth.accountId }, auth::tokensFor)

    /** The inbox serves both profiles with the active account's tokens. */
    val notificationsApi = AuthorizedApi(http, { auth.accountId }, auth::tokensFor)

    val reviewApi = AuthorizedApi(http, {
        auth.session.value?.takeIf { it.profile == AccountProfile.SPECIALIST }?.accountId
    }, auth::specialistTokensFor)

    val reviewAudio = RemoteReviewAudio(
        CachedTakeDownloader(reviewApi, app.cacheDir.absolutePath, Dispatchers.IO),
    )

    val recordAudio = CachedRecordAudio(api, app.cacheDir.absolutePath, Dispatchers.IO)

    val catalog = RemoteCatalogRepository(
        api, database.catalogCacheDao(), { now().toEpochMilliseconds() }, scope,
        online = { auth.accountId != null && connectivity.state.value != Connectivity.OFFLINE },
        warn = { Log.w("Catalog", "Could not refresh $it") },
    )

    val autoSend = object : AutoSendSettings {
        private val preferences = app.getSharedPreferences("submission_preferences", Context.MODE_PRIVATE)
        override fun enabled(accountId: String): Boolean = preferences.getBoolean(accountId, false)
        override fun observe(accountId: String) = callbackFlow {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == accountId) trySend(enabled(accountId))
            }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            trySend(enabled(accountId))
            awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
        }.distinctUntilChanged()

        override suspend fun set(accountId: String, enabled: Boolean) {
            withContext(Dispatchers.IO) { check(preferences.edit().putBoolean(accountId, enabled).commit()) }
        }
    }

    val sentLog = object : SentLog {
        private val preferences = app.getSharedPreferences("sent_log", Context.MODE_PRIVATE)
        private fun read(accountId: String): Long? =
            preferences.getLong(accountId, 0L).takeIf { it > 0 }

        override fun lastSent(accountId: String) = callbackFlow {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == accountId) trySend(read(accountId))
            }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            trySend(read(accountId))
            awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
        }.distinctUntilChanged()

        override suspend fun record(accountId: String, atMs: Long) {
            withContext(Dispatchers.IO) {
                if (atMs > (read(accountId) ?: 0)) preferences.edit().putLong(accountId, atMs).apply()
            }
        }
    }

    private val deviceInfo = "Android ${Build.VERSION.RELEASE}; ${Build.MANUFACTURER} ${Build.MODEL}"
    fun displayName(id: String) = auth.accounts.value.firstOrNull { it.accountId == id }?.fullname

    val queue = PersistentSubmissionQueue(
        dao = database.submissionDao(),
        displayName = ::displayName,
        files = files,
        scheduler = WorkManagerUploadScheduler(app),
        uploaderFor = { id ->
            ContributionUploader(
                AuthorizedApi(http, auth.contributorTokensFor(id)), Dispatchers.IO,
                deviceInfo,
            )
        },
        hasSession = auth::canUpload,
        grants = GrantUploader(auth, http, Dispatchers.IO, deviceInfo),
        signedInAccount = { auth.accountId?.takeIf(auth::canUpload) },
        nowMs = { now().toEpochMilliseconds() },
        autoSend = { id -> auth.canUpload(id) && autoSend.enabled(id) },
        canStartUploads = auth::canUpload,
        sentLog = sentLog,
        onSubmitted = catalog::prefetch,
    )

    init {
        scope.launch {
            registerActiveDevice(auth.session.map { it?.accountId }.distinctUntilChanged(), push.tokens) { account, token ->
                notificationsApi.send(deviceRequest(HttpMethod.Put, token), expectedAccountId = account)
            }
        }
        scope.launch {
            var previous = auth.accountId
            auth.session.map { it?.accountId }.distinctUntilChanged().collectLatest { account ->
                if (previous != account) app.getSystemService(NotificationManager::class.java)?.cancelAll()
                previous = account
                if (push.enabled && account != null && auth.session.value?.profile == AccountProfile.CONTRIBUTOR) {
                    val reminders = RemoteNotificationRepository(notificationsApi, account).reminders()
                    if (reminders is NotificationRead.Loaded && reminders.value && auth.accountId == account) {
                        push.askOnFirstLogin()
                    }
                }
            }
        }
        // Restore unfinished work for all stored accounts at startup and after a sign-in.
        scope.launch {
            var scheduled = emptyMap<String, Long>()
            auth.sessionStarts.collect { accounts ->
                queue.resumeReleased()
                for ((id, generation) in accounts) {
                    if (scheduled[id] != generation && auth.canUpload(id)) {
                        if (id == auth.accountId) catalog.prefetch()
                        queue.resume(id)
                    }
                }
                scheduled = accounts
            }
        }
    }

    companion object {
        @Volatile
        private var instance: CollectorServices? = null

        fun get(context: Context): CollectorServices =
            instance ?: synchronized(this) { instance ?: CollectorServices(context).also { instance = it } }

        private fun apiBaseUrl(context: Context): String {
            val info = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
            return requireNotNull(info.metaData?.getString("mx.edu.orizaba.nahuatlcorpus.collector.API_BASE_URL")) {
                "API_BASE_URL meta-data is missing from the app manifest"
            }
        }
    }
}

/** Draft audio under `drafts/`, queued audio under `recordings/`; both in private app storage. */
internal class AndroidFiles(context: Context) : DraftFiles, DraftAudioPaths, SubmissionFiles {
    private val root = context.filesDir

    override fun takeFile(accountId: String, contributionId: String, takeNumber: Int): String =
        File(root, "drafts/$accountId/$contributionId/take-$takeNumber.wav").absolutePath

    override suspend fun delete(paths: Set<String>) = withContext(Dispatchers.IO) {
        paths.forEach { Files.deleteIfExists(File(it).toPath()) }
    }

    override suspend fun deleteAllExcept(accountId: String, keep: Set<String>) = withContext(Dispatchers.IO) {
        File(root, "drafts/$accountId").walkBottomUp().forEach { file ->
            if (file.isFile && file.absolutePath !in keep) Files.deleteIfExists(file.toPath())
            if (file.isDirectory && file.list().orEmpty().isEmpty()) file.delete()
        }
    }

    override suspend fun archive(accountId: String, draft: RecordingDraft): RecordingDraft = withContext(Dispatchers.IO) {
        val directory = recordings(accountId, draft.contributionId)
        Files.createDirectories(directory.toPath())
        val moved = draft.confirmedTakes.associate { take ->
            val target = File(directory, "take-${take.number}.wav")
            val source = File(take.filePath)
            // Retried archive after a crash: the file may already be in place.
            if (source.isFile) Files.move(source.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            take.number to take.copy(filePath = target.absolutePath)
        }
        draft.copy(takes = moved)
    }

    override suspend fun release(accountId: String, contributionId: String) {
        withContext(Dispatchers.IO) { recordings(accountId, contributionId).deleteRecursively() }
    }

    private fun recordings(accountId: String, contributionId: String) = File(root, "recordings/$accountId/$contributionId")
}
