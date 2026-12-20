package mx.edu.orizaba.nahuatlcorpus.collector.platform

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.*
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlTheme
import org.jetbrains.compose.resources.stringResource
import android.provider.DocumentsContract
import android.Manifest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.receiveAsFlow
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import mx.edu.orizaba.nahuatlcorpus.collector.App
import mx.edu.orizaba.nahuatlcorpus.collector.collectorModules
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftFiles
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.CollectorDatabase
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.AutoSendSettings
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SentLog
import mx.edu.orizaba.nahuatlcorpus.collector.data.storage.StorageInfo
import mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity.ConnectivityMonitor
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.RecordAudio
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.RemoteNotificationRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.RemoteReviewRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.ReviewRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.ReviewAudio
import org.koin.core.KoinApplication
import org.koin.core.module.Module
import org.koin.dsl.koinApplication
import org.koin.dsl.onClose
import org.koin.dsl.module

/** Android composition root: real audio, identity-service login, recording-service catalog and uploads. */
@Composable
fun CollectorAndroidApp(onExit: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val services = remember(context) { CollectorServices.get(context) }
    val lifecycle = LocalLifecycleOwner.current
    val pushPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(services, lifecycle, pushPermission) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            services.push.permissionRequests.collect {
                if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    services.push.permissionRequested()
                    pushPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }
    val owner = viewModel<CollectorContainer> { CollectorContainer() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        owner.pendingPermission?.complete(it)
    }
    DisposableEffect(owner, launcher) {
        val request = { launcher.launch(Manifest.permission.RECORD_AUDIO) }
        owner.requestPermission = request
        onDispose {
            if (owner.requestPermission === request) owner.requestPermission = null
        }
    }
    val audioScope = owner.audioScope
    val platform = remember(context, owner) {
        module {
            single<CollectorDatabase> { services.database }
            single<DraftFiles> { services.files }
            single<DraftAudioPaths> { services.files }
            single<AuthRepository> { services.auth }
            single<PushRegistrar> { services.push }
            factory<ReviewRepository> { (accountId: String) -> RemoteReviewRepository(services.reviewApi, accountId) }
            factory<NotificationRepository> { (accountId: String) -> RemoteNotificationRepository(services.notificationsApi, accountId) }
            single<ReviewAudio> { services.reviewAudio }
            single {
                @Suppress("DEPRECATION")
                val name = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
                AppVersion(name)
            }
            single<CatalogRepository> { services.catalog }
            single<SubmissionQueue> { services.queue }
            single<AutoSendSettings> { services.autoSend }
            single<SentLog> { services.sentLog }
        single<StorageInfo> { services.storage }
            single<ConnectivityMonitor> { services.connectivity }
            single<RecordAudio> { services.recordAudio }
            single<AudioRecorder> { AndroidAudioRecorder(context, audioScope) }
            single<TakeAnalyzer> { WavTakeAnalyzer() }
            single<AudioPlayer> { AndroidAudioPlayer(audioScope) } onClose { it?.stop() }
            single<MicrophonePermission> {
                MicrophonePermission {
                    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED ||
                        owner.askPermission()
                }
            }
        }
    }
    val modules = collectorModules(platform)
    val container = remember(owner) { owner.container(modules) }
    val inbox = remember(services) { services.push.inboxRequests.receiveAsFlow() }
    val export = viewModel<ExportViewModel> { ExportViewModel(services.queue.exportCount()) }
    val state by export.state.collectAsStateWithLifecycle()
    val readme = stringResource(Res.string.export_readme)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            val resolver = context.contentResolver
            val document = ZipDocument(
                open = { checkNotNull(resolver.openOutputStream(uri, "w")) },
                delete = {
                    val deleted = runCatching { DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)
                    if (!deleted) resolver.delete(uri, null, null)
                },
            ) { output, progress ->
                services.queue.withUnsentAudio { rows ->
                    writeRecordings(rows, output, readme, services::displayName, progress)
                }
            }
            export.onIntent(ExportIntent.Save(document))
        }
    }
    CompositionLocalProvider(LocalExport provides ExportEntry(state.count) { export.onIntent(ExportIntent.Open) }) {
        App(container, onExit, inbox) { onBack -> BackHandler(onBack = onBack) }
    }
    if (state.visible) TepetlTheme {
        ExportScreen(state, pick = {
            try {
                picker.launch("tepetl-grabaciones-${LocalDate.now()}.zip")
            } catch (_: android.content.ActivityNotFoundException) {
                export.onIntent(ExportIntent.PickerFailed)
            }
        }, onIntent = export::onIntent)
    }
}

private class CollectorContainer : ViewModel() {
    /** Outlives screens and configuration changes, so a recording is not cut by a rotation. */
    val audioScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var application: KoinApplication? = null
    var requestPermission: (() -> Unit)? = null
    var pendingPermission: CompletableDeferred<Boolean>? = null
        private set

    fun container(modules: List<Module>): KoinApplication =
        application ?: koinApplication { modules(modules) }.also { application = it }

    suspend fun askPermission(): Boolean {
        val request = requestPermission ?: return false
        val result = CompletableDeferred<Boolean>()
        pendingPermission = result
        return try {
            request()
            result.await()
        } finally {
            pendingPermission = null
        }
    }

    override fun onCleared() {
        pendingPermission?.cancel()
        application?.close()
        audioScope.cancel()
    }
}
