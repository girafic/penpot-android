package io.github.girafic.viewerforpenpot.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/** A dialog's text button: the accent, or the error color for a destructive one. */
@Composable
private fun DialogButton(text: String, destructive: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick, enabled = enabled) {
        Text(text, style = workSans(TextRole.Subheadline, androidx.compose.ui.text.font.FontWeight.SemiBold),
            color = if (destructive) Penpot.colors.dangerText else Penpot.colors.accent)
    }
}

/** Asks for a name (new team, rename a file): the iOS app's alert with a text field. */
@Composable
fun TextInputDialog(
    title: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    initial: String = "",
    placeholder: String? = null,
    message: String? = null,
) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    val confirm = { if (value.text.isNotBlank()) { onConfirm(value.text.trim()); onDismiss() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Penpot.colors.page,
        title = { Text(title, style = workSans(TextRole.Headline)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (message != null) Text(message, style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText)
                androidx.compose.foundation.text.BasicTextField(
                    value, { value = it }, singleLine = true,
                    textStyle = workSans(TextRole.Body).copy(color = Penpot.colors.foreground),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Penpot.colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                    modifier = Modifier.focusRequester(focus),
                    decorationBox = { inner ->
                        PenpotFieldBox(focused = true) {
                            Box {
                                if (value.text.isEmpty() && placeholder != null) {
                                    Text(placeholder, style = workSans(TextRole.Body), color = Penpot.colors.tertiaryText)
                                }
                                inner()
                            }
                        }
                    },
                )
            }
        },
        confirmButton = { DialogButton(confirmLabel, enabled = value.text.isNotBlank(), onClick = confirm) },
        dismissButton = { DialogButton(stringResource(R.string.cancel), onClick = onDismiss) },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/** Confirms an action, a destructive one in the error color (the iOS confirmation dialog). */
@Composable
fun ConfirmDialog(
    title: String,
    message: String?,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Penpot.colors.page,
        title = { Text(title, style = workSans(TextRole.Headline)) },
        text = message?.let { { Text(it, style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText) } },
        confirmButton = { DialogButton(confirmLabel, destructive) { onConfirm(); onDismiss() } },
        dismissButton = { DialogButton(stringResource(R.string.cancel), onClick = onDismiss) },
    )
}

/**
 * A question with several answers, stacked as iOS stacks an alert's buttons when there are more
 * than two; Cancel comes last.
 */
@Composable
fun ChoiceDialog(title: String, message: String?, choices: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Penpot.colors.page,
        title = { Text(title, style = workSans(TextRole.Headline)) },
        text = message?.let { { Text(it, style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText) } },
        confirmButton = {
            Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                for ((label, action) in choices) DialogButton(label) { onDismiss(); action() }
                DialogButton(stringResource(R.string.cancel), onClick = onDismiss)
            }
        },
    )
}

/** "Something went wrong" with what went wrong. */
@Composable
fun ErrorDialog(message: String?, onDismiss: () -> Unit) {
    if (message == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Penpot.colors.page,
        title = { Text(stringResource(R.string.something_went_wrong), style = workSans(TextRole.Headline)) },
        text = { Text(message, style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText) },
        confirmButton = { DialogButton(stringResource(R.string.ok), onClick = onDismiss) },
    )
}

/**
 * Content that opens on a tap and shows a menu on a long press: the iOS context menu.
 * [menu] gets a `dismiss` to call from its items (or use [MenuItem], which does).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContextMenuBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    menu: (@Composable ColumnScope.(dismiss: () -> Unit) -> Unit)? = null,
    /** What moving on after the hold drags, given what closes the menu. */
    draggable: @Composable (close: () -> Unit) -> Modifier = { Modifier },
    content: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Box(
        modifier.then(draggable { open = false }).combinedClickable(
            onClick = onClick,
            onLongClick = menu?.let {
                {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    open = true
                }
            },
        ),
    ) {
        content()
        if (menu != null) {
            DropdownMenu(open, { open = false }, containerColor = Penpot.colors.surface) {
                menu { open = false }
            }
        }
    }
}

/** A menu entry with a Penpot icon; a destructive one in the error color. */
@Composable
fun MenuItem(text: String, icon: AppIcon?, onClick: () -> Unit, destructive: Boolean = false, checked: Boolean = false) {
    val color = if (destructive) Penpot.colors.dangerText else Penpot.colors.foreground
    DropdownMenuItem(
        text = { Text(text, style = workSans(TextRole.Body), color = color) },
        onClick = onClick,
        leadingIcon = icon?.let { { PenpotIcon(it, null, tint = color) } },
        trailingIcon = if (checked) {
            { PenpotIcon(AppIcon.Tick, null, tint = color) }
        } else null,
    )
}

/** A hairline between groups of menu entries. */
@Composable
fun MenuDivider() = HorizontalDivider(color = Penpot.colors.foreground.copy(alpha = 0.1f))

/** The input box alone (fill, focus border), for fields that aren't [PenpotField]. */
@Composable
fun PenpotFieldBox(focused: Boolean, content: @Composable () -> Unit) {
    val colors = Penpot.colors
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .background(colors.surface, shape)
            .border(1.dp, if (focused) colors.accent else Color.Transparent, shape)
            .padding(horizontal = 12.dp, vertical = 11.dp),
    ) { content() }
}

/** An icon button that opens a menu (the iOS app's `Menu` with a ⋮ label). */
@Composable
fun IconMenuButton(
    icon: AppIcon,
    contentDescription: String,
    iconSize: androidx.compose.ui.unit.Dp = 20.dp,
    menu: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.size(if (iconSize < 20.dp) 32.dp else 48.dp)
                .combinedClickable(onClick = { open = true }),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            PenpotIcon(icon, contentDescription, size = iconSize, tint = Penpot.colors.iconGray)
        }
        DropdownMenu(open, { open = false }, containerColor = Penpot.colors.surface) {
            menu { open = false }
        }
    }
}

/** A one-button message: "Saved", "Error", "Password changed". */
@Composable
fun MessageDialog(title: String, message: String, onDismiss: () -> Unit, button: String = stringResource(R.string.ok)) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Penpot.colors.page,
        title = { Text(title, style = workSans(TextRole.Headline)) },
        text = { Text(message, style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText) },
        confirmButton = { TextButton(onDismiss) { Text(button, color = Penpot.colors.accent) } },
    )
}
