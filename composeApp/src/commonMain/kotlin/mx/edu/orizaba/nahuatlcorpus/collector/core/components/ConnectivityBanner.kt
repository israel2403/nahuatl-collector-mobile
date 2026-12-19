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

/** Who reads the banner decides what it promises: only auto-send uploads by itself. */
internal enum class BannerAudience { AUTO_SEND, MANUAL_SEND, REVIEW }

/**
 * Shown under the top bar of both shells while the platform can't be reached. An icon and a sentence
 * carry the meaning (not colour alone), and TalkBack announces each change. It uses neutral colours:
 * the app's green means good news.
 */
@Composable
internal fun ConnectivityBanner(state: Connectivity, audience: BannerAudience, modifier: Modifier = Modifier) {
    val offline = state == Connectivity.OFFLINE
    val message = when {
        state == Connectivity.ONLINE -> return
        else -> stringResource(when (audience) {
            BannerAudience.AUTO_SEND -> if (offline) Res.string.connectivity_offline else Res.string.connectivity_server_unreachable
            BannerAudience.MANUAL_SEND ->
                if (offline) Res.string.connectivity_offline_manual else Res.string.connectivity_server_unreachable_manual
            BannerAudience.REVIEW ->
                if (offline) Res.string.connectivity_offline_review else Res.string.connectivity_server_unreachable_review
        })
    }
    Row(
        modifier.fillMaxWidth().background(TepetlColors.surfaceContainerHighest)
            .clearAndSetSemantics {
                contentDescription = message
                liveRegion = LiveRegionMode.Polite
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(Res.drawable.ms_cloud_off, tint = TepetlColors.onSurface)
        Text(message, color = TepetlColors.onSurface, style = MaterialTheme.typography.bodyMedium)
    }
}
