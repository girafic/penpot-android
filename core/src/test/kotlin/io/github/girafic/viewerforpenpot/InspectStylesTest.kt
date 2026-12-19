package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.inspect.InspectCSS
import io.github.girafic.viewerforpenpot.inspect.InspectStyles
import io.github.girafic.viewerforpenpot.inspect.InspectStyles.PanelKind
import io.github.girafic.viewerforpenpot.model.FileAssets
import io.github.girafic.viewerforpenpot.model.LibraryComponent
import io.github.girafic.viewerforpenpot.model.TokenLibrary
import io.github.girafic.viewerforpenpot.svg.JSON
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Penpot's Inspect Styles tab ([InspectStyles]), the iOS app's `InspectStylesTests`. The
 * stroke shorthands and a color row's copied text were checked against Penpot's frontend
 * (`generate-stroke-shorthand`, `clipboard-value`, penpot/penpot@develop).
 */
class InspectStylesTest {
    private val root = InspectCSS.ROOT_ID
    private val box: JSON = mapOf("x" to 0, "y" to 0, "width" to 200, "height" to 100)

    private fun objects(shapes: List<JSON>, board: JSON = emptyMap()): Map<String, JSON> {
        val boardShape = mapOf(
            "id" to "board", "type" to "frame", "name" to "Board", "parentId" to root, "frameId" to root,
            "selrect" to mapOf("x" to 0, "y" to 0, "width" to 400, "height" to 300),
            "shapes" to shapes.map { it["id"] as String },
        ) + board
        return mapOf(
            root to mapOf("id" to root, "type" to "frame", "parentId" to root, "shapes" to listOf("board")),
            "board" to boardShape,
        ) + shapes.associateBy { it["id"] as String }
    }

    private fun panels(
        id: String, objects: Map<String, JSON>, context: InspectStyles.Context = InspectStyles.Context(),
        format: InspectCSS.ColorFormat = InspectCSS.ColorFormat.Hex,
    ) = InspectStyles.panels(id, objects, context, format, "https://penpot.test")

    private fun token(name: String, resolved: String, type: String = "color") = InspectStyles.Token(name, type, resolved)

    @Test
    fun rectangleGetsPenpotsPanelsWithItsTokens() {
        val context = InspectStyles.Context(
            tokens = mapOf("color.primary" to token("color.primary", "#6911D4"),
                "radius.md" to token("radius.md", "8", type = "borderRadius")),
            activeThemes = listOf("Light"), activeSets = listOf("core", "light"),
        )
        val rect = mapOf(
            "id" to "r", "type" to "rect", "name" to "Card", "parentId" to "board", "frameId" to "board",
            "selrect" to box, "opacity" to 1, "r1" to 8, "r2" to 8, "r3" to 8, "r4" to 8,
            "fills" to listOf(mapOf("fillColor" to "#6911d4", "fillOpacity" to 1), mapOf("fillColor" to "#ffffff", "fillOpacity" to 0.5)),
            "appliedTokens" to mapOf("fill" to "color.primary", "r1" to "radius.md"),
        )
        val result = panels("r", objects(listOf(rect)), context)
        assertEquals(listOf(PanelKind.Token, PanelKind.Visibility, PanelKind.Geometry, PanelKind.Fill), result.map { it.kind })
        assertEquals(listOf("Light", "core, light"), result[0].groups[0].map { it.detail })

        val geometry = result[2]
        assertEquals("border-radius: 8px 8px 8px 8px;", geometry.shorthand, "as Penpot writes it")
        val radius = geometry.groups[0].first { it.term == "Border start start radius" }
        assertEquals("radius.md", radius.detail, "a token shows its name")
        assertEquals("radius.md", radius.copy, "and copies it")
        assertEquals("8", radius.token?.resolved)
        val width = geometry.groups[0].first { it.term == "Width" }
        assertEquals("200px", width.detail)
        assertEquals("width: 200px;", width.copy)

        // The fill token counts on the first fill, which it resolves to (case aside).
        val fills = result[3].groups[0]
        assertEquals(listOf("Background", "Background"), fills.map { it.term })
        assertEquals("color.primary", fills[0].token?.name)
        assertNull(fills[1].token)
        assertEquals("#ffffff 50%", fills[1].detail)
        assertEquals("background: #ffffff80;", fills[1].copy)
        assertEquals("background-color: #6911d4FF; background-color: #ffffff80;", result[3].shorthand)
    }

