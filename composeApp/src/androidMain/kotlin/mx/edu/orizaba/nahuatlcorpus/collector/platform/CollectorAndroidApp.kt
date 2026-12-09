package mx.edu.orizaba.nahuatlcorpus.collector.platform

import android.Manifest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mx.edu.orizaba.nahuatlcorpus.collector.App
import mx.edu.orizaba.nahuatlcorpus.collector.collectorModules
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoAudioFiles
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoAudioOutput
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftFiles
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.createCollectorDatabase
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import org.koin.core.KoinApplication
import org.koin.core.module.Module
import org.koin.dsl.koinApplication
import org.koin.dsl.onClose
import org.koin.dsl.module

/** Android composition root. The screen module uses simulated audio until platform adapters are wired. */
@Composable
fun CollectorAndroidApp(onExit: () -> Unit) {
    val context = LocalContext.current.applicationContext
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
            single { createCollectorDatabase(context) } onClose { it?.close() }
            single { AndroidDemoFiles(context) }
            single<DraftFiles> { get<AndroidDemoFiles>() }
            single<DraftAudioPaths> { get<AndroidDemoFiles>() }
            single<DemoAudioFiles> { get<AndroidDemoFiles>() }
            single<DemoAudioOutput> { AndroidDemoAudioOutput() } onClose { it?.stop() }
            // Real audio; login, catalog and upload still come from the demo module.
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
    App(container, onExit) { onBack -> BackHandler(onBack = onBack) }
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

private class AndroidDemoFiles(context: Context) : DraftFiles, DraftAudioPaths, DemoAudioFiles {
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

    override suspend fun read(path: String): ByteArray? = withContext(Dispatchers.IO) {
        File(path).takeIf { it.isFile }?.readBytes()
    }

    override suspend fun write(path: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        replace(File(path)) { it.writeBytes(bytes) }
    }

    override suspend fun archive(accountId: String, draft: RecordingDraft) = withContext(Dispatchers.IO) {
        val directory = File(root, "recordings/$accountId/${draft.contributionId}")
        for (take in draft.confirmedTakes) {
            val original = File(take.filePath)
            replace(File(directory, "take-${take.number}.wav")) { original.copyTo(it, overwrite = true) }
        }
    }

    private fun replace(destination: File, write: (File) -> Unit) {
        val directory = requireNotNull(destination.parentFile)
        Files.createDirectories(directory.toPath())
        val temporary = Files.createTempFile(directory.toPath(), "take-", ".tmp")
        try {
            write(temporary.toFile())
            Files.move(temporary, destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}


private class AndroidDemoAudioOutput : DemoAudioOutput {
    private var current: MediaPlayer? = null

    override fun play(filePath: String) {
        stop()
        val player = MediaPlayer()
        try {
            File(filePath).inputStream().use { player.setDataSource(it.fd) }
            player.setOnCompletionListener { if (current === it) stop() }
            player.setOnErrorListener { failed, _, _ ->
                if (current === failed) stop()
                true
            }
            player.prepare()
            player.start()
            current = player
        } catch (failure: Exception) {
            player.release()
            throw failure
        }
    }

    override fun stop() {
        current?.release()
        current = null
    }
}
