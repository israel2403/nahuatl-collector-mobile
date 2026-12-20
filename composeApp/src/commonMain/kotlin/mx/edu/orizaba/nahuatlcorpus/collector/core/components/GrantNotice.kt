package mx.edu.orizaba.nahuatlcorpus.collector.core.components

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.LocalExport
import androidx.compose.runtime.Composable
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.GrantStatus
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun GrantNotice(status: GrantStatus) {
    if (status.deadlines.isNotEmpty()) {
        Text(stringResource(Res.string.grant_sending))
        for (deadline in status.deadlines) {
            val date = deadline.toLocalDateTime(TimeZone.currentSystemDefault()).date
            Text(stringResource(Res.string.grant_until, "${date.day}/${date.month.ordinal + 1}/${date.year}"))
        }
    }
    if (status.ended) {
        Problem(stringResource(Res.string.grant_ended))
        ExportHint()
    }
}

@Composable
internal fun ExportHint() {
    Text(stringResource(Res.string.export_hint))
    TextButton(onClick = LocalExport.current.open) { Text(stringResource(Res.string.export_title)) }
}
