package mx.edu.orizaba.nahuatlcorpus.collector.core.demo

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlinx.io.readShortLe
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakeAnalysis
import mx.edu.orizaba.nahuatlcorpus.collector.platform.AudioPlayer
import mx.edu.orizaba.nahuatlcorpus.collector.platform.AudioRecorder
import mx.edu.orizaba.nahuatlcorpus.collector.platform.AudioLevelDb
import mx.edu.orizaba.nahuatlcorpus.collector.platform.RecorderError
import mx.edu.orizaba.nahuatlcorpus.collector.platform.RecordingStarted
import mx.edu.orizaba.nahuatlcorpus.collector.platform.StopReason
import mx.edu.orizaba.nahuatlcorpus.collector.platform.TakeAnalyzer
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavFormat
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavParser
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavWriter
import mx.edu.orizaba.nahuatlcorpus.shared.domain.MAX_TAKE_BYTES
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Sha256
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.AudioMetrics
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Pcm16
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

internal interface DemoAudioFiles {
    suspend fun read(path: String): ByteArray?
    suspend fun write(path: String, bytes: ByteArray)
    suspend fun archive(accountId: String, draft: RecordingDraft)
}

internal const val DEMO_RECORDING_LIMIT_MS = 30_000L
private const val ROOM_TONE_MS = 500
private const val SAMPLE_RATE = 48_000

internal class DemoAudioRecorder(private val files: DemoAudioFiles, private val scope: CoroutineScope) : AudioRecorder {
    private val signal = MutableSharedFlow<Float>(extraBufferCapacity = 8)
    private val dbSignal = MutableSharedFlow<AudioLevelDb>(extraBufferCapacity = 8)
    private val elapsed = MutableStateFlow(0L)
    private val ended = MutableSharedFlow<StopReason>(extraBufferCapacity = 1)
    override val levels = signal.asSharedFlow()
    override val levelsDb = dbSignal.asSharedFlow()
    override val elapsedMs = elapsed.asStateFlow()
    override val autoStops = ended.asSharedFlow()
    private val mutex = Mutex()
    private var recording: String? = null
    private var timer: Job? = null

    override suspend fun start(filePath: String): Outcome<RecordingStarted, RecorderError> = mutex.withLock {
        if (recording != null) return Outcome.Failure(RecorderError.MICROPHONE_BUSY)
        try {
            files.write(filePath, tone(filePath, 1000))
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            return Outcome.Failure(RecorderError.IO)
        }
        recording = filePath
        elapsed.value = 0
        timer = scope.launch {
            while (elapsed.value < DEMO_RECORDING_LIMIT_MS) {
                delay(50)
                elapsed.value += 50
                val level = if (elapsed.value <= ROOM_TONE_MS) .055f
                    else (.15 + abs(sin(elapsed.value / 135.0)) * .68).toFloat()
                signal.tryEmit(level)
                dbSignal.tryEmit(AudioLevelDb(level * 60.0 - 60.0, elapsed.value))
            }
            mutex.withLock { finish() }
            ended.emit(StopReason.TIME_LIMIT)
        }
        Outcome.Success(RecordingStarted(ROOM_TONE_MS))
    }

    override suspend fun stop(): Outcome<Unit, RecorderError> = mutex.withLock {
        timer?.cancel()
        timer = null
        finish()
    }

    private suspend fun finish(): Outcome<Unit, RecorderError> {
        val filePath = recording ?: return Outcome.Success(Unit)
        return try {
            files.write(filePath, tone(filePath, elapsed.value.coerceIn(1000, DEMO_RECORDING_LIMIT_MS)))
            recording = null
            elapsed.value = 0
            Outcome.Success(Unit)
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            recording = null
            elapsed.value = 0
            Outcome.Failure(RecorderError.IO)
        }
    }

    private suspend fun tone(key: String, durationMs: Long): ByteArray = withContext(Dispatchers.Default) {
        val buffer = Buffer()
        val writer = requireNotNull(WavWriter.start(WavFormat(SAMPLE_RATE), buffer) { header ->
            val pcm = Buffer()
            buffer.skip(header.size.toLong())
            buffer.transferTo(pcm)
            buffer.write(header)
            pcm.transferTo(buffer)
            Outcome.Success(Unit)
        }.getOrNull())
        val frequency = 315 + abs(key.hashCode() % 440)
        val size = (durationMs * SAMPLE_RATE / 1000).toInt()
        for (offset in 0 until size step 2400) {
            val frames = ShortArray(minOf(2400, size - offset)) { i ->
                val sample = offset + i
                val time = sample.toDouble() / SAMPLE_RATE
                val volume = if (time < .5 || time % .43 > .29) .006 else .64
                (sin(2 * PI * time * frequency) * volume * 32767).toInt().toShort()
            }
            check(writer.appendFrames(frames) is Outcome.Success)
        }
        check(writer.finish() is Outcome.Success)
        buffer.readByteArray()
    }
}

internal class DemoTakeAnalyzer(private val files: DemoAudioFiles) : TakeAnalyzer {
    override suspend fun analyze(filePath: String): TakeAnalysis? = withContext(Dispatchers.Default) {
        val bytes = files.read(filePath) ?: return@withContext null
        if (bytes.size > MAX_TAKE_BYTES) return@withContext null
        var content = bytes
        val info = WavParser.parse(Buffer().apply { write(content) }).getOrNull() ?: run {
            val repaired = WavWriter.repairHeader(Buffer().apply { write(content) }).getOrNull()
                ?: return@withContext null
            content = repaired.readByteArray()
            files.write(filePath, content)
            WavParser.parse(Buffer().apply { write(content) }).getOrNull() ?: return@withContext null
        }
        val hash = Sha256.compute(Buffer().apply { write(content) }).getOrNull() ?: return@withContext null
        val data = Buffer().apply { write(content); skip(info.dataOffset) }
        val metrics = AudioMetrics.of(Pcm16.toFloat(ShortArray((info.dataSize / 2).toInt()) { data.readShortLe() }),
            info.format.sampleRate)
        TakeAnalysis(hash.toHex(), info.durationMs, metrics.peakDbfs, metrics.clippedRatio > 0,
            RecordingQuality.of(metrics))
    }
}

internal interface DemoAudioOutput {
    fun play(filePath: String)
    fun stop()
}

internal class DemoAudioPlayer(
    private val analyzer: TakeAnalyzer,
    private val scope: CoroutineScope,
    private val output: DemoAudioOutput,
) : AudioPlayer {
    private val position = MutableStateFlow<Long?>(null)
    override val positionMs = position.asStateFlow()
    private var playback: Job? = null

    override suspend fun play(filePath: String) {
        stop()
        val duration = requireNotNull(analyzer.analyze(filePath)).durationMs
        output.play(filePath)
        position.value = 0
        playback = scope.launch {
            for (elapsed in 50L until duration step 50) {
                delay(50)
                position.value = elapsed
            }
            position.value = null
        }
    }

    override fun stop() {
        playback?.cancel()
        output.stop()
        playback = null
        position.value = null
    }
}
