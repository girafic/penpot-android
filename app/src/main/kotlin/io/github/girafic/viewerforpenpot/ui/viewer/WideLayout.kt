package io.github.girafic.viewerforpenpot.ui.viewer

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min

/**
 * Sidebars on wide screens (a tablet, a foldable, landscape), decided by the width a screen
 * has, never by the device: Penpot's web layout, the navigation on the left and the details
 * on the right (the iOS app's `WideLayout`).
 */
object WideLayout {
    /** From here a screen has sidebars. */
    val minimumWidth = 600.dp
    /** Penpot's sidebars are 318 px wide (`right-sidebar-default-width`, `left-…`). */
    val sidebarWidth = 318.dp

    fun isWide(width: Dp) = width >= minimumWidth

    /** A sidebar's width on a screen this wide: at most 45 % of it. */
    fun sidebarWidth(width: Dp) = min(sidebarWidth, width * 0.45f)

    /** The window's width, for what sits outside a screen's own layout (its menus). */
    @Composable
    fun windowWidth(): Dp = LocalConfiguration.current.screenWidthDp.dp
}