    @Test
    fun colorSpacesAndColorRowCopies() {
        val rect = mapOf("id" to "r", "type" to "rect", "parentId" to "board", "frameId" to "board", "selrect" to box,
            "fills" to listOf(mapOf("fillColor" to "#ff0000", "fillOpacity" to 0.5)))
        val rgba = panels("r", objects(listOf(rect)), format = InspectCSS.ColorFormat.Rgba).first { it.kind == PanelKind.Fill }.groups[0][0]
        assertEquals("rgba(255, 0, 0, 0.5)", rgba.detail)
        assertEquals("background: rgba(255, 0, 0, 0.5);", rgba.copy)
        val hsla = panels("r", objects(listOf(rect)), format = InspectCSS.ColorFormat.Hsla).first { it.kind == PanelKind.Fill }.groups[0][0]
        assertEquals("background: hsla(0, 100%, 50%, 0.5);", hsla.copy)
        // Penpot's css-term turns every capital into a dash.
        assertEquals("font--color", InspectStyles.cssTerm("Font Color"))
        assertEquals("background", InspectStyles.cssTerm("Background"))
        assertEquals("border-color", InspectStyles.cssTerm("Border color"))
    }

    @Test
    fun strokeShorthandsMatchPenpot() {
        val gradient = mapOf("type" to "linear", "startX" to 0, "startY" to 0, "endX" to 1, "endY" to 1, "width" to 1,
            "stops" to listOf(mapOf("color" to "#000000", "opacity" to 1, "offset" to 0),
                mapOf("color" to "#ffffff", "opacity" to 1, "offset" to 1)))
        val rect = mapOf(
            "id" to "r", "type" to "rect", "parentId" to "board", "frameId" to "board", "selrect" to box,
            "strokes" to listOf(
                mapOf("strokeWidth" to 2, "strokeStyle" to "solid", "strokeAlignment" to "inner",
                    "strokeColor" to "#ff0000", "strokeOpacity" to 0.5),
                mapOf("strokeWidth" to 1, "strokeStyle" to "dashed", "strokeAlignment" to "center",
                    "strokeColorGradient" to gradient)),
        )
        val stroke = panels("r", objects(listOf(rect))).first { it.kind == PanelKind.Stroke }
        assertEquals(
            "border: 2px solid #ff000080; border-image: linear-gradient(116.57deg, rgba(0, 0, 0, 1) 0%,rgba(255, 255, 255, 1) 100%) 100 / 1px;",
            stroke.shorthand,
        )
        assertEquals(2, stroke.groups.size)
        assertEquals(listOf("Border color", "Border style", "Border width"), stroke.groups[0].map { it.term })
        assertEquals("solid", stroke.groups[0][1].detail)

        val sides = mapOf(
            "id" to "s", "type" to "rect", "parentId" to "board", "frameId" to "board", "selrect" to box,
            "strokes" to listOf(mapOf("strokeWidth" to 2, "strokeWidthTop" to 1, "strokeWidthRight" to 2,
                "strokeWidthBottom" to 3, "strokeWidthLeft" to 4, "strokeStyle" to "solid", "strokeAlignment" to "inner",
                "strokeColor" to "#00ff00", "strokeOpacity" to 1)),
            "appliedTokens" to mapOf("strokeWidthTop" to "border.thin"),
        )
        val context = InspectStyles.Context(tokens = mapOf("border.thin" to token("border.thin", "1", type = "borderWidth")))
        val perSide = panels("s", objects(listOf(sides)), context, InspectCSS.ColorFormat.Rgba).first { it.kind == PanelKind.Stroke }
        assertEquals(
            "border: 2px solid rgba(0, 255, 0, 1); border-block-start-width: 1px; border-inline-end-width: 2px; " +
                "border-block-end-width: 3px; border-inline-start-width: 4px;",
            perSide.shorthand,
        )
        assertEquals(
            listOf("Border color", "Border style", "Border block start width", "Border inline end width",
                "Border block end width", "Border inline start width"),
            perSide.groups[0].map { it.term },
        )
        assertEquals("border.thin", perSide.groups[0][2].token?.name, "a side's own token")
    }

