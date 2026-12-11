package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlTheme
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX")
class ReviewDetailScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun pendingTakeShowsActionsAndIncorrectSubmitNeedsACategory() {
        val state = mutableStateOf(state(TakeVerdict.PENDING))
        compose.setContent {
            TepetlTheme {
                ReviewDetailScreen(state.value, rememberLazyListState(), onBack = {}) { intent ->
                    when (intent) {
                        is ReviewDetailIntent.OpenForm -> state.value = state.value.copy(form = ReviewForm.Incorrect(intent.number, 2))
                        is ReviewDetailIntent.SelectReason -> {
                            val form = state.value.form as? ReviewForm.Incorrect
                            state.value = state.value.copy(form = form?.copy(category = intent.category))
                        }
                        else -> Unit
                    }
                }
            }
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Correcta"))
        compose.onNodeWithText("Correcta").assertIsEnabled()
        compose.onNodeWithText("Incorrecta").performClick()
        compose.onNodeWithText("Confirmar como incorrecta").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Duplicado").performScrollTo().performClick()
        compose.onNodeWithText("Confirmar como incorrecta").performScrollTo().assertIsEnabled()
    }

    @Test
    fun decidedTakeShowsVerdictWithoutDecisionButtons() {
        compose.setContent {
            TepetlTheme {
                ReviewDetailScreen(state(TakeVerdict.CORRECT), rememberLazyListState(), onBack = {}) {}
            }
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Toma correcta"))
        compose.onNodeWithText("Toma correcta").assertExists()
        compose.onNodeWithText("Correcta").assertDoesNotExist()
        compose.onNodeWithText("Incorrecta").assertDoesNotExist()
    }

    @Test
    fun contributorTotalsUseSingularLabelsForOneRecord() {
        compose.setContent {
            TepetlTheme {
                ContributorsScreen(
                    ContributorsState(contributors = listOf(ContributorSummary("owner",
                        ContributorAttributes("Ana", counts = ReviewCounts(complete = 1)))), loading = false),
                    rememberLazyListState(),
                ) {}
            }
        }
        compose.onNodeWithText("1 enviado · 0 sin enviar · 1 validado").assertExists()
    }

    private fun state(verdict: TakeVerdict) = ReviewDetailState("specialist",
        ReviewItem("record", ReviewItemAttributes(
            publicCode = "REG-000016", contributorId = "owner", nahuatlText = "Tlētl", categoryCode = "naturaleza",
            variantCode = "zongolica-ver", createdAt = "2026-12-10T12:00:00Z", result = ReviewResult.IN_REVIEW,
            takes = listOf(ReviewTake(1, durationMs = 500, verdict = verdict)),
        ), version = 2), loading = false)
}
