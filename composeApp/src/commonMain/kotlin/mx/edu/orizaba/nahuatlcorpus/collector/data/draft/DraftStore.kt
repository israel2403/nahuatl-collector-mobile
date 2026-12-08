package mx.edu.orizaba.nahuatlcorpus.collector.data.draft

import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft

/** Durable storage of the one in-progress draft per account. Implementations must write atomically. */
interface DraftStore {
    suspend fun load(accountId: String): RecordingDraft?

    suspend fun save(accountId: String, draft: RecordingDraft)

    suspend fun delete(accountId: String)
}

/** Draft audio files on the device. */
interface DraftFiles {
    /** Deletes [paths]; missing files are ignored. */
    suspend fun delete(paths: Set<String>)

    /** Deletes every file under the account's draft folder that is not in [keep] (crash leftovers). */
    suspend fun deleteAllExcept(accountId: String, keep: Set<String>)
}
