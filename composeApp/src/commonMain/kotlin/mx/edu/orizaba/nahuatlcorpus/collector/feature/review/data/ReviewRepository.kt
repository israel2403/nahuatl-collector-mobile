package mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data

import kotlinx.serialization.Serializable
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeStyle
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TranslationState
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

internal enum class ReviewResult { NOT_SENT, PENDING, IN_REVIEW, COMPLETE, PARTIAL, INCORRECT, CORRECTION_REQUESTED, UNKNOWN }
internal enum class TakeVerdict { PENDING, CORRECT, INCORRECT, UNKNOWN }
internal enum class ReviewReason { AUDIO_NOT_VERIFIABLE, LINGUISTIC_INCONSISTENCY, DUPLICATE, OTHER }
internal enum class CorrectionCheck { TRANSCRIPTION, TRANSLATION, AUDIO_QUALITY, MORPHOLOGY, UNKNOWN }
internal enum class ReviewSort(val wire: String) {
    CREATED("createdAt"), SUBMITTED("submittedAt"), SUBMITTED_DESC("-submittedAt"), COMPLETED_DESC("-completedAt"),
}

internal data class ReviewFilter(
    val contributor: String? = null,
    val category: String? = null,
    val kind: ContributionKind? = null,
    val results: Set<ReviewResult> = emptySet(),
    val query: String? = null,
    val sort: ReviewSort? = null,
)

@Serializable
internal data class ReviewCounts(
    val notSent: Long = 0,
    val pending: Long = 0,
    val inReview: Long = 0,
    val complete: Long = 0,
    val partial: Long = 0,
    val incorrect: Long = 0,
    val correctionRequested: Long = 0,
    val total: Long = notSent + pending + inReview + complete + partial + incorrect + correctionRequested,
) {
    val sent: Long get() = total - notSent
    val validated: Long get() = complete + partial + incorrect + correctionRequested
}

@Serializable
internal data class ContributorAttributes(
    val name: String? = null,
    val variantCodes: List<String> = emptyList(),
    val counts: ReviewCounts = ReviewCounts(),
    val lastActivityAt: String? = null,
)
internal data class ContributorSummary(val id: String, val attributes: ContributorAttributes)

@Serializable
internal data class ReviewCorrection(
    private val checks: List<String> = emptyList(),
    val observations: String? = null,
    val requestedAt: String? = null,
    val specialistName: String? = null,
) {
    val requestedChecks: List<CorrectionCheck>
        get() = checks.map { raw -> CorrectionCheck.entries.firstOrNull { it.name == raw } ?: CorrectionCheck.UNKNOWN }
}

@Serializable
internal data class ReviewTake(
    val number: Int,
    val style: TakeStyle? = null,
    val durationMs: Long? = null,
    val peakDbfs: Double? = null,
    val clipped: Boolean? = null,
    val verdict: TakeVerdict = TakeVerdict.UNKNOWN,
    val reasonCategory: ReviewReason? = null,
    val reason: String? = null,
    val decidedAt: String? = null,
    val specialistName: String? = null,
    val correction: ReviewCorrection? = null,
)

@Serializable
internal data class ReviewItemAttributes(
    val publicCode: String,
    val contributorId: String,
    val contributorName: String? = null,
    val kind: ContributionKind? = null,
    val nahuatlText: String,
    val spanishText: String? = null,
    val translationState: TranslationState? = null,
    val knownWord: String? = null,
    val knownWordMeaning: String? = null,
    val categoryCode: String,
    val variantCode: String,
    val notes: String? = null,
    val recordedAt: String? = null,
    val createdAt: String,
    val submittedAt: String? = null,
    val result: ReviewResult = ReviewResult.UNKNOWN,
    val reviewedTakes: Int = 0,
    val correctTakes: Int = 0,
    val completedAt: String? = null,
    val takes: List<ReviewTake> = emptyList(),
)

internal data class ReviewItem(val id: String, val attributes: ReviewItemAttributes, val version: Int) {
    val canOpen: Boolean get() = attributes.result != ReviewResult.NOT_SENT && attributes.result != ReviewResult.UNKNOWN
}

@Serializable
internal data class ReviewGoalCount(val done: Long, val target: Int)

@Serializable
internal data class ReviewGoal(val date: String, val words: ReviewGoalCount, val phrases: ReviewGoalCount, val met: Boolean)

@Serializable
internal data class RecentReview(
    val contributionId: String, val publicCode: String, val nahuatlText: String,
    val spanishText: String? = null, val variantCode: String, val number: Int,
    val verdict: TakeVerdict = TakeVerdict.UNKNOWN, val result: ReviewResult = ReviewResult.UNKNOWN,
    val decidedAt: String, val specialistName: String? = null,
)

@Serializable
internal data class ReviewStats(val goal: ReviewGoal, val counts: ReviewCounts, val recent: List<RecentReview>)

internal data class ReviewPage(val items: List<ReviewItem>, val number: Int, val size: Int, val total: Int, val totalPages: Int)

internal interface ReviewRepository {
    suspend fun contributors(q: String? = null): Outcome<List<ContributorSummary>, ApiFailure>
    suspend fun items(filter: ReviewFilter = ReviewFilter()): Outcome<List<ReviewItem>, ApiFailure>
    suspend fun itemsPage(filter: ReviewFilter, page: Int, size: Int): Outcome<ReviewPage, ApiFailure>
    suspend fun item(id: String): Outcome<ReviewItem, ApiFailure>
    suspend fun giveVerdict(
        id: String, n: Int, verdict: TakeVerdict, reasonCategory: ReviewReason?, reason: String?, version: Int,
    ): Outcome<ReviewItem, ApiFailure>
    suspend fun requestCorrection(
        id: String, n: Int, checks: List<CorrectionCheck>, observations: String?, version: Int,
    ): Outcome<ReviewItem, ApiFailure>
    suspend fun stats(): Outcome<ReviewStats, ApiFailure>
}
