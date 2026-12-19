package mx.edu.orizaba.nahuatlcorpus.collector.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readAvailable
import java.io.File
import kotlinx.io.Source
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import mx.edu.orizaba.nahuatlcorpus.collector.feature.update.UpdateHistory
import mx.edu.orizaba.nahuatlcorpus.collector.feature.update.UpdatePlatform

internal class AndroidUpdate(
    private val app: Context,
    override val apiBaseUrl: String,
    private val client: () -> HttpClient,
) : UpdatePlatform {
    @Suppress("DEPRECATION")
    private val info = app.packageManager.getPackageInfo(app.packageName, 0)
    @Suppress("DEPRECATION")
    override val versionCode = info.versionCode
    val versionName = info.versionName

    private val preferences = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val key = "history-$versionCode"
    override var history = runCatching {
        Json.decodeFromString<UpdateHistory>(preferences.getString(key, null).orEmpty())
    }.getOrDefault(UpdateHistory())
        set(value) {
            field = value
            preferences.edit().putString(key, Json.encodeToString(value)).apply()
        }

    private val apk = File(app.cacheDir, "updates/tepetl.apk")
    private val downloads by lazy { client().config { followRedirects = false } }

    override suspend fun download(url: String, chunk: (Int) -> Unit) = withContext(Dispatchers.IO) {
        apk.parentFile?.mkdirs()
        downloads.prepareGet(url).execute { response ->
            check(response.status.value == 200)
            val channel = response.bodyAsChannel()
            apk.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = channel.readAvailable(buffer)
                    if (read < 0) break
                    chunk(read)
                    output.write(buffer, 0, read)
                }
            }
        }
    }

    override suspend fun verify(matches: (Long, Source) -> Boolean) = withContext(Dispatchers.IO) {
        SystemFileSystem.source(Path(apk.absolutePath)).buffered().use { matches(apk.length(), it) }
    }

    override fun delete() { apk.delete() }

    override fun canInstall() = app.packageManager.canRequestPackageInstalls()

    override fun settings() {
        app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun install() {
        check(apk.isFile)
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", apk)
        app.startActivity(Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
