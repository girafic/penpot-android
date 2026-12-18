package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.net.jsonOf
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.Rect
import io.github.girafic.viewerforpenpot.svg.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Ported from the iOS app's `PenpotSVGTests`: the renderer's SVG must follow Penpot's
 * classic renderer where it matters (transforms around the center, per-corner radii, fill
 * stacking, editor-like text with its fonts, imported SVG attributes, flex z-order).
 */
class PenpotSVGTest {
    private val server = "https://penpot.test"
    private val root = PenpotSVG.ROOT_ID

    private fun page(children: List<Map<String, Any?>>, nested: List<Map<String, Any?>> = emptyList(),
                     board: Map<String, Any?> = emptyMap()): PenpotSVG.Page {
        val boardShape = mapOf(
            "id" to "board", "type" to "frame", "name" to "Board", "parentId" to root,
            "selrect" to mapOf("x" to 0, "y" to 0, "width" to 400, "height" to 300),
            "fills" to listOf(mapOf("fillColor" to "#ffffff", "fillOpacity" to 1)),
            "shapes" to children.map { it["id"] },
        ) + board
        val objects = linkedMapOf<String, Any?>(
            root to mapOf("id" to root, "type" to "frame", "parentId" to root, "shapes" to listOf("board")),
            "board" to boardShape,
        )
        for (child in children + nested) objects[child["id"] as String] = child
        val data = jsonOf(mapOf("id" to "page", "name" to "Page", "objects" to objects)).toString().toByteArray()
        return PenpotSVG.Page(data, server)
    }

    private fun svg(children: List<Map<String, Any?>>, nested: List<Map<String, Any?>> = emptyList(),
                    board: Map<String, Any?> = emptyMap()): String =
        assertNotNull(page(children, nested, board).drawing("board")).html

    private fun sel(x: Number, y: Number, width: Number, height: Number) =
        mapOf("x" to x, "y" to y, "width" to width, "height" to height)

    private fun fill(color: String, opacity: Number = 1) = listOf(mapOf("fillColor" to color, "fillOpacity" to opacity))

    // Penpot ≥ 2.18 serves a file's images to a share link's viewers by the link's id.
    @Test
    fun imagesCarryTheShareID() {
        val image = mapOf("id" to "img1", "width" to 300, "height" to 300, "mtype" to "image/png")
        val children = listOf(
            mapOf("id" to "qr", "type" to "rect", "parentId" to "board", "frameId" to "board",
                "selrect" to sel(10, 10, 300, 300), "fills" to listOf(mapOf("fillImage" to image, "fillOpacity" to 1))),
            mapOf("id" to "photo", "type" to "image", "parentId" to "board", "frameId" to "board",
                "selrect" to sel(0, 0, 50, 50), "metadata" to mapOf("id" to "img2")),
        )
        val shared = page(children)
        shared.shareID = "s1"
        val html = assertNotNull(shared.drawing("board")).html
        assertTrue(html.contains("https://penpot.test/assets/by-file-media-id/img1?share-id=s1"))
        assertTrue(html.contains("https://penpot.test/assets/by-file-media-id/img2?share-id=s1"))
        assertFalse(svg(children).contains("share-id"))
    }

    @Test
    fun boardDocumentIsExactlyTheBoard() {
        val drawing = assertNotNull(page(emptyList()).drawing("board"))
        assertEquals(Pt.zero, drawing.origin)
        assertEquals(Size(400.0, 300.0), drawing.size)
        assertTrue(drawing.html.contains("viewBox=\"0 0 400 300\""))
        assertTrue(drawing.html.contains("fill:#ffffff"), "board background missing")
    }

