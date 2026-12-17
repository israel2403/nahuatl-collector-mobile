package mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data

import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

/** In-memory inbox for the demo build: a correction request and two read announcements. */
internal class DemoNotificationRepository : NotificationRepository {
    private var items = listOf(
        NotificationItem("demo-1", "Corrección solicitada",
            "El especialista pidió revisar la toma 2 de «Kuali tonali».", "tepetl://registros/demo-contribution",
            "2026-12-08T15:00:00Z", read = false),
        NotificationItem("demo-2", "Registro validado",
            "«Ātl» ya forma parte del corpus. ¡Gracias!", "tepetl://registros/demo-contribution",
            "2026-12-07T18:30:00Z", read = true),
        NotificationItem("demo-3", "Bienvenido al corpus",
            "Graba tus primeras palabras cuando tengas un lugar tranquilo.", "tepetl://inicio",
            "2026-12-06T09:00:00Z", read = true),
    )
    private var remindersEnabled = true

    override suspend fun page(page: Int, size: Int): NotificationRead<NotificationPage> {
        val total = items.size
        val totalPages = if (total == 0) 0 else (total - 1) / size + 1
        val from = ((page - 1) * size).coerceIn(0, total)
        val to = (from + size).coerceAtMost(total)
        return NotificationRead.Loaded(NotificationPage(
            items.subList(from, to), items.count { !it.read }, page, size, total, totalPages,
        ))
    }

    override suspend fun markRead(id: String): Outcome<NotificationItem, ApiFailure> {
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) return Outcome.Failure(ApiFailure.NotFound)
        val updated = items[index].copy(read = true)
        items = items.toMutableList().also { it[index] = updated }
        return Outcome.Success(updated)
    }

    override suspend fun markAllRead(): Outcome<Int, ApiFailure> {
        val updated = items.count { !it.read }
        items = items.map { it.copy(read = true) }
        return Outcome.Success(updated)
    }

    override suspend fun reminders(): NotificationRead<Boolean> = NotificationRead.Loaded(remindersEnabled)

    override suspend fun setReminders(enabled: Boolean): Outcome<Boolean, ApiFailure> {
        remindersEnabled = enabled
        return Outcome.Success(enabled)
    }
}
