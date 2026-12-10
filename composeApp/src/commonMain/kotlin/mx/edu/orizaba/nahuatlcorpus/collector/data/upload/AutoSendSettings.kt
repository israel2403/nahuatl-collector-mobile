package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal interface AutoSendSettings {
    fun enabled(accountId: String): Boolean
    suspend fun set(accountId: String, enabled: Boolean)
}

internal class MemoryAutoSendSettings : AutoSendSettings {
    private val values = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    override fun enabled(accountId: String): Boolean = values.value[accountId] == true
    override suspend fun set(accountId: String, enabled: Boolean) {
        values.update { it + (accountId to enabled) }
    }
}
