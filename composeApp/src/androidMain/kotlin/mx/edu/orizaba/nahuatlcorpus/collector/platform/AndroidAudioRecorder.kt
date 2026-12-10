package mx.edu.orizaba.nahuatlcorpus.collector.platform

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.asSink
import kotlinx.io.buffered
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavFormat
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavWriter
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Records mono 16-bit PCM from the microphone into a WAV file.
 *
 * - Source VOICE_RECOGNITION: no automatic gain or noise suppression, so the corpus keeps the
 *   raw voice; cleaning happens later and never replaces the original.
 * - 48 kHz, falling back to 44.1 kHz on devices that refuse it.
 * - Samples are flushed every 50 ms buffer; the header is patched on stop. After a crash the
 *   file has a placeholder header that [WavTakeAnalyzer] repairs, so at most one buffer is lost.
 * - Stops by itself at [maxDurationMs], when the app goes to the background, when another app
 *   silences our capture (e.g. a phone call) or when the microphone fails; [autoStops] says why.
 */
class AndroidAudioRecorder(
    context: Context,
    private val scope: CoroutineScope,
    private val maxDurationMs: Long = 30_000,
) : AudioRecorder {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val mutableLevels = MutableSharedFlow<Float>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val mutableLevelsDb = MutableSharedFlow<AudioLevelDb>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val mutableElapsed = MutableStateFlow(0L)
    private val stops = Channel<StopReason>(Channel.CONFLATED)
    private val lock = Mutex()
    private var session: Session? = null

    override val levels: Flow<Float> = mutableLevels.asSharedFlow()
    override val levelsDb: Flow<AudioLevelDb> = mutableLevelsDb.asSharedFlow()
    override val elapsedMs: StateFlow<Long> = mutableElapsed.asStateFlow()
    override val autoStops: Flow<StopReason> = stops.receiveAsFlow()

    @SuppressLint("MissingPermission") // The screens request RECORD_AUDIO first; a SecurityException maps to PERMISSION_DENIED.
    override suspend fun start(filePath: String): Outcome<RecordingStarted, RecorderError> = lock.withLock {
        if (session != null) return Outcome.Failure(RecorderError.MICROPHONE_BUSY)
        val record = try {
            open()
        } catch (_: SecurityException) {
            return Outcome.Failure(RecorderError.PERMISSION_DENIED)
        } ?: return Outcome.Failure(RecorderError.MICROPHONE_BUSY)

        val file = File(filePath)
        val output = try {
            withContext(Dispatchers.IO) {
                file.parentFile?.mkdirs()
                FileOutputStream(file).asSink().buffered()
            }
        } catch (_: IOException) {
            record.release()
            return Outcome.Failure(if (file.parentFile?.usableSpace == 0L) RecorderError.STORAGE_FULL else RecorderError.IO)
        }
        val writer = WavWriter.start(WavFormat(record.sampleRate), output) { header -> patchHeader(file, header) }
        if (writer !is Outcome.Success) {
            output.close()
            record.release()
            return Outcome.Failure(RecorderError.IO)
        }

        record.startRecording()
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            output.close()
            record.release()
            return Outcome.Failure(RecorderError.MICROPHONE_BUSY)
        }
        val current = Session(record, output, writer.value)
        session = current
        mutableElapsed.value = 0
        current.job = scope.launch(Dispatchers.IO) { capture(current) }
        current.watchInterruptions()
        Outcome.Success(RecordingStarted(roomToneMs = ROOM_TONE_MS))
    }

    override suspend fun stop(): Outcome<Unit, RecorderError> = lock.withLock { finish(StopReason.USER) }

    /** Ends the session; [reason] other than USER is reported on [autoStops]. */
    private suspend fun finish(reason: StopReason): Outcome<Unit, RecorderError> {
        val current = session ?: return Outcome.Success(Unit)
        session = null
        current.stopping = true
        current.job?.join()
        current.unwatchInterruptions()
        val result = withContext(Dispatchers.IO) {
            runCatching { current.record.stop() }
            current.record.release()
            // After a write failure the header stays a placeholder; WavTakeAnalyzer repairs it.
            val finished = if (current.failed) Outcome.Failure(ErrorCode.AUDIO_CORRUPT) else current.writer.finish()
            runCatching { current.output.close() }
            finished
        }
        mutableElapsed.value = 0
        if (reason != StopReason.USER) stops.trySend(reason)
        return if (result is Outcome.Success) Outcome.Success(Unit) else Outcome.Failure(RecorderError.IO)
    }

    private fun autoStop(reason: StopReason) {
        scope.launch { lock.withLock { if (session != null) finish(reason) } }
    }

    private fun capture(current: Session) {
        val rate = current.record.sampleRate
        val buffer = ShortArray(rate / LEVELS_PER_SECOND)
        var frames = 0L
        while (scope.isActive && !current.stopping) {
            val read = current.record.read(buffer, 0, buffer.size)
            if (read < 0) {
                current.failed = true
                autoStop(StopReason.INTERRUPTED)
                return
            }
            if (read == 0) continue
            val chunk = if (read == buffer.size) buffer else buffer.copyOf(read)
            if (current.writer.appendFrames(chunk) !is Outcome.Success) {
                current.failed = true
                autoStop(StopReason.INTERRUPTED)
                return
            }
            runCatching { current.output.flush() }
            frames += read
            val elapsed = frames * 1000 / rate
            val db = levelDb(chunk)
            mutableElapsed.value = elapsed
            mutableLevels.tryEmit(((db + 60) / 60).coerceIn(0.0, 1.0).toFloat())
            mutableLevelsDb.tryEmit(AudioLevelDb(db, elapsed))
            if (mutableElapsed.value >= maxDurationMs) {
                autoStop(StopReason.TIME_LIMIT)
                return
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord? {
        for (rate in SAMPLE_RATES) {
            val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minimum <= 0) continue
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, rate / 2 * 2), // ≥ 0.5 s of buffer
            )
            if (record.state == AudioRecord.STATE_INITIALIZED) return record
            record.release()
        }
        return null
    }

    private inner class Session(val record: AudioRecord, val output: kotlinx.io.Sink, val writer: WavWriter) {
        var job: Job? = null
        @Volatile var stopping = false
        @Volatile var failed = false
        private val main = Handler(Looper.getMainLooper())

        private val background = object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = autoStop(StopReason.INTERRUPTED)
        }

        private val silenced = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
                val ours = configs.firstOrNull { it.clientAudioSessionId == record.audioSessionId }
                if (ours?.isClientSilenced == true) autoStop(StopReason.INTERRUPTED)
            }
        }

        fun watchInterruptions() {
            main.post { ProcessLifecycleOwner.get().lifecycle.addObserver(background) }
            audioManager.registerAudioRecordingCallback(silenced, main)
        }

        fun unwatchInterruptions() {
            main.post { ProcessLifecycleOwner.get().lifecycle.removeObserver(background) }
            audioManager.unregisterAudioRecordingCallback(silenced)
        }
    }

    private companion object {
        val SAMPLE_RATES = intArrayOf(48_000, 44_100)
        const val LEVELS_PER_SECOND = 20
        const val ROOM_TONE_MS = 500

        fun patchHeader(file: File, header: ByteArray): Outcome<Unit, ErrorCode> = try {
            RandomAccessFile(file, "rw").use { it.seek(0); it.write(header) }
            Outcome.Success(Unit)
        } catch (_: IOException) {
            Outcome.Failure(ErrorCode.AUDIO_CORRUPT)
        }

        fun levelDb(chunk: ShortArray): Double {
            var sum = 0.0
            for (s in chunk) sum += (s / 32768.0) * (s / 32768.0)
            val rms = sqrt(sum / chunk.size)
            return if (rms == 0.0) Double.NEGATIVE_INFINITY else 20 * log10(rms)
        }
    }
}
