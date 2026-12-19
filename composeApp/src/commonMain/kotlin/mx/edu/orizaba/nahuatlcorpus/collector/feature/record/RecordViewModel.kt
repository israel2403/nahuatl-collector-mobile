package mx.edu.orizaba.nahuatlcorpus.collector.feature.record

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogItem
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.DraftMetadata
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.FlowError
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.FlowEvent
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.FlowResult
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.FlowStep
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingFlow
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.SilenceKind
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.SilencePrompt
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.SpeechEvent
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.LoudnessHint
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.SpeechWatch
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakePhase
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakeState
import mx.edu.orizaba.nahuatlcorpus.collector.platform.AudioPlayer
import mx.edu.orizaba.nahuatlcorpus.collector.platform.AudioRecorder
import mx.edu.orizaba.nahuatlcorpus.collector.platform.DraftAudioPaths
import mx.edu.orizaba.nahuatlcorpus.collector.platform.MicrophonePermission
import mx.edu.orizaba.nahuatlcorpus.collector.platform.TakeAnalyzer
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.TranslationState
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

enum class RecordDialog { RESUME, DISCARD_DRAFT, DELETE_TAKE }
enum class RecordProblem { STORAGE, PERMISSION, RECORDING, ANALYSIS, PLAYBACK, NO_SPEECH }
enum class MetadataField { NAHUATL, SPANISH, KNOWN_WORD, WORD_MEANING, CATEGORY, VARIANT, NOTES }

data class RecordState(
    val draft: RecordingDraft? = null,
    val saved: RecordingDraft? = null,
    val initialLoading: Boolean = true,
    val busy: Boolean = false,
    val dialog: RecordDialog? = null,
    val deletingTake: Int? = null,
    val chosenKind: ContributionKind = ContributionKind.WORD,
    val categories: List<CatalogItem> = emptyList(),
    val variants: List<CatalogItem> = emptyList(),
    val catalogLoading: Boolean = true,
    val catalogFailed: Boolean = false,
    val levels: List<Float> = emptyList(),
    val elapsedMs: Long = 0,
    val silencePrompt: SilencePrompt? = null,
    val loudnessHint: Boolean = false,
    val positionMs: Long? = null,
    val playingTake: Int? = null,
    val flowError: FlowError? = null,
    val problem: RecordProblem? = null,
    val submission: SubmissionState = SubmissionState.SAVED,
    val submissionProblem: String? = null,
    val publicCode: String? = null,
) {
    val reviewingClippedTake: Boolean
        get() {
            val take = draft?.step as? FlowStep.Take ?: return false
            return take.phase == TakePhase.REVIEWING && draft.takes[take.number]?.analysis?.clipped == true
        }
}

sealed interface RecordIntent {
    data class SelectKind(val kind: ContributionKind) : RecordIntent
    data class Edit(val field: MetadataField, val value: String) : RecordIntent
    data class Translation(val state: TranslationState) : RecordIntent
    data object ContinueKind : RecordIntent
    data object ContinueMetadata : RecordIntent
    data object Start : RecordIntent
    data object Stop : RecordIntent
    data object KeepRecording : RecordIntent
    data object Background : RecordIntent
    data class PlayPause(val number: Int) : RecordIntent
    data object OpenTakes : RecordIntent
    data object ContinueTakes : RecordIntent
    data object ConfirmTake : RecordIntent
    data object RetryClippedTake : RecordIntent
    data class RequestDeleteTake(val number: Int) : RecordIntent
    data object DeleteTake : RecordIntent
    data object ContinueDraft : RecordIntent
    data object RequestDiscardDraft : RecordIntent
    data object DiscardDraft : RecordIntent
    data object DismissDialog : RecordIntent
    data object Save : RecordIntent
    data object Another : RecordIntent
    data object SendSaved : RecordIntent
    data object Back : RecordIntent
    data object RetryCatalog : RecordIntent
    data object RetryDraft : RecordIntent
    data object Finish : RecordIntent
}

sealed interface RecordEffect {
    data object HideKeyboard : RecordEffect
    data object Exit : RecordEffect
}