    @Test
    fun textBlocksAndTheirShorthand() {
        val context = InspectStyles.Context(
            tokens = mapOf("font.body" to token("font.body", "16", type = "fontSizes")),
            typographyName = { id, _ -> if (id == "typo-1") "Body / Regular" else null },
        )
        val leaf = mapOf("text" to "Hello", "fontId" to "gfont-work-sans", "fontFamily" to "Work Sans",
            "fontSize" to "16", "fontWeight" to "500", "lineHeight" to "1.5", "typographyRefId" to "typo-1",
            "fills" to listOf(mapOf("fillColor" to "#333333", "fillOpacity" to 1)))
        val plain = mapOf("text" to "World")
        val text = mapOf(
            "id" to "t", "type" to "text", "parentId" to "board", "frameId" to "board", "selrect" to box,
            "appliedTokens" to mapOf("fontSize" to "font.body"),
            "content" to mapOf("type" to "root", "children" to listOf(mapOf("type" to "paragraph-set", "children" to listOf(
                mapOf("type" to "paragraph", "children" to listOf(leaf)),
                mapOf("type" to "paragraph", "listStyleType" to "disc", "children" to listOf(plain)),
            )))),
        )
        val result = panels("t", objects(listOf(text)), context)
        // The app's own contrast check follows Penpot's text panel.
        assertEquals(listOf(PanelKind.Geometry, PanelKind.Text, PanelKind.Contrast), result.map { it.kind })
        val panel = result[1]
        assertEquals(2, panel.groups.size)
        val first = panel.groups[0]
        assertEquals(
            listOf("Font Color", "Typography", "Font Family", "Font Style", "Font Size", "Font Weight", "Line Height",
                "Letter Spacing", "Text Decoration", "Text Transform", ""),
            first.map { it.term },
        )
        assertEquals("Body / Regular", first[1].detail)
        assertEquals("font-family: \"Work Sans\";", first[2].copy)
        assertEquals("font.body", first[4].detail)
        assertEquals("Hello", first.last().detail)
        // Penpot's defaults under the second block; its list style.
        val second = panel.groups[1]
        assertEquals("Source Sans Pro", second.first { it.term == "Font Family" }.detail)
        assertEquals("list-style-type: disc;", second.first { it.term == "List Style" }.copy)
        assertEquals("font:normal none 500 16/1.5 \"Work Sans\";font:normal none 400 14/1.2 \"sourcesanspro\";", panel.shorthand)
    }

    @Test
    fun variantContainerListsItsPropertiesValues() {
        fun component(id: String, properties: List<Pair<String, String>>) = LibraryComponent(
            id = id, name = id, variantId = "set",
            variantProperties = properties.map { LibraryComponent.VariantProperty(it.first, it.second) },
        )
        val context = InspectStyles.Context(components = mapOf(
            "a" to component("a", listOf("Size" to "S", "State" to "Default")),
            "b" to component("b", listOf("Size" to "L", "State" to "Default")),
            "c" to component("c", listOf("Size" to "S", "State" to "")),
        ))
        val set = mapOf("id" to "set", "type" to "frame", "parentId" to "board", "frameId" to "board", "selrect" to box,
            "isVariantContainer" to true, "shapes" to listOf("va", "vb"))
        val a = mapOf("id" to "va", "type" to "frame", "parentId" to "set", "frameId" to "set", "selrect" to box, "componentId" to "a")
        val b = mapOf("id" to "vb", "type" to "frame", "parentId" to "set", "frameId" to "set", "selrect" to box, "componentId" to "b")
        val copy = mapOf("id" to "copy", "type" to "frame", "parentId" to "board", "frameId" to "board", "selrect" to box,
            "componentId" to "c")
        val all = objects(listOf(set, a, b, copy))
        val container = panels("set", all, context)
        assertEquals(PanelKind.Variant, container.first().kind)
        // The variants in the container's order, the topmost first.
        assertEquals(listOf("L, S", "Default"), container.first().groups[0].map { it.detail })
        assertEquals(listOf("S", "--"), panels("copy", all, context).first().groups[0].map { it.detail })
    }

