package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.room3.Room
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import kotlinx.coroutines.test.runTest
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.CollectorDatabase
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SubmissionMigrationTest {
    @Test
    fun migrationDefaultsAnnouncedToFalseAndPreservesQueuedRows() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val path = context.getDatabasePath(CollectorDatabase.FILE_NAME)
        path.parentFile?.mkdirs()
        AndroidSQLiteDriver().open(path.absolutePath).use { old ->
            old.execSQL("CREATE TABLE drafts (accountId TEXT NOT NULL PRIMARY KEY, contributionId TEXT NOT NULL, schemaVersion INTEGER NOT NULL, snapshot TEXT NOT NULL, updatedAt INTEGER NOT NULL)")
            old.execSQL("CREATE TABLE submissions (contributionId TEXT NOT NULL PRIMARY KEY, accountId TEXT NOT NULL, nahuatlText TEXT NOT NULL, state TEXT NOT NULL, publicCode TEXT, problem TEXT, schemaVersion INTEGER NOT NULL, snapshot TEXT NOT NULL, createdAt INTEGER NOT NULL)")
            old.execSQL("CREATE TABLE catalog_cache (kind TEXT NOT NULL PRIMARY KEY, etag TEXT, body TEXT NOT NULL, fetchedAt INTEGER NOT NULL)")
            old.execSQL("INSERT INTO submissions VALUES ('old','owner','atl','QUEUED',NULL,NULL,1,'{}',0)")
            old.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
            old.execSQL("INSERT INTO room_master_table VALUES (42,'c6543e1f985d3d2a45cd2063d5693ccf')")
            old.execSQL("PRAGMA user_version = 2")
        }
        val database = Room.databaseBuilder<CollectorDatabase>(context, path.absolutePath)
            .setDriver(AndroidSQLiteDriver()).build()
        try {
            val dao = database.submissionDao()
            val old = assertNotNull(dao.find("old"))
            assertEquals("QUEUED", old.state)
            assertFalse(old.announced)
            dao.markAnnounced("old")
            val announced = assertNotNull(dao.find("old"))
            assertTrue(announced.announced)
            assertEquals("QUEUED", announced.state)
        } finally {
            database.close()
            context.deleteDatabase(CollectorDatabase.FILE_NAME)
        }
    }
}
