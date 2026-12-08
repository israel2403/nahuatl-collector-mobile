package mx.edu.orizaba.nahuatlcorpus.collector.data.local

import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.Upsert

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

@Database(entities = [DraftEntity::class], version = 1, exportSchema = true)
@ConstructedBy(CollectorDatabaseConstructor::class)
abstract class CollectorDatabase : RoomDatabase() {
    abstract fun draftDao(): DraftDao

    companion object {
        const val FILE_NAME: String = "collector.db"
    }
}

@Suppress("KotlinNoActualForExpect")
expect object CollectorDatabaseConstructor : RoomDatabaseConstructor<CollectorDatabase> {
    override fun initialize(): CollectorDatabase
}
