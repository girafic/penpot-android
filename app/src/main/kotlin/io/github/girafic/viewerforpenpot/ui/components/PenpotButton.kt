package io.github.girafic.viewerforpenpot.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/** Penpot's four web button variants, plus its bare text link. */
enum class ButtonRole {
    /** The screen's affirmative action: accent fill, uppercase label. */
    Primary,
    /** A supporting action: tonal fill. */
    Secondary,
    /** Link weight: no fill until pressed. */
    Ghost,
    /**
     * A bare text link (Penpot's `forgot-pass-link`, `register-link`): 14px regular in the
     * accent, no box, sentence case, underlined only when pressed (the web's hover).
     */
    Link,
    /** An irreversible action: error fill, uppercase label, white ink. */
    Destructive,
}

enum class ButtonSize(val minHeight: Int, val horizontalPadding: Int) {
    Regular(48, 20), Compact(40, 14)
}

/**
 * Penpot's button language: 8dp radius, 4dp icon gap, a pressed state that darkens filled
 * buttons like the web's inset shadow. Filled roles uppercase their label at the display
 * layer, never in the strings (casing differs per language). Beside a primary button
 * ([besidePrimary]) a secondary one takes the primary's label, as every variant of Penpot's
 * `button*` shares one typography (`headline-small`): a smaller label looked like an
 * afterthought there.
 */
@Composable
fun PenpotButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: ButtonRole = ButtonRole.Primary,
    size: ButtonSize = ButtonSize.Regular,
    enabled: Boolean = true,
    fullWidth: Boolean = false,
    besidePrimary: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = Penpot.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val isFilled = role == ButtonRole.Primary || role == ButtonRole.Destructive
    val foreground = when {
        !enabled -> colors.secondaryText
        role == ButtonRole.Primary -> colors.onAccent
        role == ButtonRole.Destructive -> Color.White
        role == ButtonRole.Link -> colors.accent
        pressed -> colors.accent
        else -> colors.iconGray
    }
    val fill by animateColorAsState(
        when (role) {
            ButtonRole.Primary -> if (enabled) colors.accent else colors.surfacePressed
            ButtonRole.Destructive -> if (enabled) colors.danger else colors.surfacePressed
            ButtonRole.Secondary -> if (!enabled) Color.Transparent else if (pressed) colors.surfacePressed else colors.surface
            ButtonRole.Ghost -> if (pressed && enabled) colors.surface else Color.Transparent
            ButtonRole.Link -> Color.Transparent
        },
        tween(120), label = "fill",
    )
    val textStyle = when {
        besidePrimary || isFilled -> workSans(TextRole.Subheadline, FontWeight.SemiBold)
        role == ButtonRole.Secondary -> workSans(TextRole.Footnote, FontWeight.Medium)
        role == ButtonRole.Ghost -> workSans(TextRole.Subheadline)
        else -> workSans(TextRole.Footnote)
    }.copy(
        textAlign = TextAlign.Center,
        textDecoration = if (role == ButtonRole.Link && pressed && enabled) TextDecoration.Underline else null,
    )
    val isLink = role == ButtonRole.Link
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            // A touch target of at least 48dp, as Android asks, even for compact buttons.
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .clickable(interaction, ripple(), enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
                .defaultMinSize(minHeight = if (isLink) 0.dp else size.minHeight.dp)
                .background(fill, shape)
                .background(if (isFilled && pressed && enabled) Color.Black.copy(alpha = 0.2f) else Color.Transparent, shape)
                .padding(
                    horizontal = if (isLink) 2.dp else size.horizontalPadding.dp,
                    vertical = if (isLink) 4.dp else 12.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides foreground,
                LocalTextStyle provides textStyle,
                LocalUppercase provides (isFilled || besidePrimary),
            ) { content() }
        }
    }
}

/** Whether a [ButtonText] inside shows its label in capitals (filled buttons). */
internal val LocalUppercase = androidx.compose.runtime.compositionLocalOf { false }

/** A button's label, uppercased for filled roles. */
@Composable
fun ButtonText(text: String) {
    androidx.compose.material3.Text(
        if (LocalUppercase.current) text.uppercase(androidx.compose.ui.text.intl.Locale.current.platformLocale) else text,
        maxLines = 2,
    )
}

/** A button with a text label and an optional leading icon. */
@Composable
fun PenpotButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: ButtonRole = ButtonRole.Primary,
    size: ButtonSize = ButtonSize.Regular,
    enabled: Boolean = true,
    fullWidth: Boolean = false,
    icon: AppIcon? = null,
    besidePrimary: Boolean = false,
) {
    PenpotButton(onClick, modifier, role, size, enabled, fullWidth, besidePrimary) {
        if (icon != null) PenpotIcon(icon, null)
        ButtonText(text)
    }
}