    @Test
    fun shadowAndBlur() {
        val rect = mapOf(
            "id" to "r", "type" to "rect", "parentId" to "board", "frameId" to "board", "selrect" to box,
            "shadow" to listOf(mapOf("style" to "drop-shadow", "offsetX" to 0, "offsetY" to 2, "blur" to 4, "spread" to 0,
                "color" to mapOf("color" to "#000000", "opacity" to 0.2))),
            "blur" to mapOf("type" to "layer-blur", "value" to 3),
        )
        val result = panels("r", objects(listOf(rect)))
        val shadow = result.first { it.kind == PanelKind.Shadow }
        assertEquals(listOf("Shadow Color", "Drop shadow"), shadow.groups[0].map { it.term })
        assertEquals("0px 2px 4px 0px", shadow.groups[0][1].detail)
        assertEquals("box-shadow: 0px 2px 4px 0px #00000033;", shadow.groups[0][1].copy)
        assertEquals("box-shadow: 0px 2px 4px 0px #00000033;", shadow.shorthand)
        assertEquals(listOf("filter: blur(3px);"), result.first { it.kind == PanelKind.Blur }.groups[0].map { it.copy })
    }

    @Test
    fun flexElementAndLayout() {
        val board = mapOf("layout" to "flex", "layoutFlexDir" to "row",
            "layoutGap" to mapOf("rowGap" to 4, "columnGap" to 8),
            "layoutPadding" to mapOf("p1" to 10, "p2" to 10, "p3" to 10, "p4" to 10),
            "appliedTokens" to mapOf("p1" to "space.md"))
        val child = mapOf("id" to "c", "type" to "rect", "parentId" to "board", "frameId" to "board", "selrect" to box,
            "layoutItemHSizing" to "fill", "layoutItemMargin" to mapOf("m1" to 2, "m2" to 0, "m3" to 0, "m4" to 0))
        val context = InspectStyles.Context(tokens = mapOf("space.md" to token("space.md", "10", type = "spacing")))
        val all = objects(listOf(child), board)
        val layout = panels("board", all, context).first { it.kind == PanelKind.Layout }
        assertEquals("flex", layout.groups[0].first { it.term == "Display" }.detail)
        assertEquals("space.md", layout.groups[0].first { it.term == "Padding block start" }.token?.name)
        assertNotNull(layout.shorthand)
        val element = panels("c", all).first { it.kind == PanelKind.FlexElement }
        assertEquals("1", element.groups[0].first { it.term == "Flex" }.detail)
        assertTrue(element.shorthand.orEmpty().endsWith(" flex: 1 0 0;"), element.shorthand)
    }

    /**
     * A theme picked in the token view: its sets resolve the tokens, while a fill's color token
     * is still matched under the file's own themes.
     */
    @Test
    fun themesPickedInTheTokenView() {
        val light = TokenLibrary.TokenSet("light", listOf(TokenLibrary.Token("bg", "color", "#ffffff")))
        val dark = TokenLibrary.TokenSet("dark", listOf(TokenLibrary.Token("bg", "color", "#000000")))
        val library = TokenLibrary(
            sets = listOf(light, dark),
            themes = listOf(TokenLibrary.Theme("Light", "Mode", listOf("light")), TokenLibrary.Theme("Dark", "Mode", listOf("dark"))),
            activeThemes = listOf("Mode/Light"), activeSets = listOf("light"),
        )
        assertEquals(listOf("Mode"), library.themeGroups.map { it.first })
        assertEquals(listOf("Light", "Dark"), library.themeGroups[0].second.map { it.name })
        val switched = library.activating(listOf("Mode/Dark"))
        assertEquals(listOf("dark"), switched.activeSets)
        assertEquals("#000000", switched.resolver(null).tokens["bg"]?.value)

        val context = InspectStyles.Context.of(FileAssets(tokens = library), listOf("Mode/Dark"))
        assertEquals(listOf("Dark"), context.activeThemes)
        val rect = mapOf("id" to "r", "type" to "rect", "parentId" to "board", "frameId" to "board", "selrect" to box,
            "fills" to listOf(mapOf("fillColor" to "#ffffff", "fillOpacity" to 1)), "appliedTokens" to mapOf("fill" to "bg"))
        val fill = panels("r", objects(listOf(rect)), context).first { it.kind == PanelKind.Fill }.groups[0][0]
        assertEquals("bg", fill.token?.name, "the token is the fill's under the file's own theme")
        assertEquals("#000000", fill.token?.resolved, "and resolves under the one picked")
    }
}
