package mx.edu.orizaba.nahuatlcorpus.collector.data.local

import androidx.room3.AutoMigration
import androidx.room3.ColumnInfo
import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/** One draft per account; the draft itself is a versioned JSON snapshot (see DraftCodec). */
@Entity(tableName = "drafts")
data class DraftEntity(
    @PrimaryKey val accountId: String,
    val contributionId: String,
    val schemaVersion: Int,
    val snapshot: String,
    val updatedAt: Long,
)

@Dao
interface DraftDao {
    @Query("SELECT * FROM drafts WHERE accountId = :accountId")
    suspend fun find(accountId: String): DraftEntity?

    @Upsert
    suspend fun upsert(entity: DraftEntity)

    @Query("DELETE FROM drafts WHERE accountId = :accountId")
    suspend fun delete(accountId: String)
}

/** A saved contribution waiting for, or done with, upload. The draft is a DraftCodec snapshot. */
@Entity(tableName = "submissions")
data class SubmissionEntity(
    @PrimaryKey val contributionId: String,
    val accountId: String,
    val nahuatlText: String,
    val state: String,
    val publicCode: String?,
    /** Error code name when the server refused the contribution for good. */
    val problem: String?,
    val schemaVersion: Int,
    val snapshot: String,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "0") val announced: Boolean = false,
)

@Dao
interface SubmissionDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: SubmissionEntity): Long

    @Query("SELECT * FROM submissions WHERE contributionId = :contributionId")
    suspend fun find(contributionId: String): SubmissionEntity?

    @Query("SELECT * FROM submissions WHERE accountId = :accountId ORDER BY createdAt")
    fun observe(accountId: String): Flow<List<SubmissionEntity>>

    @Query("SELECT COUNT(*) FROM submissions WHERE state != 'SUBMITTED'")
    fun exportCount(): Flow<Int>

    @Query("SELECT * FROM submissions WHERE state != 'SUBMITTED' ORDER BY createdAt, contributionId")
    suspend fun exportRows(): List<SubmissionEntity>

    /** The owner of every outstanding row except permanently expired uploads, one entry per row, for any account on this phone. */
    @Query("SELECT accountId FROM submissions WHERE state != 'SUBMITTED' AND problem IS NOT 'UPLOAD_PERIOD_ENDED'")
    fun unsentOwners(): Flow<List<String>>

    @Query("SELECT contributionId FROM submissions WHERE accountId = :accountId AND state IN ('QUEUED', 'UPLOADING')")
    suspend fun pending(accountId: String): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM submissions WHERE problem = 'UPLOAD_PERIOD_ENDED')")
    fun hasEndedUploads(): Flow<Boolean>

    @Query("UPDATE submissions SET state = 'NEEDS_ATTENTION', problem = 'UPLOAD_PERIOD_ENDED' " +
        "WHERE accountId = :accountId AND state IN ('QUEUED', 'UPLOADING')")
    suspend fun endUploads(accountId: String)

    @Query("UPDATE submissions SET state = :state, publicCode = :publicCode, problem = :problem WHERE contributionId = :contributionId")
    suspend fun update(contributionId: String, state: String, publicCode: String?, problem: String?)

    @androidx.room3.Update
    suspend fun replace(entity: SubmissionEntity)

    @Query("UPDATE submissions SET announced = 1 WHERE contributionId = :contributionId")
    suspend fun markAnnounced(contributionId: String)
}

/** Last catalog response, for offline use and conditional requests. */
@Entity(tableName = "catalog_cache")
data class CatalogCacheEntity(
    @PrimaryKey val kind: String,
    val etag: String?,
    val body: String,
    val fetchedAt: Long,
)

@Dao
interface CatalogCacheDao {
    @Query("SELECT * FROM catalog_cache WHERE kind = :kind")
    suspend fun find(kind: String): CatalogCacheEntity?

    @Upsert
    suspend fun upsert(entity: CatalogCacheEntity)
}

@Database(
    entities = [DraftEntity::class, SubmissionEntity::class, CatalogCacheEntity::class],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
@ConstructedBy(CollectorDatabaseConstructor::class)
abstract class CollectorDatabase : RoomDatabase() {
    abstract fun draftDao(): DraftDao

    abstract fun submissionDao(): SubmissionDao

    abstract fun catalogCacheDao(): CatalogCacheDao

    companion object {
        const val FILE_NAME: String = "collector.db"
    }
}

@Suppress("KotlinNoActualForExpect")
expect object CollectorDatabaseConstructor : RoomDatabaseConstructor<CollectorDatabase> {
    override fun initialize(): CollectorDatabase
}
