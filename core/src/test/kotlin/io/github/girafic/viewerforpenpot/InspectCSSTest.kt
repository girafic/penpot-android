package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.inspect.InspectCSS
import io.github.girafic.viewerforpenpot.svg.JSON
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ported from the iOS app's `InspectCSSTests`: the inspect values and CSS must be what
 * Penpot's own `app.util.code-gen.style-css*` writes for the same shapes: its units, its
 * colors (`#ff0000FF`), its numbers (JavaScript's) and which properties a shape gets at all.
 */
class InspectCSSTest {
    private val root = InspectCSS.ROOT_ID
    private val identity = mapOf("a" to 1, "b" to 0, "c" to 0, "d" to 1, "e" to 0, "f" to 0)

    private fun box(x: Double, y: Double, width: Double, height: Double): JSON =
        mapOf("x" to x, "y" to y, "width" to width, "height" to height)

    private fun corners(x: Double, y: Double, width: Double, height: Double, turnedBy: Double = 0.0): List<JSON> {
        val cx = x + width / 2
        val cy = y + height / 2
        val angle = turnedBy * PI / 180
        return listOf(x to y, x + width to y, x + width to y + height, x to y + height).map { (px, py) ->
            val dx = px - cx
            val dy = py - cy
            mapOf("x" to cx + dx * cos(angle) - dy * sin(angle), "y" to cy + dx * sin(angle) + dy * cos(angle))
        }
    }

    /** A shape with the geometry Penpot stores: selrect, points and transform. */
    private fun shape(
        id: String, type: String, name: String, x: Double, y: Double, width: Double, height: Double,
        extra: JSON = emptyMap(), parent: String = "board",
    ): JSON = mapOf(
        "id" to id, "type" to type, "name" to name, "parentId" to parent, "frameId" to "board",
        "selrect" to box(x, y, width, height), "points" to corners(x, y, width, height),
        "transform" to identity, "transformInverse" to identity,
    ) + extra

    /** The page root and a 400×300 root board at (0, 0) holding [shapes] (by their parent ids). */
    private fun objectsOf(shapes: List<JSON>, board: JSON = emptyMap()): Map<String, JSON> {
        val objects = LinkedHashMap<String, JSON>()
        for (shape in shapes) objects[shape["id"] as String] = shape
        fun children(id: String) = shapes.filter { it["parentId"] == id }.map { it["id"] as String }
        objects["board"] = shape(
            "board", "frame", "Board", 0.0, 0.0, 400.0, 300.0,
            mapOf("frameId" to root, "fills" to listOf(mapOf("fillColor" to "#ffffff", "fillOpacity" to 1))),
            parent = root,
        ) + board + ("shapes" to children("board"))
        objects[root] = mapOf(
            "id" to root, "type" to "frame", "parentId" to root, "frameId" to root,
            "selrect" to box(0.0, 0.0, 0.01, 0.01), "shapes" to listOf("board"),
        )
        for ((id, shape) in objects.toList()) {
            if (id == root || id == "board") continue
            val kids = children(id)
            if (kids.isNotEmpty()) objects[id] = shape + ("shapes" to kids)
        }
        return objects
    }

    private val rectID = "11111111-1111-4111-8111-0123456789ab"

    private val plainRectShape: JSON
        get() = shape(
            rectID, "rect", "Rectangle", 20.0, 30.0, 100.0, 50.0,
            mapOf(
                "r1" to 8, "r2" to 8, "r3" to 8, "r4" to 8,
                "fills" to listOf(mapOf("fillColor" to "#ff0000", "fillOpacity" to 1)),
            ),
        )

    // MARK: - Geometry, background, the rule

    @Test
    fun plainRect() {
        val rect = plainRectShape
        val objects = objectsOf(listOf(rect))
        fun value(property: String, format: InspectCSS.ColorFormat = InspectCSS.ColorFormat.Hex) =
            InspectCSS.value(property, rect, objects, format)
        assertEquals("100px", value("width"))
        assertEquals("50px", value("height"))
        assertEquals("20px", value("left"))
        assertEquals("30px", value("top"))
        assertEquals("absolute", value("position"))
        assertEquals("8px 8px 8px 8px", value("border-radius"))
        assertNull(value("transform"), "an unrotated shape has no transform")
        // The stored color and the opacity in hex, upper-cased: Penpot's `color->format->background`.
        assertEquals("#ff0000FF", value("background"))
        assertEquals("rgba(255, 0, 0, 1)", value("background", InspectCSS.ColorFormat.Rgba))
        assertEquals("hsla(0, 100%, 50%, 1)", value("background", InspectCSS.ColorFormat.Hsla))
        assertNull(value("box-shadow"))
        assertNull(value("z-index"))

        assertEquals("left: 20px;", InspectCSS.declaration("left", rect, objects))
        assertEquals(
            "  width: 100px;\n  height: 50px;\n  left: 20px;\n  top: 30px;\n  border-radius: 8px 8px 8px 8px;",
            InspectCSS.declarations(InspectCSS.geometryProperties, rect, objects),
        )

        assertEquals(
            """
            /* Rectangle */
            .rectangle-0123456789ab {
              position: absolute;
              left: 20px;
              top: 30px;
              width: 100px;
              height: 50px;
              background: #ff0000FF;
              border-start-start-radius: 8px;
              border-start-end-radius: 8px;
              border-end-start-radius: 8px;
              border-end-end-radius: 8px;
            }
            """.trimIndent(),
            InspectCSS.stylesheet(listOf(rectID), objects, prelude = false),
        )
        assertTrue(InspectCSS.stylesheet(listOf(rectID), objects).startsWith(InspectCSS.PRELUDE))
    }

    @Test
    fun rootBoard() {
        val objects = objectsOf(listOf(plainRectShape))
        val board = assertNotNull(objects["board"])
        assertEquals("relative", InspectCSS.value("position", board, objects))
        assertEquals("0", InspectCSS.value("z-index", board, objects))
        assertNull(InspectCSS.value("left", board, objects), "a root board has no position")
        assertEquals("hidden", InspectCSS.value("overflow", board, objects))
        assertEquals("400px", InspectCSS.value("width", board, objects))
        // The board's rule comes before its children's.
        val css = InspectCSS.stylesheet(listOf("board"), objects, prelude = false)
        val boardRule = css.indexOf("/* Board */")
        val rectRule = css.indexOf("/* Rectangle */")
        assertTrue(boardRule >= 0 && rectRule >= 0, css)
        assertTrue(boardRule < rectRule, css)
    }

    @Test
    fun rotatedRect() {
        val angle = 45 * PI / 180
        val turn = mapOf("a" to cos(angle), "b" to sin(angle), "c" to -sin(angle), "d" to cos(angle), "e" to 0, "f" to 0)
        val inverse = mapOf("a" to cos(angle), "b" to -sin(angle), "c" to sin(angle), "d" to cos(angle), "e" to 0, "f" to 0)
        val rect = shape(
            rectID, "rect", "Rotated", 20.0, 30.0, 100.0, 50.0,
            mapOf(
                "points" to corners(20.0, 30.0, 100.0, 50.0, turnedBy = 45.0), "transform" to turn,
                "transformInverse" to inverse, "fills" to listOf(mapOf("fillColor" to "#ff0000", "fillOpacity" to 1)),
            ),
        )
        val objects = objectsOf(listOf(rect))
        assertEquals("matrix(0.71, 0.71, -0.71, 0.71, 0.00, 0.00)", InspectCSS.value("transform", rect, objects))
        // The unrotated box: a turn doesn't move left/top or change the size.
        assertEquals("20px", InspectCSS.value("left", rect, objects))
        assertEquals("30px", InspectCSS.value("top", rect, objects))
        assertEquals("100px", InspectCSS.value("width", rect, objects))
    }

    /** A rotated child of a layout gets a wrapper of its bounding box, the turn stays inside. */
    @Test
    fun rotatedLayoutChildIsWrapped() {
        val angle = 45 * PI / 180
        val turn = mapOf("a" to cos(angle), "b" to sin(angle), "c" to -sin(angle), "d" to cos(angle), "e" to 0, "f" to 0)
        val flex = shape(
            "22222222-2222-4222-8222-000000000001", "frame", "Row", 0.0, 0.0, 400.0, 200.0,
            mapOf("layout" to "flex", "layoutFlexDir" to "row"),
        )
        val rect = shape(
            rectID, "rect", "Rotated", 20.0, 30.0, 100.0, 50.0,
            mapOf(
                "points" to corners(20.0, 30.0, 100.0, 50.0, turnedBy = 45.0), "transform" to turn,
                "layoutItemHSizing" to "fix", "layoutItemVSizing" to "fix",
            ),
            parent = flex["id"] as String,
        )
        val objects = objectsOf(listOf(flex, rect))
        assertEquals(
            "translate(-50%, -50%) matrix(0.71, 0.71, -0.71, 0.71, 0.00, 0.00)",
            InspectCSS.value("transform", rect, objects),
        )
        val css = InspectCSS.stylesheet(listOf(rectID), objects, prelude = false)
        assertTrue(
            css.contains(
                """
                .rotated-0123456789ab-wrapper {
                  flex-shrink: 0;
                  width: 106.07px;
                  height: 106.07px;
                  position: relative;
                }
                .rotated-0123456789ab-wrapper > * {
                  position: absolute;
                  left: 50%;
                  top: 50%;
                }
                """.trimIndent(),
            ),
            css,
        )
    }

    // MARK: - Strokes, shadows, blur

    @Test
    fun innerStrokeIsABorder() {
        val stroke = mapOf(
            "strokeStyle" to "solid", "strokeAlignment" to "inner", "strokeWidth" to 2,
            "strokeColor" to "#000000", "strokeOpacity" to 0.5,
        )
        val rect = shape(rectID, "rect", "Outlined", 20.0, 30.0, 100.0, 50.0, mapOf("strokes" to listOf(stroke)))
        // The parent's own border is discounted from left/top, as CSS places inside it.
        val objects = objectsOf(
            listOf(rect),
            board = mapOf(
                "strokes" to listOf(
                    mapOf(
                        "strokeStyle" to "solid", "strokeAlignment" to "inner", "strokeWidth" to 4,
                        "strokeColor" to "#cccccc", "strokeOpacity" to 1,
                    ),
                ),
            ),
        )
        assertEquals("2px solid #00000080", InspectCSS.value("border", rect, objects))
        assertEquals("16px", InspectCSS.value("left", rect, objects))
        assertEquals("26px", InspectCSS.value("top", rect, objects))
        // The stroke panel's rows ask the stroke itself.
        assertEquals(listOf("border-style", "border-width"), InspectCSS.strokeProperties(stroke))
        assertEquals("solid", InspectCSS.value("border-style", stroke, objects))
        assertEquals("2px", InspectCSS.value("border-width", stroke, objects))
        assertEquals("#00000080", InspectCSS.value("border-color", stroke, objects))

        val sides = stroke + ("strokeWidthTop" to 1)
        assertEquals(5, InspectCSS.strokeProperties(sides).size)
        assertEquals("1px", InspectCSS.value("border-block-start-width", sides, objects))
        assertEquals("2px", InspectCSS.value("border-inline-end-width", sides, objects))
    }

    /** A center stroke makes Penpot's code draw the shape as SVG: no border, no background. */
    @Test
    fun centerStrokeIsSVG() {
        val rect = shape(
            rectID, "rect", "Outlined", 20.0, 30.0, 100.0, 50.0,
            mapOf(
                "fills" to listOf(mapOf("fillColor" to "#ff0000", "fillOpacity" to 1)),
                "strokes" to listOf(
                    mapOf(
                        "strokeStyle" to "solid", "strokeAlignment" to "center", "strokeWidth" to 2,
                        "strokeColor" to "#000000", "strokeOpacity" to 1,
                    ),
                ),
            ),
        )
        val objects = objectsOf(listOf(rect))
        assertNull(InspectCSS.value("border", rect, objects))
        assertNull(InspectCSS.value("background", rect, objects))
        assertTrue(
            InspectCSS.stylesheet(listOf(rectID), objects, prelude = false).contains(
                """
                .outlined-0123456789ab > svg {
                  position: absolute;
                  top: 0px;
                  left: 0px;
                  transform: translate(0px,0px);
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun shadowsAndBlur() {
        val rect = shape(
            rectID, "rect", "Card", 20.0, 30.0, 100.0, 50.0,
            mapOf(
                "shadow" to listOf(
                    mapOf(
                        "style" to "drop-shadow", "offsetX" to 0, "offsetY" to 4, "blur" to 8, "spread" to 0,
                        "hidden" to false, "color" to mapOf("color" to "#000000", "opacity" to 0.2),
                    ),
                    // Penpot writes hidden shadows too.
                    mapOf(
                        "style" to "inner-shadow", "offsetX" to 1, "offsetY" to 2, "blur" to 3, "spread" to 1,
                        "hidden" to true, "color" to mapOf("color" to "#ffffff", "opacity" to 1),
                    ),
                ),
                "blur" to mapOf("type" to "layer-blur", "value" to 5, "hidden" to false),
            ),
        )
        val objects = objectsOf(listOf(rect))
        assertEquals(
            "0px 4px 8px 0px #00000033, inset 1px 2px 3px 1px #ffffffFF",
            InspectCSS.value("box-shadow", rect, objects),
        )
        assertEquals("blur(5px)", InspectCSS.value("filter", rect, objects))
        assertEquals(
            "  box-shadow: 0px 4px 8px 0px #00000033, inset 1px 2px 3px 1px #ffffffFF;\n  filter: blur(5px);",
            InspectCSS.declarations(listOf("box-shadow", "filter"), rect, objects),
        )
    }

    // MARK: - Layout

    private val flexID = "33333333-3333-4333-8333-000000000001"

    private val flexBoardShape: JSON
        get() = shape(
            flexID, "frame", "Toolbar", 10.0, 10.0, 300.0, 80.0,
            mapOf(
                "layout" to "flex", "layoutFlexDir" to "row", "layoutGap" to mapOf("rowGap" to 8, "columnGap" to 8),
                "layoutPadding" to mapOf("p1" to 16, "p2" to 24, "p3" to 16, "p4" to 24), "layoutAlignItems" to "center",
                "layoutJustifyContent" to "space-between", "layoutWrapType" to "nowrap",
                "layoutItemHSizing" to "fix", "layoutItemVSizing" to "auto",
                "fills" to listOf(mapOf("fillColor" to "#eeeeee", "fillOpacity" to 1)),
            ),
        )

    @Test
    fun flexBoard() {
        val flex = flexBoardShape
        val objects = objectsOf(listOf(flex))
        fun value(property: String) = InspectCSS.value(property, flex, objects)
        assertEquals("flex", value("display"))
        assertEquals("row", value("flex-direction"))
        assertEquals("8px", value("gap"), "equal gaps are one gap")
        assertNull(value("row-gap"))
        assertNull(value("column-gap"))
        assertEquals("16px 24px 16px 24px", value("padding"))
        assertEquals("16px", value("padding-block-start"))
        assertEquals("24px", value("padding-inline-end"))
        assertEquals("300px", value("width"))
        assertEquals("auto", value("height"), "a hugging layout")
        assertEquals("80px", value("min-height"))
        assertEquals("10px", value("left"))
        assertEquals("hidden", value("overflow"))
        assertEquals(
            """
            |  display: flex;
            |  flex-direction: row;
            |  flex-wrap: nowrap;
            |  align-items: center;
            |  justify-content: space-between;
            |  gap: 8px;
            |  padding-inline-start: 24px;
            |  padding-inline-end: 24px;
            |  padding-block-start: 16px;
            |  padding-block-end: 16px;
            """.trimMargin(),
            InspectCSS.declarations(InspectCSS.layoutProperties, flex, objects),
        )
        // The Code tab's root layout fills the page.
        val css = InspectCSS.stylesheet(listOf(flexID), objects, prelude = false)
        assertTrue(css.contains("  width: 100%;\n"), css)
        assertTrue(css.contains("  flex-grow: 1;\n"), css)
        assertFalse(css.contains("  height:"), css)
    }

    @Test
    fun flexChild() {
        val item = shape(
            rectID, "rect", "Item", 34.0, 26.0, 100.0, 40.0,
            mapOf(
                "layoutItemHSizing" to "fill", "layoutItemVSizing" to "fix",
                "layoutItemMargin" to mapOf("m1" to 0, "m2" to 4, "m3" to 0, "m4" to 4),
            ),
            parent = flexID,
        )
        val objects = objectsOf(listOf(flexBoardShape, item))
        fun value(property: String) = InspectCSS.value(property, item, objects)
        assertNull(value("left"), "the layout places it")
        assertNull(value("top"))
        assertNull(value("position"))
        assertNull(value("width"), "it fills along the row: flex: 1")
        assertEquals("40px", value("height"))
        assertEquals("1", value("flex"))
        assertEquals("0", value("flex-shrink"))
        assertEquals("0px 4px 0px 4px", value("margin"))
        assertEquals("4px", value("margin-inline-end"))
        assertNull(value("margin-block-start"))

        // Filling across a column is 100 %.
        val column = shape(
            "44444444-4444-4444-8444-000000000001", "frame", "Column", 0.0, 100.0, 200.0, 200.0,
            mapOf("layout" to "flex", "layoutFlexDir" to "column"),
        )
        val wide = shape(
            "55555555-5555-4555-8555-000000000001", "rect", "Wide", 0.0, 100.0, 200.0, 40.0,
            mapOf("layoutItemHSizing" to "fill", "layoutItemVSizing" to "fix"),
            parent = column["id"] as String,
        )
        val columnObjects = objectsOf(listOf(column, wide))
        assertEquals("100%", InspectCSS.value("width", wide, columnObjects))

        // An absolute child keeps its position.
        val pinned = shape(
            rectID, "rect", "Badge", 50.0, 20.0, 10.0, 10.0, mapOf("layoutItemAbsolute" to true), parent = flexID,
        )
        val pinnedObjects = objectsOf(listOf(flexBoardShape, pinned))
        assertEquals("40px", InspectCSS.value("left", pinned, pinnedObjects))
        assertEquals("absolute", InspectCSS.value("position", pinned, pinnedObjects))
    }

    @Test
    fun grid() {
        val gridID = "66666666-6666-4666-8666-000000000001"
        val grid = shape(
            gridID, "frame", "Grid", 0.0, 0.0, 300.0, 200.0,
            mapOf(
                "layout" to "grid", "layoutGridDir" to "column",
                "layoutGridRows" to listOf(mapOf("type" to "flex", "value" to 1), mapOf("type" to "fixed", "value" to 100)),
                "layoutGridColumns" to listOf(mapOf("type" to "percent", "value" to 50), mapOf("type" to "auto", "value" to 0)),
                "layoutGridCells" to mapOf(
                    "c1" to mapOf(
                        "id" to "c1", "row" to 1, "column" to 1, "rowSpan" to 1, "columnSpan" to 2,
                        "position" to "manual", "shapes" to listOf(rectID),
                        "alignSelf" to "auto", "justifySelf" to "center",
                    ),
                ),
            ),
        )
        val cell = shape(
            rectID, "rect", "Cell", 0.0, 0.0, 300.0, 100.0,
            mapOf("layoutItemHSizing" to "fix", "layoutItemVSizing" to "fix"), parent = gridID,
        )
        val objects = objectsOf(listOf(grid, cell))
        assertEquals("grid", InspectCSS.value("display", grid, objects))
        assertEquals("1fr 100px", InspectCSS.value("grid-template-rows", grid, objects))
        assertEquals("50% auto", InspectCSS.value("grid-template-columns", grid, objects))
        assertEquals("column", InspectCSS.value("grid-auto-flow", grid, objects))
        assertEquals("1 / 3", InspectCSS.value("grid-column", cell, objects))
        assertEquals("1", InspectCSS.value("grid-row", cell, objects))
        assertEquals("center", InspectCSS.value("justify-self", cell, objects))
        assertNull(InspectCSS.value("align-self", cell, objects))
    }

    // MARK: - Text

    @Test
    fun textRuns() {
        val textID = "77777777-7777-4777-8777-0123456789ab"
        fun run(text: String, weight: String, color: String, opacity: Double, spacing: String, extra: JSON = emptyMap()): JSON =
            mapOf(
                "text" to text, "fontId" to "gfont-inter", "fontFamily" to "Inter",
                "fontVariantId" to (if (weight == "400") "regular" else weight), "fontSize" to "24",
                "fontWeight" to weight, "fontStyle" to "normal", "lineHeight" to "1.5",
                "letterSpacing" to spacing,
                "fills" to listOf(mapOf("fillColor" to color, "fillOpacity" to opacity)),
            ) + extra
        val content = mapOf(
            "type" to "root", "verticalAlign" to "center",
            "children" to listOf(
                mapOf(
                    "type" to "paragraph-set",
                    "children" to listOf(
                        mapOf(
                            "type" to "paragraph", "lineHeight" to "1.5", "textAlign" to "left",
                            "children" to listOf(
                                run("Hello ", weight = "400", color = "#111111", opacity = 1.0, spacing = "0"),
                                run(
                                    "World", weight = "700", color = "#ff0000", opacity = 0.5, spacing = "0.5",
                                    extra = mapOf("textDecoration" to "underline"),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val text = shape(
            textID, "text", "Title", 20.0, 200.0, 120.0, 29.0, mapOf("growType" to "auto-width", "content" to content),
        )
        val objects = objectsOf(listOf(text))
        assertNull(InspectCSS.value("width", text, objects), "auto width: no width")
        assertEquals("29px", InspectCSS.value("height", text, objects))
        assertEquals(
            """
            /* Title */
            .title-0123456789ab {
              position: absolute;
              left: 20px;
              top: 200px;
              height: 29px;
            }
            .title-0123456789ab .root-0 {
              display: flex;
              white-space: break-spaces;
              align-items: center;
            }
            .title-0123456789ab .root-0-paragraph-set-0 {
              display: inline-flex;
              flex-direction: column;
              justify-content: inherit;
              margin-right: 1px;
              vertical-align: top;
            }
            .title-0123456789ab .root-0-paragraph-set-0-paragraph-0 {
              font-size: 0;
              line-height: 1.5;
              margin: 0;
              text-align: left;
            }
            .title-0123456789ab .root-0-paragraph-set-0-paragraph-0-text-0 {
              font-size: 24px;
              color: rgba(17, 17, 17, 1);
              caret-color: rgba(17, 17, 17, 1);
              overflow-wrap: initial;
              line-break: auto;
              white-space: pre;
              text-rendering: geometricPrecision;
              letter-spacing: 0px;
              font-family: "Inter";
              font-style: normal;
              font-weight: 400;
            }
            .title-0123456789ab .root-0-paragraph-set-0-paragraph-0-text-1 {
              text-decoration: underline;
              font-size: 24px;
              color: rgba(255, 0, 0, 0.5);
              caret-color: rgba(255, 0, 0, 0.5);
              overflow-wrap: initial;
              line-break: auto;
              white-space: pre;
              text-rendering: geometricPrecision;
              letter-spacing: 0.5px;
              font-family: "Inter";
              font-style: normal;
              font-weight: 700;
            }
            """.trimIndent(),
            InspectCSS.stylesheet(listOf(textID), objects, prelude = false),
        )
    }

    // MARK: - Gradients and images

    @Test
    fun gradientAndImageFills() {
        val stops = listOf(
            mapOf("color" to "#ff0000", "opacity" to 1, "offset" to 0),
            mapOf("color" to "#0000ff", "opacity" to 0.5, "offset" to 0.57),
            mapOf("color" to "#00ff00", "opacity" to 1, "offset" to 1),
        )
        fun fill(gradientType: String): JSON = mapOf(
            "fillOpacity" to 1,
            "fillColorGradient" to mapOf(
                "type" to gradientType, "startX" to 0.5, "startY" to 0,
                "endX" to 0.5, "endY" to 1, "width" to 1, "stops" to stops,
            ),
        )
        // Without a box (no selrect) the points are relative to 1×1; offsets rounded to 2 decimals.
        assertEquals(
            "linear-gradient(180deg, rgba(255, 0, 0, 1) 0%,rgba(0, 0, 255, 0.5) 57%,rgba(0, 255, 0, 1) 100%)",
            InspectCSS.value("background", mapOf("fills" to listOf(fill("linear"))), emptyMap()),
        )
        assertEquals(
            "radial-gradient(ellipse 100% 100% at 50% 0%, rgba(255, 0, 0, 1) 0%,rgba(0, 0, 255, 0.5) 57%,rgba(0, 255, 0, 1) 100%)",
            InspectCSS.value("background", mapOf("fills" to listOf(fill("radial"))), emptyMap()),
        )

        val server = "https://penpot.test"
        val image = mapOf("id" to "img1", "width" to 10, "height" to 10, "mtype" to "image/png")
        assertEquals(
            "url(https://penpot.test/assets/by-file-media-id/img1) no-repeat center center / cover",
            InspectCSS.value(
                "background", mapOf("fills" to listOf(mapOf("fillImage" to image, "fillOpacity" to 1))),
                emptyMap(), server = server,
            ),
        )
        assertEquals(
            "linear-gradient(180deg, rgba(255, 255, 255, 0.5) 0%,rgba(255, 255, 255, 0.5) 0%), " +
                "url(https://penpot.test/assets/by-file-media-id/img1) no-repeat center center / cover",
            InspectCSS.value(
                "background", mapOf("fills" to listOf(mapOf("fillImage" to image, "fillOpacity" to 0.5))),
                emptyMap(), server = server,
            ),
        )
    }


    /**
     * Expected values from Penpot's `uc/gradient->css` and `style-css` (penpot/penpot@develop,
     * run in its frontend).
     */
    @Test
    fun gradientGeometryAndBorderImage() {
        val stops = listOf(
            mapOf("color" to "#ff0000", "opacity" to 1, "offset" to 0),
            mapOf("color" to "#0000ff", "opacity" to 0.5, "offset" to 0.57),
            mapOf("color" to "#00ff00", "opacity" to 1, "offset" to 1),
        )
        fun gradient(type: String, sx: Double, sy: Double, ex: Double, ey: Double, width: Double = 1.0): JSON =
            mapOf("type" to type, "startX" to sx, "startY" to sy, "endX" to ex, "endY" to ey, "width" to width, "stops" to stops)
        assertEquals(
            "linear-gradient(116.57deg, rgba(255, 0, 0, 1) 0%,rgba(0, 0, 255, 0.5) 57%,rgba(0, 255, 0, 1) 100%)",
            InspectCSS.gradient(gradient("linear", 0.0, 0.0, 1.0, 1.0), 200.0, 100.0),
        )
        assertEquals(
            "linear-gradient(14.04deg, rgba(255, 0, 0, 1) 10.91%,rgba(0, 0, 255, 0.5) 54.95%,rgba(0, 255, 0, 1) 88.18%)",
            InspectCSS.gradient(gradient("linear", 0.2, 0.9, 0.7, 0.1), 120.0, 300.0),
        )
        // A negative width reflects the ellipse: same size.
        assertEquals(
            "radial-gradient(ellipse 50% 120% at 50% 50%, rgba(255, 0, 0, 1) 0%,rgba(0, 0, 255, 0.5) 57%,rgba(0, 255, 0, 1) 100%)",
            InspectCSS.gradient(gradient("radial", 0.5, 0.5, 1.0, 0.5, width = -0.6), 200.0, 100.0),
        )
        assertEquals(
            "radial-gradient(ellipse 140.36% 70.18% at 30% 20%, rgba(255, 0, 0, 1) 0%,rgba(0, 0, 255, 0.5) 57%,rgba(0, 255, 0, 1) 100%)",
            InspectCSS.gradient(gradient("radial", 0.3, 0.2, 0.4, 0.9, width = 2.0), 80.0, 160.0),
        )

        // A fill's gradient is relative to the shape's box.
        val box = box(0.0, 0.0, 200.0, 100.0)
        val radialFill = mapOf(
            "fillOpacity" to 1,
            "fillColorGradient" to mapOf(
                "type" to "radial", "startX" to 0.5, "startY" to 0.5, "endX" to 0.5, "endY" to 1, "width" to 1,
                "stops" to listOf(
                    mapOf("color" to "#ffffff", "opacity" to 1, "offset" to 0),
                    mapOf("color" to "#000000", "opacity" to 1, "offset" to 1),
                ),
            ),
        )
        assertEquals(
            "radial-gradient(ellipse 50% 50% at 50% 50%, rgba(255, 255, 255, 1) 0%,rgba(0, 0, 0, 1) 100%)",
            InspectCSS.value("background", mapOf("type" to "rect", "selrect" to box, "fills" to listOf(radialFill)), emptyMap()),
        )

        // A gradient stroke: a transparent border and the gradient as `border-image`…
        val stroke = mapOf(
            "strokeWidth" to 2, "strokeOpacity" to 1, "strokeAlignment" to "inner", "strokeStyle" to "solid",
            "strokeColorGradient" to mapOf(
                "type" to "linear", "startX" to 0, "startY" to 0, "endX" to 1, "endY" to 1, "width" to 1,
                "stops" to listOf(
                    mapOf("color" to "#ff0000", "opacity" to 1, "offset" to 0),
                    mapOf("color" to "#0000ff", "opacity" to 0.5, "offset" to 1),
                ),
            ),
        )
        val rect = mapOf(
            "type" to "rect", "selrect" to box, "strokes" to listOf(stroke), "r1" to 0, "r2" to 0, "r3" to 0, "r4" to 0,
        )
        assertEquals("2px solid transparent", InspectCSS.value("border", rect, emptyMap()))
        assertEquals(
            "linear-gradient(116.57deg, rgba(255, 0, 0, 1) 0%,rgba(0, 0, 255, 0.5) 100%) 1",
            InspectCSS.value("border-image", rect, emptyMap()),
        )
        // …unless it can't draw it (round corners, a dashed line): then the shape is SVG.
        assertNull(InspectCSS.value("border", rect + ("r2" to 3), emptyMap()))
        assertNull(InspectCSS.value("border-image", rect + ("strokes" to listOf(stroke + ("strokeStyle" to "dashed"))), emptyMap()))
        // A solid color keeps its border, and no border-image.
        val solid = mapOf(
            "type" to "rect", "selrect" to box,
            "strokes" to listOf(
                mapOf(
                    "strokeWidth" to 2, "strokeOpacity" to 1, "strokeAlignment" to "inner",
                    "strokeStyle" to "solid", "strokeColor" to "#ff0000",
                ),
            ),
        )
        assertEquals("2px solid #ff0000FF", InspectCSS.value("border", solid, emptyMap()))
        assertNull(InspectCSS.value("border-image", solid, emptyMap()))
    }

    // MARK: - Names and numbers

    @Test
    fun humanizedAndSelectors() {
        assertEquals("Width", InspectCSS.humanized("width"))
        assertEquals("Border radius", InspectCSS.humanized("border-radius"))
        assertEquals("Padding inline start", InspectCSS.humanized("padding-inline-start"))

        val id = "88888888-8888-4888-8888-0123456789ab"
        assertEquals("my-button-0123456789ab", InspectCSS.selector(mapOf("name" to "My Button 2", "id" to id)))
        assertEquals("c-1st-item-0123456789ab", InspectCSS.selector(mapOf("name" to "1st item", "id" to id)))
        assertEquals("i-phone-15-0123456789ab", InspectCSS.selector(mapOf("name" to "iPhone 15 Pro", "id" to id)))
        assertEquals("ncode-0123456789ab", InspectCSS.selector(mapOf("name" to "Ünïcode ✓", "id" to id)))
    }

    @Test
    fun javaScriptNumbers() {
        assertEquals("100", InspectCSS.js(100.0))
        assertEquals("0.5", InspectCSS.js(0.5))
        assertEquals("0.30000000000000004", InspectCSS.js(0.1 + 0.2))
        assertEquals("0.00001", InspectCSS.js(0.00001))
        assertEquals("1e-7", InspectCSS.js(1e-7))
        assertEquals("10.46px", InspectCSS.pixels(10.456))
        assertEquals("-2.5px", InspectCSS.pixels(-2.5))
        assertEquals(-2.0, InspectCSS.jsRound(-2.5))
        assertEquals("0.5", InspectCSS.formatNumber(0.5))
        assertEquals("1", InspectCSS.formatNumber(1.0))
    }
}
