package mx.edu.orizaba.nahuatlcorpus.collector.data.draft

import mx.edu.orizaba.nahuatlcorpus.collector.data.local.DraftDao
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.DraftEntity
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft

/** [DraftStore] backed by Room; each save is a single-row upsert, so it is atomic. */
class RoomDraftStore(private val dao: DraftDao) : DraftStore {
    override suspend fun load(accountId: String): RecordingDraft? =
        dao.find(accountId)?.let { DraftCodec.decode(it.snapshot, it.schemaVersion) }

    override suspend fun save(accountId: String, draft: RecordingDraft) {
        dao.upsert(
            DraftEntity(
                accountId = accountId,
                contributionId = draft.contributionId,
                schemaVersion = DraftCodec.SCHEMA_VERSION,
                snapshot = DraftCodec.encode(draft),
                updatedAt = draft.updatedAtEpochMs,
            ),
        )
    }

    override suspend fun delete(accountId: String) = dao.delete(accountId)
}
