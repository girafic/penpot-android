package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.inspect.InspectCSS
import io.github.girafic.viewerforpenpot.inspect.InspectContrast
import io.github.girafic.viewerforpenpot.inspect.InspectStyles
import io.github.girafic.viewerforpenpot.inspect.LayoutGuides
import io.github.girafic.viewerforpenpot.model.PendingComment
import io.github.girafic.viewerforpenpot.model.PendingComments
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.model.VersionDifferences
import io.github.girafic.viewerforpenpot.svg.JSON
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import io.github.girafic.viewerforpenpot.svg.Pt
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Inspect's contrast check, the boards' layout grids and guides, the version compare's
 * differences and comments written without a connection: the iOS app's
 * `ContrastGuidesOutboxTests`.
 */
class ContrastGuidesOutboxTest {
    private val root = PenpotSVG.ROOT_ID

    private fun page(shapes: List<JSON>, boardFill: String? = "#FFFFFF"): Map<String, JSON> {
        val board = buildMap<String, Any?> {
            put("id", "board"); put("type", "frame"); put("parentId", root); put("frameId", root)
            put("selrect", mapOf("x" to 0, "y" to 0, "width" to 400, "height" to 300))
            put("shapes", shapes.map { it["id"] as String })
            if (boardFill != null) put("fills", listOf(mapOf("fillColor" to boardFill, "fillOpacity" to 1)))
        }
        return mapOf(root to mapOf("id" to root, "type" to "frame", "shapes" to listOf("board")), "board" to board) +
            shapes.associateBy { it["id"] as String }
    }

    private fun rect(id: String, fill: String, opacity: Double = 1.0, x: Double = 0.0, width: Double = 400.0, type: String = "rect"): JSON =
        mapOf("id" to id, "type" to type, "parentId" to "board", "frameId" to "board",
            "selrect" to mapOf("x" to x, "y" to 0, "width" to width, "height" to 300),
            "fills" to listOf(mapOf("fillColor" to fill, "fillOpacity" to opacity)))

    private fun text(fill: String = "#777777"): JSON = mapOf(
        "id" to "text", "type" to "text", "parentId" to "board", "frameId" to "board",
        "selrect" to mapOf("x" to 100, "y" to 100, "width" to 100, "height" to 20),
        "content" to mapOf("type" to "root", "children" to listOf(mapOf("type" to "paragraph-set", "children" to listOf(
            mapOf("type" to "paragraph", "children" to listOf(mapOf(
                "text" to "Hello", "fills" to listOf(mapOf("fillColor" to fill, "fillOpacity" to 1)),
                "fontSize" to "14", "fontWeight" to "400",
            ))),
        )))),
    )

    private fun near(expected: Double, actual: Double, tolerance: Double = 1e-9) =
        assertTrue(abs(expected - actual) <= tolerance, "expected $expected, got $actual")

    // Contrast

    @Test
    fun ratiosFollowWCAG() {
        val black = assertNotNull(InspectContrast.RGB.of("#000000"))
        near(21.0, InspectContrast.ratio(black, InspectContrast.RGB.WHITE), 0.001)
        val ratio = InspectContrast.ratio(assertNotNull(InspectContrast.RGB.of("#777")), InspectContrast.RGB.WHITE)
        near(4.478, ratio, 0.005)
        // Cut, not rounded: just under 4.5 must not read as passing.
        assertEquals("4.47:1", InspectContrast.format(ratio))
        assertTrue(InspectContrast.isLarge(24.0, 400))
        assertTrue(InspectContrast.isLarge(19.0, 700))
        assertFalse(InspectContrast.isLarge(19.0, 400))
    }

    @Test
    fun backgroundIsTheTopmostOpaqueFillUnderTheText() {
        val dark = InspectContrast.background("text", page(listOf(rect("dark", "#000000"), text())))
        assertEquals(InspectContrast.Background.Colors(listOf(InspectContrast.RGB(0.0, 0.0, 0.0))), dark)
        // Half transparent black over the white board: mid gray.
        val veiled = InspectContrast.background("text", page(listOf(rect("veil", "#000000", 0.5), text())))
        assertEquals(listOf("#808080"), (veiled as InspectContrast.Background.Colors).colors.map { it.hex })
        // A shape beside the text doesn't count; nothing opaque at all reads as white.
        val beside = InspectContrast.background("text", page(listOf(rect("side", "#000000", x = 300.0, width = 100.0), text()), null))
        assertEquals(InspectContrast.Background.Colors(listOf(InspectContrast.RGB.WHITE)), beside)
        // Shapes painted over the text don't count either.
        val over = InspectContrast.background("text", page(listOf(text(), rect("over", "#000000"))))
        assertEquals(InspectContrast.Background.Colors(listOf(InspectContrast.RGB.WHITE)), over)
        val photo = InspectContrast.background("text", page(listOf(rect("photo", "#000000", type = "image"), text())))
        assertEquals(InspectContrast.Background.Image, photo)
    }

    @Test
    fun stylesTabShowsTheContrastPanel() {
        val panels = InspectStyles.panels("text", page(listOf(rect("dark", "#000000"), text("#FFFFFF"))),
            InspectStyles.Context(), InspectCSS.ColorFormat.Hex, null)
        val panel = assertNotNull(panels.firstOrNull { it.kind == InspectStyles.PanelKind.Contrast })
        val rows = panel.groups.first()
        assertEquals("21.00:1", rows.first { it.detail == "21.00:1" }.copy)
        assertEquals(2, rows.count { it.verdict == true })
        val kinds = panels.map { it.kind }
        assertEquals(kinds.indexOf(InspectStyles.PanelKind.Text) + 1, kinds.indexOf(InspectStyles.PanelKind.Contrast))

        val gray = InspectStyles.panels("text", page(listOf(text())), InspectStyles.Context(), InspectCSS.ColorFormat.Hex, null)
        val grayRows = gray.first { it.kind == InspectStyles.PanelKind.Contrast }.groups.first()
        assertEquals(2, grayRows.count { it.verdict == false }, "4.47:1 fails AA and AAA")
    }

