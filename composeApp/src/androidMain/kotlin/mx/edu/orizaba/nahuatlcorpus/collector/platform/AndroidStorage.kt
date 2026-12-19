package mx.edu.orizaba.nahuatlcorpus.collector.platform

import android.content.Context
import android.os.StatFs
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mx.edu.orizaba.nahuatlcorpus.collector.data.storage.StorageInfo
import mx.edu.orizaba.nahuatlcorpus.collector.data.storage.StorageStatus

/** Free space on the app's volume, and the size of the account's drafts and queued recordings (see [AndroidFiles]). */
internal class AndroidStorage(context: Context) : StorageInfo {
    private val root = context.filesDir

    override suspend fun status(accountId: String) = withContext(Dispatchers.IO) {
        val audio = listOf("drafts", "recordings").sumOf { size(File(root, "$it/$accountId")) }
        StorageStatus(StatFs(root.path).availableBytes, audio)
    }

    private fun size(directory: File): Long =
        if (!directory.exists()) 0 else directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
