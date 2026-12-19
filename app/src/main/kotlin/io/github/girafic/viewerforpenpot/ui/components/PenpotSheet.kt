package io.github.girafic.viewerforpenpot.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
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
 * a full-screen dialog in Penpot's page color, on a tablet a window in the middle as the
 * iPad shows a sheet. [dismissible] false while it is busy.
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
    val scaffold: @Composable () -> Unit = {
        PenpotScaffold(
            title = title,
            onBack = if (dismissible) onDismiss else null,
            actions = actions,
            bottomBar = bottomBar,
            content = content,
        )
    }
    val configuration = LocalConfiguration.current
    if (configuration.screenWidthDp >= 600 && configuration.screenHeightDp >= 600) {
        CenteredSheetDialog(onDismiss, dismissible, scaffold)
    } else {
        FullScreenDialog(onDismiss, dismissible, scaffold)
    }
}

/**
 * A sheet as a window in the middle of a wide screen, the screen dimmed behind it (the iPad's
 * form sheet): at most 600 by 760 dp, a tap beside it closes it when [dismissible].
 */
@Composable
private fun CenteredSheetDialog(onDismiss: () -> Unit, dismissible: Boolean, content: @Composable () -> Unit) {
    val dark = Penpot.colors.isDark
    Dialog(
        onDismissRequest = { if (dismissible) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            dismissOnBackPress = dismissible, dismissOnClickOutside = false,
        ),
    ) {
        PenpotTheme(dark = dark) {
            Box(
                Modifier.fillMaxSize()
                    .clickable(remember { MutableInteractionSource() }, indication = null) { if (dismissible) onDismiss() },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    // The limits first: a size already fixed can't shrink after.
                    Modifier.padding(24.dp).widthIn(max = 600.dp).heightIn(max = 760.dp).fillMaxSize()
                        .clip(RoundedCornerShape(12.dp)).background(Penpot.colors.page)
                        // Inside the window, the bars are far: no room for them at its top.
                        .consumeWindowInsets(WindowInsets.systemBars)
                        // A tap inside stays inside.
                        .pointerInput(Unit) { detectTapGestures { } },
                ) { content() }
            }
        }
    }
}
