package mx.edu.orizaba.nahuatlcorpus.collector.platform

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakeAnalysis
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavInfo
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavParser
import mx.edu.orizaba.nahuatlcorpus.shared.audio.WavWriter
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Sha256
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.AudioMetrics
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Pcm16
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.Prosody
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

/**
 * Measures a take with the same nahuatl-shared code the server uses, so the phone's quality label and
 * hash agree with recording-service. A file left with a placeholder header by a crash is repaired first.
 */
class WavTakeAnalyzer(private val io: CoroutineDispatcher = Dispatchers.IO) : TakeAnalyzer {
    override suspend fun analyze(filePath: String): TakeAnalysis? = withContext(io) {
        try {
            val path = Path(filePath)
            if (!SystemFileSystem.exists(path)) return@withContext null
            val info = parse(path) ?: if (repair(path)) parse(path) else null
            info ?: return@withContext null
            val pcm = readPcm(path, info)
            val hash = SystemFileSystem.source(path).buffered().use { Sha256.compute(it) }.getOrNull()
                ?: return@withContext null
            val samples = Pcm16.toFloat(pcm)
            val sampleRate = info.format.sampleRate
            val metrics = AudioMetrics.of(samples, sampleRate)
            TakeAnalysis(
                sha256Hex = hash.toHex(),
                durationMs = info.durationMs,
                peakDbfs = metrics.peakDbfs,
                clipped = metrics.clippedRatio > CLIPPED_RATIO,
                quality = RecordingQuality.of(metrics),
                prosody = Prosody.of(samples, sampleRate),
            )
        } catch (_: IOException) {
            null
        }
    }

    private fun parse(path: Path): WavInfo? = SystemFileSystem.source(path).buffered().use { WavParser.parse(it).getOrNull() }

    /** Rewrites the header from the samples on disk (atomic replace). */
    private fun repair(path: Path): Boolean {
        val repaired = SystemFileSystem.source(path).buffered().use { WavWriter.repairHeader(it).getOrNull() } ?: return false
        val temporary = Path("$path.repair")
        SystemFileSystem.sink(temporary).buffered().use { it.write(repaired, repaired.size) }
        SystemFileSystem.atomicMove(temporary, path)
        return true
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
    }
}
