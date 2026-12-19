package mx.edu.orizaba.nahuatlcorpus.collector.data.storage

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest

/** Space on the phone: what is free, and what this account's unsent audio uses. */
interface StorageInfo {
    suspend fun status(accountId: String): StorageStatus
}

data class StorageStatus(val freeBytes: Long, val audioBytes: Long) {
    /** Below this a long offline trip can run out of room for new takes. */
    val low: Boolean get() = freeBytes < LOW_SPACE_BYTES

    companion object {
        const val LOW_SPACE_BYTES = 500L * 1024 * 1024
    }
}

/** Whole megabytes, rounded, and at least 1 for anything above zero. */
internal fun megabytes(bytes: Long): Long =
    if (bytes <= 0) 0 else ((bytes + 512 * 1024) / (1024 * 1024)).coerceAtLeast(1)

/**
 * Re-reads the storage status when [changes] emits (new or sent records) and once a minute, since other
 * apps also use space. Emits null when there is no [storage] or it can't be read.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun storageStatus(storage: StorageInfo?, accountId: String, changes: Flow<*>): Flow<StorageStatus?> {
    if (storage == null) return flowOf(null)
    val minutes = flow { while (true) { emit(Unit); delay(60_000) } }
    return combine(changes, minutes) { _, _ -> }.mapLatest {
        try {
            storage.status(accountId)
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            null
        }
    }
}
