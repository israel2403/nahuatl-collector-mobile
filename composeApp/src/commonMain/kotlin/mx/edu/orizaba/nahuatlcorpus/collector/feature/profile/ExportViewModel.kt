package mx.edu.orizaba.nahuatlcorpus.collector.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal fun interface ExportDocument {
    suspend fun save(progress: (Int, Int) -> Unit): Int
}

internal data class ExportState(
    val count: Int = 0,
    val visible: Boolean = false,
    val total: Int? = null,
    val completed: Int = 0,
    val saved: Int? = null,
    val failed: Boolean = false,
)

internal sealed interface ExportIntent {
    data object Open : ExportIntent
    data object Close : ExportIntent
    data object Cancel : ExportIntent
    data object PickerFailed : ExportIntent
    data class Save(val document: ExportDocument) : ExportIntent
}

internal class ExportViewModel(count: Flow<Int>) : ViewModel() {
    private val mutable = MutableStateFlow(ExportState())
    val state = mutable.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch { count.collect { n -> mutable.update { it.copy(count = n) } } }
    }

    fun onIntent(intent: ExportIntent) {
        if (intent == ExportIntent.Cancel) job?.cancel()
        if (job?.isActive == true || state.value.total != null) return
        when (intent) {
            ExportIntent.Open -> mutable.update { ExportState(it.count, visible = true) }
            ExportIntent.Close -> mutable.update { ExportState(it.count) }
            ExportIntent.Cancel -> Unit
            ExportIntent.PickerFailed -> mutable.update { it.copy(failed = true) }
            is ExportIntent.Save -> {
                mutable.update { ExportState(it.count, visible = true, total = it.count) }
                job = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        val saved = intent.document.save { completed, total ->
                            mutable.update { it.copy(completed = completed, total = total) }
                        }
                        mutable.update { it.copy(saved = saved) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        mutable.update { it.copy(failed = true) }
                    } finally {
                        mutable.update { it.copy(total = null) }
                    }
                }
            }
        }
    }
}
