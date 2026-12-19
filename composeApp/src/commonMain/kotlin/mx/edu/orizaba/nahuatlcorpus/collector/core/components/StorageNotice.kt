package mx.edu.orizaba.nahuatlcorpus.collector.core.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.storage.StorageStatus
import mx.edu.orizaba.nahuatlcorpus.collector.data.storage.megabytes
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The low-space warning, and with [showUsage] the space the unsent audio takes. Nothing when neither applies. */
@Composable
internal fun StorageNotice(status: StorageStatus?, showUsage: Boolean) {
    status ?: return
    val usage = showUsage && status.audioBytes > 0
    if (!status.low && !usage) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (status.low) Text(
            stringResource(Res.string.storage_low, megabytes(status.freeBytes)),
            Modifier.fillMaxWidth().background(TepetlColors.tertiaryFixed, MaterialTheme.shapes.small)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            color = TepetlColors.onSurface, style = MaterialTheme.typography.bodyMedium,
        )
        if (usage) Text(
            stringResource(Res.string.storage_unsent_audio, megabytes(status.audioBytes)),
            color = TepetlColors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
        )
    }
}