    /** `scroll-<id>` without the shapes fixed when scrolling, `fixed-<id>` only them. */
    @Test
    fun fixedScrollLayers() {
        val page = page(
            listOf(
                mapOf("id" to "content", "type" to "rect", "parentId" to "board", "frameId" to "board",
                    "selrect" to sel(0, 0, 400, 200), "fills" to fill("#00ff00")),
                mapOf("id" to "nav", "type" to "rect", "parentId" to "board", "frameId" to "board", "fixedScroll" to true,
                    "selrect" to sel(0, 250, 400, 50), "fills" to fill("#ff0000")),
                mapOf("id" to "group", "type" to "group", "parentId" to "board", "frameId" to "board",
                    "shapes" to listOf("grouped"), "selrect" to sel(0, 200, 10, 10)),
            ),
            nested = listOf(
                mapOf("id" to "grouped", "type" to "rect", "parentId" to "group", "frameId" to "board", "fixedScroll" to true,
                    "selrect" to sel(0, 200, 10, 10), "fills" to fill("#0000ff")),
            ),
        )
        assertEquals(listOf("nav"), page.fixedScrollIDs("board"))
        val scrolling = assertNotNull(page.drawing("scroll-board"))
        assertEquals(Size(400.0, 300.0), scrolling.size)
        assertTrue(scrolling.html.contains("#00ff00"))
        assertTrue(scrolling.html.contains("#0000ff"), "a fixed shape in a group isn't fixed")
        assertFalse(scrolling.html.contains("#ff0000"))
        val fixed = assertNotNull(page.drawing("fixed-board"))
        assertEquals(Size(400.0, 300.0), fixed.size)
        assertTrue(fixed.html.contains("#ff0000"))
        assertFalse(fixed.html.contains("#00ff00"))
        assertFalse(fixed.html.contains("fill:#ffffff"), "no board background under the fixed layer")
        assertTrue(assertNotNull(page.drawing("board")).html.contains("#ff0000"))
    }

    // Penpot: M = T(center) · transform · T(-center); a 90° turn of a 100×50 rect at (10,20).
    @Test
    fun transformIsAppliedAroundTheShapeCenter() {
        val html = svg(listOf(mapOf(
            "id" to "r", "type" to "rect", "parentId" to "board", "selrect" to sel(10, 20, 100, 50),
            "transform" to mapOf("a" to 0, "b" to 1, "c" to -1, "d" to 0, "e" to 0, "f" to 0), "fills" to fill("#ff0000"),
        )))
        assertTrue(html.contains("transform=\"matrix(0,1,-1,0,105,-15)\""), html)
    }

    @Test
    fun mixedCornerRadiiBecomeAPath() {
        val html = svg(listOf(mapOf(
            "id" to "r", "type" to "rect", "parentId" to "board", "selrect" to sel(0, 0, 100, 50),
            "r1" to 10, "r2" to 0, "r3" to 0, "r4" to 0, "fills" to fill("#000000"),
        )))
        assertTrue(html.contains("<path d=\"M10,0 h90 a0,0 0 0 1 0,0"), html)
    }

    @Test
    fun severalFillsStackInAPatternWithTheFirstOnTop() {
        val html = svg(listOf(mapOf(
            "id" to "r", "type" to "rect", "parentId" to "board", "selrect" to sel(0, 0, 100, 50),
            "fills" to listOf(mapOf("fillColor" to "#111111", "fillOpacity" to 1), mapOf("fillColor" to "#222222", "fillOpacity" to 0.5)),
        )))
        val pattern = html.indexOf("<pattern")
        assertTrue(pattern >= 0)
        val bottom = html.indexOf("fill:#222222", pattern)
        val top = html.indexOf("fill:#111111", pattern)
        assertTrue(bottom in 0 until top, "fills[0] must be painted last")
        assertTrue(html.contains("style=\"fill:url(#fill-0-"))
    }

