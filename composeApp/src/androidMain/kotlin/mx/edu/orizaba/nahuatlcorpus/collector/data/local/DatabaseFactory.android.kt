package mx.edu.orizaba.nahuatlcorpus.collector.data.local

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

/** Builds the app database in the app's private storage. */
fun createCollectorDatabase(context: Context): CollectorDatabase {
    val app = context.applicationContext
    return Room.databaseBuilder<CollectorDatabase>(
        context = app,
        name = app.getDatabasePath(CollectorDatabase.FILE_NAME).absolutePath,
    )
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()
}
