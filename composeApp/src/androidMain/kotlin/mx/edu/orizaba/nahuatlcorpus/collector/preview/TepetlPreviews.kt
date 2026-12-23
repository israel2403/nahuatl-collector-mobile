package mx.edu.orizaba.nahuatlcorpus.collector.preview

import android.content.res.Configuration
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlTheme
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.RecordScreen
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.RecordState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.update.*

@Composable
private fun Sample(content: @Composable () -> Unit) {
    TepetlTheme { Surface(content = content) }
}

private val draft = RecordingDraft("draft", metadata = DraftMetadata(nahuatlText = "Tlētl"))

@Composable
private fun TakeSample(phase: TakePhase) {
    val takes = if (phase == TakePhase.REVIEWING) {
        mapOf(1 to DraftTake(1, "sample.wav", TakeState.UNREVIEWED, 2400))
    } else emptyMap()
    val state = RecordState(
        draft = draft.copy(step = FlowStep.Take(1, phase), takes = takes),
        initialLoading = false,
        elapsedMs = if (phase == TakePhase.READY) 0 else 2400,
        levels = List(48) { (it * 17 % 31) / 32f },
    )
    Sample { RecordScreen(state) {} }
}

@Preview(name = "Ready · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Ready · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ReadyPreview() {
    TakeSample(TakePhase.READY)
}

@Preview(name = "Recording · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Recording · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RecordingPreview() {
    TakeSample(TakePhase.RECORDING)
}

@Preview(name = "Reviewing · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Reviewing · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ReviewingPreview() {
    TakeSample(TakePhase.REVIEWING)
}

@Preview(name = "Saved · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Saved · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SavedPreview() {
    Sample { RecordScreen(RecordState(saved = draft, initialLoading = false)) {} }
}

private val counts = ReviewCounts(pending = 4, inReview = 2, complete = 8)
private val item = ReviewItem(
    "record",
    ReviewItemAttributes(
        publicCode = "REG-000016", contributorId = "owner", contributorName = "Ana",
        nahuatlText = "Tlētl", spanishText = "Fuego", categoryCode = "naturaleza",
        variantCode = "zongolica-ver", createdAt = "2026-12-10T12:00:00Z", result = ReviewResult.PENDING,
        takes = (1..3).map { ReviewTake(it, durationMs = 2400, verdict = TakeVerdict.PENDING) },
    ),
    version = 2,
)

@Preview(name = "SpecialistHome · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "SpecialistHome · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SpecialistHomePreview() {
    val goal = ReviewGoal("2026-12-10", ReviewGoalCount(3, 5), ReviewGoalCount(1, 3), met = false)
    val state = SpecialistHomeState("Luz", ReviewStats(goal, counts, emptyList()), loading = false)
    Sample { SpecialistHomeScreen(state, rememberLazyListState()) {} }
}

@Preview(name = "Contributors · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Contributors · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ContributorsPreview() {
    val contributor = ContributorSummary("owner", ContributorAttributes("Ana", counts = counts))
    val state = ContributorsState(contributors = listOf(contributor), loading = false)
    Sample { ContributorsScreen(state, rememberLazyListState()) {} }
}

@Preview(name = "ContributorRecords · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "ContributorRecords · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ContributorRecordsPreview() {
    val state = ContributorRecordsState("Ana", items = listOf(item), loading = false)
    Sample { ContributorRecordsScreen(state, rememberLazyListState(), onBack = {}) {} }
}

@Preview(name = "ReviewList · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "ReviewList · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ReviewListPreview() {
    val state = ReviewListState(ReviewListMode.PENDING, total = 1, totalPages = 1, items = listOf(item), loading = false)
    Sample { ReviewListScreen(state, rememberLazyListState()) {} }
}

@Preview(name = "ReviewDetail · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "ReviewDetail · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ReviewDetailPreview() {
    val state = ReviewDetailState("specialist", item, loading = false)
    Sample { ReviewDetailScreen(state, rememberLazyListState(), onBack = {}) {} }
}

private val release = Release(12, "0.2.0", 10, "a".repeat(64), 3, "https://example.invalid/app.apk", "Mejoras de audio")

@Preview(name = "CardAvailable · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "CardAvailable · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CardAvailablePreview() {
    Sample { UpdateCard(UpdateState.Available(release)) {} }
}

@Preview(name = "UpdateAvailable · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "UpdateAvailable · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun UpdateAvailablePreview() {
    Sample { RequiredUpdateScreen(UpdateState.Available(release), onIntent = {}, onBack = {}) }
}

@Preview(name = "CardRequired · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "CardRequired · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CardRequiredPreview() {
    Sample { UpdateCard(UpdateState.Required(release)) {} }
}

@Preview(name = "UpdateRequired · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "UpdateRequired · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun UpdateRequiredPreview() {
    Sample { RequiredUpdateScreen(UpdateState.Required(release), onIntent = {}, onBack = {}) }
}

@Preview(name = "CardDownloading · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "CardDownloading · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CardDownloadingPreview() {
    Sample { UpdateCard(UpdateState.Downloading(0.45f)) {} }
}

@Preview(name = "UpdateDownloading · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "UpdateDownloading · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun UpdateDownloadingPreview() {
    Sample { RequiredUpdateScreen(UpdateState.Downloading(0.45f), onIntent = {}, onBack = {}) }
}

@Preview(name = "CardFailed · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "CardFailed · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CardFailedPreview() {
    Sample { UpdateCard(UpdateState.Failed(Reason.Offline)) {} }
}

@Preview(name = "UpdateFailed · Día", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "UpdateFailed · Noche", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun UpdateFailedPreview() {
    Sample { RequiredUpdateScreen(UpdateState.Failed(Reason.Offline), onIntent = {}, onBack = {}) }
}