    // Text is laid out from its content (like the editor), with its font loaded.
    @Test
    fun textIsHTMLWithItsFontFaces() {
        val leaf = mapOf(
            "text" to "Hello <world>", "fontId" to "sourcesanspro", "fontFamily" to "sourcesanspro",
            "fontVariantId" to "300", "fontWeight" to "300", "fontStyle" to "normal", "fontSize" to "32",
            "fills" to fill("#336699"),
        )
        val google = mapOf(
            "text" to "Plex", "fontId" to "gfont-ibm-plex-sans", "fontFamily" to "IBM Plex Sans",
            "fontVariantId" to "regular", "fontWeight" to "400", "fontSize" to "14",
        )
        val html = svg(listOf(mapOf(
            "id" to "t", "type" to "text", "parentId" to "board", "growType" to "auto-width",
            "selrect" to sel(5, 5, 200, 40),
            "content" to mapOf("type" to "root", "verticalAlign" to "center", "children" to listOf(mapOf(
                "type" to "paragraph-set", "children" to listOf(mapOf(
                    "type" to "paragraph", "lineHeight" to "1.5", "textAlign" to "center", "children" to listOf(leaf, google),
                )),
            ))),
        )))
        assertTrue(html.contains("<foreignObject x=\"5\" y=\"5\" width=\"200\" height=\"40\""))
        assertTrue(html.contains("Hello &lt;world&gt;"), "text must be escaped")
        assertTrue(html.contains("align-items:center"))
        assertTrue(html.contains("line-height:1.5;margin:0;text-align:center"))
        assertTrue(html.contains("font-size:32px;"))
        assertTrue(html.contains("color:rgba(51,102,153,1)"))
        assertTrue(html.contains("white-space:pre;"), "auto-width text must not wrap")
        assertTrue(html.contains("src:url(https://penpot.test/fonts/sourcesanspro-light.woff)"), html)
        assertTrue(html.contains("/internal/gfonts/css?family=IBM+Plex+Sans:regular"), html)
    }

    /** An imported shape's clip path, mask and filter are left out, its fill rule stays. */
    @Test
    fun importedClipPathsAndMasksAreLeftOut() {
        val html = svg(listOf(mapOf(
            "id" to "ring", "type" to "circle", "parentId" to "board", "selrect" to sel(100, 100, 100, 100),
            "strokes" to listOf(mapOf("strokeColor" to "#ff1ebd", "strokeOpacity" to 1, "strokeWidth" to 10)),
            "svgAttrs" to mapOf("clipPath" to "url('#c')", "mask" to "url(#m)", "filter" to "url(#f)",
                "fillRule" to "evenodd", "id" to "b"),
            "svgDefs" to mapOf("c" to mapOf("tag" to "clipPath", "attrs" to mapOf("id" to "c"),
                "content" to listOf(mapOf("tag" to "use", "attrs" to mapOf("href" to "#b"), "content" to emptyList<Any>())))),
        )))
        assertFalse(html.contains("clip-path=\"url(&#39;#c&#39;)\""), html)
        assertFalse(html.contains("mask=\"url(#m)\""), html)
        assertFalse(html.contains("filter=\"url(#f)\""), html)
        assertTrue(html.contains("fill-rule=\"evenodd\""), html)
        assertTrue(html.contains("stroke:#ff1ebd"), html)
    }

    @Test
    fun importedSVGUsesItsContentAttributes() {
        val html = svg(
            listOf(mapOf("id" to "s", "type" to "svg-raw", "parentId" to "board", "shapes" to listOf("p"),
                "selrect" to sel(0, 0, 24, 24), "content" to mapOf("tag" to "svg", "attrs" to mapOf("viewBox" to "0 0 24 24")))),
            nested = listOf(mapOf("id" to "p", "type" to "svg-raw", "parentId" to "s", "selrect" to sel(0, 0, 24, 24),
                "fills" to fill("#00ff00"),
                "content" to mapOf("tag" to "path", "attrs" to mapOf("d" to "M0 0L24 24", "fillRule" to "evenodd")))),
        )
        assertTrue(html.contains("<svg x=\"0\" y=\"0\" width=\"24\" height=\"24\" preserveAspectRatio=\"none\" viewBox=\"0 0 24 24\""), html)
        assertTrue(html.contains("<path d=\"M0 0L24 24\" fill-rule=\"evenodd\" style=\"fill:#00ff00;fill-opacity:1\">"), html)
    }

    @Test
    fun flexBoardPaintsLaterChildrenFirst() {
        fun child(id: String) = mapOf("id" to id, "type" to "rect", "parentId" to "board", "selrect" to sel(0, 0, 10, 10),
            "fills" to fill("#00000${id.last()}"))
        val html = svg(listOf(child("a1"), child("b2")), board = mapOf("layout" to "flex"))
        // Same z-index: higher index first, so shapes[0] ends up on top like in Penpot.
        assertTrue(html.indexOf("fill:#000002") < html.indexOf("fill:#000001"))
    }

