package io.github.girafic.viewerforpenpot.ui.dashboard

import android.content.ClipboardManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.model.PenpotLink
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotField
import io.github.girafic.viewerforpenpot.ui.components.PenpotSheet
import io.github.girafic.viewerforpenpot.ui.settings.SettingsPageColumn
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/**
 * Opens a Penpot link copied elsewhere (a message, a mail, Penpot's "Copy link"): its file,
 * board, comment or team, with the account it belongs to ([io.github.girafic.viewerforpenpot.AppState.open]).
 * The iOS app's `OpenLinkSheet`.
 */
@Composable
fun OpenLinkSheet(onDismiss: () -> Unit, onOpen: (PenpotLink) -> Unit) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var isInvalid by rememberSaveable { mutableStateOf(false) }
    fun open() {
        val link = PenpotLink.ofText(text)
        if (link == null) isInvalid = true else onOpen(link)
    }
    PenpotSheet(stringResource(R.string.open_link), onDismiss) { padding ->
        SettingsPageColumn(padding) {
            Text(
                stringResource(R.string.paste_a_link_from_penpot_to_a_file_a_board_a_comment_or_a),
                style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText,
            )
            PenpotField(
                text, { text = it; isInvalid = false },
                label = stringResource(R.string.link),
                placeholder = "https://design.penpot.app/…",
                error = if (isInvalid) stringResource(R.string.this_isn_t_a_link_to_penpot) else null,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { open() }),
            )
            // The clipboard's text, opened at once. Android reads it without asking while the
            // app is in front (and says so itself).
            PenpotButton(stringResource(android.R.string.paste), {
                val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                open()
            }, role = ButtonRole.Secondary, fullWidth = true)
            PenpotButton(stringResource(R.string.open), ::open, fullWidth = true, enabled = text.isNotBlank())
        }
    }
}
