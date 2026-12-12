package mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data

import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TakeStyle
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonObject
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

/** The specialist browsing flow is available in the demo without a review server. */
internal class DemoReviewRepository : ReviewRepository {
    private val contributors = listOf("Ana García", "Ariel López", "María Flores")
    private val categories = listOf("saludos", "naturaleza", "familia")
    private val entries = listOf("Tletl", "Atl", "Niltze", "Kuali tonali", "Nantli", "Takatsin", "Xōchitl")
    private val translations = listOf("Fuego", "Agua", "Hola", "Buenos días", "Madre", null, "Flor")
    private val reviewer = "Inés"
    private val edits = Mutex()
    private val records = MutableStateFlow(ReviewResult.entries.filterNot { it == ReviewResult.UNKNOWN }.mapIndexed { index, result ->
        val owner = index % contributors.size
        val (reviewed, correct) = when (result) {
            ReviewResult.COMPLETE -> 3 to 3
            ReviewResult.PARTIAL -> 3 to 2
            ReviewResult.INCORRECT, ReviewResult.CORRECTION_REQUESTED -> 3 to 0
            ReviewResult.IN_REVIEW -> 1 to 1
            else -> 0 to 0
        }
        val takes = TakeStyle.entries.mapIndexed { take, style ->
            val verdict = when {
                take < correct -> TakeVerdict.CORRECT
                take < reviewed -> TakeVerdict.INCORRECT
                else -> TakeVerdict.PENDING
            }
            ReviewTake(take + 1, style, 1200L.takeIf { result != ReviewResult.NOT_SENT }, verdict = verdict,
                reasonCategory = ReviewReason.AUDIO_NOT_VERIFIABLE.takeIf { verdict == TakeVerdict.INCORRECT },
                specialistName = reviewer.takeIf { verdict != TakeVerdict.PENDING },
                decidedAt = "2026-12-10T14:00:00Z".takeIf { verdict != TakeVerdict.PENDING },
                correction = ReviewCorrection(listOf(CorrectionCheck.AUDIO_QUALITY.name), specialistName = reviewer)
                    .takeIf { result == ReviewResult.CORRECTION_REQUESTED && take == 0 })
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
                result = result, reviewedTakes = reviewed, correctTakes = correct, takes = takes,
                completedAt = "2026-12-10T14:00:00Z".takeIf { reviewed == 3 },
            ), version = reviewed,
        )
    })

    override suspend fun contributors(q: String?) = Outcome.Success(contributors.mapIndexedNotNull { index, name ->
        if (!q.isNullOrBlank() && !name.contains(q.trim(), ignoreCase = true)) return@mapIndexedNotNull null
        val items = records.value.filter { it.attributes.contributorId == id(index) }
        ContributorSummary(id(index), ContributorAttributes(name, listOf("zongolica-ver"),
            counts(items), "2026-12-10T13:00:00Z"))
    }.sortedWith(compareByDescending<ContributorSummary> { it.attributes.counts.pending + it.attributes.counts.inReview }
        .thenBy { it.attributes.name }))

    private fun filtered(filter: ReviewFilter) = records.value.filter { item ->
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
    }

    override suspend fun items(filter: ReviewFilter) = Outcome.Success(filtered(filter).take(500))

    override suspend fun itemsPage(filter: ReviewFilter, page: Int, size: Int): Outcome<ReviewPage, ApiFailure> {
        if (page < 1 || size !in 1..100) return Outcome.Failure(ApiFailure.Unexpected(400, ErrorCode.INVALID_VALUE))
        val matches = filtered(filter)
        val offset = ((page - 1L) * size).coerceAtMost(matches.size.toLong()).toInt()
        return Outcome.Success(ReviewPage(matches.drop(offset).take(size), page, size, matches.size,
            (matches.size + size - 1) / size))
    }

    override suspend fun item(id: String) =
        records.value.firstOrNull { it.id == id }?.let { Outcome.Success(it) } ?: Outcome.Failure(ApiFailure.NotFound)

    override suspend fun giveVerdict(
        id: String, n: Int, verdict: TakeVerdict, reasonCategory: ReviewReason?, reason: String?, version: Int,
    ) = update(id, n, version) { take, at ->
        if (take.verdict != TakeVerdict.PENDING) conflict(ErrorCode.TAKE_ALREADY_REVIEWED)
        else Outcome.Success(take.copy(verdict = verdict, reasonCategory = reasonCategory, reason = reason,
            specialistName = reviewer, decidedAt = at))
    }

    override suspend fun requestCorrection(
        id: String, n: Int, checks: List<CorrectionCheck>, observations: String?, version: Int,
    ) = update(id, n, version) { take, at ->
        if (take.verdict != TakeVerdict.INCORRECT || take.correction != null) conflict(ErrorCode.CORRECTION_NEEDS_INCORRECT_TAKE)
        else Outcome.Success(take.copy(correction = ReviewCorrection(checks.map { it.name }, observations, at, reviewer)))
    }

    private suspend fun update(
        id: String, n: Int, version: Int, edit: (ReviewTake, String) -> Outcome<ReviewTake, ApiFailure>,
    ): Outcome<ReviewItem, ApiFailure> = edits.withLock {
        val item = records.value.firstOrNull { it.id == id } ?: return@withLock Outcome.Failure(ApiFailure.NotFound)
        val value = item.attributes
        if (value.result == ReviewResult.NOT_SENT) return@withLock conflict(ErrorCode.CONTRIBUTION_NOT_SENT)
        if (item.version != version) return@withLock conflict(ErrorCode.VERSION_CONFLICT)
        val take = value.takes.firstOrNull { it.number == n && it.durationMs != null }
            ?: return@withLock Outcome.Failure(ApiFailure.NotFound)
        val at = Clock.System.now().toString()
        val updated = when (val result = edit(take, at)) {
            is Outcome.Success -> result.value
            is Outcome.Failure -> return@withLock result
        }
        val takes = value.takes.map { if (it.number == n) updated else it }
        val reviewed = takes.count { it.verdict == TakeVerdict.CORRECT || it.verdict == TakeVerdict.INCORRECT }
        val correct = takes.count { it.verdict == TakeVerdict.CORRECT }
        val result = when {
            takes.any { it.correction != null } -> ReviewResult.CORRECTION_REQUESTED
            reviewed == 0 -> ReviewResult.PENDING
            reviewed < takes.size -> ReviewResult.IN_REVIEW
            correct == takes.size -> ReviewResult.COMPLETE
            correct > 0 -> ReviewResult.PARTIAL
            else -> ReviewResult.INCORRECT
        }
        val revised = item.copy(version = item.version + 1, attributes = value.copy(takes = takes, reviewedTakes = reviewed,
            correctTakes = correct, result = result, completedAt = value.completedAt ?: at.takeIf { reviewed == takes.size }))
        records.value = records.value.map { if (it.id == id) revised else it }
        Outcome.Success(revised)
    }

    override suspend fun stats(): Outcome<ReviewStats, ApiFailure> {
        val items = records.value
        val zone = TimeZone.of("America/Mexico_City")
        val date = Clock.System.now().toLocalDateTime(zone).date
        fun done(kind: ContributionKind) = items.count { item ->
            val completed = item.attributes.completedAt?.let { Instant.parse(it).toLocalDateTime(zone).date }
            item.attributes.kind == kind && completed == date
        }.toLong()
        val words = ReviewGoalCount(done(ContributionKind.WORD), 5)
        val phrases = ReviewGoalCount(done(ContributionKind.PHRASE), 3)
        val recent = items.flatMap { item ->
            val fields = item.attributes
            fields.takes.mapNotNull { take ->
                take.decidedAt?.let { RecentReview(item.id, fields.publicCode, fields.nahuatlText, fields.spanishText,
                    fields.variantCode, take.number, take.verdict, fields.result, it, take.specialistName) }
            }
        }.sortedByDescending { it.decidedAt }.take(5)
        return Outcome.Success(ReviewStats(ReviewGoal(date.toString(), words, phrases,
            words.done >= words.target && phrases.done >= phrases.target), counts(items), recent))
    }

    private fun conflict(code: ErrorCode) = Outcome.Failure(ApiFailure.Conflict(code, JsonObject(emptyMap())))

    private fun counts(items: List<ReviewItem>): ReviewCounts {
        fun count(result: ReviewResult) = items.count { it.attributes.result == result }.toLong()
        return ReviewCounts(count(ReviewResult.NOT_SENT), count(ReviewResult.PENDING), count(ReviewResult.IN_REVIEW),
            count(ReviewResult.COMPLETE), count(ReviewResult.PARTIAL), count(ReviewResult.INCORRECT),
            count(ReviewResult.CORRECTION_REQUESTED), items.size.toLong())
    }

    private fun id(number: Int) = "00000000-0000-4000-8000-" + number.toString().padStart(12, '0')
}
