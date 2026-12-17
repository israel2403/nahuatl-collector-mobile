package mx.edu.orizaba.nahuatlcorpus.collector.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import io.ktor.http.HttpMethod
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import mx.edu.orizaba.nahuatlcorpus.collector.shared.R

internal class AndroidPush(private val app: Context) : PushRegistrar {
    private val preferences = app.getSharedPreferences("push_preferences", Context.MODE_PRIVATE)
    val enabled = initializeFirebase(app)
    val tokens = MutableStateFlow<String?>(null)
    private val permissions = Channel<Unit>(Channel.CONFLATED)
    val permissionRequests = permissions.receiveAsFlow()
    val inboxRequests = Channel<String>(Channel.CONFLATED)

    init {
        if (enabled) {
            val messaging = FirebaseMessaging.getInstance()
            messaging.isAutoInitEnabled = true
            messaging.token.addOnSuccessListener { if (tokens.value == null) tokens.value = it }
        }
    }

    override fun requestPermission() {
        if (enabled && Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) permissions.trySend(Unit)
    }

    fun askOnFirstLogin() {
        if (!preferences.getBoolean("asked", false)) requestPermission()
    }

    fun permissionRequested() {
        preferences.edit().putBoolean("asked", true).apply()
    }

    fun logoutRequest() = tokens.value?.let { deviceRequest(HttpMethod.Delete, it) }
}

fun initializeFirebase(app: Context): Boolean {
    val info = app.packageManager.getApplicationInfo(app.packageName, PackageManager.GET_META_DATA).metaData
    val id = info?.getString("collector.fcm.app")?.takeUnless { it == "disabled" } ?: return false
    val sender = info.getString("collector.fcm.sender")?.removePrefix("id:") ?: return false
    val project = info.getString("collector.fcm.project") ?: return false
    val key = info.getString("collector.fcm.key") ?: return false
    if (FirebaseApp.getApps(app).isEmpty()) {
        FirebaseApp.initializeApp(app, FirebaseOptions.Builder().setApplicationId(id)
            .setGcmSenderId(sender).setProjectId(project).setApiKey(key).build())
    }
    return true
}


private const val CHANNEL = "reminders"
private const val ACCOUNT = "push_account"

class CollectorMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        CollectorServices.get(this).push.tokens.value = token
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val account = message.data["userId"] ?: return
        val link = message.data["deepLink"] ?: return
        val uri = inboxUri(link) ?: return
        val title = message.data["title"] ?: return
        val body = message.data["body"] ?: return
        val services = CollectorServices.get(this)
        if (!services.push.enabled || account != services.auth.accountId) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return
        launch.setData(uri).putExtra(ACCOUNT, account)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(this, 0, launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notifications = getSystemService(NotificationManager::class.java) ?: return
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.push_channel_reminders), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_push_bell).setContentTitle(title).setContentText(body)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(tap).setAutoCancel(true).build()
        notifications.notify(link, 0, notification)
    }
}

private fun inboxUri(value: String): Uri? {
    val prefix = "tepetl://notifications/"
    if (!value.startsWith(prefix)) return null
    val id = value.removePrefix(prefix)
    if (runCatching { UUID.fromString(id).toString() }.getOrNull() != id) return null
    return Uri.parse(value)
}

fun receivePushTap(context: Context, intent: Intent) {
    intent.dataString?.let(::inboxUri) ?: return
    val account = intent.getStringExtra(ACCOUNT) ?: return
    val services = CollectorServices.get(context)
    if (account != services.auth.accountId) return
    services.push.inboxRequests.trySend(account)
    intent.data = null
    intent.removeExtra(ACCOUNT)
}
