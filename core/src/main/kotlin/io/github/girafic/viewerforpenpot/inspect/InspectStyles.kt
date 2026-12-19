package io.github.girafic.viewerforpenpot.inspect

import io.github.girafic.viewerforpenpot.model.FileAssets
import io.github.girafic.viewerforpenpot.model.LibraryComponent
import io.github.girafic.viewerforpenpot.model.TokenLibrary
import io.github.girafic.viewerforpenpot.svg.JSON

private typealias K = InspectStyles.PanelKind

/**
 * Penpot's Inspect "Styles" tab (`ui/inspect/styles.cljs`, the default since Penpot 2.12:
 * the `inspect-styles` flag), ported from the iOS app's `InspectStyles`: for one shape, the
 * panels its type gets (`type->panel-group`), each a box of rows, with the design tokens
 * applied to the shape.
 *
 * A row is what Penpot's `properties-row*` and `color-properties-row*` show: a term, the value
 * (the token's name where a token is applied) and what tapping it copies: the token's name, a
 * library color's name, else the CSS declaration (`get-css-property`). A panel may carry
 * Penpot's CSS shorthand. Values come from [InspectCSS].
 *
 * Rules ported as they are: a fill's or a stroke's color token counts only on the first one
 * and only when it resolves to that color (under the file's own themes); a text block's color
 * takes the fill token as it is; a color row copies `<term>: <value>;` with the term made
 * CSS-like as Penpot does it (so "font--color"); only the file's own components make a
 * variant; the text shorthand writes the stored family and size.
 *
 * Deliberate differences, as on iOS: RGBA and HSLA colors show their CSS value; a library
 * color or typography the app doesn't know shows its value; an SVG attribute copies
 * `name: value;`.
 */
object InspectStyles {
    enum class PanelKind {
        Token, Variant, Geometry, Fill, Stroke, Text, Contrast, Shadow, Blur, Layout,
        FlexElement, GridElement, LayoutElement, Visibility, Svg,
    }

    /** A design token applied to the shape, as the active sets resolve it. */
    data class Token(val name: String, val type: String, val resolved: String)

    data class Row(
        /** Penpot's term: CSS-like and English, as in Penpot. */
        val term: String,
        val detail: String,
        /** What a tap copies; null for rows Penpot doesn't let one copy. */
        val copy: String? = null,
        val token: Token? = null,
        /** A color's swatch beside the value. */
        val swatch: InspectBoard.Paint? = null,
        /** A text block's text, in its own box. */
        val isText: Boolean = false,
        /** A check passed or failed ([InspectContrast]'s WCAG levels). */
        val verdict: Boolean? = null,
        /** A second line beneath the value, as a token's resolved value has. */
        val note: String? = null,
    )

    data class Panel(
        val kind: PanelKind,
        /** Penpot's CSS shorthand for the whole panel, behind its copy button. */
        val shorthand: String? = null,
        /** The rows, in groups (a fill, a stroke, a shadow, a text block each). */
        val groups: List<List<Row>>,
    )

    /** What the panels read beyond the shape: the file's tokens and library. */
    class Context(
        /** The active sets' tokens, resolved, by name. */
        val tokens: Map<String, Token> = emptyMap(),
        /**
         * The tokens under the file's own themes, where other ones were picked in the token
         * view: a color token belongs to a fill when it resolves to that color there.
         */
        val ownTokens: Map<String, Token>? = null,
        val activeThemes: List<String> = emptyList(),
        val activeSets: List<String> = emptyList(),
        /** The file's own components by id (Penpot looks a variant up in the file). */
        val components: Map<String, LibraryComponent> = emptyMap(),
        /** A library color's name: its id and file. */
        val colorName: (String, String?) -> String? = { _, _ -> null },
        /** A library typography's name: its id and file. */
        val typographyName: (String, String?) -> String? = { _, _ -> null },
        /** Penpot's localized words: "Linear gradient", "Radial gradient", "Image", "Active themes", "Active sets". */
        val words: Words = Words(),
    ) {
        companion object {
            /**
             * The context of a file's library: its tokens resolved against the active sets,
             * or against the sets of [themes] where those were picked in the token view.
             */
            fun of(
                assets: FileAssets?, themes: List<String>? = null,
                colorName: (String, String?) -> String? = { _, _ -> null },
                typographyName: (String, String?) -> String? = { _, _ -> null },
            ): Context {
                val components = assets?.components.orEmpty().associateBy { it.id }
                val own = assets?.tokens ?: return Context(components = components, colorName = colorName, typographyName = typographyName)
                val library = themes?.let(own::activating) ?: own
                return Context(
                    tokens = resolved(library),
                    ownTokens = if (themes != null) resolved(own) else null,
                    activeThemes = library.activeThemes.mapNotNull { id -> library.themes.firstOrNull { it.id == id }?.name },
                    activeSets = library.sets.filter(library::isActive).map { it.name },
                    components = components, colorName = colorName, typographyName = typographyName,
                )
            }

            private fun resolved(library: TokenLibrary): Map<String, Token> {
                val resolver = library.resolver(null)
                return resolver.tokens.values.associate { token ->
                    token.name to Token(token.name, token.type, resolver.resolve(token) ?: token.value)
                }
            }
        }

        fun with(words: Words) = Context(tokens, ownTokens, activeThemes, activeSets, components, colorName, typographyName, words)
    }

