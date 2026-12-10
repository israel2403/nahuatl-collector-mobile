package mx.edu.orizaba.nahuatlcorpus.collector.platform

import io.kotest.matchers.longs.shouldBeInRange
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.writeString
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavFormat
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavParser
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavWriter
import mx.edu.orizaba.nahuatlcorpus.shared.domain.MIN_TAKE_MS
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Sha256
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Pcm16
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.VoiceActivity
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WavTakeAnalyzerTest {
    private val rate = 48_000
    private val files = mutableListOf<Path>()

    private fun tempPath(): Path =
        Path(SystemTemporaryDirectory, "take-${Random.nextLong().toULong()}.wav").also { files += it }

    @AfterTest
    fun cleanUp() = files.forEach { SystemFileSystem.delete(it, mustExist = false) }

    /** 0.5 s of room tone, [speechMs] of a voiced 220 Hz tone with a harmonic, 0.5 s of room tone. */
    private fun take(speechMs: Int, amplitude: Double = 0.4): ShortArray {
        val lead = rate / 2
        val speech = rate * speechMs / 1000
        val noise = Random(7)
        return ShortArray(lead + speech + lead) { i ->
            val t = i.toDouble() / rate
            val voiced = i >= lead && i < lead + speech
            val envelope = sin(PI * (i - lead) / speech)
            val voice = if (voiced) amplitude * envelope * (sin(2 * PI * 220 * t) + 0.5 * sin(2 * PI * 440 * t)) / 1.5 else 0.0
            ((voice + 0.002 * (noise.nextDouble() - 0.5)) * 32767).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    /** Writes like the recorder does when the app dies mid-take: samples on disk, header never patched. */
    private fun interruptedFile(samples: ShortArray): Path {
        val path = tempPath()
        SystemFileSystem.sink(path).buffered().use { sink ->
            val writer = WavWriter.start(WavFormat(rate), sink) { Outcome.Success(Unit) }.getOrNull()!!
            writer.appendFrames(samples)
            sink.flush()
        }
        return path
    }

    @Test
    fun repairsAnInterruptedTakeAndMeasuresIt() = runTest {
        val path = interruptedFile(take(speechMs = 1500))
        SystemFileSystem.source(path).buffered().use { WavParser.parse(it) }.getOrNull() shouldBe null

        val analysis = WavTakeAnalyzer(StandardTestDispatcher(testScheduler)).analyze(path.toString())

        analysis shouldNotBe null
        analysis!!.durationMs shouldBeInRange 2490L..2510L
        analysis.quality shouldBe RecordingQuality.OPTIMAL
        analysis.clipped shouldBe false
        analysis.sha256Hex.length shouldBe 64
        val prosody = assertNotNull(analysis.prosody)
        assertTrue(prosody.speechMs > 0)
        assertTrue(assertNotNull(prosody.medianPitchHz) in 210.0..230.0)
        SystemFileSystem.source(path).buffered().use { WavParser.parse(it) }.getOrNull() shouldNotBe null
    }

    @Test
    fun analysingTwiceGivesTheSameHash() = runTest {
        val path = interruptedFile(take(speechMs = 800))
        val analyzer = WavTakeAnalyzer(StandardTestDispatcher(testScheduler))
        analyzer.analyze(path.toString())?.sha256Hex shouldBe analyzer.analyze(path.toString())?.sha256Hex
    }

    @Test
    fun labelsSilenceAndClipping() = runTest {
        val analyzer = WavTakeAnalyzer(StandardTestDispatcher(testScheduler))
        val silent = assertNotNull(analyzer.analyze(interruptedFile(ShortArray(rate)).toString()))
        silent.quality shouldBe RecordingQuality.SILENT
        val prosody = assertNotNull(silent.prosody)
        prosody.speechMs shouldBe 0L
        prosody.medianPitchHz shouldBe null
        prosody.pitchRangeSemitones shouldBe null
        val loud = analyzer.analyze(interruptedFile(take(speechMs = 1000, amplitude = 1.4)).toString())
        loud?.clipped shouldBe true
        loud?.quality shouldBe RecordingQuality.CLIPPED
    }

    @Test
    fun missingOrGarbageFilesGiveNull() = runTest {
        val analyzer = WavTakeAnalyzer(StandardTestDispatcher(testScheduler))
        analyzer.analyze(tempPath().toString()) shouldBe null
        val garbage = tempPath()
        SystemFileSystem.sink(garbage).buffered().use { it.writeString("not a wav file at all") }
        analyzer.analyze(garbage.toString()) shouldBe null
    }
    @Test
    fun trimsToSpeechPaddingAndHashesTheReplacedWav() = runTest {
        val original = ShortArray(rate) + take(1000) + ShortArray(rate)
        val region = assertNotNull(VoiceActivity.speechRegion(Pcm16.toFloat(original), rate))
        val path = interruptedFile(original)
        val analyzer = WavTakeAnalyzer(StandardTestDispatcher(testScheduler))
        val analyzed = assertNotNull(analyzer.analyzeRecording(path.toString()))
        val info = SystemFileSystem.source(path).buffered().use { assertNotNull(WavParser.parse(it).getOrNull()) }
        val expectedFrames = region.last - region.first + 1 + rate * 900 / 1000
        info.durationMs shouldBe expectedFrames * 1000L / rate
        analyzed.analysis.durationMs shouldBe info.durationMs
        analyzed.roomToneMs shouldBe 500
        val hash = SystemFileSystem.source(path).buffered().use { Sha256.compute(it).getOrNull()?.toHex() }
        analyzed.analysis.sha256Hex shouldBe hash
        SystemFileSystem.exists(Path("$path.repair")) shouldBe false
    }

    @Test
    fun keepsOnlyAvailableLeadingRoomToneAndDoesNotShortenSilence() = runTest {
        val path = interruptedFile(take(500).copyOfRange(rate * 480 / 1000, rate * 1000 / 1000))
        val analyzer = WavTakeAnalyzer(StandardTestDispatcher(testScheduler))
        val result = assertNotNull(analyzer.analyzeRecording(path.toString()))
        assertTrue(assertNotNull(result.roomToneMs) in 0 until 500)
        assertTrue(result.analysis.durationMs >= MIN_TAKE_MS)

        val silent = interruptedFile(ShortArray(rate / 5))
        val original = assertNotNull(analyzer.analyze(silent.toString()))
        val untouched = assertNotNull(analyzer.analyzeRecording(silent.toString()))
        untouched.analysis shouldBe original
        untouched.roomToneMs shouldBe null
    }

    @Test
    fun failedReplacementLeavesTheOriginalWavReadable() = runTest {
        val path = interruptedFile(ShortArray(rate) + take(800) + ShortArray(rate))
        val analyzer = WavTakeAnalyzer(StandardTestDispatcher(testScheduler))
        val original = assertNotNull(analyzer.analyze(path.toString()))
        val blocked = Path("$path.repair")
        SystemFileSystem.createDirectories(blocked)
        val marker = Path(blocked, "occupied")
        SystemFileSystem.sink(marker).close()
        files += marker
        files += blocked
        val analyzed = assertNotNull(analyzer.analyzeRecording(path.toString()))
        analyzed.analysis shouldBe original
        analyzer.analyze(path.toString()) shouldBe original
    }

}
