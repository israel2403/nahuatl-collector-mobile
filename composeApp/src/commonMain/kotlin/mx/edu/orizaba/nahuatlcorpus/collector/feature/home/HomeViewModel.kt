package mx.edu.orizaba.nahuatlcorpus.collector.feature.home

import mx.edu.orizaba.nahuatlcorpus.collector.data.storage.StorageInfo
import mx.edu.orizaba.nahuatlcorpus.collector.data.storage.StorageStatus
import mx.edu.orizaba.nahuatlcorpus.collector.data.storage.storageStatus
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.GrantStatus
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionFilter
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionSummary

internal data class HomeState(
    val firstName: String,
    val summary: SubmissionSummary = SubmissionSummary.of(emptyList()),
    val goal: DailyGoal = DailyGoal(),
    val sendFailed: Boolean = false,
    val storage: StorageStatus? = null,
    val grant: GrantStatus = GrantStatus(),
)

internal sealed interface HomeIntent {
    data object Record : HomeIntent
    data object Profile : HomeIntent
    data object SendPending : HomeIntent
    data class Records(val filter: SubmissionFilter) : HomeIntent
}

/** [today] gives the current local day as epoch milliseconds; it is re-read every minute so the goal resets at midnight. */
internal class HomeViewModel(
    private val session: Session,
    private val queue: SubmissionQueue,
    today: () -> LongRange = { DailyGoal.today(Clock.System.now().toEpochMilliseconds()) },
    storage: StorageInfo? = null,
) : ViewModel() {
    private val initial = HomeState(session.fullname.trim().takeWhile { !it.isWhitespace() })
    private val day: Flow<LongRange> = flow {
        while (true) {
            emit(today())
            delay(DAY_CHECK_MS)
        }
    }.distinctUntilChanged()

    private val sendFailed = MutableStateFlow(false)
    private val space = storageStatus(storage, session.accountId, queue.submissions(session.accountId))
    val state = combine(queue.submissions(session.accountId), day, sendFailed, space, queue.grantStatus()) { items, range, failed, space, grant ->
        initial.copy(summary = SubmissionSummary.of(items), goal = DailyGoal.of(items, range), sendFailed = failed, storage = space, grant = grant)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, initial)

    fun sendPending() = viewModelScope.launch {
        sendFailed.value = false
        try {
            queue.sendAll(session.accountId)
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            sendFailed.value = true
        }
    }

    private companion object {
        const val DAY_CHECK_MS = 60_000L
    }
}