    private fun shadow(style: String, offsetX: Number = 4, offsetY: Number = 4, blur: Number = 8, spread: Number = 0) = mapOf(
        "style" to style, "offsetX" to offsetX, "offsetY" to offsetY, "blur" to blur, "spread" to spread,
        "color" to mapOf("color" to "#000000", "opacity" to 0.5),
    )

    // Shadows come from a copy; the shape itself carries no filter and stays vector.
    @Test
    fun shadowsAreDrawnFromCopiesOfTheShape() {
        val html = svg(listOf(mapOf(
            "id" to "r", "type" to "rect", "parentId" to "board", "selrect" to sel(0, 0, 100, 50),
            "fills" to fill("#ff0000"), "shadow" to listOf(shadow("drop-shadow"), shadow("inner-shadow")),
        )))
        val drops = html.indexOf("<g filter=\"url(#filter-drops-")
        assertTrue(drops >= 0)
        val plain = html.indexOf("<g class=\"fills\"><rect", drops)
        val inners = html.indexOf("<g filter=\"url(#filter-inners-")
        assertTrue(plain in 0 until inners, "inner shadows go over the shape")
        assertFalse(html.contains("in=\"SourceGraphic\""), "no filter may draw the shape itself")
    }

    // A shadow without blur on a filled rect is a path, not a filter.
    @Test
    fun hardShadowsArePaths() {
        val line = shadow("inner-shadow", offsetX = 1, offsetY = 0, blur = 0)
        val drop = shadow("drop-shadow", blur = 0, spread = 2)
        val html = svg(listOf(mapOf(
            "id" to "r", "type" to "rect", "parentId" to "board", "selrect" to sel(0, 0, 100, 50),
            "fills" to fill("#ffffff"), "shadow" to listOf(line, drop),
        )))
        assertFalse(html.contains("<filter"), html)
        assertTrue(html.contains("<path d=\"M2,2 h104"), html)
        assertTrue(html.contains("<clipPath id=\"inner-shadow-r2-0\"><rect x=\"0\" y=\"0\" width=\"100\" height=\"50\"/></clipPath>"), html)
        assertTrue(html.contains("fill-rule=\"evenodd\" d=\"M-2,-1 H102 V51 H-2 Z M1,0 h100"), html)
    }

    // A board without a fill counts as its outline when filled children cover it.
    @Test
    fun unfilledBoardCoveredByChildrenGetsPathShadows() {
        val rule = shadow("inner-shadow", offsetX = 0, offsetY = 1, blur = 0)
        fun cell(id: String, x: Number, width: Number) = mapOf("id" to id, "type" to "frame", "parentId" to "row",
            "shapes" to emptyList<String>(), "selrect" to sel(x, 0, width, 40), "fills" to fill("#eeeeee"))
        fun row(cells: List<String>) = mapOf("id" to "row", "type" to "frame", "parentId" to "board", "shapes" to cells,
            "showContent" to true, "selrect" to sel(0, 0, 200, 40), "shadow" to listOf(rule))
        val covered = svg(listOf(row(listOf("a", "b"))), nested = listOf(cell("a", 0, 120), cell("b", 120, 80)))
        assertFalse(covered.contains("<filter"), covered)
        val gap = svg(listOf(row(listOf("a", "b"))), nested = listOf(cell("a", 0, 100), cell("b", 120, 80)))
        assertTrue(gap.contains("filter-inners-"), "a gap lets the content's own alpha through")
    }

    @Test
    fun layerBlurKeepsOneFilter() {
        val html = svg(listOf(mapOf(
            "id" to "r", "type" to "rect", "parentId" to "board", "selrect" to sel(0, 0, 100, 50),
            "fills" to fill("#ff0000"), "shadow" to listOf(shadow("drop-shadow")),
            "blur" to mapOf("type" to "layer-blur", "value" to 4),
        )))
        assertTrue(html.contains("<g class=\"fills\" filter=\"url(#filter-r"), html)
        assertTrue(html.contains("<feGaussianBlur stdDeviation=\"4\" result=\"blur\"/>"))
    }

