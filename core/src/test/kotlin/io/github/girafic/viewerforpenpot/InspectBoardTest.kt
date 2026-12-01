package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.inspect.InspectBoard
import io.github.girafic.viewerforpenpot.inspect.LayerIcon
import io.github.girafic.viewerforpenpot.net.jsonOf
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the iOS app's `LiveAndInspectTests` (Inspect picking, layers, numbers). */
class InspectBoardTest {
    private val root = PenpotSVG.ROOT_ID

    private fun board(shapes: List<Map<String, Any?>>, boardChildren: List<String>): InspectBoard {
        val objects = linkedMapOf<String, Any?>(
            root to mapOf("id" to root, "type" to "frame", "parentId" to root, "shapes" to listOf("board")),
            "board" to mapOf(
                "id" to "board", "type" to "frame", "name" to "Board", "parentId" to root,
                "selrect" to mapOf("x" to 100, "y" to 100, "width" to 400, "height" to 300), "shapes" to boardChildren,
            ),
        )
        for (shape in shapes) objects[shape["id"] as String] = shape
        val data = jsonOf(mapOf("id" to "page", "objects" to objects)).toString().toByteArray()
        return assertNotNull(InspectBoard.of(PenpotSVG.Page(data, "https://penpot.test"), "board"))
    }

    private fun rect(id: String, parent: String, x: Number, y: Number, w: Number, h: Number, extra: Map<String, Any?> = emptyMap()) =
        mapOf(
            "id" to id, "type" to "rect", "name" to id, "parentId" to parent,
            "selrect" to mapOf("x" to x, "y" to y, "width" to w, "height" to h),
        ) + extra

    /**
     * The innermost shape under the finger, the topmost first; groups only through their
     * children; empty board space picks the board; hidden shapes and the board's clip.
     */
    @Test
    fun pickingFollowsPenpotsHover() {
        val board = board(
            listOf(
                rect("bottom", "board", 100, 100, 200, 200),
                mapOf("id" to "group", "type" to "group", "name" to "group", "parentId" to "board", "shapes" to listOf("inner"),
                    "selrect" to mapOf("x" to 150, "y" to 150, "width" to 300, "height" to 100)),
                rect("inner", "group", 150, 150, 50, 50),
                rect("hidden", "board", 100, 100, 400, 300, mapOf("hidden" to true)),
                rect("outside", "board", 600, 100, 50, 50),
            ),
            listOf("bottom", "group", "hidden", "outside"),
        )
        assertEquals("inner", board.shapeAt(Pt(160.0, 160.0)), "the group's child, over the rect")
        assertEquals("board", board.shapeAt(Pt(400.0, 200.0)), "inside the group's box but no child")
        assertEquals("bottom", board.shapeAt(Pt(120.0, 120.0)))
        assertEquals("board", board.shapeAt(Pt(450.0, 350.0)))
        assertNull(board.shapeAt(Pt(620.0, 120.0)), "clipped by the board")
        assertEquals(listOf("board", "group", "inner"), board.path("inner"))
    }

    @Test
    fun rotatedShapesPickByTheirCorners() {
        // A 100×20 bar turned 90° around its centre (250, 210): it stands upright.
        val points = listOf(mapOf("x" to 260, "y" to 160), mapOf("x" to 260, "y" to 260), mapOf("x" to 240, "y" to 260), mapOf("x" to 240, "y" to 160))
        val board = board(listOf(rect("bar", "board", 200, 200, 100, 20, mapOf("points" to points))), listOf("bar"))
        assertEquals("bar", board.shapeAt(Pt(250.0, 170.0)))
        assertEquals("board", board.shapeAt(Pt(210.0, 210.0)), "where the unturned bar would be")
        assertEquals(Rect(240.0, 160.0, 20.0, 100.0), board.bounds("bar"))
    }

    @Test
    fun textRunsMergeEqualStyles() {
        val bold = mapOf("fontFamily" to "Work Sans", "fontId" to "gfont-work-sans", "fontWeight" to "700",
            "fills" to listOf(mapOf("fillColor" to "#000000", "fillOpacity" to 1)))
        val content = mapOf("type" to "root", "children" to listOf(mapOf(
            "type" to "paragraph-set", "children" to listOf(
                mapOf("type" to "paragraph", "fontSize" to "14", "children" to listOf(
                    mapOf("text" to "Hello ") + bold, mapOf("text" to "world") + bold,
                )),
                mapOf("type" to "paragraph", "fontSize" to "14", "children" to listOf(
                    mapOf("text" to "again", "fontWeight" to "400", "fills" to listOf(mapOf("fillColor" to "#ff0000", "fillOpacity" to 0.5))),
                )),
            ),
        )))
        val board = board(
            listOf(mapOf("id" to "t", "type" to "text", "name" to "t", "parentId" to "board", "content" to content,
                "selrect" to mapOf("x" to 100, "y" to 100, "width" to 100, "height" to 40))),
            listOf("t"),
        )
        val runs = board.textRuns("t")
        assertEquals(listOf("Hello world", "again"), runs.map { it.text })
        assertEquals("Work Sans", runs.first().fontName)
        assertEquals("700", runs.first().fontWeight)
        assertEquals("Source Sans Pro", runs.last().fontName, "Penpot's default font")
        assertEquals(listOf(InspectBoard.Paint(InspectBoard.Paint.Kind.Color("#ff0000"), 0.5)), runs.last().fills)
    }

