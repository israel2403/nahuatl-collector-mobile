package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlTheme
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.*
import org.junit.Assert.assertEquals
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

    @Test
    fun offlineKeepsTheLastDownloadedListWithAShortNote() {
        val offline = mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure.Transient("offline")
        val item = requireNotNull(state(TakeVerdict.PENDING).item).copy(id = "shown")
        val state = mutableStateOf(ReviewListState(ReviewListMode.PENDING, loading = false, failure = offline,
            items = listOf(item), total = 1, totalPages = 1))
        compose.setContent { TepetlTheme { ReviewListScreen(state.value, rememberLazyListState()) {} } }
        compose.onNodeWithText("Se muestra la última información descargada.", substring = true).assertExists()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Tlētl"))
        compose.onNodeWithText("Tlētl").assertExists()

        // Nothing downloaded yet: the usual offline error.
        compose.runOnIdle { state.value = state.value.copy(items = emptyList(), total = 0) }
        compose.onNodeWithText("Se muestra la última información descargada.", substring = true).assertDoesNotExist()
    }

    @Test
    fun specialistPagerHidesForOnePageAndDisablesItsBoundaryButtons() {
        val state = mutableStateOf(ReviewListState(ReviewListMode.PENDING, loading = false, total = 1, totalPages = 1))
        compose.setContent { TepetlTheme { ReviewListScreen(state.value, rememberLazyListState()) {} } }
        compose.onNodeWithText("Anterior").assertDoesNotExist()
        compose.onNodeWithText("Siguiente").assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(total = 6, totalPages = 2) }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Anterior"))
        compose.onNodeWithText("Anterior").assertIsNotEnabled()
        compose.onNodeWithText("Siguiente").assertIsEnabled()
        compose.runOnIdle { state.value = state.value.copy(page = 2) }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Siguiente"))
        compose.onNodeWithText("Siguiente").assertIsNotEnabled()
    }

    @Test
    fun contributorDropdownPlacesAllBeforeNamedOptions() {
        val state = ReviewListState(ReviewListMode.VALIDATED, loading = false,
            contributors = listOf(ContributorSummary("ana", ContributorAttributes("Ana García"))))
        compose.setContent { TepetlTheme { ReviewListScreen(state, rememberLazyListState()) {} } }
        compose.onNode(hasSetTextAction() and hasText("Colaborador")).performClick()
        val options = compose.onAllNodes(hasClickAction() and (hasText("Todos los colaboradores") or hasText("Ana García")))
        options.onLast().assertTextEquals("Ana García")
        compose.onNodeWithText("Ana García").assertIsDisplayed()
    }

    @Test
    fun typingNarrowsTheContributorsAndPickingOneFilters() {
        val contributors = listOf(
            ContributorSummary("ana", ContributorAttributes("Ana García")),
            ContributorSummary("ariel", ContributorAttributes("Ariel López Rodríguez")),
            ContributorSummary("israel", ContributorAttributes("Israel Huerta")),
        )
        val state = ReviewListState(ReviewListMode.VALIDATED, loading = false, contributors = contributors)
        val intents = mutableListOf<ReviewListIntent>()
        compose.setContent { TepetlTheme { ReviewListScreen(state, rememberLazyListState()) { intents += it } } }
        compose.onNode(hasSetTextAction() and hasText("Colaborador")).performTextInput("lopez")
        compose.onNodeWithText("Ariel López Rodríguez").assertIsDisplayed()
        compose.onNodeWithText("Israel Huerta").assertDoesNotExist()
        compose.onNodeWithText("Ana García").assertDoesNotExist()
        compose.onNodeWithText("Ariel López Rodríguez").performClick()
        compose.runOnIdle { assertEquals(ReviewListIntent.Contributor(contributors[1]), intents.last()) }
    }

    @Test
    fun typingANameThatMatchesNobodySaysSo() {
        val state = ReviewListState(ReviewListMode.PENDING, loading = false,
            contributors = listOf(ContributorSummary("ana", ContributorAttributes("Ana García"))))
        compose.setContent { TepetlTheme { ReviewListScreen(state, rememberLazyListState()) {} } }
        compose.onNode(hasSetTextAction() and hasText("Colaborador")).performTextInput("zz")
        compose.onNodeWithText("Sin coincidencias").assertIsDisplayed().assertIsNotEnabled()
    }

    private fun state(verdict: TakeVerdict) = ReviewDetailState("specialist",
        ReviewItem("record", ReviewItemAttributes(
            publicCode = "REG-000016", contributorId = "owner", nahuatlText = "Tlētl", categoryCode = "naturaleza",
            variantCode = "zongolica-ver", createdAt = "2026-12-10T12:00:00Z", result = ReviewResult.IN_REVIEW,
            takes = listOf(ReviewTake(1, durationMs = 500, verdict = verdict)),
        ), version = 2), loading = false)
}
