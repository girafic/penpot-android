package io.github.girafic.viewerforpenpot.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.PenpotTheme

/** A screen-filling dialog in the app's theme, for screens that bring their own bar. */
@Composable
fun FullScreenDialog(onDismiss: () -> Unit, dismissible: Boolean = true, content: @Composable () -> Unit) {
    val dark = Penpot.colors.isDark
    Dialog(
        onDismissRequest = { if (dismissible) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            dismissOnBackPress = dismissible, dismissOnClickOutside = false,
        ),
    ) {
        // The dialog's own window: its status bar icons follow the theme, as the app's do.
        val view = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.SideEffect {
            (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { window ->
                androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        PenpotTheme(dark = dark, content = content)
    }
}

/**
 * A screen over the current one with its own bar and a way back (the iOS app's sheets):
 * a full-screen dialog in Penpot's page color. [dismissible] false while it is busy.
 */
@Composable
fun PenpotSheet(
    title: String,
    onDismiss: () -> Unit,
    dismissible: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    FullScreenDialog(onDismiss, dismissible) {
        PenpotScaffold(
            title = title,
            onBack = if (dismissible) onDismiss else null,
            actions = actions,
            bottomBar = bottomBar,
            content = content,
        )
    }
}
