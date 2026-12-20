package mx.edu.orizaba.nahuatlcorpus.collector.platform

import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftCodec
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.SubmissionEntity
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.ExportDocument
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeNumber
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeStyle
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

internal class ZipDocument(
    private val open: () -> OutputStream,
    private val delete: () -> Unit,
    private val write: suspend (OutputStream, (Int, Int) -> Unit) -> Int,
) : ExportDocument {
    override suspend fun save(progress: (Int, Int) -> Unit): Int {
        try {
            return withContext(Dispatchers.IO) {
                open().use { write(it, progress) }.also { ensureActive() }
            }
        } catch (failure: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { runCatching { delete() } }
            throw failure
        }
    }
}

private val timestamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT).withZone(ZoneOffset.UTC)

internal suspend fun writeRecordings(
    rows: List<SubmissionEntity>,
    output: OutputStream,
    readme: String,
    displayName: (String) -> String?,
    progress: (Int, Int) -> Unit,
    source: (String) -> InputStream = { FileInputStream(it) },
): Int {
    require(rows.isNotEmpty())
    val buffer = ByteArray(64 * 1024)
    ZipOutputStream(output.buffered()).use { zip ->
        fun text(path: String, value: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(value.encodeToByteArray())
            zip.closeEntry()
        }
        text("LEEME.txt", readme)
        progress(0, rows.size)
        rows.forEachIndexed { index, row ->
            currentCoroutineContext().ensureActive()
            val draft = requireNotNull(DraftCodec.decode(row.snapshot, row.schemaVersion))
            require(draft.contributionId == row.contributionId && row.contributionId.matches(Regex("[a-zA-Z0-9_-]+")))
            val recorded = Instant.ofEpochMilli(row.createdAt)
            val folder = "${timestamp.format(recorded)}-${row.contributionId}"
            val takes = draft.confirmedTakes
            require(takes.isNotEmpty())
            val fields = draft.metadata.toContributionDraft(requireNotNull(draft.kind))
            // Explicit allowlist. Neither the private snapshot nor a session is serialized.
            val metadata = buildJsonObject {
                put("contributionId", row.contributionId)
                put("recordedAt", recorded.toString())
                put("displayName", (draft.displayName ?: displayName(row.accountId))?.takeUnless { '@' in it })
                put("kind", fields.kind.name)
                put("nahuatlText", fields.nahuatlText)
                put("translationState", fields.translationState.name)
                put("spanishText", fields.spanishText)
                put("knownWord", fields.knownWord)
                put("knownWordMeaning", fields.knownWordMeaning)
                put("variantCode", fields.variantCode)
                put("categoryCode", fields.categoryCode)
                put("notes", fields.notes)
                putJsonArray("takes") {
                    for (take in takes) addJsonObject {
                        val number = requireNotNull(TakeNumber.of(take.number).getOrNull())
                        put("number", take.number)
                        put("style", TakeStyle.forTake(number).name)
                        put("sha256", requireNotNull(take.analysis).sha256Hex)
                    }
                }
            }
            text("$folder/metadata.json", metadata.toString())
            for (take in takes) {
                zip.putNextEntry(ZipEntry("$folder/take-${take.number}.wav"))
                source(take.filePath).use { input ->
                    var bytes = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        zip.write(buffer, 0, n)
                        bytes += n
                    }
                    check(bytes > 0)
                }
                zip.closeEntry()
            }
            progress(index + 1, rows.size)
        }
    }
    return rows.size
}
