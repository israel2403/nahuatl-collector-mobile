package mx.edu.orizaba.nahuatlcorpus.collector.feature.records

import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.RecordAudio
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.canRetry
import mx.edu.orizaba.nahuatlcorpus.collector.platform.AudioPlayer
import mx.edu.orizaba.nahuatlcorpus.shared.domain.REQUIRED_TAKES
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

internal data class RecordDetailState(
    val record: Submission? = null,
    val loading: Boolean = true,
    val audio: Map<Int, Boolean> = emptyMap(),
    val playing: Int? = null,
    val categories: Map<String, String> = emptyMap(),
    val variants: Map<String, String> = emptyMap(),
) {
    val replacements: Map<String, String> get() {
        val item = record ?: return emptyMap()
        if (item.state != SubmissionState.NEEDS_ATTENTION || item.problem != ErrorCode.UNKNOWN_VARIANT.name ||
            item.metadata == null) return emptyMap()
        return variants.filterKeys { it != item.metadata.variantCode }
    }

    val canSend: Boolean get() = record?.let {
        it.state == SubmissionState.SAVED || (it.state == SubmissionState.NEEDS_ATTENTION && it.canRetry)
    } == true
}

internal sealed interface RecordDetailIntent {
    data class Play(val number: Int) : RecordDetailIntent
    data class ReplaceVariant(val code: String) : RecordDetailIntent
    data object Send : RecordDetailIntent
}

internal data class OpenRecordSync(val id: String, val retry: Boolean)

internal class RecordDetailViewModel(
    private val accountId: String,
    contributionId: String,
    private val queue: SubmissionQueue,
    private val player: AudioPlayer,
    private val audio: RecordAudio,
    catalog: CatalogRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow(RecordDetailState())
    val state = mutableState.asStateFlow()
    private val navigation = Channel<OpenRecordSync>(Channel.CONFLATED)
    val effects = navigation.receiveAsFlow()
    private var playback: Job? = null

    init {
        viewModelScope.launch {
            queue.submissions(accountId).map { all -> all.firstOrNull { it.contributionId == contributionId } }
                .distinctUntilChanged().collectLatest { record ->
                    stopPlayback()
                    mutableState.update { it.copy(record = record, loading = false, audio = emptyMap()) }
                    if (record != null) {
                        for (number in 1..REQUIRED_TAKES) launch {
                            val available = path(record, number) != null
                            mutableState.update { it.copy(audio = it.audio + (number to available)) }
                        }
                    }
                }
        }
        viewModelScope.launch {
            player.positionMs.collect { position ->
                if (position == null && player.positionMs.value == null) mutableState.update { it.copy(playing = null) }
            }
        }
        viewModelScope.launch {
            val categories = async { catalog.categories().getOrNull().orEmpty().associate { it.code to it.label } }
            val variants = async { catalog.variants().getOrNull().orEmpty().associate { it.code to it.label } }
            val categoryLabels = categories.await()
            val variantLabels = variants.await()
            mutableState.update { it.copy(categories = categoryLabels, variants = variantLabels) }
        }
    }

    fun onIntent(intent: RecordDetailIntent) {
        val current = state.value
        val record = current.record ?: return
        when (intent) {
            is RecordDetailIntent.ReplaceVariant -> if (intent.code in current.replacements) {
                viewModelScope.launch { queue.replaceVariant(accountId, record.contributionId, intent.code) }
            }
            RecordDetailIntent.Send -> if (current.canSend) {
                navigation.trySend(OpenRecordSync(record.contributionId, record.state == SubmissionState.NEEDS_ATTENTION))
            }
            is RecordDetailIntent.Play -> {
                if (current.audio[intent.number] != true) return
                stopPlayback()
                if (current.playing == intent.number) return
                playback = viewModelScope.launch {
                    val file = path(record, intent.number)
                    val started = try {
                        if (file == null) false else {
                            player.play(file)
                            player.positionMs.value != null
                        }
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (_: Exception) {
                        false
                    }
                    mutableState.update {
                        if (started) it.copy(playing = intent.number)
                        else it.copy(audio = it.audio + (intent.number to false))
                    }
                }
            }
        }
    }

    private suspend fun path(record: Submission, number: Int): String? = try {
        audio.take(accountId, record, number)
    } catch (failure: CancellationException) {
        throw failure
    } catch (_: Exception) {
        null
    }

    fun stopPlayback() {
        val ownsPlayback = playback?.isActive == true || state.value.playing != null
        playback?.cancel()
        if (ownsPlayback) player.stop()
        playback = null
        mutableState.update { it.copy(playing = null) }
    }

    override fun onCleared() = stopPlayback()
}
