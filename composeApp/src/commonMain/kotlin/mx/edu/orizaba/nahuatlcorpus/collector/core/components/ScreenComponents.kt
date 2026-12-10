package mx.edu.orizaba.nahuatlcorpus.collector.core.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SymbolIcon(symbol: DrawableResource, description: String? = null, size: Int = 24, tint: Color = LocalContentColor.current) {
    Icon(painterResource(symbol), description, Modifier.size(size.dp), tint = tint)
}

@Composable
internal fun Page(
    title: String?,
    back: () -> Unit,
    white: Boolean = false,
    spacing: Dp = 24.dp,
    footer: (@Composable () -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    val margin = if (white) 28.dp else 20.dp
    Surface(color = if (white) TepetlColors.surfaceContainerLowest else MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            Box(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp)) {
                if (white) {
                    IconButton(onClick = back, modifier = Modifier.align(Alignment.CenterStart)) {
                        SymbolIcon(Res.drawable.ms_arrow_back, stringResource(Res.string.back))
                    }
                    Image(painterResource(Res.drawable.tepetl_logo), null, Modifier.size(48.dp).align(Alignment.Center))
                } else {
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = back) { SymbolIcon(Res.drawable.ms_arrow_back, stringResource(Res.string.back)) }
                        Image(painterResource(Res.drawable.tepetl_logo), null, Modifier.size(32.dp))
                        Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium)
                        }
                        Box(Modifier.size(32.dp).background(TepetlColors.primary, CircleShape), contentAlignment = Alignment.Center) {
                            SymbolIcon(Res.drawable.ms_person, size = 18, tint = TepetlColors.onPrimary)
                        }
                    }
                }
            }
            Column(
                Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth().align(Alignment.CenterHorizontally)
                    .verticalScroll(rememberScrollState()).padding(start = margin, end = margin, top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(spacing), content = body,
            )
            if (footer != null) Box(Modifier.widthIn(max = 560.dp).fillMaxWidth().align(Alignment.CenterHorizontally)
                .padding(horizontal = margin, vertical = 12.dp)) { footer() }
        }
    }
}

@Composable
internal fun Action(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    symbol: DrawableResource? = null,
    login: Boolean = false,
    leading: Boolean = true,
    height: Dp = 48.dp,
    color: Color = if (login) TepetlColors.primaryContainer else TepetlColors.primary,
    ink: Color = TepetlColors.onPrimary,
) {
    Button(
        onClick = onClick, enabled = enabled, colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = ink),
        shape = if (login) MaterialTheme.shapes.small else MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().heightIn(min = height),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp),
    ) {
        if (symbol != null && leading) {
            SymbolIcon(symbol, size = 20)
            Spacer(Modifier.width(8.dp))
        }
        Text(label, style = if (login) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelLarge,
            fontWeight = if (login) FontWeight.Medium else FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (symbol != null && !leading) {
            Spacer(Modifier.width(8.dp))
            SymbolIcon(symbol, size = 20)
        }
    }
}

