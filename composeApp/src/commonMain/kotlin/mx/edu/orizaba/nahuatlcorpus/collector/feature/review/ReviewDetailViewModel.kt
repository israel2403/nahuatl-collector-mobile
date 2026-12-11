package mx.edu.orizaba.nahuatlcorpus.collector.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.*
import mx.edu.orizaba.nahuatlcorpus.collector.platform.AudioPlayer
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.*

private const val MAX_REASON = 600

internal sealed interface ReviewForm {
    val number: Int
    val version: Int
    val valid: Boolean

    data class Correct(override val number: Int, override val version: Int) : ReviewForm {
        override val valid = true
    }
    data class Incorrect(
        override val number: Int, override val version: Int, val category: ReviewReason? = null, val reason: String = "",
    ) : ReviewForm {
        override val valid: Boolean get() = category != null && reason.characterCount() <= MAX_REASON
    }
    data class Correction(
        override val number: Int, override val version: Int, val checks: Set<CorrectionCheck> = emptySet(),
        val observations: String = "",
    ) : ReviewForm {
        override val valid: Boolean get() = (checks.isNotEmpty() || observations.isNotBlank()) &&
            observations.characterCount() <= MAX_REASON
    }
}

internal enum class ReviewAction { CORRECT, INCORRECT, CORRECTION }
internal enum class ReviewNotice { CONFLICT, NOT_SENT, SELF_REVIEW, AUDIO }

internal data class ReviewDetailState(
    val accountId: String,
    val item: ReviewItem? = null,
    val categories: Map<String, String> = emptyMap(),
    val variants: Map<String, String> = emptyMap(),
    val loading: Boolean = true,
    val failure: ApiFailure? = null,
    val form: ReviewForm? = null,
    val submitting: Boolean = false,
    val formFailure: ApiFailure? = null,
    val notice: ReviewNotice? = null,
    val loadingAudio: Int? = null,
    val playing: Int? = null,
    val paused: Int? = null,
    val needsReload: Boolean = false,
) {
    fun actions(number: Int): Set<ReviewAction> {
        val record = item ?: return emptySet()
        if (!record.canOpen || record.attributes.contributorId == accountId || needsReload) return emptySet()
        val take = record.attributes.takes.firstOrNull { it.number == number && it.durationMs != null } ?: return emptySet()
        return when (take.verdict) {
            TakeVerdict.PENDING -> setOf(ReviewAction.CORRECT, ReviewAction.INCORRECT)
            TakeVerdict.INCORRECT -> if (take.correction == null) setOf(ReviewAction.CORRECTION) else emptySet()
            else -> emptySet()
        }
    }
}

internal sealed interface ReviewDetailIntent {
    data object Refresh : ReviewDetailIntent
    data object StopPlayback : ReviewDetailIntent
    data object DismissNotice : ReviewDetailIntent
    data class Play(val number: Int) : ReviewDetailIntent
    data class OpenForm(val number: Int, val action: ReviewAction) : ReviewDetailIntent
    data class SelectReason(val category: ReviewReason) : ReviewDetailIntent
    data class Edit(val text: String) : ReviewDetailIntent
    data class Check(val check: CorrectionCheck, val selected: Boolean) : ReviewDetailIntent
    data object DismissForm : ReviewDetailIntent
    data object Submit : ReviewDetailIntent
}