    // A card's outline casts its shadow; its text is laid out once and stays vector.
    @Test
    fun opaqueBoardCastsItsShadowFromItsOutline() {
        val html = svg(
            listOf(mapOf("id" to "card", "type" to "frame", "parentId" to "board", "shapes" to listOf("label"),
                "selrect" to sel(10, 10, 200, 100), "fills" to fill("#ffffff"), "shadow" to listOf(shadow("drop-shadow")))),
            nested = listOf(mapOf("id" to "label", "type" to "text", "parentId" to "card", "selrect" to sel(20, 20, 100, 20),
                "content" to mapOf("type" to "root", "children" to listOf(mapOf("type" to "paragraph-set", "children" to listOf(
                    mapOf("type" to "paragraph", "children" to listOf(mapOf("text" to "Title", "fontSize" to "14"))),
                )))))),
        )
        assertTrue(html.contains("<g filter=\"url(#filter-drops-r2)\"><rect x=\"10\" y=\"10\" width=\"200\" height=\"100\" style=\"fill:#000000\"/></g>"), html)
        assertEquals(2, html.split(">Title<").size, "the text must not be copied")
    }

    // The document ends at the board's edges, so its own drop shadow can't show.
    @Test
    fun documentBoardLeavesOutItsDropShadow() {
        assertFalse(svg(emptyList(), board = mapOf("shadow" to listOf(shadow("drop-shadow")))).contains("filter-drops"))
    }

    // A plain opaque mask is a clip path (vector); anything else stays a `<mask>`.
    @Test
    fun plainMasksBecomeClipPaths() {
        val group = mapOf("id" to "g", "type" to "group", "parentId" to "board", "maskedGroup" to true,
            "shapes" to listOf("m", "c"), "selrect" to sel(0, 0, 50, 50))
        val mask = mapOf("id" to "m", "type" to "circle", "parentId" to "g", "selrect" to sel(0, 0, 50, 50), "fills" to fill("#000000"))
        val content = mapOf("id" to "c", "type" to "rect", "parentId" to "g", "selrect" to sel(0, 0, 80, 80), "fills" to fill("#123456"))
        val clipped = svg(listOf(group), nested = listOf(mask, content))
        assertTrue(clipped.contains("<clipPath id=\"r2-mask\"><ellipse cx=\"25\" cy=\"25\" rx=\"25\" ry=\"25\"/></clipPath>"), clipped)
        assertFalse(clipped.contains("<mask"))
        val masked = svg(listOf(group), nested = listOf(mask + ("fills" to fill("#000000", 0.5)), content))
        assertTrue(masked.contains("<mask id=\"r2-mask\""), masked)
    }

    // The glass is a blurred copy of what lies under the shape, cut to its outline, drawn before it.
    @Test
    fun backgroundBlurBlursACopyOfWhatLiesUnderTheShape() {
        val html = svg(listOf(
            mapOf("id" to "under", "type" to "rect", "parentId" to "board", "selrect" to sel(0, 0, 100, 100), "fills" to fill("#ff0000")),
            mapOf("id" to "glass", "type" to "rect", "parentId" to "board", "selrect" to sel(20, 20, 60, 60),
                "fills" to fill("#00ff00", 0.3), "backgroundBlur" to mapOf("type" to "background-blur", "value" to 10)),
        ))
        val glass = html.indexOf("<g class=\"background-blur\">")
        val shape = html.indexOf("<g id=\"shape-glass\"")
        assertTrue(glass in 0 until shape)
        assertTrue(html.contains("<clipPath id=\"background-blur-clip-r3\"><rect x=\"20\" y=\"20\" width=\"60\" height=\"60\"/></clipPath>"), html)
        assertTrue(html.contains("<feGaussianBlur stdDeviation=\"6.27"), "Skia's radius → sigma")
        val blurred = html.substring(glass, shape)
        assertTrue(blurred.contains("fill:#ff0000"), "the shape under the glass")
        assertTrue(blurred.contains("fill:#ffffff"), "the board's own fill")
        assertFalse(blurred.contains("fill:#00ff00"), "not the glass itself")
    }

    // Layout

    private fun text(id: String, x: Number, width: Number, parent: String = "row", measured: Boolean = false): Map<String, Any?> {
        val shape = mapOf(
            "id" to id, "type" to "text", "parentId" to parent, "growType" to "auto-width", "selrect" to sel(x, 0, width, 20),
            "content" to mapOf("type" to "root", "children" to listOf(mapOf("type" to "paragraph-set", "children" to listOf(
                mapOf("type" to "paragraph", "children" to listOf(mapOf("text" to "Label $id", "fontSize" to "14"))),
            )))),
        )
        return if (measured) shape + ("positionData" to listOf(mapOf("x" to x, "y" to 0, "width" to width, "height" to 20, "text" to "Label"))) else shape
    }

