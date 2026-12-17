package mx.edu.orizaba.nahuatlcorpus.collector.core.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.Res
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.ms_notifications
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.notifications_open
import org.jetbrains.compose.resources.stringResource

/** The bell with the unread badge: hidden at zero, "9+" above nine. */
@Composable
internal fun NotificationBell(unread: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    BadgedBox(
        modifier = modifier,
        badge = { if (unread > 0) Badge { Text(if (unread > 9) "9+" else unread.toString()) } },
    ) {
        IconButton(onClick = onClick) {
            SymbolIcon(Res.drawable.ms_notifications, stringResource(Res.string.notifications_open))
        }
    }
}

/** The thin top bar of both shells: just the bell, aligned to the end. */
@Composable
internal fun ShellTopBar(unread: Int, onNotifications: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NotificationBell(unread, onNotifications)
    }
}