internal class ReviewDetailViewModel(
    private val accountId: String,
    private val id: String,
    private val repository: ReviewRepository,
    private val catalog: CatalogRepository,
    private val audio: ReviewAudio,
    private val player: AudioPlayer,
) : ViewModel() {
    private val mutable = MutableStateFlow(ReviewDetailState(accountId))
    val state = mutable.asStateFlow()
    private var refreshJob: Job? = null
    private var labelsJob: Job? = null
    private var playback: Job? = null

    init {
        refresh()
        viewModelScope.launch {
            player.positionMs.collect { position ->
                if (position == null && player.positionMs.value == null) mutable.update { it.copy(playing = null, paused = null) }
            }
        }
    }

    fun onIntent(intent: ReviewDetailIntent) {
        when (intent) {
            ReviewDetailIntent.Refresh -> refresh()
            ReviewDetailIntent.StopPlayback -> stopPlayback()
            ReviewDetailIntent.DismissNotice -> mutable.update { it.copy(notice = null) }
            is ReviewDetailIntent.Play -> play(intent.number)
            else -> if (!state.value.submitting) formIntent(intent)
        }
    }

    private fun formIntent(intent: ReviewDetailIntent) {
        val current = state.value
        val form = current.form
        when (intent) {
            is ReviewDetailIntent.OpenForm -> {
                val item = current.item ?: return
                if (form != null || intent.action !in current.actions(intent.number)) return
                val next = when (intent.action) {
                    ReviewAction.CORRECT -> ReviewForm.Correct(intent.number, item.version)
                    ReviewAction.INCORRECT -> ReviewForm.Incorrect(intent.number, item.version)
                    ReviewAction.CORRECTION -> ReviewForm.Correction(intent.number, item.version)
                }
                stopPlayback()
                updateForm(next)
            }
            is ReviewDetailIntent.SelectReason -> if (form is ReviewForm.Incorrect) updateForm(form.copy(category = intent.category))
            is ReviewDetailIntent.Edit -> {
                val text = intent.text.limitCharacters(MAX_REASON)
                when (form) {
                    is ReviewForm.Incorrect -> updateForm(form.copy(reason = text))
                    is ReviewForm.Correction -> updateForm(form.copy(observations = text))
                    else -> Unit
                }
            }
            is ReviewDetailIntent.Check -> if (form is ReviewForm.Correction && intent.check != CorrectionCheck.UNKNOWN) {
                updateForm(form.copy(checks = if (intent.selected) form.checks + intent.check else form.checks - intent.check))
            }
            ReviewDetailIntent.DismissForm -> updateForm(null)
            ReviewDetailIntent.Submit -> if (form?.valid == true) submit(form)
            else -> Unit
        }
    }

    private fun updateForm(form: ReviewForm?) = mutable.update { it.copy(form = form, formFailure = null) }

    private fun submit(form: ReviewForm) {
        refreshJob?.cancel()
        mutable.update { it.copy(submitting = true, loading = false, formFailure = null) }
        viewModelScope.launch {
            val result = when (form) {
                is ReviewForm.Correct -> repository.giveVerdict(id, form.number, TakeVerdict.CORRECT, null, null, form.version)
                is ReviewForm.Incorrect -> repository.giveVerdict(id, form.number, TakeVerdict.INCORRECT, form.category,
                    form.reason.trim().takeIf(String::isNotEmpty), form.version)
                is ReviewForm.Correction -> repository.requestCorrection(id, form.number, form.checks.toList(),
                    form.observations.trim().takeIf(String::isNotEmpty), form.version)
            }
            when (result) {
                is Outcome.Success -> mutable.update {
                    it.copy(item = result.value, form = null, submitting = false, failure = null, notice = null, needsReload = false)
                }
                is Outcome.Failure -> onSubmitFailure(result.error)
            }
        }
    }

    private fun onSubmitFailure(error: ApiFailure) {
        val notice = when ((error as? ApiFailure.Conflict)?.code ?: (error as? ApiFailure.Forbidden)?.code) {
            ErrorCode.VERSION_CONFLICT, ErrorCode.TAKE_ALREADY_REVIEWED -> ReviewNotice.CONFLICT
            ErrorCode.CONTRIBUTION_NOT_SENT -> ReviewNotice.NOT_SENT
            ErrorCode.SELF_REVIEW_FORBIDDEN -> ReviewNotice.SELF_REVIEW
            else -> null
        }
        if (notice == null) {
            mutable.update { it.copy(submitting = false, formFailure = error) }
        } else {
            mutable.update { it.copy(submitting = false, form = null, notice = notice, needsReload = true) }
            refresh()
        }
    }

    private fun refresh() {
        if (refreshJob?.isActive == true || state.value.submitting) return
        mutable.update { it.copy(loading = true, failure = null) }
        refreshJob = viewModelScope.launch {
            val result = repository.item(id)
            currentCoroutineContext().ensureActive()
            when (result) {
                is Outcome.Success -> mutable.update { it.copy(item = result.value, loading = false, needsReload = false) }
                is Outcome.Failure -> mutable.update { it.copy(loading = false, failure = result.error) }
            }
        }
        if (labelsJob?.isActive != true) labelsJob = viewModelScope.launch {
            coroutineScope {
                val categories = async { catalog.categories().getOrNull()?.associate { it.code to it.label } }
                val variants = async { catalog.variants().getOrNull()?.associate { it.code to it.label } }
                val categoryLabels = categories.await()
                val variantLabels = variants.await()
                mutable.update { it.copy(categories = categoryLabels ?: it.categories, variants = variantLabels ?: it.variants) }
            }
        }
    }

    private fun play(number: Int) {
        val current = state.value
        if (current.form != null || current.item?.attributes?.takes?.none { it.number == number && it.durationMs != null } != false) return
        if (current.playing == number) {
            if (player.pause()) mutable.update { it.copy(playing = null, paused = number) } else stopPlayback()
            return
        }
        if (current.paused == number && player.resume()) {
            mutable.update { it.copy(playing = number, paused = null) }
            return
        }
        stopPlayback()
        if (current.loadingAudio == number) return
        mutable.update { it.copy(loadingAudio = number, notice = null) }
        playback = viewModelScope.launch {
            val started = try {
                when (val result = audio.take(accountId, id, number)) {
                    is Outcome.Success -> {
                        player.play(result.value)
                        player.positionMs.value != null
                    }
                    is Outcome.Failure -> false
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            mutable.update {
                it.copy(loadingAudio = null, playing = number.takeIf { started }, notice = ReviewNotice.AUDIO.takeUnless { started })
            }
        }
    }

    private fun stopPlayback() {
        val current = state.value
        val active = current.loadingAudio != null || current.playing != null || current.paused != null
        playback?.cancel()
        playback = null
        if (active) player.stop()
        mutable.update { it.copy(playing = null, paused = null, loadingAudio = null) }
    }

    override fun onCleared() { stopPlayback() }
}

internal fun String.characterCount(): Int = indices.count { index ->
    !this[index].isLowSurrogate() || index == 0 || !this[index - 1].isHighSurrogate()
}

private fun String.limitCharacters(max: Int): String {
    var count = 0
    for (index in indices) {
        if (this[index].isLowSurrogate() && index > 0 && this[index - 1].isHighSurrogate()) continue
        if (count == max) return substring(0, index)
        count++
    }
    return this
}
