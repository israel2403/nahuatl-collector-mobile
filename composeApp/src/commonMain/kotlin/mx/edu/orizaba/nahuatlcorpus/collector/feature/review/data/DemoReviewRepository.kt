package mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data

import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

/** The specialist browsing flow is available in the demo without a review server. */
internal class DemoReviewRepository : ReviewRepository {
    private val contributors = listOf("Ana García", "Ariel López", "María Flores")
    private val categories = listOf("saludos", "naturaleza", "familia")
    private val entries = listOf("Tletl", "Atl", "Niltze", "Kuali tonali", "Nantli", "Takatsin", "Xōchitl")
    private val translations = listOf("Fuego", "Agua", "Hola", "Buenos días", "Madre", null, "Flor")
    private val records = ReviewResult.entries.filterNot { it == ReviewResult.UNKNOWN }.mapIndexed { index, result ->
        val owner = index % contributors.size
        val (reviewed, correct) = when (result) {
            ReviewResult.COMPLETE -> 3 to 3
            ReviewResult.PARTIAL -> 3 to 2
            ReviewResult.INCORRECT, ReviewResult.CORRECTION_REQUESTED -> 3 to 0
            ReviewResult.IN_REVIEW -> 1 to 1
            else -> 0 to 0
        }
        ReviewItem(
            id(20 + index), ReviewItemAttributes(
                publicCode = "REG-" + (index + 1).toString().padStart(6, '0'),
                contributorId = id(owner), contributorName = contributors[owner],
                kind = if (index == 3) ContributionKind.PHRASE else ContributionKind.WORD,
                nahuatlText = entries[index], spanishText = translations[index],
                categoryCode = categories[(index / 2) % categories.size], variantCode = "zongolica-ver",
                createdAt = "2026-12-10T12:00:00Z",
                submittedAt = if (result == ReviewResult.NOT_SENT) null else "2026-12-10T13:00:00Z",
                result = result, reviewedTakes = reviewed, correctTakes = correct,
            ), version = reviewed,
        )
    }

    override suspend fun contributors(q: String?) = Outcome.Success(contributors.mapIndexedNotNull { index, name ->
        if (!q.isNullOrBlank() && !name.contains(q.trim(), ignoreCase = true)) return@mapIndexedNotNull null
        val items = records.filter { it.attributes.contributorId == id(index) }
        ContributorSummary(id(index), ContributorAttributes(name, listOf("zongolica-ver"),
            counts(items), "2026-12-10T13:00:00Z"))
    }.sortedWith(compareByDescending<ContributorSummary> { it.attributes.counts.pending + it.attributes.counts.inReview }
        .thenBy { it.attributes.name }))

    override suspend fun items(filter: ReviewFilter) = Outcome.Success(records.filter { item ->
        val value = item.attributes
        (filter.contributor == null || filter.contributor == value.contributorId) &&
            (filter.category == null || filter.category == value.categoryCode) &&
            (filter.kind == null || filter.kind == value.kind) &&
            (filter.results.isEmpty() || value.result in filter.results) &&
            (filter.query.isNullOrBlank() || listOf(value.nahuatlText, value.spanishText, value.publicCode, value.contributorName)
                .any { it?.contains(filter.query.trim(), ignoreCase = true) == true })
    }.let { items ->
        when (filter.sort) {
            ReviewSort.SUBMITTED -> items.sortedWith(compareBy(nullsLast()) { it.attributes.submittedAt })
            ReviewSort.SUBMITTED_DESC -> items.sortedWith(compareBy(nullsLast(reverseOrder())) { it.attributes.submittedAt })
            ReviewSort.COMPLETED_DESC -> items.sortedWith(compareBy(nullsLast(reverseOrder())) { it.attributes.completedAt })
            else -> items
        }
    })

    override suspend fun item(id: String) =
        records.firstOrNull { it.id == id }?.let { Outcome.Success(it) } ?: Outcome.Failure(ApiFailure.NotFound)

    override suspend fun giveVerdict(
        id: String, n: Int, verdict: TakeVerdict, reasonCategory: ReviewReason?, reason: String?, version: Int,
    ) = Outcome.Failure(ApiFailure.Forbidden(ErrorCode.INSUFFICIENT_ROLE))

    override suspend fun requestCorrection(
        id: String, n: Int, checks: List<CorrectionCheck>, observations: String?, version: Int,
    ) = Outcome.Failure(ApiFailure.Forbidden(ErrorCode.INSUFFICIENT_ROLE))

    override suspend fun stats() = Outcome.Success(ReviewStats(
        ReviewGoal("2026-12-10", ReviewGoalCount(0, 5), ReviewGoalCount(0, 3), false), counts(records), emptyList(),
    ))

    private fun counts(items: List<ReviewItem>): ReviewCounts {
        fun count(result: ReviewResult) = items.count { it.attributes.result == result }.toLong()
        return ReviewCounts(count(ReviewResult.NOT_SENT), count(ReviewResult.PENDING), count(ReviewResult.IN_REVIEW),
            count(ReviewResult.COMPLETE), count(ReviewResult.PARTIAL), count(ReviewResult.INCORRECT),
            count(ReviewResult.CORRECTION_REQUESTED), items.size.toLong())
    }

    private fun id(number: Int) = "00000000-0000-4000-8000-" + number.toString().padStart(12, '0')
}
