package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal interface AutoSendSettings {
    fun enabled(accountId: String): Boolean
    fun observe(accountId: String): Flow<Boolean>
    suspend fun set(accountId: String, enabled: Boolean)
}

internal class MemoryAutoSendSettings : AutoSendSettings {
    private val values = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    override fun enabled(accountId: String): Boolean = values.value[accountId] == true
    override fun observe(accountId: String): Flow<Boolean> =
        values.map { it[accountId] == true }.distinctUntilChanged()

    override suspend fun set(accountId: String, enabled: Boolean) {
        values.update { it + (accountId to enabled) }
    }
}
