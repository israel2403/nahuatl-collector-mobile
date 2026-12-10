package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import kotlin.math.roundToInt

internal enum class SubmissionFilter {
    ALL, SAVED, PENDING, SENT, PROBLEMS;

    fun matches(item: Submission): Boolean = when (this) {
        ALL -> true
        SAVED -> item.state == SubmissionState.SAVED
        PENDING -> item.state == SubmissionState.SAVED || item.state == SubmissionState.QUEUED || item.state == SubmissionState.UPLOADING
        SENT -> item.state == SubmissionState.SUBMITTED
        PROBLEMS -> item.state == SubmissionState.NEEDS_ATTENTION
    }
}

internal data class SubmissionSummary(val pending: Int, val withProblems: Int, val sent: Int, val sentPercent: Int, val saved: Int = 0) {
    val total: Int get() = pending + withProblems + sent

    companion object {
        fun of(items: List<Submission>): SubmissionSummary {
            val sent = items.count(SubmissionFilter.SENT::matches)
            return SubmissionSummary(
                items.count(SubmissionFilter.PENDING::matches),
                items.count(SubmissionFilter.PROBLEMS::matches),
                sent,
                if (items.isEmpty()) 0 else (100.0 * sent / items.size).roundToInt(),
                items.count(SubmissionFilter.SAVED::matches),
            )
        }
    }
}

internal fun List<Submission>.newestFirst(): List<Submission> =
    asReversed().sortedByDescending { it.createdAt }
