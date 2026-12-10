package mx.edu.orizaba.nahuatlcorpus.collector.feature.records

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.RecordAudio
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionFilter
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.newestFirst
import mx.edu.orizaba.nahuatlcorpus.collector.platform.AudioPlayer
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind

/** Chips on the Registros tab: upload state or record type, one at a time. */
internal enum class RecordsFilter {
    ALL, SAVED, PENDING, SENT, WORD, PHRASE, PROBLEMS;

    fun matches(item: Submission): Boolean = when (this) {
        ALL -> true
        SAVED -> SubmissionFilter.SAVED.matches(item)
        PENDING -> SubmissionFilter.PENDING.matches(item)
        SENT -> SubmissionFilter.SENT.matches(item)
        WORD -> item.kind == ContributionKind.WORD
        PHRASE -> item.kind == ContributionKind.PHRASE
        PROBLEMS -> SubmissionFilter.PROBLEMS.matches(item)
    }

    companion object {
        fun of(filter: SubmissionFilter): RecordsFilter = valueOf(filter.name)
    }
}

internal data class RecordsState(
    val filter: RecordsFilter = RecordsFilter.ALL,
    val query: String = "",
    val items: List<Submission> = emptyList(),
    /** Saved records waiting for the contributor to send them. */
    val unsynced: Int = 0,
    /** Whether any record needs attention; the "Con problema" chip only shows then. */
    val hasProblems: Boolean = false,
    val hasRecords: Boolean = false,
    val syncing: Boolean = false,
    val sendFailed: Boolean = false,
    val loading: String? = null,
    val playing: String? = null,
    val audioUnavailable: Boolean = false,
)

internal sealed interface RecordsIntent {
    data class Filter(val value: RecordsFilter) : RecordsIntent
    data class Search(val query: String) : RecordsIntent
    data object SyncNow : RecordsIntent
    data class Send(val id: String) : RecordsIntent
    data class Play(val item: Submission) : RecordsIntent
    data object DismissAudioMessage : RecordsIntent
    data object Record : RecordsIntent
    data class Open(val contributionId: String) : RecordsIntent
}

private data class Playback(val loading: String? = null, val selected: String? = null, val unavailable: Boolean = false)

internal class RecordsViewModel(
    private val accountId: String,
    private val queue: SubmissionQueue,
    private val player: AudioPlayer,
    private val audio: RecordAudio,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val filter = savedState.getStateFlow(FILTER_KEY, RecordsFilter.ALL.name).map { name ->
        RecordsFilter.entries.firstOrNull { it.name == name } ?: RecordsFilter.ALL
    }
    private val query = savedState.getStateFlow(QUERY_KEY, "")
    private val sending = MutableStateFlow(Sending())

    private data class Sending(val busy: Boolean = false, val failed: Boolean = false)
    private val playback = MutableStateFlow(Playback())
    private var playbackJob: Job? = null

    private val listed = combine(queue.submissions(accountId), filter, query) { all, selected, text ->
        Listing(all, selected, text, all.filter { selected.matches(it) && it.matchesSearch(text) }.newestFirst())
    }

    val state = combine(listed, sending, playback, player.positionMs) { list, send, play, position ->
        RecordsState(
            filter = list.filter, query = list.query, items = list.shown,
            unsynced = list.all.count { it.state == SubmissionState.SAVED },
            hasProblems = list.all.any { it.state == SubmissionState.NEEDS_ATTENTION },
            hasRecords = list.all.isNotEmpty(),
            syncing = send.busy,
            sendFailed = send.failed,
            loading = play.loading,
            playing = play.selected?.takeIf { position != null },
            audioUnavailable = play.unavailable,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RecordsState())

    fun onIntent(intent: RecordsIntent) {
        when (intent) {
            is RecordsIntent.Filter -> savedState[FILTER_KEY] = intent.value.name
            is RecordsIntent.Search -> savedState[QUERY_KEY] = intent.query
            RecordsIntent.SyncNow -> syncNow()
            is RecordsIntent.Send -> syncNow(intent.id)
            is RecordsIntent.Play -> toggle(intent.item)
            RecordsIntent.DismissAudioMessage -> playback.update { it.copy(unavailable = false) }
            RecordsIntent.Record, is RecordsIntent.Open -> Unit // handled by the navigation shell
        }
    }

    private fun syncNow(id: String? = null) {
        if (sending.value.busy) return
        sending.value = Sending(busy = true)
        viewModelScope.launch {
            try {
                if (id == null) queue.sendAll(accountId) else queue.send(accountId, listOf(id))
                sending.value = Sending()
            } catch (failure: CancellationException) {
                sending.value = Sending()
                throw failure
            } catch (_: Exception) {
                sending.value = Sending(failed = true)
            }
        }
    }

    private fun toggle(item: Submission) {
        val id = item.contributionId
        if (playback.value.loading != null) return
        if (state.value.playing == id) {
            player.stop()
            playback.value = Playback()
            return
        }
        player.stop()
        playback.value = Playback(loading = id)
        playbackJob = viewModelScope.launch {
            val path = audio.take(accountId, item, 1)
            if (path == null) {
                playback.value = Playback(unavailable = true)
                return@launch
            }
            playback.value = Playback(selected = id)
            player.play(path)
        }
    }

    fun stopPlayback() {
        val ownsPlayback = playbackJob?.isActive == true || playback.value.selected != null
        playbackJob?.cancel()
        if (ownsPlayback) player.stop()
        playback.value = Playback()
    }

    override fun onCleared() = stopPlayback()

    private data class Listing(val all: List<Submission>, val filter: RecordsFilter, val query: String, val shown: List<Submission>)

    private companion object {
        const val FILTER_KEY = "records_filter"
        const val QUERY_KEY = "records_query"
    }
}

/** Matches the Náhuatl text, the Spanish translation or the record code ("REG-000013", "REG-13" or "13"). */
internal fun Submission.matchesSearch(query: String): Boolean {
    val text = query.trim()
    if (text.isEmpty()) return true
    val needle = text.fold()
    if (nahuatlText.fold().contains(needle) || spanishText.orEmpty().fold().contains(needle)) return true
    val code = publicCode ?: return false
    if (code.fold().contains(needle)) return true
    val wanted = CODE_NUMBER.matchEntire(needle)?.groupValues?.get(1) ?: return false
    return code.substringAfterLast('-').trimStart('0') == wanted.trimStart('0')
}

private val CODE_NUMBER = Regex("""(?:reg-?)?(\d+)""")

/** Lowercase without accents or macrons, so "tepetl" finds "Tepētl". */
private fun String.fold(): String = buildString {
    for (char in this@fold.lowercase()) append(ACCENTS[char] ?: char)
}

private val ACCENTS: Map<Char, Char> = buildMap {
    "áàäâāã" .forEach { put(it, 'a') }
    "éèëêē".forEach { put(it, 'e') }
    "íìïîī".forEach { put(it, 'i') }
    "óòöôōõ".forEach { put(it, 'o') }
    "úùüûū".forEach { put(it, 'u') }
    put('ñ', 'n')
}
