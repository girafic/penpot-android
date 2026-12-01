package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.PinMath
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.model.Selrect
import io.github.girafic.viewerforpenpot.net.PenpotJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ported from the iOS app's `PinGeometryTests`. */
class PinMathTest {
    private val board = Selrect(100.0, 50.0, 400.0, 200.0)

    @Test
    fun normalizedPositionAndRoundTrip() {
        val norm = PinMath.normalized(Point(300.0, 150.0), board)
        assertEquals(0.5, norm.x, 0.0001)
        assertEquals(0.5, norm.y, 0.0001)
        val original = Point(220.0, 90.0)
        val back = PinMath.canvasPosition(PinMath.normalized(original, board), board)
        assertEquals(original.x, back.x, 0.0001)
        assertEquals(original.y, back.y, 0.0001)
    }

    @Test
    fun zeroSizeIsSafe() {
        assertEquals(Point(0.0, 0.0), PinMath.normalized(Point(5.0, 5.0), Selrect(0.0, 0.0, 0.0, 0.0)))
    }

    // Penpot's editor puts a comment on the topmost frame under the click, often one nested
    // in a board (a table cell): those show on the board they lie in.
    @Test
    fun threadsOnNestedFramesShowOnTheirBoard() {
        fun thread(frame: String, x: Double, y: Double, page: String = "p") = PenpotJson.decodeFromString(
            CommentThread.serializer(), """{"id": "t", "pageId": "$page", "frameId": "$frame", "position": {"x": $x, "y": $y}}""",
        )
        val detail = Board("board", "p", "Board", board)
        val roots = setOf("board", "neighbour")
        assertTrue(PinMath.isOn(thread("board", 900.0, 900.0), detail, roots), "its own threads, wherever they sit")
        assertTrue(PinMath.isOn(thread("cell", 150.0, 80.0), detail, roots))
        assertFalse(PinMath.isOn(thread("cell", 900.0, 80.0), detail, roots), "a nested frame elsewhere")
        assertFalse(PinMath.isOn(thread("neighbour", 150.0, 80.0), detail, roots))
        assertFalse(PinMath.isOn(thread(Board.ROOT_FRAME_ID, 150.0, 80.0), detail, roots))
        assertFalse(PinMath.isOn(thread("cell", 150.0, 80.0, page = "other"), detail, roots))
    }
}
