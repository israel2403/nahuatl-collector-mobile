package mx.edu.orizaba.nahuatlcorpus.collector.core.demo

import kotlinx.coroutines.test.runTest
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DemoAudioTest {
    @Test
    fun generatedTakesArePlayableAndHaveDifferentHashes() = runTest {
        val files = MemoryAudioFiles()
        val recorder = DemoAudioRecorder(files, backgroundScope)
        val analyzer = DemoTakeAnalyzer(files)
        suspend fun take(path: String): String {
            assertIs<Outcome.Success<*>>(recorder.start(path))
            assertIs<Outcome.Success<*>>(recorder.stop())
            val analysis = assertNotNull(analyzer.analyze(path))
            assertEquals(1000L, analysis.durationMs)
            assertTrue(analysis.quality.canConfirm)
            return analysis.sha256Hex
        }
        assertNotEquals(take("take-1.wav"), take("take-2.wav"))
    }

    private class MemoryAudioFiles : DemoAudioFiles {
        private val contents = mutableMapOf<String, ByteArray>()
        override suspend fun read(path: String) = contents[path]
        override suspend fun write(path: String, bytes: ByteArray) { contents[path] = bytes }
        override suspend fun archive(accountId: String, draft: RecordingDraft) = Unit
    }
}
