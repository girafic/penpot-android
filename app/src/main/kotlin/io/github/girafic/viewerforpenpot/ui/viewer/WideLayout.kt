package io.github.girafic.viewerforpenpot.ui.viewer

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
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

/**
 * The widest a column of content gets on a wide screen, centred there; on a phone it is the
 * screen's width anyway. Penpot's own widths where it has one (the iOS app's `ReadableWidth`).
 */
enum class ReadableWidth(val width: Dp) {
    /** Penpot's sign-in and sign-up forms (`.auth-content`, 412 px); also the message of an empty or failed page. */
    Auth(412.dp),
    /**
     * Penpot's settings forms (`$sz-500`); also tabs, sliders and a bar's buttons, which a wide
     * screen would put a hand's width apart.
     */
    Form(500.dp),
    /** A column of cards Penpot has no page for (the team's menu, the inbox): Penpot's `$sz-712`. */
    List(712.dp),
    /** Penpot's team tables: members, invitations, fonts (`$sz-1000`). */
    Table(1000.dp),
}

/**
 * At the end of a scrolling column's modifiers (after its scroll and padding): the content at
 * a readable width, centred, while the column still scrolls across the screen.
 */
fun Modifier.penpotReadableWidth(width: ReadableWidth): Modifier =
    fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = width.width).fillMaxWidth()

/** A lazy list's padding that keeps its items at a readable width in a list [listWidth] wide. */
fun readableListPadding(listWidth: Dp, width: ReadableWidth, padding: Dp = 16.dp): PaddingValues =
    PaddingValues(horizontal = max(padding, (listWidth - width.width) / 2), vertical = padding)