    /**
     * Penpot's layer list: the board first, every shape's children topmost first, all
     * expanded until collapsed; a component's insides in its color; hidden shapes listed.
     */
    @Test
    fun layerRowsListTheTopmostLayerFirst() {
        val board = board(
            listOf(
                rect("bottom", "board", 100, 100, 10, 10),
                mapOf("id" to "card", "type" to "frame", "name" to "Card", "parentId" to "board", "shapes" to listOf("label", "icon"),
                    "componentId" to "c-1", "componentRoot" to true, "layout" to "flex", "layoutFlexDir" to "column"),
                mapOf("id" to "label", "type" to "text", "name" to "Label", "parentId" to "card"),
                mapOf("id" to "icon", "type" to "group", "name" to "Icon", "parentId" to "card", "shapes" to listOf("dot"), "maskedGroup" to true),
                mapOf("id" to "dot", "type" to "circle", "name" to "Dot", "parentId" to "icon"),
                rect("top", "board", 100, 100, 10, 10, mapOf("hidden" to true)),
            ),
            listOf("bottom", "card", "top"),
        )
        val rows = board.layerRows()
        assertEquals(listOf("board", "top", "card", "icon", "dot", "label", "bottom"), rows.map { it.id })
        assertEquals(listOf(0, 1, 1, 2, 3, 2, 1), rows.map { it.depth })
        assertEquals(listOf("card", "icon", "dot", "label"), rows.filter { it.isComponent }.map { it.id })
        assertEquals(listOf("top"), rows.filter { it.isHidden }.map { it.id })
        assertEquals(listOf("board", "card", "icon"), rows.filter { it.hasChildren }.map { it.id })

        val collapsed = board.layerRows(setOf("card", "board"))
        assertEquals(listOf("board", "top", "card", "bottom"), collapsed.map { it.id }, "the board can't be collapsed")
        assertEquals(false, collapsed.first { it.id == "card" }.isExpanded)

        assertEquals(LayerIcon.ComponentCopy, board.layerIcon("card"))
        assertEquals(LayerIcon.Mask, board.layerIcon("icon"))
        assertEquals(LayerIcon.Ellipse, board.layerIcon("dot"))
        assertEquals(LayerIcon.Text, board.layerIcon("label"))
        assertEquals(LayerIcon.Rectangle, board.layerIcon("bottom"))
        assertEquals(LayerIcon.Board, board.layerIcon("board"))
    }

    /** `util/shape_icon.cljs`: components by kind, layouts by direction, images in fills. */
    @Test
    fun layerIconsFollowPenpot() {
        val board = board(
            listOf(
                mapOf("id" to "main", "type" to "frame", "parentId" to "board", "componentId" to "c", "mainInstance" to true),
                mapOf("id" to "variant", "type" to "frame", "parentId" to "board", "componentId" to "c", "mainInstance" to true, "variantId" to "v"),
                mapOf("id" to "variants", "type" to "frame", "parentId" to "board", "isVariantContainer" to true),
                mapOf("id" to "row", "type" to "frame", "parentId" to "board", "layout" to "flex", "layoutFlexDir" to "row-reverse"),
                mapOf("id" to "grid", "type" to "frame", "parentId" to "board", "layout" to "grid"),
                mapOf("id" to "photo", "type" to "rect", "parentId" to "board", "fills" to listOf(mapOf("fillImage" to mapOf("id" to "m")))),
                mapOf("id" to "union", "type" to "bool", "parentId" to "board", "boolType" to "union"),
                mapOf("id" to "pen", "type" to "path", "parentId" to "board"),
                mapOf("id" to "svg", "type" to "svg-raw", "parentId" to "board"),
            ),
            listOf("main", "variant", "variants", "row", "grid", "photo", "union", "pen", "svg"),
        )
        val icons = mapOf(
            "main" to LayerIcon.Component, "variant" to LayerIcon.Variant, "variants" to LayerIcon.Component,
            "row" to LayerIcon.FlexVertical, "grid" to LayerIcon.FlexGrid, "photo" to LayerIcon.Image,
            "union" to LayerIcon.BooleanUnion, "pen" to LayerIcon.Path, "svg" to LayerIcon.Image,
        )
        for ((id, icon) in icons) assertEquals(icon, board.layerIcon(id), id)
        assertTrue(board.layerRows().first { it.id == "variants" }.isComponent)
    }

    @Test
    fun numbersFormatLikePenpot() {
        assertEquals("12", InspectBoard.trim(12.0))
        assertEquals("12.5", InspectBoard.trim(12.5))
        assertEquals("12.35", InspectBoard.trim(12.3456))
        assertEquals("0", InspectBoard.trim(-0.004))
    }
}