    data class Words(
        val linearGradient: String = "Linear gradient",
        val radialGradient: String = "Radial gradient",
        val image: String = "Image",
        val activeThemes: String = "Active themes",
        val activeSets: String = "Active sets",
        val background: String = "Background",
        val imageBehind: String = "An image lies behind the text: its contrast can't be measured.",
        val contrastRatio: String = "Contrast ratio",
        val largeText: String = "Large text",
        val passes: String = "Passes",
        val fails: String = "Fails",
        /** "At least %s". */
        val atLeast: String = "At least %s",
    )

    /** The Styles tab of the shape [id]. */
    fun panels(
        id: String, objects: Map<String, JSON>, context: Context,
        format: InspectCSS.ColorFormat, server: String?,
    ): List<Panel> {
        val shape = objects[id] ?: return emptyList()
        val writer = Writer(objects, context, format, server)
        val panels = mutableListOf<Panel>()
        if (context.activeThemes.isNotEmpty() || context.activeSets.isNotEmpty()) {
            val rows = buildList {
                if (context.activeThemes.isNotEmpty()) add(Row(context.words.activeThemes, context.activeThemes.joinToString(", ")))
                if (context.activeSets.isNotEmpty()) add(Row(context.words.activeSets, context.activeSets.joinToString(", ")))
            }
            panels += Panel(PanelKind.Token, groups = listOf(rows))
        }
        for (kind in writer.panelGroup(shape)) writer.panel(kind, shape)?.let(panels::add)
        return panels
    }

    /** The library files the shape's colors and typographies come from (their `…RefFile`). */
    fun referencedFiles(shape: JSON): Set<String> {
        val files = mutableSetOf<String>()
        fun walk(value: Any?) {
            when (value) {
                is Map<*, *> -> for ((key, child) in value) {
                    if (key is String && (key.endsWith("RefFile") || key == "refFile") && child is String) files += child
                    else walk(child)
                }
                is List<*> -> value.forEach(::walk)
            }
        }
        walk(shape)
        return files
    }

    /** `layout-element-properties`. */
    val layoutElementProperties = listOf(
        "margin-block-start", "margin-block-end", "margin-inline-start", "margin-inline-end",
        "max-block-size", "min-block-size", "max-inline-size", "min-inline-size",
        "align-self", "justify-self", "flex-shrink", "flex", "grid-column", "grid-row",
    )

    /** Penpot's `css-term` of a color row: spaces and capitals become dashes ("Font Color" → "font--color"). */
    fun cssTerm(term: String): String {
        val dashed = buildString {
            for (character in term.replace(" ", "-")) {
                if (character in 'A'..'Z') append('-')
                append(character)
            }
        }.lowercase()
        return dashed.removePrefix("-")
    }
}

// Panels