    private fun flexRow(shapes: List<String>) = mapOf(
        "id" to "row", "type" to "frame", "parentId" to "board", "shapes" to shapes, "selrect" to sel(0, 0, 100, 20),
        "layout" to "flex", "layoutFlexDir" to "row", "layoutGap" to mapOf("rowGap" to 0, "columnGap" to 16),
        "layoutPadding" to mapOf("p1" to 8, "p2" to 4, "p3" to 8, "p4" to 4), "layoutAlignItems" to "center",
        "layoutJustifyContent" to "start", "layoutItemHSizing" to "auto", "layoutItemVSizing" to "auto",
    )

    // Texts the editor measured are trusted; one it never laid out makes the board stale.
    @Test
    fun onlyBoardsWithUnmeasuredTextsNeedLayout() {
        assertFalse(page(listOf(flexRow(listOf("a"))), nested = listOf(text("a", 0, 50, measured = true))).needsLayout("board"))
        assertTrue(page(listOf(flexRow(listOf("a"))), nested = listOf(text("a", 0, 50))).needsLayout("board"))
    }

    // Penpot's flex layout as CSS flexbox, its children in reverse `shapes` order.
    @Test
    fun layoutProbeMirrorsPenpotFlex() {
        val icon = mapOf("id" to "icon", "type" to "frame", "parentId" to "row", "shapes" to emptyList<String>(),
            "selrect" to sel(80, 0, 24, 24), "layout" to "flex", "layoutItemHSizing" to "auto", "layoutItemVSizing" to "auto")
        val html = assertNotNull(page(listOf(flexRow(listOf("icon", "b", "a"))),
            nested = listOf(text("a", 0, 10), text("b", 26, 10), icon)).layoutProbe("board"))
        assertTrue(html.contains("display:flex;flex-direction:row;flex-wrap:nowrap;row-gap:0px;column-gap:16px;padding:8px 4px 8px 4px;justify-content:flex-start;align-items:center;"), html)
        assertTrue(html.indexOf("data-id=\"a\"") < html.indexOf("data-id=\"b\""), "the last shape comes first in the layout")
        assertTrue(html.contains("data-id=\"a\" style=\"position:relative;flex-shrink:0;width:max-content;"), html)
        assertTrue(html.contains("data-id=\"icon\" style=\"position:relative;flex-shrink:0;width:24px;height:24px;\""),
            "a hug board with nothing stale in it keeps its size")
    }

    // Measured shapes are drawn where the layout put them: moved, a text at its measured size.
    @Test
    fun measuredLayoutMovesAndResizesShapes() {
        val page = page(listOf(flexRow(listOf("b", "a"))), nested = listOf(text("a", 4, 10), text("b", 30, 10)))
        val html = assertNotNull(page.drawing("board", mapOf(
            "row" to Rect(0.0, 0.0, 180.0, 36.0),
            "a" to Rect(4.0, 8.0, 60.0, 20.0),
            "b" to Rect(80.0, 8.0, 70.0, 20.0),
        ))).html
        assertTrue(html.contains("<foreignObject x=\"4\" y=\"0\" width=\"60\" height=\"20\""), html)
        assertTrue(html.contains("<g transform=\"translate(50,8)\"><g id=\"shape-b\""), html)
        assertTrue(html.contains("<rect x=\"0\" y=\"0\" width=\"180\" height=\"36\""), "the hug board grows")
    }

    // Islands

    private fun canvas(shapes: List<Map<String, Any?>>): PenpotSVG.Page {
        val objects = linkedMapOf<String, Any?>(root to mapOf("id" to root, "type" to "frame", "parentId" to root,
            "shapes" to shapes.map { it["id"] }))
        for (shape in shapes) objects[shape["id"] as String] = shape
        return PenpotSVG.Page(jsonOf(mapOf("id" to "page", "objects" to objects)).toString().toByteArray(), server)
    }

