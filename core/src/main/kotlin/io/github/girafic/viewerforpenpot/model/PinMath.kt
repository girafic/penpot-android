package io.github.girafic.viewerforpenpot.model

/**
 * Between Penpot canvas coordinates and a board's picture: a thread's `position` and a
 * board's `selrect` share the canvas's space, so a pin sits at the position's normalized
 * offset within the board.
 */
object PinMath {
    /** Normalized (0…1) position of [position] inside [selrect]; outside the board beyond that. */
    fun normalized(position: Point, selrect: Selrect): Point {
        if (selrect.width <= 0 || selrect.height <= 0) return Point(0.0, 0.0)
        return Point((position.x - selrect.x) / selrect.width, (position.y - selrect.y) / selrect.height)
    }

    /** Back to canvas coordinates: where a tap on the picture places a new comment. */
    fun canvasPosition(normalized: Point, selrect: Selrect): Point =
        Point(selrect.x + normalized.x * selrect.width, selrect.y + normalized.y * selrect.height)

    /**
     * Whether [thread] shows on [board]: attached to it, as Penpot's view mode and this app
     * attach comments, or to a frame nested in it. Penpot's editor attaches a comment to the
     * topmost frame under the click (a table cell): its frame is none of the page's root
     * boards ([pageBoardIDs]) and it counts where its position lies inside [board].
     */
    fun isOn(thread: CommentThread, board: Board, pageBoardIDs: Set<String>): Boolean {
        if (thread.frameId == board.id) return true
        val frameID = thread.frameId ?: return false
        val position = thread.position ?: return false
        if (thread.pageId != board.pageID || frameID == Board.ROOT_FRAME_ID || frameID in pageBoardIDs) return false
        val norm = normalized(position, board.selrect)
        return norm.x in 0.0..1.0 && norm.y in 0.0..1.0
    }
}
