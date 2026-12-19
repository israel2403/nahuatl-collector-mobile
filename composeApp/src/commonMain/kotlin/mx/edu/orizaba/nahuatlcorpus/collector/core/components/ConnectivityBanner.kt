package mx.edu.orizaba.nahuatlcorpus.collector.core.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity.Connectivity
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Shown under the top bar of both shells while the platform can't be reached. An icon and a sentence
 * carry the meaning (not colour alone), and TalkBack announces each change.
 */
@Composable
internal fun ConnectivityBanner(state: Connectivity, modifier: Modifier = Modifier) {
    val message = when (state) {
        Connectivity.ONLINE -> return
        Connectivity.OFFLINE -> stringResource(Res.string.connectivity_offline)
        Connectivity.SERVER_UNREACHABLE -> stringResource(Res.string.connectivity_server_unreachable)
    }
    Row(
        modifier.fillMaxWidth().background(TepetlColors.secondaryContainer)
            .clearAndSetSemantics {
                contentDescription = message
                liveRegion = LiveRegionMode.Polite
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(Res.drawable.ms_cloud_off, tint = TepetlColors.onSecondaryContainer)
        Text(message, color = TepetlColors.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium)
    }
}
