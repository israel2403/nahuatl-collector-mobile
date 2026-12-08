package mx.edu.orizaba.nahuatlcorpus.collector.core.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.Res
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.tepetl_logo
import org.jetbrains.compose.resources.painterResource

/** Temporary screen for the user to approve the theme (phase 0). Removed when real screens exist. */
@Composable
internal fun ThemePreviewScreen() {
    val c = MaterialTheme.colorScheme
    val x = LocalTepetlExtraColors.current
    Column(
        Modifier.fillMaxSize().background(c.background).verticalScroll(rememberScrollState())
            .padding(horizontal = TepetlSpacing.margin, vertical = TepetlSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(TepetlSpacing.md),
    ) {
        Image(painterResource(Res.drawable.tepetl_logo), contentDescription = "Tepetl", modifier = Modifier.size(96.dp).align(Alignment.CenterHorizontally))
        Text("Iniciar sesión", style = MaterialTheme.typography.headlineLarge, color = c.onSurface, modifier = Modifier.align(Alignment.CenterHorizontally))
        Text("Corpus Lingüístico Náhuatl–Español", style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
        Text("PASO 1 DE 3 · Tipo de registro", style = MaterialTheme.typography.labelSmall, color = c.primary)
        Text("¿Qué deseas grabar?", style = MaterialTheme.typography.headlineMedium, color = c.onSurface)
        Button(onClick = {}, modifier = Modifier.fillMaxWidth().height(56.dp), shape = MaterialTheme.shapes.large) {
            Text("Registrar audio", style = MaterialTheme.typography.labelLarge)
        }
        Button(onClick = {}, modifier = Modifier.fillMaxWidth().height(56.dp), shape = MaterialTheme.shapes.large,
            colors = ButtonDefaults.buttonColors(containerColor = c.secondaryContainer, contentColor = c.onSecondaryContainer)) {
            Text("Ir a mis registros", style = MaterialTheme.typography.labelLarge)
        }
        Button(onClick = {}, modifier = Modifier.fillMaxWidth().height(56.dp), shape = MaterialTheme.shapes.large,
            colors = ButtonDefaults.buttonColors(containerColor = c.errorContainer, contentColor = c.error)) {
            Text("Eliminar y volver a grabar", style = MaterialTheme.typography.labelLarge)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(TepetlSpacing.sm)) {
            Chip("Pendiente", x.pendingContainer, x.onPendingContainer)
            Chip("Grabación finalizada", x.successContainer, x.onSuccessContainer)
            Chip("Grabando audio…", c.errorContainer, x.recording)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(18, 34, 24, 48, 30, 56, 22, 40, 28, 50, 20, 36).forEachIndexed { i, h ->
                Box(Modifier.size(width = 6.dp, height = h.dp).clip(CircleShape).background(if (i % 3 == 2) x.waveformInactive else x.waveformActive))
            }
        }
        Text("00:10 / 00:30", style = MaterialTheme.typography.headlineSmall, color = c.onSurface)
        Box(Modifier.size(88.dp).clip(CircleShape).background(c.primary).align(Alignment.CenterHorizontally))
        Text("Busca un lugar tranquilo para que tu voz se escuche con claridad.", style = MaterialTheme.typography.bodyMedium,
            color = c.onSurfaceVariant, modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(c.surfaceContainerLow).padding(TepetlSpacing.md))
    }
}

@Composable
private fun Chip(text: String, container: Color, content: Color) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = content,
        modifier = Modifier.clip(CircleShape).background(container).padding(horizontal = 12.dp, vertical = 6.dp))
}
