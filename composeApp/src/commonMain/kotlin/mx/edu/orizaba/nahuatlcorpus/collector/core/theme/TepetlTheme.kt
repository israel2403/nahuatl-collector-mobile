package mx.edu.orizaba.nahuatlcorpus.collector.core.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.Res
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.plus_jakarta_sans_bold
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.plus_jakarta_sans_medium
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.plus_jakarta_sans_regular
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.plus_jakarta_sans_semibold
import org.jetbrains.compose.resources.Font

/** Material 3 color scheme mapped from the Tepetl tokens (same names as DESIGN.md). */
internal val TepetlColorScheme: ColorScheme =
    lightColorScheme(
        primary = TepetlColors.primary,
        onPrimary = TepetlColors.onPrimary,
        primaryContainer = TepetlColors.primaryContainer,
        onPrimaryContainer = TepetlColors.onPrimaryContainer,
        inversePrimary = TepetlColors.inversePrimary,
        secondary = TepetlColors.secondary,
        onSecondary = TepetlColors.onSecondary,
        secondaryContainer = TepetlColors.secondaryContainer,
        onSecondaryContainer = TepetlColors.onSecondaryContainer,
        tertiary = TepetlColors.tertiary,
        onTertiary = TepetlColors.onTertiary,
        tertiaryContainer = TepetlColors.tertiaryContainer,
        onTertiaryContainer = TepetlColors.onTertiaryContainer,
        background = TepetlColors.background,
        onBackground = TepetlColors.onBackground,
        surface = TepetlColors.surface,
        onSurface = TepetlColors.onSurface,
        surfaceVariant = TepetlColors.surfaceVariant,
        onSurfaceVariant = TepetlColors.onSurfaceVariant,
        surfaceTint = TepetlColors.surfaceTint,
        inverseSurface = TepetlColors.inverseSurface,
        inverseOnSurface = TepetlColors.inverseOnSurface,
        error = TepetlColors.error,
        onError = TepetlColors.onError,
        errorContainer = TepetlColors.errorContainer,
        onErrorContainer = TepetlColors.onErrorContainer,
        outline = TepetlColors.outline,
        outlineVariant = TepetlColors.outlineVariant,
        surfaceBright = TepetlColors.surfaceBright,
        surfaceDim = TepetlColors.surfaceDim,
        surfaceContainer = TepetlColors.surfaceContainer,
        surfaceContainerHigh = TepetlColors.surfaceContainerHigh,
        surfaceContainerHighest = TepetlColors.surfaceContainerHighest,
        surfaceContainerLow = TepetlColors.surfaceContainerLow,
        surfaceContainerLowest = TepetlColors.surfaceContainerLowest,
    )

/** Semantic colors the mockups use beyond the Material roles. */
@Immutable
internal data class TepetlExtraColors(
    val pendingContainer: Color = TepetlColors.tertiaryFixed,
    val onPendingContainer: Color = TepetlColors.onTertiaryFixedVariant,
    val successContainer: Color = TepetlColors.secondaryContainer,
    val onSuccessContainer: Color = TepetlColors.onSecondaryContainer,
    val waveformActive: Color = TepetlColors.primary,
    val waveformInactive: Color = TepetlColors.primaryFixedDim,
    val recording: Color = TepetlColors.error,
)

internal val LocalTepetlExtraColors = staticCompositionLocalOf { TepetlExtraColors() }

@Composable
internal fun plusJakartaSans(): FontFamily =
    FontFamily(
        Font(Res.font.plus_jakarta_sans_regular, FontWeight.Normal),
        Font(Res.font.plus_jakarta_sans_medium, FontWeight.Medium),
        Font(Res.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
        Font(Res.font.plus_jakarta_sans_bold, FontWeight.Bold),
    )

/** Type scale from DESIGN.md (size/line height in px → sp). */
@Composable
internal fun tepetlTypography(): Typography {
    val f = plusJakartaSans()
    fun style(size: Int, line: Int, weight: FontWeight) =
        TextStyle(fontFamily = f, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)
    return Typography(
        displaySmall = style(30, 38, FontWeight.Bold), // headline-lg
        headlineLarge = style(30, 38, FontWeight.Bold), // headline-lg
        headlineMedium = style(24, 32, FontWeight.Bold), // headline-lg-mobile
        headlineSmall = style(20, 28, FontWeight.SemiBold), // headline-md
        titleLarge = style(20, 28, FontWeight.SemiBold), // headline-md
        titleMedium = style(17, 24, FontWeight.SemiBold), // headline-sm
        bodyLarge = style(16, 24, FontWeight.Normal), // body-lg
        bodyMedium = style(14, 20, FontWeight.Normal), // body-md
        bodySmall = style(12, 16, FontWeight.Normal), // body-sm
        labelLarge = style(15, 20, FontWeight.SemiBold), // label-lg
        labelMedium = style(13, 18, FontWeight.Medium), // label-md
        labelSmall = style(11, 14, FontWeight.SemiBold), // label-sm
    )
}

/** Corner radii from DESIGN.md: sm 4, DEFAULT 8, md 12, lg 16, xl 24 (dp). */
internal val TepetlShapes =
    Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp),
        extraLarge = RoundedCornerShape(24.dp),
    )

/** Spacing from DESIGN.md. */
internal object TepetlSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
    val gutter = 16.dp
    val margin = 20.dp
}

@Composable
internal fun TepetlTheme(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalTepetlExtraColors provides TepetlExtraColors()) {
        MaterialTheme(
            colorScheme = TepetlColorScheme,
            typography = tepetlTypography(),
            shapes = TepetlShapes,
            content = content,
        )
    }
}