@Composable
internal fun Panel(
    color: Color = TepetlColors.surfaceContainerLowest,
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    spacing: Dp = 16.dp,
    elevation: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = color, shadowElevation = elevation) {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

@Composable
internal fun Pill(
    text: String,
    color: Color = TepetlColors.secondaryContainer,
    ink: Color = TepetlColors.onSecondaryContainer,
    symbol: DrawableResource? = null,
    dot: Color? = null,
    small: Boolean = false,
) {
    Row(Modifier.background(color, CircleShape).padding(horizontal = 12.dp, vertical = if (small) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (symbol != null) SymbolIcon(symbol, size = 16, tint = ink)
        if (dot != null) Spacer(Modifier.size(8.dp).background(dot, CircleShape))
        Text(text, color = ink, style = if (small) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun ProgressTrack(progress: Float, modifier: Modifier = Modifier, height: Dp = 8.dp, track: Color = TepetlColors.surfaceContainer) {
    val fraction = progress.coerceIn(0f, 1f)
    Box(modifier.height(height).clip(CircleShape).background(track).semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
    }) {
        Spacer(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(TepetlColors.primary, CircleShape))
    }
}

@Composable
internal fun FormInput(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    icon: DrawableResource? = null,
    enabled: Boolean = true,
    multiline: Boolean = false,
    login: Boolean = false,
    fill: Color = TepetlColors.surfaceContainerLow,
    invalid: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    transformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = if (login) MaterialTheme.shapes.small else MaterialTheme.shapes.extraLarge
    val background = if (focused && !login && fill == TepetlColors.surfaceContainerLow) TepetlColors.surfaceContainer else fill
    val border = when {
        invalid -> TepetlColors.error
        login && focused -> TepetlColors.primaryContainer
        login -> TepetlColors.outlineVariant
        else -> null
    }
    val style = MaterialTheme.typography.bodyMedium
    BasicTextField(
        value = value, onValueChange = onChange, enabled = enabled, singleLine = !multiline,
        minLines = if (multiline) 3 else 1,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        textStyle = style.copy(color = TepetlColors.onSurface),
        cursorBrush = SolidColor(TepetlColors.primary), keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions, visualTransformation = transformation,
        decorationBox = { input ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).background(background, shape)
                    .then(if (border != null) Modifier.border(if (focused) 2.dp else 1.dp, border, shape) else Modifier)
                    .padding(start = 14.dp, end = if (trailing == null) 14.dp else 0.dp, top = if (multiline) 14.dp else 0.dp,
                        bottom = if (multiline) 14.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (icon != null) SymbolIcon(icon, size = 20, tint = TepetlColors.outline)
                Box(Modifier.weight(1f).padding(vertical = if (multiline) 0.dp else 8.dp)) {
                    if (value.isEmpty()) Text(hint, color = TepetlColors.outline, style = style)
                    input()
                }
                if (trailing != null) trailing()
            }
        },
    )
}

@Composable
internal fun Problem(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun Title(text: String, caption: String? = null, centered: Boolean = false) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start) {
        val alignment = if (centered) TextAlign.Center else TextAlign.Start
        Text(text, style = MaterialTheme.typography.headlineMedium, textAlign = alignment)
        if (caption != null) Text(caption, style = if (centered) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
            color = TepetlColors.onSurfaceVariant, textAlign = alignment)
    }
}

private val readyWave = listOf(4, 8, 4, 10, 4, 6, 4, 10, 4, 12, 6, 4, 10, 6, 12, 6,
    4, 8, 4, 10, 4, 6, 4, 8, 6, 4, 10, 8, 4).map { it / 64f }
private val playbackWave = listOf(.34f, .54f, .78f, .44f, .68f, .39f, .66f, .86f, .48f,
    .33f, .62f, .74f, .53f, .56f, .35f, .46f, .28f, .41f)
private val liveWaveColors = listOf(TepetlColors.primaryFixedDim, TepetlColors.secondary, TepetlColors.primary,
    TepetlColors.primaryContainer)

@Composable
internal fun Wave(
    levels: List<Float>,
    modifier: Modifier = Modifier,
    height: Dp = 64.dp,
    live: Boolean = false,
    playbackProgress: Float? = null,
) {
    val samples = when {
        levels.isNotEmpty() -> levels.takeLast(18)
        live -> List(18) { .08f }
        playbackProgress != null -> playbackWave
        else -> readyWave
    }
    Canvas(modifier.fillMaxWidth().height(height)) {
        val step = size.width / (samples.size + 1)
        samples.forEachIndexed { index, level ->
            val tint = when {
                live -> liveWaveColors[index % liveWaveColors.size]
                playbackProgress == null -> TepetlColors.secondary.copy(alpha = .35f + level * 1.3f)
                index.toFloat() / samples.size < playbackProgress -> TepetlColors.primary
                else -> TepetlColors.secondaryFixedDim
            }
            val tip = level.coerceIn(.05f, 1f) * size.height * .42f
            val x = step * (index + 1)
            drawLine(tint, Offset(x, size.height / 2 - tip), Offset(x, size.height / 2 + tip),
                strokeWidth = minOf(step * .55f, 6.dp.toPx()), cap = StrokeCap.Round)
        }
    }
}
