package io.github.girafic.viewerforpenpot.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.girafic.viewerforpenpot.R

/** Work Sans, Penpot's UI typeface, with its real faces per weight (no synthesized bold). */
val WorkSans = FontFamily(
    Font(R.font.work_sans_regular, FontWeight.Normal),
    Font(R.font.work_sans_medium, FontWeight.Medium),
    Font(R.font.work_sans_semibold, FontWeight.SemiBold),
    Font(R.font.work_sans_bold, FontWeight.Bold),
)

/**
 * The iOS app's semantic text styles in Work Sans, at the sizes iOS uses for them, so both
 * apps read alike. Sizes in sp follow the system font scale.
 */
enum class TextRole(val size: TextUnit, val weight: FontWeight = FontWeight.Normal) {
    LargeTitle(34.sp), Title(28.sp), Title2(22.sp), Title3(20.sp),
    Headline(17.sp, FontWeight.SemiBold), Body(17.sp), Callout(16.sp), Subheadline(15.sp),
    Footnote(13.sp), Caption(12.sp), Caption2(11.sp),
}

fun workSans(role: TextRole, weight: FontWeight? = null): TextStyle =
    TextStyle(fontFamily = WorkSans, fontSize = role.size, fontWeight = weight ?: role.weight)

fun workSans(size: TextUnit, weight: FontWeight = FontWeight.Normal): TextStyle =
    TextStyle(fontFamily = WorkSans, fontSize = size, fontWeight = weight)

private val typography = Typography(
    displayLarge = workSans(TextRole.LargeTitle, FontWeight.Bold),
    displayMedium = workSans(TextRole.Title, FontWeight.Bold),
    displaySmall = workSans(TextRole.Title2, FontWeight.Bold),
    headlineLarge = workSans(TextRole.Title, FontWeight.SemiBold),
    headlineMedium = workSans(TextRole.Title2, FontWeight.SemiBold),
    headlineSmall = workSans(TextRole.Title3, FontWeight.SemiBold),
    titleLarge = workSans(TextRole.Title3, FontWeight.SemiBold),
    titleMedium = workSans(TextRole.Headline),
    titleSmall = workSans(TextRole.Subheadline, FontWeight.Medium),
    bodyLarge = workSans(TextRole.Body),
    bodyMedium = workSans(TextRole.Subheadline),
    bodySmall = workSans(TextRole.Footnote),
    labelLarge = workSans(TextRole.Subheadline, FontWeight.Medium),
    labelMedium = workSans(TextRole.Caption, FontWeight.Medium),
    labelSmall = workSans(TextRole.Caption2, FontWeight.Medium),
)

/** Penpot's one radius, `$br-8`, everywhere. */
private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(8.dp),
)

/**
 * The app's theme: Penpot's tokens ([PenpotColors], read through [Penpot.colors]), with
 * Material 3 underneath for the system components, mapped onto the same tokens.
 */
@Composable
fun PenpotTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) PenpotColors.dark else PenpotColors.light
    val scheme = if (dark) {
        darkColorScheme(
            primary = colors.accent, onPrimary = colors.onAccent,
            secondary = colors.iconGray, tertiary = colors.accentTertiary,
            background = colors.page, onBackground = colors.foreground,
            surface = colors.page, onSurface = colors.foreground,
            surfaceVariant = colors.surface, onSurfaceVariant = colors.iconGray,
            surfaceContainer = colors.surface, surfaceContainerHigh = colors.surface,
            surfaceContainerHighest = colors.surfacePressed, surfaceContainerLow = colors.page,
            outline = colors.surfacePressed, outlineVariant = colors.surfacePressed,
            error = colors.dangerText,
        )
    } else {
        lightColorScheme(
            primary = colors.accent, onPrimary = colors.onAccent,
            secondary = colors.iconGray, tertiary = colors.accentTertiary,
            background = colors.page, onBackground = colors.foreground,
            surface = colors.page, onSurface = colors.foreground,
            surfaceVariant = colors.surface, onSurfaceVariant = colors.iconGray,
            surfaceContainer = colors.surface, surfaceContainerHigh = colors.surface,
            surfaceContainerHighest = colors.surfacePressed, surfaceContainerLow = colors.page,
            outline = colors.surfacePressed, outlineVariant = colors.surfacePressed,
            error = colors.dangerText,
        )
    }
    // Text without a color of its own: black by default, also on a dark page outside a scaffold.
    CompositionLocalProvider(LocalPenpotColors provides colors, LocalContentColor provides colors.foreground) {
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes, content = content)
    }
}

/** Shorthand for the theme's Penpot tokens. */
object Penpot {
    val colors: PenpotColors
        @Composable @ReadOnlyComposable get() = LocalPenpotColors.current
}