class RecordViewModel(
    session: Session,
    private val drafts: DraftRepository,
    private val catalog: CatalogRepository,
    private val recorder: AudioRecorder,
    private val analyzer: TakeAnalyzer,
    private val player: AudioPlayer,
    private val paths: DraftAudioPaths,
    private val permission: MicrophonePermission,
    private val queue: SubmissionQueue,
) : ViewModel() {
    private val account = session.accountId
    private val defaultVariant = session.defaultVariant
    private val mutableState = MutableStateFlow(RecordState())
    val state = mutableState.asStateFlow()
    private val commands = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val messages = Channel<RecordEffect>(Channel.BUFFERED)
    val effects = messages.receiveAsFlow()
    private var catalogInProgress = false
    private var submissions = emptyList<Submission>()
    private var speechWatch: SpeechWatch? = null
    private var speechJob: Job? = null
    private var metadataSave: Job? = null
    private var metadataRevision = 0L
    private var savedMetadataRevision = 0L
    private var leavingMetadata = false

    init {
        viewModelScope.launch {
            safe { restore() }
            for (command in commands) safe(command)
        }
        loadCatalog()
        viewModelScope.launch {
            recorder.levels.collect { level ->
                mutableState.update {
                    if (!recording(it)) it else it.copy(levels = (it.levels + level.coerceIn(0f, 1f)).takeLast(23))
                }
            }
        }
        viewModelScope.launch {
            recorder.elapsedMs.collect { elapsed ->
                mutableState.update {
                    if (!recording(it)) it else it.copy(elapsedMs = maxOf(it.elapsedMs, elapsed))
                }
            }
        }
        viewModelScope.launch { recorder.autoStops.collect { onIntent(RecordIntent.Stop) } }
        viewModelScope.launch {
            player.positionMs.collect { position ->
                mutableState.update { it.copy(positionMs = position, playingTake = it.playingTake.takeIf { position != null }) }
            }
        }
        viewModelScope.launch {
            queue.submissions(account).collect { values ->
                submissions = values
                mutableState.update { current ->
                    val submitted = values.firstOrNull { it.contributionId == current.saved?.contributionId }
                    current.copy(
                        submission = submitted?.state ?: SubmissionState.SAVED,
                        publicCode = submitted?.publicCode,
                        submissionProblem = submitted?.problem,
                    )
                }
            }
        }
    }

    fun onIntent(intent: RecordIntent) {
        when (intent) {
            is RecordIntent.Edit -> edit { it.change(intent.field, intent.value) }
            is RecordIntent.Translation -> edit {
                if (it.translationState == intent.state) it else it.copy(
                    translationState = intent.state,
                    knownWord = it.knownWord.takeIf { intent.state == TranslationState.PARTIAL }.orEmpty(),
                    knownWordMeaning = it.knownWordMeaning.takeIf { intent.state == TranslationState.PARTIAL }.orEmpty(),
                )
            }
            else -> commands.trySend { handle(intent) }
        }
    }

    private suspend fun safe(block: suspend () -> Unit) {
        try {
            block()
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            mutableState.update { it.copy(initialLoading = false, busy = false, problem = RecordProblem.STORAGE) }
        }
    }

    private suspend fun restore() {
        val existing = drafts.restore(account)
        val draft = existing ?: drafts.start(account)
        mutableState.update {
            it.copy(initialLoading = false, draft = draft, chosenKind = draft.kind ?: ContributionKind.WORD,
                dialog = if (existing != null && draft.step != FlowStep.Saving) RecordDialog.RESUME else null, problem = null)
        }
        if (draft.step == FlowStep.Saving) save()
    }

    private suspend fun handle(intent: RecordIntent) {
        val current = state.value
        when (intent) {
            is RecordIntent.SelectKind -> mutableState.update { it.copy(chosenKind = intent.kind) }
            RecordIntent.ContinueKind -> apply(FlowEvent.KindChosen(current.chosenKind))
            is RecordIntent.Edit, is RecordIntent.Translation -> Unit // Applied synchronously by onIntent.
            RecordIntent.ContinueMetadata -> {
                messages.trySend(RecordEffect.HideKeyboard)
                leaveMetadata { apply(FlowEvent.MetadataConfirmed) }
            }
            RecordIntent.Start -> start()
            RecordIntent.Stop -> finish()
            RecordIntent.KeepRecording -> {
                speechWatch?.keepRecording()
                mutableState.update { it.copy(silencePrompt = null) }
            }
            RecordIntent.Background -> {
                persistMetadata()
                stopPlayback()
                finish()
            }
            is RecordIntent.PlayPause -> play(intent.number)
            RecordIntent.OpenTakes -> {
                if (apply(FlowEvent.OpenTakes)) stopPlayback()
            }
            RecordIntent.ContinueTakes -> {
                if (apply(FlowEvent.ContinueTakes)) stopPlayback()
            }
            RecordIntent.ConfirmTake -> {
                stopPlayback()
                apply(FlowEvent.TakeConfirmed)
            }
            RecordIntent.RetryClippedTake -> {
                val step = current.draft?.step as? FlowStep.Take
                if (current.dialog == null && step != null && current.reviewingClippedTake) {
                    stopPlayback()
                    apply(FlowEvent.RemoveTake(step.number))
                }
            }
            is RecordIntent.RequestDeleteTake -> {
                val draft = current.draft
                if (current.dialog == null && draft != null && RecordingFlow.canRemove(draft, intent.number)) {
                    stopPlayback()
                    mutableState.update { it.copy(dialog = RecordDialog.DELETE_TAKE, deletingTake = intent.number) }
                }
            }
            RecordIntent.DeleteTake -> {
                val number = current.deletingTake
                if (current.dialog == RecordDialog.DELETE_TAKE && number != null && apply(FlowEvent.RemoveTake(number))) {
                    dialog(null)
                }
            }
            RecordIntent.ContinueDraft -> resume()
            RecordIntent.RequestDiscardDraft -> dialog(RecordDialog.DISCARD_DRAFT)
            RecordIntent.DiscardDraft -> {
                current.draft?.let { drafts.discard(account, it, keepFiles = false) }
                newDraft()
            }
            RecordIntent.DismissDialog -> dialog(when (current.dialog) {
                RecordDialog.DISCARD_DRAFT -> RecordDialog.RESUME
                RecordDialog.RESUME -> RecordDialog.RESUME
                else -> null
            })
            RecordIntent.Save -> save()
            RecordIntent.Another -> newDraft()
            RecordIntent.SendSaved -> current.saved?.let { queue.send(account, listOf(it.contributionId)) }
            RecordIntent.Back -> when {
                current.dialog != null -> handle(RecordIntent.DismissDialog)
                current.silencePrompt != null -> handle(RecordIntent.KeepRecording)
                recording(current) -> finish()
                current.saved != null || current.draft?.step == FlowStep.ChoosingKind ->
                    messages.trySend(RecordEffect.Exit)
                else -> leaveMetadata {
                    stopPlayback()
                    apply(if (current.draft?.step is FlowStep.Overview) FlowEvent.CloseTakes else FlowEvent.Back)
                }
            }
            RecordIntent.RetryCatalog -> loadCatalog()
            RecordIntent.RetryDraft -> restore()
            RecordIntent.Finish -> if (current.saved != null) messages.trySend(RecordEffect.Exit) else Unit
        }
    }

    private fun loadCatalog() {
        if (catalogInProgress) return
        catalogInProgress = true
        viewModelScope.launch {
            mutableState.update { it.copy(catalogLoading = true, catalogFailed = false) }
            try {
                coroutineScope {
                    val categories = async { catalog.categories().getOrNull() }
                    val variants = async { catalog.variants().getOrNull() }
                    val first = categories.await()
                    val second = variants.await()
                    mutableState.update {
                        it.copy(categories = first ?: it.categories, variants = second ?: it.variants,
                            catalogLoading = false, catalogFailed = first.isNullOrEmpty() || second.isNullOrEmpty())
                    }
                    suggestVariant()
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                mutableState.update { it.copy(catalogLoading = false, catalogFailed = true) }
            } finally {
                catalogInProgress = false
            }
        }
    }

    private suspend fun apply(event: FlowEvent): Boolean {
        val draft = state.value.draft ?: return false
        return when (val result = drafts.apply(account, draft, event)) {
            is FlowResult.Moved -> {
                mutableState.update { it.copy(draft = result.draft, problem = null, flowError = null) }
                if (result.draft.step == FlowStep.EditingMetadata) suggestVariant()
                true
            }
            is FlowResult.Rejected -> {
                mutableState.update { it.copy(flowError = result.error) }
                false
            }
        }
    }

    private fun suggestVariant() {
        val code = defaultVariant ?: return
        if (state.value.variants.any { it.code == code }) {
            edit { if (it.variantCode == null) it.copy(variantCode = code) else it }
        }
    }

    private fun edit(change: (DraftMetadata) -> DraftMetadata) {
        val current = state.value
        val draft = current.draft ?: return
        if (draft.step != FlowStep.EditingMetadata || current.dialog != null || leavingMetadata) return
        val metadata = change(draft.metadata)
        if (metadata == draft.metadata) return
        mutableState.update { it.copy(draft = draft.copy(metadata = metadata), flowError = null) }
        val revision = ++metadataRevision
        metadataSave?.cancel()
        metadataSave = viewModelScope.launch {
            delay(300)
            commands.trySend {
                if (revision == metadataRevision) persistMetadata()
            }
        }
    }

    // All writes use the command worker. A write that suspended must never publish
    // its snapshot over the form, which may already contain newer input.
    private suspend fun persistMetadata() {
        if (metadataRevision == savedMetadataRevision) return
        val draft = state.value.draft ?: return
        if (draft.step != FlowStep.EditingMetadata) return
        val revision = metadataRevision
        drafts.update(account, draft)
        savedMetadataRevision = revision
        mutableState.update {
            if (it.problem == RecordProblem.STORAGE) it.copy(problem = null) else it
        }
    }

    private suspend fun leaveMetadata(action: suspend () -> Unit) {
        if (state.value.draft?.step != FlowStep.EditingMetadata) {
            action()
            return
        }
        leavingMetadata = true
        mutableState.update { it.copy(busy = true) }
        try {
            persistMetadata()
            action()
        } finally {
            leavingMetadata = false
            mutableState.update { it.copy(busy = false) }
        }
    }

    private suspend fun start() {
        val draft = state.value.draft ?: return
        val step = draft.step as? FlowStep.Take ?: return
        if (step.phase != TakePhase.READY) return
        mutableState.update { it.copy(busy = true, problem = null, levels = emptyList(), elapsedMs = 0) }
        try {
            if (!permission.request()) {
                problem(RecordProblem.PERMISSION)
                return
            }
            val file = paths.takeFile(account, draft.contributionId, step.number)
            watchSpeech()
            when (val started = recorder.start(file)) {
                is Outcome.Failure -> problem(RecordProblem.RECORDING)
                is Outcome.Success -> {
                    var persisted = false
                    try {
                        persisted = apply(FlowEvent.RecordingStarted(file, started.value.roomToneMs))
                    } finally {
                        if (!persisted) recorder.stop()
                    }
                }
            }
        } finally {
            if (!recording(state.value)) stopSpeechWatch()
            mutableState.update { it.copy(busy = false) }
        }
    }

    private fun watchSpeech() {
        val watch = SpeechWatch()
        var loudness = LoudnessHint()
        speechWatch = watch
        speechJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            recorder.levelsDb.collect { chunk ->
                // Use the same worker as start, stop and user dismissal, and ignore stale chunks
                // from a previous recording after the worker has moved on.
                commands.trySend {
                    if (speechWatch === watch && recording(state.value)) {
                        loudness = loudness.accept(chunk.dbfs, chunk.elapsedMs)
                        mutableState.update { it.copy(loudnessHint = loudness.visible) }
                        when (val event = watch.accept(chunk.dbfs, chunk.elapsedMs)) {
                            is SpeechEvent.Warning -> mutableState.update { it.copy(silencePrompt = event.prompt) }
                            SpeechEvent.Resumed -> mutableState.update { it.copy(silencePrompt = null) }
                            is SpeechEvent.Expired -> finish(discardForSilence = event.kind == SilenceKind.NO_SPEECH)
                            null -> Unit
                        }
                    }
                }
            }
        }
    }

    private fun stopSpeechWatch() {
        speechJob?.cancel()
        speechJob = null
        speechWatch = null
        mutableState.update { it.copy(silencePrompt = null, loudnessHint = false) }
    }

    private suspend fun finish(discardForSilence: Boolean = false) {
        val draft = state.value.draft ?: return
        val step = draft.step as? FlowStep.Take ?: return
        if (step.phase != TakePhase.RECORDING) return
        val file = draft.takes[step.number]?.filePath ?: return
        stopSpeechWatch()
        mutableState.update { it.copy(busy = true) }
        try {
            val stopped = recorder.stop()
            if (discardForSilence) {
                if (apply(FlowEvent.TakeDiscarded)) problem(RecordProblem.NO_SPEECH)
                return
            }
            val result = analyzer.analyzeRecording(file)
            if (result != null) {
                apply(FlowEvent.RecordingFinished(result.analysis, result.roomToneMs))
            } else {
                apply(FlowEvent.TakeDiscarded)
                problem(if (stopped is Outcome.Failure) RecordProblem.RECORDING else RecordProblem.ANALYSIS)
            }
        } finally {
            mutableState.update { it.copy(busy = false) }
        }
    }

    private suspend fun resume() {
        val draft = state.value.draft ?: return
        var takes = draft.takes
        for (take in RecordingFlow.needsAnalysis(draft)) {
            val result = analyzer.analyzeRecording(take.filePath)
            takes = takes + (take.number to take.copy(
                analysis = result?.analysis,
                roomToneMs = result?.roomToneMs ?: take.roomToneMs,
            ))
        }
        val updated = draft.copy(takes = takes)
        if (updated != draft) drafts.update(account, updated)
        mutableState.update { it.copy(draft = updated, dialog = null, problem = null) }
        val step = updated.step as? FlowStep.Take
        if (step?.phase == TakePhase.REVIEWING && updated.takes[step.number]?.analysis == null) {
            problem(RecordProblem.ANALYSIS)
        }
    }

    private suspend fun play(number: Int) {
        if (state.value.dialog != null) return
        val draft = state.value.draft ?: return
        when (val step = draft.step) {
            is FlowStep.Take -> if (step.number != number || step.phase != TakePhase.REVIEWING) return
            FlowStep.Complete, is FlowStep.Overview -> Unit
            else -> return
        }
        val take = draft.takes[number]?.takeIf { it.state != TakeState.RECORDING } ?: return
        val stopping = state.value.playingTake == number && player.positionMs.value != null
        stopPlayback()
        if (stopping) return
        try {
            player.play(take.filePath)
            val position = player.positionMs.value
            if (position != null) mutableState.update { it.copy(positionMs = position, playingTake = number) }
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            problem(RecordProblem.PLAYBACK)
        }
    }

    private fun stopPlayback() {
        if (state.value.playingTake != null || player.positionMs.value != null) player.stop()
        mutableState.update { it.copy(positionMs = null, playingTake = null) }
    }

    private suspend fun save() {
        if (state.value.dialog != null) return
        if (state.value.draft?.step == FlowStep.Complete && !apply(FlowEvent.BeginSave)) return
        val draft = state.value.draft ?: return
        if (draft.step != FlowStep.Saving || !draft.allTakesConfirmed) return
        stopPlayback()
        mutableState.update { it.copy(busy = true) }
        try {
            queue.enqueue(account, draft)
            drafts.discard(account, draft, keepFiles = true)
            val submitted = submissions.firstOrNull { it.contributionId == draft.contributionId }
            mutableState.update {
                it.copy(saved = draft, draft = null, submission = submitted?.state ?: SubmissionState.SAVED,
                    publicCode = submitted?.publicCode, submissionProblem = submitted?.problem, problem = null)
            }
        } finally {
            mutableState.update { it.copy(busy = false) }
        }
    }

    private suspend fun newDraft() {
        val replacement = drafts.start(account)
        mutableState.update {
            it.copy(draft = replacement, saved = null, publicCode = null, submissionProblem = null, chosenKind = ContributionKind.WORD,
                dialog = null, problem = null, flowError = null)
        }
    }

    private fun dialog(value: RecordDialog?) = mutableState.update { it.copy(dialog = value, deletingTake = null) }
    private fun problem(value: RecordProblem) = mutableState.update { it.copy(problem = value) }
    private fun recording(value: RecordState) = (value.draft?.step as? FlowStep.Take)?.phase == TakePhase.RECORDING

    private fun DraftMetadata.change(field: MetadataField, value: String): DraftMetadata = when (field) {
        MetadataField.NAHUATL -> copy(nahuatlText = value)
        MetadataField.SPANISH -> copy(spanishText = value)
        MetadataField.KNOWN_WORD -> copy(knownWord = value)
        MetadataField.WORD_MEANING -> copy(knownWordMeaning = value)
        MetadataField.CATEGORY -> copy(categoryCode = value)
        MetadataField.VARIANT -> copy(variantCode = value)
        MetadataField.NOTES -> copy(notes = value)
    }
}