    // Layout grids and guides

    @Test
    fun columnGridsFollowPenpotsGenericGrid() {
        // Twelve stretched columns with a 20 gutter fill 1000 exactly.
        val stretch = assertNotNull(LayoutGuides.generic(0.0, 1000.0, mapOf("size" to 12, "gutter" to 20, "margin" to 0, "type" to "stretch")))
        assertEquals(12, stretch.count)
        near(65.0, stretch.itemLength)
        near(1000.0, stretch.position(11) + stretch.itemLength)
        val center = assertNotNull(LayoutGuides.generic(0.0, 400.0, mapOf("size" to 3, "itemLength" to 100, "gutter" to 10, "type" to "center")))
        assertEquals(listOf(40.0, 150.0, 260.0), (0 until 3).map(center::position))
        val right = assertNotNull(LayoutGuides.generic(0.0, 300.0,
            mapOf("size" to 2, "itemLength" to 50, "gutter" to 10, "margin" to 20, "type" to "right")))
        assertEquals(listOf(170.0, 230.0), (0 until 2).map(right::position))
        // No count: as many as fit (`calculate-size`), the gutter stretched to fill.
        val auto = assertNotNull(LayoutGuides.generic(0.0, 300.0, mapOf("itemLength" to 50, "gutter" to 10, "margin" to 0, "type" to "stretch")))
        assertEquals(5, auto.count)
        near(12.5, auto.gutter)
    }

    @Test
    fun gridsAreDrawnForBoardsThatShowThem() {
        val objects = page(emptyList()).toMutableMap()
        objects["board"] = objects.getValue("board") + ("grids" to listOf(
            mapOf("type" to "column", "display" to true, "params" to mapOf("size" to 4, "gutter" to 0, "margin" to 0, "type" to "stretch",
                "color" to mapOf("color" to "#DE4762", "opacity" to 0.1))),
            mapOf("type" to "square", "display" to true, "params" to mapOf("size" to 100, "color" to mapOf("color" to "#000000", "opacity" to 0.4))),
            mapOf("type" to "row", "display" to false, "params" to mapOf("size" to 3, "gutter" to 8)),
        ))
        val drawings = LayoutGuides.grids("board", objects)
        assertEquals(2, drawings.size)
        // Columns without a gutter are lines: the first's left edge and every right edge.
        assertEquals(5, drawings[0].marks.size)
        // A 100 square grid on 400×300: four vertical and three horizontal lines.
        assertEquals(7, drawings[1].marks.size)
        near(0.4, drawings[1].opacity)
    }

    @Test
    fun guidesOfThePageAndOfABoard() {
        val guidesMap = mapOf(
            "g1" to mapOf("id" to "g1", "axis" to "x", "position" to 120, "frameId" to null),
            "g2" to mapOf("id" to "g2", "axis" to "y", "position" to 50, "frameId" to "board"),
            "g3" to mapOf("id" to "g3", "axis" to "x", "position" to 900),
            "g4" to mapOf("id" to "g4", "axis" to "y", "position" to 10, "frameId" to "elsewhere", "color" to "#00FF00"),
        )
        val guides = LayoutGuides.guides(mapOf("guides" to guidesMap))
        assertEquals(4, guides.size)
        val lines = LayoutGuides.guideLines(guides, "board", page(emptyList()))
        // The page's guide across the board, the board's own; one beyond it and one of another board left out.
        assertEquals(listOf(Pt(120.0, 0.0), Pt(0.0, 50.0)), lines.map { it.from })
        // Older files keep them in `options`.
        assertEquals(4, LayoutGuides.guides(mapOf("options" to mapOf("guides" to guidesMap))).size)
    }

    // Versions

    @Test
    fun differencesMarkChangedPixels() {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val nearly = 0xFFFAFAFA.toInt()
        val out = VersionDifferences.compare(intArrayOf(white, white, nearly), intArrayOf(black, white, white))
        assertEquals(VersionDifferences.MARK, out[0])
        assertEquals(white, out[1])
        // Anti-aliasing noise is no change.
        assertEquals(white, out[2])
    }

    // Comments without a connection

    @Test
    fun outboxQueriesAndOrder() {
        val items = listOf(
            PendingComment("2", "a", "f", threadID = "t", content = "A reply", createdAt = 20),
            PendingComment("1", "a", "f", thread = PendingComment.NewThread("p", "b", Point(1.0, 2.0)), content = "New pin", createdAt = 10),
            PendingComment("3", "a", "f", threadID = "t", content = "Refused", createdAt = 5, failure = "gone"),
            PendingComment("4", "other", "f", threadID = "t", content = "Not mine", createdAt = 1),
        )
        assertEquals(listOf("New pin"), PendingComments.threads(items, "a", "f", "p", "b").map { it.content })
        assertEquals(listOf("A reply", "Refused"), PendingComments.replies(items, "a", "t").map { it.content })
        // The oldest first, refused ones only when asked for by name.
        assertEquals(listOf("1", "2"), PendingComments.queue(items, "a").map { it.id })
        assertEquals(listOf("3"), PendingComments.queue(items, "a", only = "3").map { it.id })
        assertEquals(3, PendingComments.ofFile(items, "a", "f").size)
    }
}
