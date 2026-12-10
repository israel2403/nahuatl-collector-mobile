package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import mx.edu.orizaba.nahuatlcorpus.collector.platform.policyFor
import kotlin.test.Test
import kotlin.test.assertEquals

class UploadWorkPolicyTest {
    @Test
    fun manualRetryKeepsRunningWorkAndReplacesEveryOtherState() {
        val expected = mapOf(
            WorkInfo.State.RUNNING to ExistingWorkPolicy.KEEP,
            WorkInfo.State.ENQUEUED to ExistingWorkPolicy.REPLACE,
            WorkInfo.State.BLOCKED to ExistingWorkPolicy.REPLACE,
            WorkInfo.State.SUCCEEDED to ExistingWorkPolicy.REPLACE,
            WorkInfo.State.FAILED to ExistingWorkPolicy.REPLACE,
            WorkInfo.State.CANCELLED to ExistingWorkPolicy.REPLACE,
            null to ExistingWorkPolicy.REPLACE,
        )
        assertEquals(WorkInfo.State.entries.toSet(), expected.keys.filterNotNull().toSet())
        for ((state, policy) in expected) assertEquals(policy, policyFor(state), state.toString())
    }
}
