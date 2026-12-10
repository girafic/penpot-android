package io.github.girafic.viewerforpenpot.ui.components

import androidx.compose.foundation.background
import io.github.girafic.viewerforpenpot.R
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/**
 * Penpot's boxed text input: an uppercase label in the foreground color (not a muted gray)
 * above a tonal box with an 8dp radius. **No border at rest**: Penpot's input border token
 * resolves to the fill color. A 1dp accent border is the focus signal (the fill stays), a
 * 1dp error border plus message the error state.
 */
@Composable
fun PenpotField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    error: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = Penpot.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val border = when {
        error != null -> colors.dangerText
        focused -> colors.accent
        else -> Color.Transparent
    }
    val shape = RoundedCornerShape(8.dp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label != null) {
            Text(
                label.uppercase(androidx.compose.ui.text.intl.Locale.current.platformLocale),
                style = workSans(TextRole.Caption, FontWeight.Medium).copy(letterSpacing = 0.5.sp),
                color = colors.foreground,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            minLines = minLines,
            textStyle = workSans(TextRole.Body).copy(color = if (enabled) colors.foreground else colors.secondaryText),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            interactionSource = interaction,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier),
            decorationBox = { inner ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .background(colors.surface, shape)
                        .border(1.dp, border, shape)
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(placeholder, style = workSans(TextRole.Body), color = colors.tertiaryText)
                        }
                        inner()
                    }
                    trailing?.invoke()
                }
            },
        )
        if (error != null) {
            Text(error, style = workSans(TextRole.Footnote), color = colors.dangerText)
        }
    }
}

/**
 * Penpot's password input (`fm/input` of type password, `components/forms.cljs`): a
 * [PenpotField] with an eye at its end that shows what was typed (Penpot's `shown` icon) and
 * hides it again (`hide`), 16 dp in the secondary foreground. Every password field of the
 * app is one, as every one of Penpot's is.
 */
@Composable
fun PenpotPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    imeAction: ImeAction = ImeAction.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var revealed by rememberSaveable { mutableStateOf(false) }
    PenpotField(
        value, onValueChange, modifier, label = label, error = error,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = imeAction),
        keyboardActions = keyboardActions,
        visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
        trailing = {
            Box(
                // A finger's worth to tap, without making the box taller.
                Modifier.size(26.dp).clickable { revealed = !revealed },
                contentAlignment = Alignment.Center,
            ) {
                PenpotIcon(
                    if (revealed) AppIcon.Hide else AppIcon.Shown,
                    stringResource(if (revealed) R.string.hide else R.string.show),
                    size = 16.dp, tint = Penpot.colors.foregroundSecondary,
                )
            }
        },
    )
}
