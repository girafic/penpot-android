package io.github.girafic.viewerforpenpot.model

import kotlin.math.max
import kotlin.math.min

/**
 * Where the compared boards go (the iOS app's `VersionCompareLayout`), in dp: as wide as a
 * phone's screen, a tall one scrolling; on a wide screen the whole board in view, in the
 * middle, where the full width would blow a phone's board up to a few times its size.
 */
data class VersionCompareLayout(
    /** Dp per board unit. */
    val scale: Float,
    /** The boards' place in the view, before any scrolling. */
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    /** The divider's handle: the middle of what shows of the boards. */
    val handleY: Float,
) {
    companion object {
        const val INSET = 16f

        /**
         * On a wide screen, a board that would get narrower than this to show whole (a long
         * page, a phone in landscape) scrolls instead, as wide as a phone's screen.
         */
        const val MINIMUM_WHOLE_WIDTH = 200f
        const val SCROLLING_WIDTH = 360f

        /** [boardsWidth] and [boardsHeight] are the larger ones of the two boards. */
        fun of(boardsWidth: Float, boardsHeight: Float, viewWidth: Float, viewHeight: Float, isWide: Boolean): VersionCompareLayout {
            val availableWidth = max(1f, viewWidth - INSET * 2)
            val availableHeight = max(1f, viewHeight - INSET * 2)
            var width = availableWidth
            if (isWide && boardsWidth > 0 && boardsHeight > 0) {
                val whole = availableHeight * boardsWidth / boardsHeight
                width = min(width, if (whole >= MINIMUM_WHOLE_WIDTH) whole else SCROLLING_WIDTH)
            }
            val scale = if (boardsWidth > 0) width / boardsWidth else 1f
            val height = boardsHeight * scale
            val top = INSET + if (isWide) max(0f, availableHeight - height) / 2 else 0f
            return VersionCompareLayout(scale, (viewWidth - width) / 2, top, width, height, top + min(height, availableHeight) / 2)
        }
    }
}
