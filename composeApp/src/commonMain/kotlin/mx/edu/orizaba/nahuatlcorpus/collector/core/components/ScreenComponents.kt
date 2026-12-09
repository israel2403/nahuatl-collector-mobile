package mx.edu.orizaba.nahuatlcorpus.collector.core.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal enum class Symbol(val path: String) {
    BACK("M20 12v1H7.83l5.59 5.59L12 20l-8-8 8-8 1.42 1.41L7.83 11H20Z"),
    NEXT("M4 11h12.17l-5.59-5.59L12 4l8 8-8 8-1.42-1.41L16.17 13H4Z"),
    CHECK("M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41Z"),
    MAIL("M20 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2Zm0 2-8 5-8-5h16ZM4 18V8l8 5 8-5v10H4Z"),
    LOCK("M18 8h-1V6a5 5 0 0 0-10 0v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2ZM9 6a3 3 0 0 1 6 0v2H9V6Zm9 14H6V10h12v10Zm-6-3a2 2 0 1 0 0-4 2 2 0 0 0 0 4Z"),
    EYE("M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5c-1.73-4.39-6-7.5-11-7.5Zm0 13c-3.79 0-7.17-2.13-8.82-5.5 1.65-3.37 5.03-5.5 8.82-5.5s7.17 2.13 8.82 5.5c-1.65 3.37-5.03 5.5-8.82 5.5ZM12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6Z"),
    MIC("M12 14a3 3 0 0 0 3-3V5a3 3 0 1 0-6 0v6a3 3 0 0 0 3 3Zm-1-9a1 1 0 0 1 2 0v6a1 1 0 0 1-2 0V5Zm6 6h2a7 7 0 0 1-6 6.92V22h-2v-4.08A7 7 0 0 1 5 11h2a5 5 0 0 0 10 0Z"),
    STOP("M6 6h12v12H6Z"),
    PLAY("M8 5v14l11-7Z"),
    WAVE("M3 10h2v4H3Zm4-3h2v10H7Zm4-4h2v18h-2Zm4 4h2v10h-2Zm4 3h2v4h-2Z"),
    PHRASE("M3 3h18v14H8l-5 5V3Zm2 2v12.2L7.2 15H19V5H5Zm2 2v2h10V7H7Zm0 4v2h7v-2H7Z"),
    INFO("M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20Zm0 2a8 8 0 1 1 0 16 8 8 0 0 1 0-16Zm-1 4h2v2h-2zm0 4h2v5h-2z"),
    DELETE("M7 21c-1.1 0-2-.9-2-2V6H3V4h5V3h8v1h5v2h-2v13c0 1.1-.9 2-2 2H7Zm0-2h10V6H7v13Zm2-2h2V8H9v9Zm4 0h2V8h-2v9Z"),
    DOWN("m7 10 5 5 5-5Z"),
}

@Composable
internal fun SymbolIcon(symbol: Symbol, description: String? = null, size: Int = 24, tint: Color = LocalContentColor.current) {
    val path = remember(symbol) { PathParser().parsePathString(symbol.path).toPath() }
    val semantics = if (description == null) Modifier else Modifier.semantics { contentDescription = description }
    Canvas(Modifier.size(size.dp).then(semantics)) {
        scale(this.size.width / 24f, this.size.height / 24f, Offset.Zero) { drawPath(path, tint) }
    }
}

@Composable
internal fun Page(title: String, back: (() -> Unit)?, white: Boolean = false, body: @Composable ColumnScope.() -> Unit) {
    Surface(color = if (white) TepetlColors.surfaceContainerLowest else MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (back != null) IconButton(onClick = back) {
                    SymbolIcon(Symbol.BACK, stringResource(Res.string.back))
                }
                Image(painterResource(Res.drawable.tepetl_logo), null, Modifier.size(32.dp))
                if (title.isNotEmpty()) Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Column(
                Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth().align(Alignment.CenterHorizontally)
                    .verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                content = body,
            )
        }
    }
}

@Composable
internal fun Action(label: String, onClick: () -> Unit, enabled: Boolean = true, symbol: Symbol? = null, login: Boolean = false) {
    Button(
        onClick = onClick, enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = if (login) TepetlColors.primaryContainer else TepetlColors.primary, contentColor = TepetlColors.onPrimary),
        shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Text(label, fontWeight = FontWeight.Bold)
        if (symbol != null) {
            Spacer(Modifier.width(8.dp))
            SymbolIcon(symbol)
        }
    }
}

@Composable
internal fun Panel(
    color: Color = TepetlColors.surfaceContainerLowest,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = color) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun Pill(text: String, color: Color = TepetlColors.secondaryContainer, ink: Color = TepetlColors.onSecondaryFixed) {
    Text(text, Modifier.background(color, MaterialTheme.shapes.extraLarge).padding(horizontal = 12.dp, vertical = 6.dp),
        color = ink, style = MaterialTheme.typography.labelLarge)
}

@Composable
internal fun Problem(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun Title(text: String, caption: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (caption != null) Text(caption, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun Wave(levels: List<Float>, active: Boolean, modifier: Modifier = Modifier) {
    val tint = if (active) TepetlColors.surfaceTint else TepetlColors.outline
    Canvas(modifier.fillMaxWidth().height(56.dp)) {
        val step = size.width / 24
        repeat(23) { index ->
            val level = levels.getOrNull(index - (23 - levels.size)) ?: 0.08f
            val tip = (level.coerceIn(0.08f, 1f) * size.height * .46f)
            val x = step * (index + 1)
            drawLine(tint, Offset(x, size.height / 2 - tip), Offset(x, size.height / 2 + tip),
                strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}
