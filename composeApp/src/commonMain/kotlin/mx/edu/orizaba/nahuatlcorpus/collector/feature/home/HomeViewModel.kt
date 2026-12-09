package mx.edu.orizaba.nahuatlcorpus.collector.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionFilter
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionSummary

internal data class HomeState(val firstName: String, val summary: SubmissionSummary = SubmissionSummary.of(emptyList()))

internal sealed interface HomeIntent {
    data object Record : HomeIntent
    data object Profile : HomeIntent
    data class Records(val filter: SubmissionFilter) : HomeIntent
}

internal class HomeViewModel(session: Session, queue: SubmissionQueue) : ViewModel() {
    private val initial = HomeState(session.fullname.trim().takeWhile { !it.isWhitespace() })
    val state = queue.submissions(session.accountId)
        .map { initial.copy(summary = SubmissionSummary.of(it)) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, initial)
}
