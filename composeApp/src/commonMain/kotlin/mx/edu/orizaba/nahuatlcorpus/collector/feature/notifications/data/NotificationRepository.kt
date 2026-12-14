package mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data

import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

/** One inbox item, as served by notification-service (newest first). */
internal data class NotificationItem(
    val id: String,
    val title: String,
    val body: String,
    val deepLink: String?,
    val createdAt: String,
    val read: Boolean,
)

/** A page of the inbox together with the account-wide unread count. */
internal data class NotificationPage(
    val items: List<NotificationItem>,
    val unread: Int,
    val number: Int,
    val size: Int,
    val total: Int,
    val totalPages: Int,
)

/**
 * Reads of the inbox either produce data or say the service is not there. The notification endpoints
 * are not deployed yet, so 404, 5xx, transport failures and unreadable bodies all mean "unavailable":
 * the app keeps working with no badge and a calm empty inbox, never an error dialog.
 */
internal sealed interface NotificationRead<out T> {
    data class Loaded<T>(val value: T) : NotificationRead<T>
    data object Unavailable : NotificationRead<Nothing>
}

internal interface NotificationRepository {
    suspend fun page(page: Int, size: Int): NotificationRead<NotificationPage>
    suspend fun markRead(id: String): Outcome<NotificationItem, ApiFailure>
    /** Marks every visible item read; returns how many changed. */
    suspend fun markAllRead(): Outcome<Int, ApiFailure>
    suspend fun reminders(): NotificationRead<Boolean>
    suspend fun setReminders(enabled: Boolean): Outcome<Boolean, ApiFailure>
}
