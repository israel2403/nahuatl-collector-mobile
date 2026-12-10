package mx.edu.orizaba.nahuatlcorpus.collector.platform

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakeAnalysis
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavInfo
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavParser
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavWriter
import mx.edu.orizaba.nahuatlcorpus.shared.domain.MIN_TAKE_MS
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Sha256
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.AudioMetrics
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Pcm16
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Prosody
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.VoiceActivity
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

/**
 * Measures a take with the same nahuatl-shared code the server uses, so the phone's quality label and
 * hash agree with recording-service. A file left with a placeholder header by a crash is repaired first.
 */
class WavTakeAnalyzer(private val io: CoroutineDispatcher = Dispatchers.IO) : TakeAnalyzer {
    override suspend fun analyze(filePath: String): TakeAnalysis? = measure(filePath, trim = false)?.analysis

    override suspend fun analyzeRecording(filePath: String): AnalyzedRecording? = measure(filePath, trim = true)

    private suspend fun measure(filePath: String, trim: Boolean): AnalyzedRecording? = withContext(io) {
        try {
            val path = Path(filePath)
            if (!SystemFileSystem.exists(path)) return@withContext null
            val info = parse(path) ?: if (repair(path)) parse(path) else null
            info ?: return@withContext null
            val pcm = readPcm(path, info)
            val sampleRate = info.format.sampleRate
            val decoded = Pcm16.toFloat(pcm)
            val range = if (trim) VoiceActivity.speechRegion(decoded, sampleRate) else null
            var samples = decoded
            var roomToneMs: Int? = null
            if (range != null) {
                val start = (range.first - sampleRate * LEAD_KEEP_MS / 1000).coerceAtLeast(0)
                val end = (range.last + 1 + sampleRate * TAIL_KEEP_MS / 1000).coerceAtMost(pcm.size)
                val minimumFrames = (sampleRate * MIN_TAKE_MS + 999) / 1000
                val trimmed = end - start >= minimumFrames && (start != 0 || end != pcm.size) &&
                    replaceWithTrim(path, info, pcm.copyOfRange(start, end))
                roomToneMs = (range.first - if (trimmed) start else 0) * 1000 / sampleRate
                if (trimmed) samples = decoded.copyOfRange(start, end)
            }
            val hash = SystemFileSystem.source(path).buffered().use { Sha256.compute(it) }.getOrNull()
                ?: return@withContext null
            val metrics = AudioMetrics.of(samples, sampleRate)
            AnalyzedRecording(
                TakeAnalysis(
                    sha256Hex = hash.toHex(),
                    durationMs = samples.size * 1000L / sampleRate,
                    peakDbfs = metrics.peakDbfs,
                    clipped = metrics.clippedRatio > CLIPPED_RATIO,
                    quality = RecordingQuality.of(metrics),
                    prosody = Prosody.of(samples, sampleRate),
                ),
                roomToneMs,
            )
        } catch (_: IOException) {
            null
        }
    }

    private fun parse(path: Path): WavInfo? = SystemFileSystem.source(path).buffered().use { WavParser.parse(it).getOrNull() }

    /** Rewrites the header from the samples on disk (atomic replace). */
    private fun repair(path: Path): Boolean {
        val repaired = SystemFileSystem.source(path).buffered().use { WavWriter.repairHeader(it).getOrNull() } ?: return false
        return replaceAtomically(path, repaired)
    }

    private fun replaceWithTrim(path: Path, info: WavInfo, frames: ShortArray): Boolean {
        val data = Buffer()
        val header = Buffer()
        val writer = WavWriter.start(info.format, data) {
            header.write(it)
            data.skip(it.size.toLong())
            Outcome.Success(Unit)
        }.getOrNull() ?: return false
        if (writer.appendFrames(frames) !is Outcome.Success || writer.finish() !is Outcome.Success) return false
        header.write(data, data.size)
        return try {
            replaceAtomically(path, header)
        } catch (_: IOException) {
            // If replacement fails, retain and analyze the original take.
            false
        }
    }

    private fun replaceAtomically(path: Path, contents: Buffer): Boolean {
        val temporary = Path("$path.repair")
        try {
            SystemFileSystem.sink(temporary).buffered().use { it.write(contents, contents.size) }
            SystemFileSystem.atomicMove(temporary, path)
            return true
        } finally {
            SystemFileSystem.delete(temporary, mustExist = false)
        }
    }

    private fun readPcm(path: Path, info: WavInfo): ShortArray = SystemFileSystem.source(path).buffered().use { source ->
        source.skip(info.dataOffset)
        val bytes = source.readByteArray(info.dataSize.toInt())
        ShortArray(bytes.size / 2) { i ->
            ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort()
        }
    }

    private companion object {
        /** Same threshold RecordingQuality uses for CLIPPED. */
        const val CLIPPED_RATIO = 0.001
        const val LEAD_KEEP_MS = 500
        const val TAIL_KEEP_MS = 400
    }
}
