package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** When this phone last delivered a contribution to the server, per account. */
interface SentLog {
    fun lastSent(accountId: String): Flow<Long?>
    suspend fun record(accountId: String, atMs: Long)
}

class MemorySentLog : SentLog {
    private val values = MutableStateFlow<Map<String, Long>>(emptyMap())
    override fun lastSent(accountId: String): Flow<Long?> = values.map { it[accountId] }.distinctUntilChanged()
    override suspend fun record(accountId: String, atMs: Long) {
        values.update { it + (accountId to maxOf(atMs, it[accountId] ?: 0)) }
    }
}
