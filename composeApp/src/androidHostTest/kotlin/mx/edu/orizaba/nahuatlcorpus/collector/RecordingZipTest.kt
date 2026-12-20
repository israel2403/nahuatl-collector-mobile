package mx.edu.orizaba.nahuatlcorpus.collector

import java.io.*
import java.util.zip.ZipInputStream
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftCodec
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.SubmissionEntity
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.*
import mx.edu.orizaba.nahuatlcorpus.collector.platform.ZipDocument
import mx.edu.orizaba.nahuatlcorpus.collector.platform.writeRecordings
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality

class RecordingZipTest {
    private val draft = RecordingDraft(
        "abc", FlowStep.Complete, ContributionKind.WORD,
        DraftMetadata(nahuatlText = " ātl ", spanishText = "agua", notes = "nota",
            variantCode = "v", categoryCode = "c"),
        (1..3).associateWith { DraftTake(it, "/private/token/$it", TakeState.CONFIRMED, 0,
            TakeAnalysis("a".repeat(64), 123, -6.0, false, RecordingQuality.OPTIMAL)) },
        displayName = "Ana",
    )
    private val row = SubmissionEntity("abc", "secret@example.org", "ātl", "NEEDS_ATTENTION",
        null, "UPLOAD_PERIOD_ENDED", DraftCodec.SCHEMA_VERSION, DraftCodec.encode(draft), 1234L)

    @Test
    fun archiveContainsOnlyPublicFieldsAndOriginalTakes() = runBlocking {
        val sink = ByteArrayOutputStream()
        val updates = mutableListOf<Pair<Int, Int>>()
        writeRecordings(listOf(row), sink, "Guía", { error("signed out") },
            { n, total -> updates.add(n to total) }) { it.takeLast(1).byteInputStream() }
        val files = mutableMapOf<String, ByteArray>()
        ZipInputStream(sink.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                files[entry.name] = zip.readBytes()
            }
        }
        val path = "19700101-000001-abc/"
        assertEquals(5, files.size)
        assertEquals("Guía", files.getValue("LEEME.txt").decodeToString())
        for (i in 1..3) assertEquals(i.toString(), files.getValue("${path}take-$i.wav").decodeToString())
        val raw = files.getValue("${path}metadata.json").decodeToString()
        assertFalse(Regex("secret|token|email|device|private|@", RegexOption.IGNORE_CASE).containsMatchIn(raw))
        val json = Json.parseToJsonElement(raw).jsonObject
        assertEquals(setOf("contributionId", "recordedAt", "displayName", "kind", "nahuatlText",
            "translationState", "spanishText", "knownWord", "knownWordMeaning", "variantCode",
            "categoryCode", "notes", "takes"), json.keys)
        assertEquals("Ana", json.getValue("displayName").jsonPrimitive.content)
        assertEquals("ātl", json.getValue("nahuatlText").jsonPrimitive.content)
        assertEquals("1970-01-01T00:00:01.234Z", json.getValue("recordedAt").jsonPrimitive.content)
        val takes = json.getValue("takes").jsonArray
        assertEquals("SLOWER", takes[1].jsonObject.getValue("style").jsonPrimitive.content)
        assertEquals("a".repeat(64), takes[0].jsonObject.getValue("sha256").jsonPrimitive.content)
        assertEquals(listOf(0 to 1, 1 to 1), updates)
    }

    @Test
    fun largeTakesUseBoundedReads() = runBlocking {
        var bytes = 0
        writeRecordings(listOf(row), ByteArrayOutputStream(), "Guía", { null }, { _, _ -> }) {
            object : InputStream() {
                var left = 16 * 1024 * 1024
                override fun read(): Int = error("expected buffered read")
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    assertTrue(b.size <= 65536)
                    if (left == 0) return -1
                    val n = minOf(left, len)
                    left -= n
                    bytes += n
                    return n
                }
            }
        }
        assertEquals(48 * 1024 * 1024, bytes)
    }

    @Test
    fun cancellationAndFailureDeleteThePartialDocument() = runBlocking {
        var deleted = 0
        val started = CompletableDeferred<Unit>()
        val document = ZipDocument({ ByteArrayOutputStream() }, { deleted++ }) { sink, _ ->
            sink.write(1)
            started.complete(Unit)
            awaitCancellation()
        }
        val job = launch { document.save { _, _ -> } }
        started.await()
        job.cancelAndJoin()
        assertEquals(1, deleted)
        val broken = ZipDocument({ ByteArrayOutputStream() }, { deleted++ }) { _, _ -> throw IOException() }
        assertFailsWith<IOException> { broken.save { _, _ -> } }
        assertEquals(2, deleted)
    }
}