private class Writer(
    val objects: Map<String, JSON>,
    val context: InspectStyles.Context,
    val format: InspectCSS.ColorFormat,
    val server: String?,
) {
    private val base: String get() = server?.trimEnd('/') ?: ""

    /** `type->panel-group` for `get-shape-type`. */
    fun panelGroup(shape: JSON): List<InspectStyles.PanelKind> {
        val component = (shape["componentId"] as? String)?.let { context.components[it] }
        if (shape["isVariantContainer"] == true || component?.variantId != null) {
            return listOf(K.Variant, K.Geometry, K.Fill, K.Stroke, K.Shadow, K.Blur, K.Layout, K.LayoutElement)
        }
        return when (shape["type"] as? String) {
            "frame" -> listOf(K.Visibility, K.Geometry, K.Fill, K.Stroke, K.Shadow, K.Blur, K.Layout, K.LayoutElement)
            "group" -> listOf(K.Visibility, K.Geometry, K.Svg, K.LayoutElement)
            "rect", "circle", "path" -> listOf(K.Visibility, K.Geometry, K.Fill, K.Stroke, K.Shadow, K.Blur, K.Svg, K.LayoutElement)
            "text" -> listOf(K.Visibility, K.Geometry, K.Text, K.Contrast, K.Shadow, K.Blur, K.Stroke, K.LayoutElement)
            else -> emptyList()
        }
    }

    fun panel(kind: InspectStyles.PanelKind, shape: JSON): InspectStyles.Panel? = when (kind) {
        InspectStyles.PanelKind.Variant -> variant(shape)
        InspectStyles.PanelKind.Geometry -> properties(
            kind, shape,
            listOf("width", "height", "left", "top", "border-start-start-radius", "border-start-end-radius",
                "border-end-start-radius", "border-end-end-radius", "transform"),
            if (hasNonZero(shape, listOf("r1", "r2", "r3", "r4"))) declaration("border-radius", shape) else null,
        )
        InspectStyles.PanelKind.Visibility -> visibility(shape)
        InspectStyles.PanelKind.Fill -> fill(shape)
        InspectStyles.PanelKind.Stroke -> stroke(shape)
        InspectStyles.PanelKind.Text -> text(shape)
        InspectStyles.PanelKind.Contrast -> contrast(shape)
        InspectStyles.PanelKind.Shadow -> shadow(shape)
        InspectStyles.PanelKind.Blur -> blur(shape)
        InspectStyles.PanelKind.Layout -> layout(shape)
        InspectStyles.PanelKind.LayoutElement, InspectStyles.PanelKind.FlexElement,
        InspectStyles.PanelKind.GridElement -> layoutElement(shape)
        InspectStyles.PanelKind.Svg -> svg(shape)
        InspectStyles.PanelKind.Token -> null
    }

    // Values

    private fun value(property: String, item: JSON): String? = InspectCSS.value(property, item, objects, format, server)

    private fun declaration(property: String, item: JSON): String? = InspectCSS.declaration(property, item, objects, format, server)

    @Suppress("UNCHECKED_CAST")
    private fun appliedTokens(shape: JSON): Map<String, String> =
        (shape["appliedTokens"] as? Map<String, Any?>).orEmpty().mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()

    /** The token applied to the shape's attribute [attribute] (the `applied-tokens` key). */
    private fun token(attribute: String?, shape: JSON): InspectStyles.Token? =
        attribute?.let { appliedTokens(shape)[it] }?.let { context.tokens[it] }

    /** A row of `get-css-value`, its token taking over what is shown and copied. */
    private fun row(property: String, shape: JSON, attribute: String?): InspectStyles.Row? {
        val value = value(property, shape) ?: return null
        val token = token(attribute, shape)
        return InspectStyles.Row(InspectCSS.humanized(property), token?.name ?: value, token?.name ?: declaration(property, shape), token)
    }

    private fun tokenAttribute(property: String): String = TOKEN_ATTRIBUTES[property] ?: InspectCSS.camel(property)

    private fun properties(kind: InspectStyles.PanelKind, shape: JSON, properties: List<String>, shorthand: String?): InspectStyles.Panel =
        InspectStyles.Panel(kind, shorthand, listOf(properties.mapNotNull { row(it, shape, tokenAttribute(it)) }))

    private fun hasNonZero(item: JSON?, keys: List<String>): Boolean =
        keys.any { key -> item?.containsKey(key) == true && InspectBoard.number(item[key]) != 0.0 }

    // Variant

    @Suppress("UNCHECKED_CAST")
    private fun variant(shape: JSON): InspectStyles.Panel {
        val rows = if (shape["isVariantContainer"] == true) {
            val children = (shape["shapes"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            val components = children.asReversed().mapNotNull { child ->
                (objects[child]?.get("componentId") as? String)?.let { context.components[it] }
            }
            val values = LinkedHashMap<String, MutableList<String>>()
            for (property in components.flatMap { it.variantProperties.orEmpty() }) {
                val list = values.getOrPut(property.name) { mutableListOf() }
                if (property.value !in list) list += property.value
            }
            values.map { (name, list) -> InspectStyles.Row(name, list.joinToString(", ")) }
        } else {
            val component = (shape["componentId"] as? String)?.let { context.components[it] }
            component?.variantProperties.orEmpty().map { property ->
                InspectStyles.Row(property.name, property.value.ifBlank { "--" })
            }
        }
        return InspectStyles.Panel(InspectStyles.PanelKind.Variant, groups = listOf(rows))
    }

    // Visibility

    private fun visibility(shape: JSON): InspectStyles.Panel? {
        val type = shape["type"] as? String
        if (type == "text" || type == "group") return null
        if (shape["opacity"] == null && shape["blendMode"] == null && shape["visibility"] == null) return null
        return properties(InspectStyles.PanelKind.Visibility, shape, listOf("opacity", "blend-mode"), null)
    }

    // Colors

    /** `fill->color` / `stroke->color`: the paint of a fill, a stroke or a shadow's color. */
    private class Color(
        val hex: String?, val opacity: Double, val gradient: JSON?, val image: JSON?,
        val refID: String?, val refFile: String?,
    ) {
        val paint: InspectBoard.Paint?
            get() {
                val item = buildMap<String, Any?> {
                    put("fillOpacity", opacity)
                    hex?.let { put("fillColor", it) }
                    gradient?.let { put("fillColorGradient", it) }
                    image?.let { put("fillImage", it) }
                }
                return InspectBoard.paint(item, "fill")
            }

        companion object {
            @Suppress("UNCHECKED_CAST")
            fun of(item: JSON, prefix: String) = Color(
                item[prefix + "Color"] as? String, InspectBoard.number(item[prefix + "Opacity"]) ?: 1.0,
                item[prefix + "ColorGradient"] as? JSON, item[prefix + "Image"] as? JSON,
                item[prefix + "ColorRefId"] as? String, item[prefix + "ColorRefFile"] as? String,
            )

            /** A shadow's `{:color :opacity :gradient …}`. */
            @Suppress("UNCHECKED_CAST")
            fun shadow(item: JSON) = Color(
                item["color"] as? String, InspectBoard.number(item["opacity"]) ?: 1.0,
                item["gradient"] as? JSON, item["image"] as? JSON, item["refId"] as? String, item["refFile"] as? String,
            )
        }
    }

    private fun mediaURL(image: JSON) = "$base/assets/by-file-media-id/${image["id"] as? String ?: ""}"

    /**
     * `color-properties-row*`: the value in the color space (Penpot's HEX shows the stored hex
     * and the opacity), a gradient's or an image's kind, a library color's name.
     */
    private fun colorRow(term: String, color: Color, token: InspectStyles.Token?, size: Pair<Double, Double>?): InspectStyles.Row? {
        val name = color.refID?.let { context.colorName(it, color.refFile) }
        val detail: String
        val css: String
        when {
            color.gradient != null -> {
                detail = if (color.gradient["type"] == "radial") context.words.radialGradient else context.words.linearGradient
                css = InspectCSS.gradient(color.gradient, size?.first, size?.second)
            }
            color.image != null -> {
                detail = context.words.image
                css = "url(${mediaURL(color.image)}) no-repeat center center / cover"
            }
            color.hex != null -> {
                detail = if (format == InspectCSS.ColorFormat.Hex) {
                    "${color.hex} ${InspectCSS.formatNumber(color.opacity * 100)}%"
                } else {
                    InspectCSS.color(color.hex, color.opacity, format)
                }
                css = InspectCSS.color(color.hex, color.opacity, format)
            }
            else -> return null
        }
        val copy = token?.name ?: name ?: "${InspectStyles.cssTerm(term)}: $css;"
        return InspectStyles.Row(term, token?.name ?: name ?: detail, copy, token, color.paint)
    }

    /**
     * `has-token?`: the token is the fill's when it resolves to its color (under the file's
     * own themes, whatever theme the values are shown under).
     */
    private fun sameColor(token: InspectStyles.Token?, color: Color): Boolean {
        if (token == null || color.hex == null) return false
        val own = context.ownTokens?.get(token.name) ?: token
        return own.resolved.equals(color.hex, ignoreCase = true)
    }

    @Suppress("UNCHECKED_CAST")
    private fun size(shape: JSON): Pair<Double, Double>? {
        val selrect = shape["selrect"] as? JSON ?: return null
        return (InspectBoard.number(selrect["width"]) ?: 0.0) to (InspectBoard.number(selrect["height"]) ?: 0.0)
    }

    @Suppress("UNCHECKED_CAST")
    private fun list(value: Any?): List<JSON> = (value as? List<*>)?.mapNotNull { it as? JSON }.orEmpty()

    // Fill

    private fun fill(shape: JSON): InspectStyles.Panel? {
        val type = shape["type"] as? String
        val fills = list(shape["fills"])
        if (type == "text" || type == "group" || fills.isEmpty()) return null
        val fillToken = token("fill", shape)
        val rows = mutableListOf<InspectStyles.Row>()
        val shorthand = mutableListOf<String>()
        fills.forEachIndexed { index, fill ->
            val color = Color.of(fill, "fill")
            val token = if (index == 0 && sameColor(fillToken, color)) fillToken else null
            colorRow("Background", color, token, size(shape))?.let(rows::add)
            // `generate-fill-shorthand`.
            shorthand += when {
                color.hex != null && color.gradient == null && color.image == null ->
                    "background-color: ${InspectCSS.color(color.hex, color.opacity, format)};"
                color.gradient != null -> "background-image: ${InspectCSS.gradient(color.gradient, size(shape)?.first, size(shape)?.second)};"
                color.image != null -> "background-image: url('${mediaURL(color.image)}');"
                else -> "background-color: ;"
            }
        }
        return InspectStyles.Panel(InspectStyles.PanelKind.Fill, shorthand.joinToString(" "), listOf(rows))
    }

    // Stroke

    /**
     * `stroke-property-token-name`: widths are stored per side; `border-width` takes the token
     * all four sides share, or the old `strokeWidth`.
     */
    private fun strokeToken(property: String, shape: JSON): InspectStyles.Token? {
        val applied = appliedTokens(shape)
        val sides = mapOf(
            "border-block-start-width" to "strokeWidthTop", "border-inline-end-width" to "strokeWidthRight",
            "border-block-end-width" to "strokeWidthBottom", "border-inline-start-width" to "strokeWidthLeft",
        )
        val name = when {
            property in sides -> applied[sides.getValue(property)]
            property == "border-width" -> {
                val all = listOf("strokeWidthTop", "strokeWidthRight", "strokeWidthBottom", "strokeWidthLeft").map { applied[it] }
                if (all.all { it != null && it == all[0] }) all[0] else applied["strokeWidth"]
            }
            else -> applied[mapOf("border-style" to "strokeStyle", "border-color" to "strokeColor")[property] ?: InspectCSS.camel(property)]
        }
        return name?.let { context.tokens[it] }
    }

    private fun stroke(shape: JSON): InspectStyles.Panel? {
        val strokes = list(shape["strokes"])
        if (strokes.isEmpty()) return null
        val groups = strokes.mapIndexed { index, stroke ->
            val perSide = InspectCSS.perSideWidths(stroke) != null
            val properties = if (perSide) {
                listOf("border-color", "border-style", "border-block-start-width", "border-inline-end-width",
                    "border-block-end-width", "border-inline-start-width")
            } else {
                listOf("border-color", "border-style", "border-width")
            }
            val color = Color.of(stroke, "stroke")
            properties.mapNotNull { property ->
                val token = if (index == 0) strokeToken(property, shape) else null
                if (property == "border-color") {
                    colorRow(InspectCSS.humanized(property), color, if (index == 0 && sameColor(token, color)) token else null, size(shape))
                } else {
                    val value = value(property, stroke) ?: ""
                    InspectStyles.Row(InspectCSS.humanized(property), token?.name ?: value.ifEmpty { "-" },
                        token?.name ?: declaration(property, stroke) ?: "", token)
                }
            }
        }
        return InspectStyles.Panel(InspectStyles.PanelKind.Stroke, strokeShorthand(shape, strokes), groups)
    }

    /** `generate-stroke-shorthand`. */
    private fun strokeShorthand(shape: JSON, strokes: List<JSON>): String = strokes.joinToString(" ") { stroke ->
        val color = Color.of(stroke, "stroke")
        val width = InspectCSS.js(InspectBoard.number(stroke["strokeWidth"]) ?: 0.0)
        val style = stroke["strokeStyle"] as? String ?: ""
        var value = when {
            color.hex != null && color.gradient == null -> "border: ${width}px $style ${InspectCSS.color(color.hex, color.opacity, format)};"
            color.gradient != null -> "border-image: ${InspectCSS.gradient(color.gradient, size(shape)?.first, size(shape)?.second)} 100 / ${width}px;"
            color.image != null -> "border-image: url(${mediaURL(color.image)}) 100 / ${width}px;"
            else -> ""
        }
        InspectCSS.perSideWidths(stroke)?.let { sides ->
            val text = sides.map { InspectCSS.js(it ?: 0.0) }
            value += " border-block-start-width: ${text[0]}px; border-inline-end-width: ${text[1]}px;" +
                " border-block-end-width: ${text[2]}px; border-inline-start-width: ${text[3]}px;"
        }
        value
    }

    // Text

    /** `content->text+styles`, with Penpot's default text attributes under each run. */
    private class TextBlock(val style: Map<String, Any?>, var text: String)

    @Suppress("UNCHECKED_CAST")
    private fun textBlocks(shape: JSON): List<TextBlock> {
        val content = shape["content"] as? JSON ?: return emptyList()
        val blocks = mutableListOf<TextBlock>()
        fun walk(node: JSON, inherited: Map<String, Any?>) {
            val style = inherited + node.filterKeys { it in TEXT_ATTRIBUTES }
            if (node["text"] is String) {
                val text = node["text"] as String
                val last = blocks.lastOrNull()
                if (last != null && last.style == style) last.text += text else blocks += TextBlock(style, text)
            } else {
                for (child in list(node["children"])) walk(child, style)
            }
            // A paragraph ends in a line break.
            if (node["type"] == "paragraph" && blocks.isNotEmpty()) blocks.last().text += "\n"
        }
        walk(content, emptyMap())
        return blocks.filter { it.text.isNotBlank() }.map { TextBlock(DEFAULT_TEXT_ATTRIBUTES + it.style, it.text) }
    }

    private fun text(shape: JSON): InspectStyles.Panel? {
        if (shape["content"] == null) return null
        var shorthand = ""
        val groups = textBlocks(shape).map { block ->
            val style = block.style
            fun string(key: String): String? = style[key] as? String ?: InspectBoard.number(style[key])?.let(InspectCSS::js)
            val rows = mutableListOf<InspectStyles.Row>()
            for (fill in list(style["fills"])) {
                colorRow("Font Color", Color.of(fill, "fill"), token("fill", shape), size(shape))?.let(rows::add)
            }
            val typographyToken = token("typography", shape)
            val refID = style["typographyRefId"] as? String
            if (typographyToken == null && refID != null) {
                context.typographyName(refID, style["typographyRefFile"] as? String)?.let { rows += InspectStyles.Row("Typography", it, it) }
            }
            if (refID == null && typographyToken != null) {
                rows += InspectStyles.Row("Typography", typographyToken.name, typographyToken.name, typographyToken)
            }
            val family = fontName(string("fontId") ?: "sourcesanspro", string("fontFamily") ?: "sourcesanspro")
            rows += tokenRow("Font Family", family, "font-family: \"$family\";", token("fontFamily", shape))
            val fontStyle = string("fontStyle") ?: "normal"
            rows += InspectStyles.Row("Font Style", fontStyle, "font-style: $fontStyle;")
            val fontSize = InspectCSS.pixels(string("fontSize")?.toDoubleOrNull() ?: 14.0)
            rows += tokenRow("Font Size", fontSize, "font-size: $fontSize;", token("fontSize", shape))
            val weight = string("fontWeight") ?: "400"
            rows += tokenRow("Font Weight", weight, "font-weight: $weight;", token("fontWeight", shape))
            val lineHeight = string("lineHeight") ?: "1.2"
            rows += tokenRow("Line Height", lineHeight, "line-height: $lineHeight;", token("lineHeight", shape))
            val spacing = InspectCSS.pixels(string("letterSpacing")?.toDoubleOrNull() ?: 0.0)
            rows += tokenRow("Letter Spacing", spacing, "letter-spacing: $spacing;", token("letterSpacing", shape))
            val decoration = string("textDecoration") ?: "none"
            rows += tokenRow("Text Decoration", decoration, "text-decoration: $decoration;", token("textDecoration", shape))
            val transform = string("textTransform") ?: "none"
            rows += tokenRow("Text Transform", transform, "text-transform: $transform;", token("textCase", shape))
            if (string("listStyleType") == "disc") rows += InspectStyles.Row("List Style", "disc", "list-style-type: disc;")
            val text = block.text.trim()
            rows += InspectStyles.Row("", text, if (transform == "uppercase") text.uppercase() else text, isText = true)
            // `generate-typography-shorthand`: the stored family and size.
            shorthand += "font:$fontStyle $transform $weight ${string("fontSize") ?: "14"}/$lineHeight \"${string("fontFamily") ?: "sourcesanspro"}\";"
            rows
        }
        return InspectStyles.Panel(InspectStyles.PanelKind.Text, shorthand, groups)
    }

    /**
     * The app's own: each text block's color against what lies behind the text
     * ([InspectContrast]), with the WCAG 2 levels it reaches.
     */
    private fun contrast(shape: JSON): InspectStyles.Panel? {
        val id = shape["id"] as? String ?: return null
        if (shape["content"] == null) return null
        val words = context.words
        val background = InspectContrast.background(id, objects)
        val opacity = InspectBoard.number(shape["opacity"]) ?: 1.0
        val groups = mutableListOf<List<InspectStyles.Row>>()
        val seen = mutableSetOf<String>()
        for (block in textBlocks(shape)) {
            val style = block.style
            val fill = list(style["fills"]).firstOrNull() ?: continue
            val (colors, alpha) = InspectContrast.foreground(fill, opacity) ?: continue
            val size = InspectBoard.number(style["fontSize"]) ?: 14.0
            val weight = (InspectBoard.number(style["fontWeight"]) ?: 400.0).toInt()
            val large = InspectContrast.isLarge(size, weight)
            if (!seen.add("${colors.map { it.hex }}|$alpha|$large")) continue
            val rows = mutableListOf<InspectStyles.Row>()
            colorRow("Font Color", Color.of(fill, "fill"), null, null)?.let(rows::add)
            when (background) {
                InspectContrast.Background.Image ->
                    rows.add(InspectStyles.Row(words.background, words.image, note = words.imageBehind))
                is InspectContrast.Background.Colors -> {
                    val backgrounds = background.colors
                    val single = backgrounds.singleOrNull()
                    rows.add(
                        if (single != null) InspectStyles.Row(
                            words.background, single.hex, single.hex,
                            swatch = InspectBoard.Paint(InspectBoard.Paint.Kind.Color(single.hex), 1.0),
                        ) else InspectStyles.Row(words.background, backgrounds.joinToString(", ") { it.hex }),
                    )
                    val ratio = InspectContrast.worstRatio(colors, alpha, backgrounds)
                    if (ratio != null) {
                        val text = InspectContrast.format(ratio)
                        rows.add(InspectStyles.Row(words.contrastRatio, text, text, note = if (large) words.largeText else null))
                        val (aa, aaa) = InspectContrast.required(large)
                        for ((level, least) in listOf("AA" to aa, "AAA" to aaa)) {
                            val passes = InspectContrast.cut(ratio) >= least
                            rows.add(
                                InspectStyles.Row(
                                    "WCAG $level", if (passes) words.passes else words.fails, verdict = passes,
                                    note = words.atLeast.format(InspectContrast.format(least)),
                                ),
                            )
                        }
                    }
                }
            }
            groups.add(rows)
        }
        return if (groups.isEmpty()) null else InspectStyles.Panel(K.Contrast, groups = groups)
    }

    private fun tokenRow(term: String, value: String, copy: String, token: InspectStyles.Token?) =
        InspectStyles.Row(term, token?.name ?: value, token?.name ?: copy, token)

    /** `fonts/get-font-data`'s name: Penpot's own font by its name, others by their family. */
    private fun fontName(fontID: String, family: String): String =
        if (fontID == "sourcesanspro" || family == "sourcesanspro") "Source Sans Pro" else family

    // Shadow

    @Suppress("UNCHECKED_CAST")
    private fun shadow(shape: JSON): InspectStyles.Panel? {
        val shadows = list(shape["shadow"])
        if (shadows.isEmpty()) return null
        val composite = token("shadow", shape)
        val groups = shadows.map { shadow ->
            val rows = mutableListOf<InspectStyles.Row>()
            composite?.let { rows += InspectStyles.Row("Shadow", it.name, it.name, it) }
            (shadow["color"] as? JSON)?.let { colorRow("Shadow Color", Color.shadow(it), null, null) }?.let(rows::add)
            val numbers = listOf("offsetX", "offsetY", "blur", "spread").map { (InspectBoard.number(shadow[it])?.let(InspectCSS::js) ?: "") + "px" }
            // `css/shadow->css`: in hex, whatever the color space.
            val css = InspectCSS.value("box-shadow", mapOf("shadow" to listOf(shadow)), objects, InspectCSS.ColorFormat.Hex, server) ?: ""
            rows += InspectStyles.Row(InspectCSS.humanized(shadow["style"] as? String ?: "drop-shadow"), numbers.joinToString(" "), "box-shadow: $css;")
            rows
        }
        val all = InspectCSS.value("box-shadow", mapOf("shadow" to shadows), objects, InspectCSS.ColorFormat.Hex, server) ?: ""
        return InspectStyles.Panel(InspectStyles.PanelKind.Shadow, "box-shadow: $all;", groups)
    }

    // Blur

    @Suppress("UNCHECKED_CAST")
    private fun blur(shape: JSON): InspectStyles.Panel? {
        val rows = listOf("filter" to "blur", "backdrop-filter" to "backgroundBlur").mapNotNull { (property, key) ->
            val raw = (shape[key] as? JSON)?.let { InspectBoard.number(it["value"]) } ?: return@mapNotNull null
            val detail = "blur(${InspectCSS.pixels(raw)})"
            InspectStyles.Row(InspectCSS.humanized(property), detail, "$property: $detail;")
        }
        return if (rows.isEmpty()) null else InspectStyles.Panel(InspectStyles.PanelKind.Blur, groups = listOf(rows))
    }

    // Layout

    @Suppress("UNCHECKED_CAST")
    private fun layout(shape: JSON): InspectStyles.Panel? {
        if (!InspectCSS.isAnyLayout(shape)) return null
        val shorthand = mutableListOf<String>()
        if (shape["layout"] == "grid") {
            shorthand += "grid: ${value("grid-template-rows", shape) ?: ""} / ${value("grid-template-columns", shape) ?: ""};"
        }
        if (hasNonZero(shape["layoutPadding"] as? JSON, listOf("p1", "p2", "p3", "p4"))) declaration("padding", shape)?.let(shorthand::add)
        return properties(
            InspectStyles.PanelKind.Layout, shape,
            listOf("display", "flex-direction", "flex-wrap", "grid-template-rows", "grid-template-columns", "align-items",
                "align-content", "justify-items", "justify-content", "row-gap", "column-gap", "gap",
                "padding-inline-start", "padding-inline-end", "padding-block-start", "padding-block-end"),
            shorthand.takeIf { it.isNotEmpty() }?.joinToString(" "),
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun layoutElement(shape: JSON): InspectStyles.Panel? {
        val parent = (shape["parentId"] as? String)?.let { objects[it] } ?: return null
        if (!InspectCSS.isAnyLayout(parent)) return null
        val rows = InspectStyles.layoutElementProperties.mapNotNull { row(it, shape, tokenAttribute(it)) }
        if (rows.isEmpty()) return null
        val flex = parent["layout"] == "flex"
        // `generate-layout-element-shorthand`.
        var shorthand = if (hasNonZero(shape["layoutItemMargin"] as? JSON, listOf("m1", "m2", "m3", "m4"))) declaration("margin", shape) ?: "" else ""
        shorthand += " flex: ${if (flex) value("flex", shape) ?: "0" else ""} 0 ${if (flex) value("flex-shrink", shape) ?: "0" else ""};"
        return InspectStyles.Panel(if (flex) InspectStyles.PanelKind.FlexElement else InspectStyles.PanelKind.GridElement, shorthand, listOf(rows))
    }

    // SVG

    @Suppress("UNCHECKED_CAST")
    private fun svg(shape: JSON): InspectStyles.Panel? {
        val attributes = shape["svgAttrs"] as? JSON
        if (attributes.isNullOrEmpty()) return null
        val rows = mutableListOf<InspectStyles.Row>()
        for (key in attributes.keys.sorted()) {
            val value = attributes[key]
            if (value is Map<*, *>) {
                val nested = value as JSON
                for (subKey in nested.keys.sorted()) {
                    val text = text(nested[subKey])
                    rows += InspectStyles.Row(subKey, text, "$subKey: $text;")
                }
            } else {
                val text = text(value)
                rows += InspectStyles.Row(key, text, "$key: $text;")
            }
        }
        return InspectStyles.Panel(InspectStyles.PanelKind.Svg, groups = listOf(rows))
    }

    private fun text(value: Any?): String = when (value) {
        is String -> value
        is Number -> InspectCSS.js(value.toDouble())
        null -> ""
        else -> value.toString()
    }

    companion object {
        /** The `applied-tokens` key of a CSS property: the sides and corners mapped to Penpot's attributes. */
        val TOKEN_ATTRIBUTES = mapOf(
            "border-start-start-radius" to "r1", "border-start-end-radius" to "r2",
            "border-end-start-radius" to "r3", "border-end-end-radius" to "r4",
            "padding-block-start" to "p1", "padding-inline-end" to "p2", "padding-block-end" to "p3", "padding-inline-start" to "p4",
            "margin-block-start" to "m1", "margin-inline-end" to "m2", "margin-block-end" to "m3", "margin-inline-start" to "m4",
            "max-block-size" to "layoutItemMaxH", "min-block-size" to "layoutItemMinH",
            "max-inline-size" to "layoutItemMaxW", "min-inline-size" to "layoutItemMinW",
        )

        val DEFAULT_TEXT_ATTRIBUTES: Map<String, Any?> = mapOf(
            "fontId" to "sourcesanspro", "fontFamily" to "sourcesanspro", "fontVariantId" to "regular",
            "fontSize" to "14", "fontWeight" to "400", "fontStyle" to "normal", "lineHeight" to "1.2",
            "letterSpacing" to "0", "textTransform" to "none", "textAlign" to "left", "textDecoration" to "none",
            "textDirection" to "ltr", "fills" to listOf(mapOf("fillColor" to "#000000", "fillOpacity" to 1)),
        )

        val TEXT_ATTRIBUTES = setOf(
            "typographyRefId", "typographyRefFile", "fontId", "fontFamily", "fontVariantId", "fontSize",
            "fontWeight", "fontStyle", "lineHeight", "letterSpacing", "textDecoration", "textTransform",
            "fills", "fillColor", "fillOpacity", "fillColorRefId", "fillColorRefFile", "fillColorGradient",
            "textAlign", "textDirection", "listStyleType", "verticalAlign",
        )
    }
}
