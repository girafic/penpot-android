package io.github.girafic.viewerforpenpot.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * Penpot's design tokens, verified against its live CSS (see the iOS app's
 * `Color+Penpot.swift`). Penpot has no border token family: borders reuse background tokens,
 * so [surfacePressed] doubles as the hairline color.
 */
@Immutable
data class PenpotColors(
    /** `--color-accent-primary`: purple `#6911D4` on light (7.97:1 on white), cyan on dark. */
    val accent: Color,
    /** The resting gray of glyphs; the accent is for pressed, selected and active states. */
    val iconGray: Color,
    /** Ink on an accent fill: white on the light purple, dark on the bright cyan. */
    val onAccent: Color,
    /** `--color-background-primary`: the page, white or near-black. */
    val page: Color,
    /** `--color-background-tertiary`: cards, inputs, secondary buttons, the segmented track. */
    val surface: Color,
    /** `--color-background-quaternary`: pressed surfaces and hairlines. */
    val surfacePressed: Color,
    /** `--color-foreground-primary`: pure black or white (field labels). */
    val foreground: Color,
    /** `--color-foreground-secondary`: secondary text, a switch's off track. */
    val foregroundSecondary: Color,
    /** `--color-accent-secondary`: a component's layers in the layer list. */
    val accentSecondary: Color,
    /** `--color-accent-tertiary`: a switch that is on, the Inspect selection. */
    val accentTertiary: Color,
    /** `--color-background-disabled`. */
    val backgroundDisabled: Color,
    val isDark: Boolean,
) {
    /** `--color-accent-error`: a destructive button's fill, with **white** ink (5.78:1). */
    val danger: Color get() = Color(0xFFC80857)

    /** `--color-foreground-error`: error rings and messages. */
    val dangerText: Color get() = Color(0xFFFF3277)

    /** `--color-accent-off`: a switch's thumb. */
    val accentOff: Color get() = Color(0xFFF3F4F6)

    /** Text one step down from the foreground (iOS's `.secondary`). */
    val secondaryText: Color get() = foreground.copy(alpha = 0.6f)

    /** Text two steps down (iOS's `.tertiary`). */
    val tertiaryText: Color get() = foreground.copy(alpha = 0.3f)

    companion object {
        val light = PenpotColors(
            accent = Color(0xFF6911D4),
            iconGray = Color(0xFF525A6B),
            onAccent = Color.White,
            page = Color.White,
            surface = Color(0xFFF3F4F6),
            surfacePressed = Color(0xFFEEF0F2),
            foreground = Color.Black,
            foregroundSecondary = Color(0xFF495E74),
            accentSecondary = Color(0xFF1345AA),
            accentTertiary = Color(0xFF8C33EB),
            backgroundDisabled = Color(0xFFE8EAEE),
            isDark = false,
        )

        val dark = PenpotColors(
            accent = Color(0xFF7EFFF5),
            iconGray = Color(0xFFB1B2B5),
            onAccent = Color(0xFF171B19),
            page = Color(0xFF18181A),
            surface = Color(0xFF212426),
            surfacePressed = Color(0xFF2E3434),
            foreground = Color.White,
            foregroundSecondary = Color(0xFF8F9DA3),
            accentSecondary = Color(0xFFBB97D8),
            accentTertiary = Color(0xFF00D1B8),
            backgroundDisabled = Color(0xFF2E3434),
            isDark = true,
        )

        /** A color Penpot stores as hex (`#RRGGBB` or `#RGB`), or null for anything else. */
        fun hex(value: String): Color? {
            var digits = value.trim().removePrefix("#")
            if (digits.length == 3) digits = digits.map { "$it$it" }.joinToString("")
            if (digits.length != 6) return null
            val rgb = digits.toLongOrNull(16) ?: return null
            return Color(0xFF000000 or rgb)
        }
    }
}

/** Whether white text contrasts more with it than black does (WCAG relative luminance). */
val Color.isDark: Boolean get() = luminance() < 0.179f

val LocalPenpotColors = staticCompositionLocalOf { PenpotColors.light }

/** A Penpot color (`#rrggbb`, or `#rgb`), or null when it is none. */
fun parseHexColor(hex: String?): Color? {
    var value = hex?.trim()?.removePrefix("#") ?: return null
    if (value.length == 3) value = value.map { "$it$it" }.joinToString("")
    if (value.length != 6) return null
    return value.toLongOrNull(16)?.let { Color(0xFF000000 or it) }
}