    private fun rect(id: String, x: Number, y: Number = 0, type: String = "rect") = mapOf(
        "id" to id, "type" to type, "parentId" to root, "selrect" to sel(x, y, 40, 40), "fills" to fill("#123456"),
    )

    // Loose shapes close together share an island; one far away gets its own.
    @Test
    fun looseShapesFormIslandsByDistance() {
        val page = canvas(listOf(rect("a", 0), rect("b", 60), rect("far", 1000), rect("board", 2000, type = "frame")))
        assertEquals(listOf(listOf("a", "b"), listOf("far")), page.islands.map { it.shapeIDs })
        val near = page.islands[0]
        assertEquals(PenpotSVG.ISLAND_PREFIX + "a", near.id)
        assertEquals(1, near.layer, "drawn where its topmost shape is")
        assertEquals(Rect(-1.0, -1.0, 102.0, 42.0), near.bounds, "antialiasing room")
        assertEquals(3, page.layers["board"])
    }

    // One shape under a board and one over it can't be drawn as one island.
    @Test
    fun aBoardBetweenShapesInPaintOrderSplitsTheirIsland() {
        val board = rect("board", 20, type = "frame") + ("selrect" to sel(20, 0, 100, 40))
        val page = canvas(listOf(rect("under", 0), board, rect("over", 80)))
        assertEquals(listOf(listOf("under"), listOf("over")), page.islands.map { it.shapeIDs })
        assertEquals(listOf(0, 2), page.islands.map { it.layer })
    }

    @Test
    fun anIslandIsDrawnLikeABoardOfItsShapes() {
        val page = canvas(listOf(rect("a", 0), rect("b", 60)))
        val island = page.islands.first()
        val drawing = assertNotNull(page.drawing(island.id))
        assertEquals(island.bounds.origin, drawing.origin)
        assertTrue(drawing.html.contains("viewBox=\"-1 -1 102 42\""), drawing.html)
        assertTrue(drawing.html.contains("<g id=\"shape-a\"") && drawing.html.contains("<g id=\"shape-b\""))
        assertFalse(page.needsLayout(island.id))
    }

    @Test
    fun hiddenShapesAreLeftOut() {
        val html = svg(listOf(mapOf("id" to "r", "type" to "rect", "parentId" to "board", "hidden" to true,
            "selrect" to sel(0, 0, 10, 10), "fills" to fill("#abcdef"))))
        assertFalse(html.contains("#abcdef"))
    }

    /**
     * Penpot 2.21's list paragraphs get a bullet as its WebGL renderer draws one: radius 0.16
     * font sizes, centre 0.32 above the baseline, 0.33 before the text; an empty item borrows
     * the item before's paint; nothing positioned; the text's bounds hold the bullets.
     */
    @Test
    fun listParagraphsGetBullets() {
        fun paragraph(text: String?, list: Boolean): Map<String, Any?> = buildMap {
            put("type", "paragraph")
            put("children", text?.let { listOf(mapOf("text" to it, "fontSize" to "20", "fills" to fill("#ff0000"))) } ?: emptyList<Any>())
            if (list) put("listStyleType", "disc")
        }
        val text = mapOf(
            "id" to "t", "type" to "text", "parentId" to "board", "selrect" to sel(50, 10, 200, 100),
            "content" to mapOf(
                "type" to "root",
                "children" to listOf(
                    mapOf(
                        "type" to "paragraph-set",
                        "children" to listOf(paragraph("Intro", false), paragraph("One", true), paragraph(null, true)),
                    ),
                ),
            ),
        )
        val html = svg(listOf(text))
        assertEquals(2, html.split("border-radius:50%").size - 1)
        assertTrue(
            html.contains(
                "display:inline-block;width:6.4px;height:6.4px;margin-inline-start:-13px;margin-inline-end:6.6px;" +
                    "vertical-align:3.2px;border-radius:50%;background:rgba(255,0,0,1)",
            ),
            html,
        )
        assertFalse(html.contains("position:"))
        val page = page(listOf(text))
        val bounds = io.github.girafic.viewerforpenpot.svg.Writer.visualBounds(page.objects.getValue("t"), page.objects)
        assertTrue(bounds.minX <= 50 - 13, "$bounds")
    }
}
