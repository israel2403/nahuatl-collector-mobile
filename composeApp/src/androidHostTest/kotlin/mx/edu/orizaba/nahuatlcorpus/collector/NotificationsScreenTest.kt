package mx.edu.orizaba.nahuatlcorpus.collector

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.NotificationBell
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlTheme
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationItem
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.NotificationsIntent
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.NotificationsScreen
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.NotificationsState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.ProfileIntent
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.ProfileScreen
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.ProfileState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX")
class NotificationsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun item(id: String, read: Boolean) =
        NotificationItem(id, "Título $id", "Cuerpo $id", null, "2026-12-08T12:00:00Z", read)

    @Test
    fun badgeIsHiddenAtZeroShowsTheCountAndCapsAtNinePlus() {
        val unread = mutableStateOf(0)
        compose.setContent { TepetlTheme { NotificationBell(unread.value, onClick = {}) } }
        compose.onNodeWithContentDescription("Abrir notificaciones").assertExists()
        compose.onNodeWithText("0").assertDoesNotExist()
        compose.runOnIdle { unread.value = 3 }
        compose.onNodeWithText("3").assertExists()
        compose.runOnIdle { unread.value = 12 }
        compose.onNodeWithText("9+").assertExists()
        compose.onNodeWithText("12").assertDoesNotExist()
    }

    @Test
    fun inboxListsItemsMarksUnreadAndDispatchesIntents() {
        val first = item("n1", read = false)
        val second = item("n2", read = true)
        val state = NotificationsState(
            available = true, loaded = true, items = listOf(first, second), unread = 1, totalPages = 1,
        )
        var intent: NotificationsIntent? = null
        compose.setContent {
            TepetlTheme { NotificationsScreen(state, rememberLazyListState(), onBack = {}) { intent = it } }
        }
        compose.onNodeWithText("Notificaciones").assertExists()
        compose.onNodeWithText("Título n1").assertExists()
        compose.onNodeWithText("Título n2").assertExists()
        compose.onNodeWithText("Nueva").assertExists()
        compose.onNodeWithText("Título n1").performClick()
        compose.runOnIdle { assertEquals(NotificationsIntent.Open(first), intent) }
        compose.onNodeWithText("Marcar todo como leído").performClick()
        compose.runOnIdle { assertEquals(NotificationsIntent.MarkAllRead, intent) }
    }

    @Test
    fun emptyAndUnavailableInboxesStayCalm() {
        val state = mutableStateOf(NotificationsState(available = false, loaded = true))
        compose.setContent {
            TepetlTheme { NotificationsScreen(state.value, rememberLazyListState(), onBack = {}) {} }
        }
        compose.onNodeWithText("Las notificaciones no están disponibles por ahora.").assertExists()
        compose.onNodeWithText("No tienes notificaciones.").assertDoesNotExist()
        compose.onNodeWithText("Marcar todo como leído").assertDoesNotExist()

        compose.runOnIdle { state.value = NotificationsState(available = true, loaded = true) }
        compose.onNodeWithText("No tienes notificaciones.").assertExists()
        compose.onNodeWithText("Las notificaciones no están disponibles por ahora.").assertDoesNotExist()
    }

    @Test
    fun pagerFollowsTheRecordsListPattern() {
        val paged = NotificationsState(
            available = true, loaded = true, items = listOf(item("n1", true)),
            page = 1, totalPages = 3, total = 25,
        )
        val state = mutableStateOf(paged)
        compose.setContent {
            TepetlTheme { NotificationsScreen(state.value, rememberLazyListState(), onBack = {}) {} }
        }
        compose.onNodeWithText("Página 1 de 3").assertExists()
        compose.onNodeWithText("Anterior").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Siguiente").performScrollTo().assertIsEnabled()

        compose.runOnIdle { state.value = paged.copy(totalPages = 1) }
        compose.onNodeWithText("Anterior").assertDoesNotExist()
    }

    @Test
    fun profileShowsTheRemindersSwitchWithItsHintAndError() {
        val state = mutableStateOf(ProfileState("Ana", "ana@example.invalid", "0.1.0", reminders = true))
        var intent: ProfileIntent? = null
        compose.setContent {
            TepetlTheme { ProfileScreen(state.value, rememberLazyListState()) { intent = it } }
        }
        compose.onNodeWithText("Recordatorios").performScrollTo().assertExists()
        compose.onNodeWithText("Las solicitudes de corrección siempre llegan.").assertExists()
        compose.onNodeWithContentDescription("Recordatorios").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(ProfileIntent.SetReminders(false), intent) }

        compose.runOnIdle { state.value = state.value.copy(remindersFailed = true) }
        compose.onNodeWithText("No se pudo guardar la preferencia. Intenta de nuevo.").performScrollTo().assertExists()

        compose.runOnIdle { state.value = state.value.copy(reminders = null, remindersFailed = false) }
        compose.onNodeWithText("Recordatorios").assertDoesNotExist()
    }
}
