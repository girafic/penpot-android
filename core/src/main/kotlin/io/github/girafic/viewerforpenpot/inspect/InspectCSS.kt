package io.github.girafic.viewerforpenpot.inspect

import io.github.girafic.viewerforpenpot.svg.JSON
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.array
import io.github.girafic.viewerforpenpot.svg.flag
import io.github.girafic.viewerforpenpot.svg.obj
import io.github.girafic.viewerforpenpot.svg.objects
import io.github.girafic.viewerforpenpot.svg.string
import io.github.girafic.viewerforpenpot.svg.strings
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Penpot's inspect values and CSS (`app.util.code-gen.style-css*`) for shapes of a page's
 * objects: `get-page` JSON, camelCase keys (`selrect`, `fills`, `fillColor`, `layoutFlexDir`, …).
 *
 * A port of `style_css.cljs`, `style_css_values.cljs`, `style_css_formats.cljs` and
 * `code_gen/common.cljs` (penpot/penpot@develop), quirks included:
 * - numbers print the way JavaScript prints them (`1`, `0.5`, `30.000000000000004`); sizes
 *   and positions are rounded to 2 decimals first (`fmt/format-pixels`);
 * - a color is the stored hex plus the opacity in hex (`#ff0000FF`), or `rgba(…)`/`hsla(…)`
 *   in those color spaces; a linear gradient keeps its angle and where its stops fall, a
 *   radial one its centre and ellipse (`uc/gradient->css`), stops joined without a space;
 *   a stroke with a gradient is a transparent border and a `border-image`;
 * - `left`/`top` are relative to the parent (minus its border), and absent for root boards
 *   and for children of a flex or grid layout that aren't absolute;
 * - shapes Penpot draws as SVG (paths, booleans, imported SVG, masks, several fills, a stroke
 *   that isn't inner, a gradient stroke on round corners or not solid, a text with shadows
 *   or strokes) get no background, border, shadow or
 *   blur; every shadow and a layer blur count even when hidden, as in Penpot.
 *
 * Deliberate differences: declarations without a value (Penpot writes a line of two spaces
 * for them) and empty lists (`box-shadow: ;`) are left out; a text's font family, style and
 * weight come from its own attributes instead of Penpot's font catalogue; the wrapper rule
 * of a rotated layout child lists its properties in source order (Penpot's is a hash set's).
 *
 * A port of the iOS app's `InspectCSS`.
 */
object InspectCSS {
    /** The color spaces of Penpot's inspect ("Select color space": HEX, RGBA, HSLA). */
    enum class ColorFormat { Hex, Rgba, Hsla }

    const val ROOT_ID = "00000000-0000-0000-0000-000000000000"

    /**
     * `get-css-value`: what Penpot's Info tab shows for [property] ("width", "left", "border-radius",
     * "display", "margin", "flex-direction", …), null when the shape has none.
     *
     * Penpot also calls this on a stroke (`border-style`, `border-width`, `border-color`, the
     * per-side widths) and on `{"fills": [fill]}` (`background`) for its fill and stroke rows.
     */
    fun value(
        property: String, shape: JSON, objects: Map<String, JSON>,
        format: ColorFormat = ColorFormat.Hex, server: String? = null,
    ): String? = Generator(objects, format, server).css(property, shape)?.value

    /** `get-css-property`: "property: value;", what a row's copy button copies. */
    fun declaration(
        property: String, shape: JSON, objects: Map<String, JSON>,
        format: ColorFormat = ColorFormat.Hex, server: String? = null,
    ): String? = Generator(objects, format, server).css(property, shape)?.declaration

    /**
     * `get-shape-properties-css`: a section's copy button, one declaration per line, each
     * indented by two spaces as Penpot writes them.
     */
    fun declarations(
        properties: List<String>, shape: JSON, objects: Map<String, JSON>,
        format: ColorFormat = ColorFormat.Hex, server: String? = null,
    ): String = Generator(objects, format, server).block(properties, shape)

    /**
     * The Code tab's stylesheet for [ids] and their whole subtrees, as Penpot's `generate-style`
     * writes it (selectors from shape names, text runs' rules for texts), after its prelude.
     * Shapes come in Penpot's order (`sort-z-index`): a parent before its children, the
     * topmost sibling first.
     */
    fun stylesheet(
        ids: List<String>, objects: Map<String, JSON>, prelude: Boolean = true, server: String? = null,
    ): String {
        val generator = Generator(objects, ColorFormat.Hex, server, rootShapes = ids.toSet())
        val all = LinkedHashSet<String>()
        for (id in ids) {
            all += id
            all += generator.descendants(id)
        }
        val rules = generator.sortedByZIndex(all.toList())
            .mapNotNull { id -> objects[id]?.let(generator::rule) }
            .joinToString("\n\n")
        return (if (prelude) PRELUDE else "") + rules
    }

    /** A color as the Info tab's color rows write it in [format] (`format-color-value`). */
    fun color(hex: String, opacity: Double, format: ColorFormat): String =
        Generator(emptyMap(), format, null).color(Paint(color = hex, opacity = opacity)) ?: hex

    /** `cgc/svg-markup?`: Penpot's code draws the shape as SVG, not HTML and CSS. */
    fun isSVGMarkup(shape: JSON, objects: Map<String, JSON>): Boolean =
        Generator(objects, ColorFormat.Hex, null).isSVGMarkup(shape)

    /** `cgc/has-wrapper?`: a layout child with a transform goes in a wrapper of its box. */
    fun hasWrapper(shape: JSON, objects: Map<String, JSON>): Boolean =
        Generator(objects, ColorFormat.Hex, null).hasWrapper(shape)

    /** `ctl/any-layout?`: a board with a flex or grid layout. */
    fun isAnyLayout(shape: JSON): Boolean = Generator(emptyMap(), ColorFormat.Hex, null).isAnyLayout(shape)

    /** "blend-mode" → "blendMode", the JSON key. */
    fun camel(property: String): String = Generator.camel(property)

    /** `stroke-per-side-widths`: top, right, bottom, left when the sides differ. */
    fun perSideWidths(stroke: JSON?): List<Double?>? = Generator.perSideWidths(stroke)

    /** `uc/gradient->css` for a gradient whose points are relative to a box of [width] × [height]. */
    fun gradient(gradient: JSON, width: Double?, height: Double?): String =
        Generator.gradient(gradient, if (width != null && height != null) width to height else null)

    /** `get-css-rule-humanized`: "Width", "Border radius". */
    fun humanized(property: String): String {
        val text = property.split("-").joinToString(" ")
        return text.take(1).uppercase() + text.drop(1)
    }

    /**
     * `shape->selector`: the shape's class, from the first 10 characters of its name and the
     * last 12 of its id ("rectangle-0123456789ab").
     */
    fun selector(shape: JSON): String {
        val fullName = shape.string("name") ?: ""
        var name = buildString {
            for (scalar in fullName.take(10).codePoints().toArray()) {
                val asciiKept = scalar in 'a'.code..'z'.code || scalar in 'A'.code..'Z'.code ||
                    scalar in '0'.code..'9'.code || scalar == ':'.code
                if (asciiKept || isWhitespaceOrNewline(scalar)) appendCodePoint(scalar)
            }
        }
        if (name.firstOrNull() in '0'..'9') name = "c-$name"
        val id = shape.string("id") ?: ""
        val idPart = if (id.length > 24) id.substring(24, min(36, id.length)) else ""
        var selector = cssSelector("$name $idPart")
        if (selector.startsWith("-")) selector = selector.drop(1)
        return selector
    }

    // MARK: - Penpot's property lists

    /** The properties of a shape's rule, in order (`shape-css-properties`). */
    val shapeProperties = listOf(
        "position", "left", "top", "width", "height", "transform", "background", "border",
        "border-image", "border-block-start-width", "border-inline-end-width", "border-block-end-width",
        "border-inline-start-width", "border-start-start-radius", "border-start-end-radius",
        "border-end-start-radius", "border-end-end-radius", "box-shadow", "filter",
        "backdrop-filter", "opacity", "overflow", "blend-mode",
        // Flex/grid
        "display", "align-items", "align-content", "justify-items", "justify-content", "gap",
        "column-gap", "row-gap", "padding-inline-start", "padding-inline-end",
        "padding-block-start", "padding-block-end", "z-index",
        // Flex
        "flex-direction", "flex-wrap", "flex", "flex-grow",
        // Grid
        "grid-template-rows", "grid-template-columns", "grid-template-areas", "grid-auto-flow",
        // Flex/grid children
        "flex-shrink", "margin-block-start", "margin-block-end", "margin-inline-start",
        "margin-inline-end", "max-height", "max-block-size", "min-height", "min-block-size",
        "max-width", "max-inline-size", "min-width", "min-inline-size", "align-self",
        "justify-self",
        // Grid cells
        "grid-column", "grid-row", "grid-area",
    )

    /** The Info tab's "Size and position" rows (`attributes/geometry.cljs`). */
    val geometryProperties = listOf("width", "height", "left", "top", "border-radius", "transform")

    /** The Info tab's layer rows (`attributes/visibility.cljs`): not for texts and groups. */
    val visibilityProperties = listOf("opacity", "blend-mode", "visibility")

    /** The Info tab's "Layout" rows of a flex or grid board (`attributes/layout.cljs`). */
    val layoutProperties = listOf(
        "display", "flex-direction", "flex-wrap", "grid-template-rows", "grid-template-columns",
        "align-items", "align-content", "justify-items", "justify-content", "row-gap",
        "column-gap", "gap", "padding-inline-start", "padding-inline-end", "padding-block-start",
        "padding-block-end",
    )

    /** The Info tab's rows of a layout child (`attributes/layout_element.cljs`). */
    val layoutElementProperties = listOf(
        "margin", "max-height", "min-height", "max-width", "min-width", "align-self",
        "justify-self", "flex-shrink", "flex", "grid-column", "grid-row",
    )

    /**
     * A stroke's rows (`attributes/stroke.cljs`): its style and width, or the four side
     * widths when they differ; the color is its own row (`border-color`).
     */
    fun strokeProperties(stroke: JSON): List<String> =
        if (Generator.perSideWidths(stroke) != null) {
            listOf(
                "border-style", "border-block-start-width", "border-inline-end-width",
                "border-block-end-width", "border-inline-start-width",
            )
        } else {
            listOf("border-style", "border-width")
        }

    /**
     * The panels Penpot's Info tab shows for a shape type (`attributes.cljs` `type->options`):
     * `visibility`, `geometry`, `fill`, `stroke`, `shadow`, `blur`, `layout`, `layout-element`,
     * `text`, `svg`. Images, booleans and imported SVG get none.
     */
    fun panels(type: String): List<String> = when (type) {
        "frame" -> listOf("visibility", "geometry", "fill", "stroke", "shadow", "blur", "layout", "layout-element")
        "group" -> listOf("visibility", "geometry", "svg", "layout-element")
        "rect", "circle", "path" ->
            listOf("visibility", "geometry", "fill", "stroke", "shadow", "blur", "svg", "layout-element")
        "text" -> listOf("visibility", "geometry", "text", "shadow", "blur", "stroke", "layout-element")
        else -> emptyList()
    }

    /** Prepended to the Code tab's stylesheet (`style-css/prelude`). */
    val PRELUDE = "\n" + """
        html, body {
          margin: 0;
          min-height: 100%;
          min-width: 100%;
          padding: 0;
        }

        body {
          display: flex;
          flex-direction: column;
          align-items: center;
          width: 100vw;
          min-height: 100vh;
        }

        * {
          box-sizing: border-box;
        }

        .text-node { background-clip: text !important; -webkit-background-clip: text !important; }
        """.trimIndent() + "\n\n"

    // MARK: - Formatting helpers (`app.main.ui.formats`, `app.common.math`)

    /** A number as JavaScript's `String(n)` writes it. */
    fun js(value: Double): String {
        if (!value.isFinite()) return if (value.isNaN()) "NaN" else if (value > 0) "Infinity" else "-Infinity"
        if (value == 0.0) return "0"
        if (value == Math.rint(value) && abs(value) < 1e21) return BigDecimal(value).toPlainString()
        // Kotlin writes 1.0E-5 and 1.23456785E7 where JavaScript writes 0.00001 and 12345678.5:
        // the shortest digits laid out again, with an exponent only below 1e-6 (and from 1e21).
        val shortest = BigDecimal(abs(value).toString()).stripTrailingZeros()
        val digits = shortest.unscaledValue().toString()
        val exponent = digits.length - 1 - shortest.scale()
        val sign = if (value < 0) "-" else ""
        if (exponent in -6..20) return sign + shortest.toPlainString()
        val mantissa = if (digits.length == 1) digits else digits.take(1) + "." + digits.drop(1)
        return sign + mantissa + "e" + (if (exponent > 0) "+" else "-") + abs(exponent)
    }

    /** JavaScript's `Math.round`: halves go up. */
    fun jsRound(value: Double): Double {
        val down = floor(value)
        return if (value - down >= 0.5) down + 1 else down
    }

    /** `mth/precision`. */
    fun precision(value: Double, digits: Int): Double {
        val factor = 10.0.pow(digits)
        return jsRound(value * factor) / factor
    }

    /** `fmt/format-pixels`: "12.35px". */
    fun pixels(value: Double): String = js(precision(value, 2)) + "px"

    /** `d/format-number`: two decimals at most, trailing zeros dropped ("0.5", "1"). */
    fun formatNumber(value: Double): String {
        var text = fixed(value)
        if ('.' in text) text = text.trimEnd('0').removeSuffix(".")
        return text
    }
}

/**
 * `fmt/format-matrix`'s numbers: two fixed decimals, as C's `%.2f` writes them (the exact
 * binary value, halves to even, the sign of a negative value kept), -0 as 0.
 */
private fun fixed(value: Double): String {
    if (value.isNaN()) return "nan"
    if (value.isInfinite()) return if (value > 0) "inf" else "-inf"
    val digits = BigDecimal(abs(value)).setScale(2, RoundingMode.HALF_EVEN).toPlainString()
    return if (value < 0) "-$digits" else digits
}

/**
 * cuerdas' `css-selector`: a dash before every capital, runs of anything but letters,
 * digits, apostrophes and brackets as separators, lowercased.
 */
private fun cssSelector(text: String): String {
    val dashed = StringBuilder()
    for (scalar in text.codePoints().toArray()) {
        if (Character.getType(scalar) == Character.UPPERCASE_LETTER.toInt()) dashed.append('-')
        dashed.appendCodePoint(scalar)
    }
    val parts = mutableListOf<String>()
    val current = StringBuilder()
    var inSeparator = false
    for (scalar in dashed.codePoints().toArray()) {
        if (isKept(scalar)) {
            if (inSeparator) {
                parts += current.toString()
                current.clear()
                inSeparator = false
            }
            current.appendCodePoint(scalar)
        } else {
            inSeparator = true
        }
    }
    parts += current.toString()
    if (inSeparator) parts += ""
    return parts.joinToString("-") { it.lowercase() }
}

private fun isKept(scalar: Int): Boolean = when (Character.getType(scalar).toByte()) {
    Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER,
    Character.MODIFIER_LETTER, Character.OTHER_LETTER, Character.DECIMAL_DIGIT_NUMBER,
    Character.LETTER_NUMBER, Character.OTHER_NUMBER, Character.START_PUNCTUATION,
    Character.END_PUNCTUATION -> true
    else -> scalar == '\''.code
}

/** Foundation's `whitespacesAndNewlines`: Unicode's `Z*` categories, the tab and the newlines. */
private fun isWhitespaceOrNewline(scalar: Int): Boolean {
    val type = Character.getType(scalar).toByte()
    return type == Character.SPACE_SEPARATOR || type == Character.LINE_SEPARATOR ||
        type == Character.PARAGRAPH_SEPARATOR || scalar in 0x09..0x0D || scalar == 0x85
}

// MARK: - Generator

/** What Penpot's `get-value` returns, before `format-value` writes it. */
private sealed interface Raw {
    class Number(val value: Double) : Raw

    /** A string Penpot writes as is ("50%", "hidden", a matrix). */
    class Text(val text: String) : Raw

    /** A keyword (`:fill`, `:absolute`, `:row`), written as its name. */
    data class Keyword(val name: String) : Raw

    class Numbers(val values: List<Double>) : Raw
    class PaintValue(val paint: Paint) : Raw
    class StrokeValue(val stroke: Stroke) : Raw

    /** `{:width w}`, a side's width. */
    class Width(val width: Double?) : Raw

    class Shadows(val shadows: List<JSON>) : Raw
    class Tracks(val tracks: List<JSON>) : Raw
}

/**
 * `{:color :opacity :gradient :image :size}`; [size] is the box a gradient's points are
 * relative to (`uc/get-gradient-size`), a 1×1 box when absent.
 */
private class Paint(
    val color: String? = null,
    val opacity: Double? = null,
    val gradient: JSON? = null,
    val image: JSON? = null,
    val size: Pair<Double, Double>? = null,
) {
    fun sized(size: Pair<Double, Double>?) = Paint(color, opacity, gradient, image, size)
}

/** `get-stroke-data`: `{:color :style :width}`. */
private class Stroke(val color: Paint, val style: String?, val width: Double?)

private class Rect(val x: Double, val y: Double, val width: Double, val height: Double) {
    val maxX: Double get() = x + width
    val maxY: Double get() = y + height

    fun grown(horizontal: Double, vertical: Double): Rect =
        Rect(x - horizontal, y - vertical, width + 2 * horizontal, height + 2 * vertical)

    companion object {
        fun bounding(points: List<Pt>): Rect? {
            if (points.isEmpty()) return null
            val xs = points.map { it.x }
            val ys = points.map { it.y }
            return Rect(xs.min(), ys.min(), xs.max() - xs.min(), ys.max() - ys.min())
        }

        fun join(rects: List<Rect>): Rect? {
            val first = rects.firstOrNull() ?: return null
            var minX = first.x
            var minY = first.y
            var maxX = first.maxX
            var maxY = first.maxY
            for (rect in rects.drop(1)) {
                minX = min(minX, rect.x)
                minY = min(minY, rect.y)
                maxX = max(maxX, rect.maxX)
                maxY = max(maxY, rect.maxY)
            }
            return Rect(minX, minY, maxX - minX, maxY - minY)
        }
    }
}

/** Penpot's affine matrix (`gmt`): x' = a·x + c·y + e, y' = b·x + d·y + f. */
private class Matrix(
    val a: Double = 1.0, val b: Double = 0.0, val c: Double = 0.0,
    val d: Double = 1.0, val e: Double = 0.0, val f: Double = 0.0,
) {
    /** `gmt/multiply`: this × [m]. */
    fun multiplied(m: Matrix): Matrix = Matrix(
        a = a * m.a + c * m.b, b = b * m.a + d * m.b,
        c = a * m.c + c * m.d, d = b * m.c + d * m.d,
        e = a * m.e + c * m.f + e, f = b * m.e + d * m.f + f,
    )

    val inverted: Matrix?
        get() {
            val det = a * d - b * c
            if (det == 0.0) return null
            return Matrix(
                a = d / det, b = -b / det, c = -c / det, d = a / det,
                e = (c * f - d * e) / det, f = (b * e - a * f) / det,
            )
        }

    /** `gmt/unit?`, to Penpot's 0.001. */
    val isUnit: Boolean
        get() {
            fun close(x: Double, y: Double) = abs(x - y) <= 0.001
            return close(a, 1.0) && close(b, 0.0) && close(c, 0.0) && close(d, 1.0) && close(e, 0.0) && close(f, 0.0)
        }

    fun apply(p: Pt): Pt = Pt(p.x * a + p.y * c + e, p.x * b + p.y * d + f)

    companion object {
        val IDENTITY = Matrix()

        fun from(json: JSON?): Matrix? {
            json ?: return null
            return Matrix(
                a = json.num("a") ?: 1.0, b = json.num("b") ?: 0.0, c = json.num("c") ?: 0.0,
                d = json.num("d") ?: 1.0, e = json.num("e") ?: 0.0, f = json.num("f") ?: 0.0,
            )
        }

        fun translation(x: Double, y: Double): Matrix = Matrix(1.0, 0.0, 0.0, 1.0, x, y)
    }
}

private class Generator(
    val objects: Map<String, JSON>,
    val format: InspectCSS.ColorFormat,
    val server: String?,
    /** The shapes the stylesheet is for (`:root-shapes`): a layout board among them fills. */
    val rootShapes: Set<String> = emptySet(),
) {
    class CSS(val property: String, val value: String) {
        val declaration: String
            get() = "${if (property == "blend-mode") "mix-blend-mode" else property}: $value;"
    }

    fun css(property: String, shape: JSON): CSS? {
        val raw = raw(property, shape) ?: return null
        val value = format(property, raw) ?: return null
        return CSS(property, value)
    }

    /** `format-css-properties`: "  property: value;" lines. */
    fun block(properties: List<String>, shape: JSON): String = lines(properties.mapNotNull { css(it, shape) })

    fun lines(declarations: List<CSS>): String = declarations.joinToString("\n") { "  " + it.declaration }

    // MARK: Shape predicates (`cfh`, `ctl`, `cgc`)

    fun parent(shape: JSON): JSON? = shape.string("parentId")?.let { objects[it] }
    fun type(shape: JSON?): String? = shape?.string("type")
    fun isFrame(shape: JSON?): Boolean = type(shape) == "frame"
    fun isText(shape: JSON): Boolean = type(shape) == "text"

    fun isRootFrame(shape: JSON): Boolean =
        shape.string("id") != InspectCSS.ROOT_ID && isFrame(shape) && shape.string("frameId") == InspectCSS.ROOT_ID

    private fun layout(shape: JSON?): String? = if (isFrame(shape)) shape?.string("layout") else null
    fun isFlex(shape: JSON?): Boolean = layout(shape) == "flex"
    fun isGrid(shape: JSON?): Boolean = layout(shape) == "grid"
    fun isAnyLayout(shape: JSON?): Boolean = isFlex(shape) || isGrid(shape)
    fun isFlexChild(shape: JSON): Boolean = isFlex(parent(shape))
    fun isGridChild(shape: JSON): Boolean = isGrid(parent(shape))
    fun isLayoutChild(shape: JSON): Boolean = isAnyLayout(parent(shape))

    /** `ctl/position-absolute?`: absolute in its layout, or hidden. */
    fun isAbsolute(shape: JSON): Boolean = shape.flag("layoutItemAbsolute") || shape.truthy("hidden")

    fun isGroupLike(shape: JSON): Boolean {
        val type = type(shape)
        return type == "group" || type == "bool" || (type == "svg-raw" && shape.strings("shapes").isNotEmpty())
    }

    /** `cgc/svg-markup?`: Penpot's code draws the shape as SVG, not HTML and CSS. */
    fun isSVGMarkup(shape: JSON): Boolean {
        val type = type(shape)
        if (type in listOf("path", "bool", "svg-raw")) return true
        if (shape["svgAttrs"] != null) return true
        if (type == "group" && shape.truthy("maskedGroup")) return true
        val shadows = shape.array("shadow")?.size ?: 0
        val strokes = shape.objects("strokes")
        if (type == "text" && (shadows > 0 || strokes.isNotEmpty())) return true
        if ((shape.array("fills")?.size ?: 0) > 1) return true
        if (strokes.size > 1 || (strokes.size == 1 && strokes[0].string("strokeAlignment") != "inner")) return true
        return gradientBorderImageUnfit(shape)
    }

    /**
     * `gradient-border-image-unfit?`: a gradient stroke `border-image` can't draw, since it
     * ignores the radius and the border's style.
     */
    private fun gradientBorderImageUnfit(shape: JSON): Boolean {
        val stroke = shape.objects("strokes").firstOrNull() ?: return false
        if (stroke.obj("strokeColorGradient") == null) return false
        return type(shape) == "circle" ||
            listOf("r1", "r2", "r3", "r4").any { (shape.num(it) ?: 0.0) > 0 } ||
            (stroke.string("strokeStyle") ?: "solid") != "solid"
    }

    /** `cgc/has-wrapper?`: a layout child with a transform goes in a wrapper of its box. */
    fun hasWrapper(shape: JSON): Boolean =
        isLayoutChild(shape) && !isAbsolute(shape) && !(Matrix.from(shape.obj("transform"))?.isUnit ?: false)

    fun selrect(shape: JSON?): Rect? {
        val rect = shape?.obj("selrect") ?: return null
        return Rect(rect.num("x") ?: 0.0, rect.num("y") ?: 0.0, rect.num("width") ?: 0.0, rect.num("height") ?: 0.0)
    }

    fun points(shape: JSON?): List<Pt> = shape?.objects("points").orEmpty().mapNotNull { point ->
        val x = point.num("x") ?: return@mapNotNull null
        val y = point.num("y") ?: return@mapNotNull null
        Pt(x, y)
    }

    /** The shape's corners: its points, else its selrect's. */
    fun corners(shape: JSON): List<Pt> {
        val points = points(shape)
        if (points.size >= 4) return points
        val r = selrect(shape) ?: return emptyList()
        return listOf(Pt(r.x, r.y), Pt(r.maxX, r.y), Pt(r.maxX, r.maxY), Pt(r.x, r.maxY))
    }

    /** `(:transform-inverse parent (gmt/matrix))`. */
    fun inverseTransform(shape: JSON?): Matrix {
        Matrix.from(shape?.obj("transformInverse"))?.let { return it }
        return Matrix.from(shape?.obj("transform"))?.inverted ?: Matrix.IDENTITY
    }

    fun descendants(id: String): List<String> {
        val result = mutableListOf<String>()
        val visited = mutableSetOf<String>()
        fun walk(id: String) {
            for (child in objects[id]?.strings("shapes").orEmpty()) {
                if (!visited.add(child)) continue
                result += child
                walk(child)
            }
        }
        walk(id)
        return result
    }

    // MARK: Values (`style-css-values/get-value`)

    fun raw(property: String, shape: JSON): Raw? = when (property) {
        "position" -> position(shape)
        "left" -> shapePosition(shape, horizontal = true)?.let { Raw.Number(it) }
        "top" -> shapePosition(shape, horizontal = false)?.let { Raw.Number(it) }
        "z-index" -> when {
            isRootFrame(shape) -> Raw.Number(0.0)
            isLayoutChild(shape) -> shape.num("layoutItemZIndex")?.let { Raw.Number(it) }
            else -> null
        }
        "transform" -> transform(shape)?.let { Raw.Text(it) }
        "width" -> width(shape)
        "height" -> height(shape)
        "max-width", "max-inline-size" ->
            if (isLayoutChild(shape)) shape.num("layoutItemMaxW")?.let { Raw.Number(it) } else null
        "max-height", "max-block-size" ->
            if (isLayoutChild(shape)) shape.num("layoutItemMaxH")?.let { Raw.Number(it) } else null
        "min-width", "min-inline-size" -> minSize(shape, horizontal = true)
        "min-height", "min-block-size" -> minSize(shape, horizontal = false)
        "margin" -> margin(shape)
        "margin-block-start" -> marginSide(shape, "m1")
        "margin-inline-end" -> marginSide(shape, "m2")
        "margin-block-end" -> marginSide(shape, "m3")
        "margin-inline-start" -> marginSide(shape, "m4")
        "padding" -> padding(shape)
        "padding-block-start" -> paddingSide(shape, "p1")
        "padding-inline-end" -> paddingSide(shape, "p2")
        "padding-block-end" -> paddingSide(shape, "p3")
        "padding-inline-start" -> paddingSide(shape, "p4")
        "border" -> border(shape)?.let { Raw.StrokeValue(it) }
        // `get-border-image`: CSS can't paint a gradient with `border`.
        "border-image" -> border(shape)?.takeIf { it.color.gradient != null }?.let { Raw.StrokeValue(it) }
        "border-style", "border-width", "border-color" ->
            if (isSVGMarkup(shape)) null else strokeData(shape)?.let { Raw.StrokeValue(it) }
        "border-block-start-width" -> sideWidth(shape, 0)
        "border-inline-end-width" -> sideWidth(shape, 1)
        "border-block-end-width" -> sideWidth(shape, 2)
        "border-inline-start-width" -> sideWidth(shape, 3)
        "border-radius" -> borderRadius(shape)
        "border-start-start-radius" -> corner(shape, "r1")
        "border-start-end-radius" -> corner(shape, "r2")
        "border-end-start-radius" -> corner(shape, "r3")
        "border-end-end-radius" -> corner(shape, "r4")
        "background" -> background(shape)
        "opacity" -> shape.num("opacity")?.takeIf { it < 1 }?.let { Raw.Number(it) }
        "box-shadow" -> {
            val shadows = shape.objects("shadow")
            if (isSVGMarkup(shape) || shadows.isEmpty()) null else Raw.Shadows(shadows)
        }
        "filter" -> if (isSVGMarkup(shape)) null else shape.obj("blur")?.num("value")?.let { Raw.Number(it) }
        "backdrop-filter" ->
            if (isSVGMarkup(shape)) null else shape.obj("backgroundBlur")?.num("value")?.let { Raw.Number(it) }
        "overflow" ->
            if (isFrame(shape) && !isSVGMarkup(shape) && !shape.truthy("showContent")) Raw.Text("hidden") else null
        "display" -> when {
            shape.truthy("hidden") -> Raw.Text("none")
            isFlex(shape) -> Raw.Text("flex")
            isGrid(shape) -> Raw.Text("grid")
            else -> null
        }
        "flex" -> flex(shape)
        "flex-grow" -> if ((shape.string("id") ?: "") in rootShapes && isAnyLayout(shape)) Raw.Number(1.0) else null
        "flex-shrink" -> flexShrink(shape)
        "flex-direction" -> shape.string("layoutFlexDir")?.let { Raw.Keyword(it) }
        "flex-wrap" -> shape.string("layoutWrapType")?.let { Raw.Keyword(it) }
        "align-items" -> shape.string("layoutAlignItems")?.let { Raw.Keyword(it) }
        "align-content" -> shape.string("layoutAlignContent")?.let { Raw.Keyword(it) }
        "justify-items" -> shape.string("layoutJustifyItems")?.let { Raw.Keyword(it) }
        "justify-content" -> shape.string("layoutJustifyContent")?.let { Raw.Keyword(it) }
        "align-self" -> alignSelf(shape)
        "justify-self" -> justifySelf(shape)
        "grid-template-rows" -> tracks(shape, "layoutGridRows")
        "grid-template-columns" -> tracks(shape, "layoutGridColumns")
        "grid-template-areas" -> templateAreas(shape)
        "grid-column" -> gridCoordinate(shape, "column", spanKey = "columnSpan")
        "grid-row" -> gridCoordinate(shape, "row", spanKey = "rowSpan")
        "grid-area" -> gridArea(shape)
        "grid-auto-flow" -> if (isGrid(shape) && shape.string("layoutGridDir") == "column") Raw.Text("column") else null
        "gap", "row-gap", "column-gap" -> gap(property, shape)
        else -> plain(shape[camel(property)])
    }

    private fun position(shape: JSON): Raw? {
        val inFlow = isLayoutChild(shape) && !isAbsolute(shape)
        if ((inFlow && (isGroupLike(shape) || isFrame(shape) || isSVGMarkup(shape))) || isRootFrame(shape)) {
            return Raw.Keyword("relative")
        }
        return if (inFlow) null else Raw.Keyword("absolute")
    }

    /**
     * `get-shape-position`: the shape's unrotated box in its parent's axes, from the parent's
     * box, inside its border.
     */
    private fun shapePosition(shape: JSON, horizontal: Boolean): Double? {
        if (isRootFrame(shape) || (isLayoutChild(shape) && !isAbsolute(shape))) return null
        val parentShape = parent(shape) ?: return null
        val parentRect = selrect(parentShape)
        val parentValue = if (horizontal) parentRect?.x else parentRect?.y
        var border = 0.0
        val stroke = parentShape.objects("strokes").firstOrNull()
        if (stroke != null && stroke.string("strokeStyle") != "none" && !isSVGMarkup(parentShape)) {
            border = stroke.num("strokeWidth") ?: 0.0
        }
        val center = Pt(
            (parentRect?.x ?: 0.0) + (parentRect?.width ?: 0.0) / 2,
            (parentRect?.y ?: 0.0) + (parentRect?.height ?: 0.0) / 2,
        )
        val matrix = Matrix.translation(center.x, center.y)
            .multiplied(inverseTransform(parentShape))
            .multiplied(Matrix.translation(-center.x, -center.y))
        val points = corners(shape).map(matrix::apply)
        val geometry = geometry(points) ?: return null
        return (if (horizontal) geometry.x else geometry.y) - (parentValue ?: 0.0) - border
    }

    private fun transform(shape: JSON): String? {
        val parentInverse = inverseTransform(parent(shape))
        val matrix = if (isSVGMarkup(shape)) {
            parentInverse
        } else {
            (Matrix.from(shape.obj("transform")) ?: Matrix.IDENTITY).multiplied(parentInverse)
        }
        val text = if (matrix.isUnit) {
            null
        } else {
            "matrix(" + listOf(matrix.a, matrix.b, matrix.c, matrix.d, matrix.e, matrix.f).joinToString(", ") { fixed(it) } + ")"
        }
        return if (hasWrapper(shape)) "translate(-50%, -50%) " + (text ?: "") else text
    }

    private fun width(shape: JSON): Raw? {
        if ((shape.string("id") ?: "") in rootShapes && isAnyLayout(shape)) return Raw.Keyword("fill")
        if (isText(shape) && shape.string("growType") == "auto-width") return null
        return shapeSize(shape, horizontal = true)
    }

    private fun height(shape: JSON): Raw? {
        if ((shape.string("id") ?: "") in rootShapes && isAnyLayout(shape)) return null
        if (isText(shape) && shape.string("growType") == "auto-height") return null
        return shapeSize(shape, horizontal = false)
    }

    /** `get-shape-size`: 100 % or auto as the layout sizes it, else the box. */
    private fun shapeSize(shape: JSON, horizontal: Boolean): Raw? {
        val parentShape = shape.string("id")?.let { objects[it] }?.let { parent(it) } ?: parent(shape)
        val h = shape.string("layoutItemHSizing")
        val v = shape.string("layoutItemVSizing")
        val sizing = if (horizontal) h else v
        val direction = parentShape?.string("layoutFlexDir") ?: ""
        val rows = direction in listOf("row", "row-reverse")
        val columns = direction in listOf("column", "column-reverse")
        if (isFlexChild(shape) && ((!horizontal && rows && v == "fill") || (horizontal && columns && h == "fill"))) {
            return Raw.Keyword("fill")
        }
        if (isFlexChild(shape) && sizing == "fill") return null
        if (isGridChild(shape) && sizing == "fill") return null
        if (isAnyLayout(shape) && sizing == "auto" && !isSVGMarkup(shape)) return Raw.Keyword("auto")
        selrect(shape)?.let { return Raw.Number(if (horizontal) it.width else it.height) }
        return shape.num(if (horizontal) "width" else "height")?.let { Raw.Number(it) }
    }

    private fun minSize(shape: JSON, horizontal: Boolean): Raw? {
        if (isLayoutChild(shape)) {
            shape.num(if (horizontal) "layoutItemMinW" else "layoutItemMinH")?.let { return Raw.Number(it) }
        }
        val auto = shape.string(if (horizontal) "layoutItemHSizing" else "layoutItemVSizing") == "auto"
        val rect = selrect(shape)
        if (auto && isFrame(shape) && !shape.truthy("showContent") && rect != null) {
            return Raw.Number(if (horizontal) rect.width else rect.height)
        }
        return null
    }

    private fun margin(shape: JSON): Raw? {
        if (!isLayoutChild(shape) || isAbsolute(shape)) return null
        val margin = shape.obj("layoutItemMargin") ?: emptyMap()
        val values = listOf("m1", "m2", "m3", "m4").map { margin.num(it) ?: 0.0 }
        return if (values.any { it != 0.0 }) Raw.Numbers(values) else null
    }

    private fun marginSide(shape: JSON, key: String): Raw? {
        if (!isLayoutChild(shape) || isAbsolute(shape)) return null
        val value = shape.obj("layoutItemMargin")?.num(key) ?: return null
        return if (value != 0.0) Raw.Numbers(listOf(value)) else null
    }

    private fun padding(shape: JSON): Raw? {
        val padding = shape.obj("layoutPadding") ?: return null
        val values = listOf("p1", "p2", "p3", "p4").map { padding.num(it) ?: 0.0 }
        return if (values.any { it != 0.0 }) Raw.Numbers(values) else null
    }

    private fun paddingSide(shape: JSON, key: String): Raw? {
        val value = shape.obj("layoutPadding")?.num(key) ?: return null
        return if (value != 0.0) Raw.Numbers(listOf(value)) else null
    }

    private fun sideWidth(shape: JSON, index: Int): Raw? {
        val stroke = if (shape["strokes"] != null) shape.objects("strokes").firstOrNull() else shape
        val widths = perSideWidths(stroke) ?: return null
        return Raw.Width(widths[index])
    }

    private fun borderRadius(shape: JSON): Raw? {
        if (type(shape) == "circle") return Raw.Text("50%")
        if (shape["rx"] != null) return Raw.Numbers(listOf(shape.num("rx") ?: 0.0))
        val radii = listOf("r1", "r2", "r3", "r4").mapNotNull { shape.num(it) }
        return if (radii.size == 4) Raw.Numbers(radii) else null
    }

    private fun corner(shape: JSON, key: String): Raw? {
        val radius = shape.num(key) ?: return null
        return if (radius != 0.0) Raw.Numbers(listOf(radius)) else null
    }

    private fun background(shape: JSON): Raw? {
        val fill = shape.objects("fills").firstOrNull()
        if ((shape.array("fills")?.size ?: 0) != 1 || fill == null || isSVGMarkup(shape) || type(shape) == "group") {
            return null
        }
        return Raw.PaintValue(paint(fill).sized(gradientSize(shape)))
    }

    /** `get-border`: the first stroke, its gradient relative to the shape's box. */
    private fun border(shape: JSON): Stroke? {
        if (isSVGMarkup(shape)) return null
        val stroke = strokeData(shape.objects("strokes").firstOrNull()) ?: return null
        return Stroke(stroke.color.sized(gradientSize(shape)), stroke.style, stroke.width)
    }

    private fun flex(shape: JSON): Raw? {
        if (!isFlexChild(shape)) return null
        val direction = parent(shape)?.string("layoutFlexDir") ?: ""
        val fills = (direction in listOf("row", "row-reverse") && shape.string("layoutItemHSizing") == "fill") ||
            (direction in listOf("column", "column-reverse") && shape.string("layoutItemVSizing") == "fill")
        return if (fills) Raw.Number(1.0) else null
    }

    /** `get-flex-shrink`, typos and all: it reads the shape's own direction. */
    private fun flexShrink(shape: JSON): Raw? {
        if (!isFlexChild(shape)) return null
        val direction = shape.string("layoutFlexDir") ?: ""
        val h = shape.string("layoutItemHSizing")
        val v = shape.string("layoutItemVSizing")
        if (direction in listOf("row", "reverse-row") && h == "fill") return null
        if (direction in listOf("column", "column-row") && v == "fill") return null
        if (h == "auto" || v == "auto") return null
        return Raw.Number(0.0)
    }

    private fun cells(grid: JSON?): List<JSON> {
        val cells = grid?.obj("layoutGridCells") ?: return emptyList()
        return cells.keys.sorted().mapNotNull { cells.obj(it) }
    }

    private fun cellOf(shape: JSON): JSON? {
        val id = shape.string("id") ?: return null
        return cells(parent(shape)).firstOrNull { id in it.strings("shapes") }
    }

    private fun cellAt(grid: JSON, row: Int, column: Int): JSON? = cells(grid).firstOrNull { cell ->
        val r = (cell.num("row") ?: 0.0).toInt()
        val c = (cell.num("column") ?: 0.0).toInt()
        val rows = (cell.num("rowSpan") ?: 0.0).toInt()
        val columns = (cell.num("columnSpan") ?: 0.0).toInt()
        row >= r && column >= c && column < c + columns && row < r + rows
    }

    private fun alignSelf(shape: JSON): Raw? {
        if (isFlexChild(shape)) return shape.string("layoutItemAlignSelf")?.let { Raw.Keyword(it) }
        if (!isGridChild(shape)) return null
        val align = cellOf(shape)?.string("alignSelf")
        if (align != "auto") return align?.let { Raw.Keyword(it) }
        return if (shape.string("layoutItemVSizing") == "fill") Raw.Keyword("stretch") else null
    }

    private fun justifySelf(shape: JSON): Raw? {
        if (!isGridChild(shape)) return null
        val justify = cellOf(shape)?.string("justifySelf")
        if (justify != "auto") return justify?.let { Raw.Keyword(it) }
        return if (shape.string("layoutItemHSizing") == "fill") Raw.Keyword("stretch") else null
    }

    private fun tracks(shape: JSON, key: String): Raw? {
        val tracks = shape.objects(key)
        return if (tracks.isEmpty()) null else Raw.Tracks(tracks)
    }

    private fun templateAreas(shape: JSON): Raw? {
        if (!isGrid(shape) || cells(shape).none { isArea(it) }) return null
        val rows = shape.array("layoutGridRows")?.size ?: 0
        val columns = shape.array("layoutGridColumns")?.size ?: 0
        val lines = (0 until rows).map { row ->
            "\"" + (0 until columns).joinToString(" ") { column ->
                (cellAt(shape, row + 1, column + 1)?.string("areaName") ?: ".").replace(" ", "-")
            } + "\""
        }
        return Raw.Text(lines.joinToString("\n"))
    }

    private fun gridCoordinate(shape: JSON, key: String, spanKey: String): Raw? {
        if (!isGridChild(shape) || isAbsolute(shape)) return null
        val cell = cellOf(shape) ?: return null
        if (isArea(cell)) return null
        val placed = cell.string("position") == "manual" ||
            (cell.num("rowSpan") ?: 0.0) > 1 || (cell.num("columnSpan") ?: 0.0) > 1
        if (!placed) return null
        val value = cell.num(key) ?: return null
        val span = cell.num(spanKey)
        if (span != null && span > 1) return Raw.Text("${InspectCSS.js(value)} / ${InspectCSS.js(value + span)}")
        return Raw.Number(value)
    }

    private fun gridArea(shape: JSON): Raw? {
        if (!isGridChild(shape) || isAbsolute(shape)) return null
        val cell = cellOf(shape) ?: return null
        if (!isArea(cell)) return null
        val name = cell.string("areaName") ?: return null
        return Raw.Text(name.replace(" ", "-"))
    }

    /** `ctl/gaps` → `gap` when row and column gap match, else `row-gap` / `column-gap`. */
    private fun gap(property: String, shape: JSON): Raw? {
        val gap = shape.obj("layoutGap")
        val row = gap?.num("rowGap")?.let { if (it.isFinite()) it else 0.0 } ?: 0.0
        val column = gap?.num("columnGap")?.let { if (it.isFinite()) it else 0.0 } ?: 0.0
        return when (property) {
            "gap" -> if (row == column && (row != 0.0 || column != 0.0)) Raw.Numbers(listOf(row)) else null
            "row-gap" -> if (row != column && row != 0.0) Raw.Numbers(listOf(row)) else null
            else -> if (row != column && column != 0.0) Raw.Numbers(listOf(column)) else null
        }
    }

    // MARK: Formats (`style-css-formats/format-value`)

    private enum class Formatter {
        Position, Size, Color, Border, BorderImage, BorderStyle, BorderWidth, BorderColor,
        SizeArray, StringOrSizeArray, Tracks, Shadows, Blur,
    }

    fun format(property: String, raw: Raw): String? {
        val formatter = formatters[property]
        return when {
            formatter == Formatter.Position && raw is Raw.Number -> InspectCSS.pixels(raw.value)
            formatter == Formatter.Size && raw == Raw.Keyword("fill") -> "100%"
            formatter == Formatter.Size && raw == Raw.Keyword("auto") -> "auto"
            formatter == Formatter.Size && raw is Raw.Number -> InspectCSS.pixels(raw.value)
            formatter == Formatter.Color && raw is Raw.PaintValue -> color(raw.paint)
            // A gradient goes to `border-image`; the border stays transparent.
            formatter == Formatter.Border && raw is Raw.StrokeValue -> listOf(
                raw.stroke.width?.let(InspectCSS::pixels) ?: "", raw.stroke.style ?: "",
                if (raw.stroke.color.gradient == null) color(raw.stroke.color) ?: "" else "transparent",
            ).joinToString(" ")
            formatter == Formatter.BorderImage && raw is Raw.StrokeValue -> "${color(raw.stroke.color) ?: ""} 1"
            formatter == Formatter.BorderStyle && raw is Raw.StrokeValue -> raw.stroke.style
            formatter == Formatter.BorderWidth && raw is Raw.StrokeValue -> raw.stroke.width?.let(InspectCSS::pixels)
            formatter == Formatter.BorderWidth && raw is Raw.Width -> raw.width?.let(InspectCSS::pixels)
            formatter == Formatter.BorderColor && raw is Raw.StrokeValue -> color(raw.stroke.color)
            (formatter == Formatter.SizeArray || formatter == Formatter.StringOrSizeArray) &&
                raw is Raw.Numbers && raw.values.isNotEmpty() -> raw.values.joinToString(" ", transform = InspectCSS::pixels)
            formatter == Formatter.Tracks && raw is Raw.Tracks -> raw.tracks.joinToString(" ") { track(it) }
            formatter == Formatter.Shadows && raw is Raw.Shadows -> raw.shadows.joinToString(", ") { shadow(it) }
            formatter == Formatter.Blur && raw is Raw.Number -> "blur(${InspectCSS.pixels(raw.value)})"
            else -> plainText(raw)
        }
    }

    /** `format-shadow->css`: "inset 0px 2px 4px 0px #00000033". */
    private fun shadow(shadow: JSON): String {
        val paint = shadow.obj("color")?.let { color ->
            Paint(color.string("color"), color.num("opacity"), color.obj("gradient"), color.obj("image"))
        } ?: Paint()
        val numbers = listOf("offsetX", "offsetY", "blur", "spread").map { key ->
            (shadow.num(key)?.let(InspectCSS::js) ?: "") + "px"
        }
        return (if (shadow.string("style") == "inner-shadow") "inset " else "") +
            numbers.joinToString(" ") + " " + (color(paint) ?: "")
    }

    /** `format-color-value`: an image, a gradient, or the color in the chosen color space. */
    fun color(paint: Paint): String? {
        paint.image?.let { image ->
            val id = image.string("id") ?: ""
            val url = image.string("dataUri")
                ?: server?.let { it.trimEnd('/') + "/assets/by-file-media-id/" + id }
                ?: "assets/by-file-media-id/$id"
            val opacity = paint.opacity ?: 1.0
            if (opacity == 1.0) return "url($url) no-repeat center center / cover"
            // CSS can't fade a background image: Penpot lays a white gradient over it.
            val veil: JSON = mapOf(
                "type" to "linear",
                "stops" to listOf(
                    mapOf("color" to "#FFFFFF", "opacity" to opacity),
                    mapOf("color" to "#FFFFFF", "opacity" to opacity),
                ),
            )
            return "${gradient(veil, null)}, url($url) no-repeat center center / cover"
        }
        paint.gradient?.let { return gradient(it, paint.size) }
        val hex = paint.color ?: return null
        val opacity = paint.opacity ?: 1.0
        return when (format) {
            InspectCSS.ColorFormat.Hex -> hex + opacityHex(opacity).uppercase()
            InspectCSS.ColorFormat.Rgba -> {
                val (r, g, b) = rgb(hex)
                "rgba($r, $g, $b, ${InspectCSS.formatNumber(opacity)})"
            }
            InspectCSS.ColorFormat.Hsla -> {
                val (h, s, l) = hsl(rgb(hex))
                "hsla(${h.toInt()}, ${InspectCSS.formatNumber(s * 100)}%, " +
                    "${InspectCSS.formatNumber(l * 100)}%, ${InspectCSS.formatNumber(opacity)})"
            }
        }
    }

    // MARK: Stylesheet (`get-shape-css-selector`)

    fun rule(shape: JSON): String? {
        if (selrect(shape) == null) return null
        val selector = InspectCSS.selector(shape)
        val wrapper = hasWrapper(shape)
        val properties = if (wrapper) {
            InspectCSS.shapeProperties.filter { it !in wrapperProperties }
        } else {
            InspectCSS.shapeProperties
        }
        val parts = mutableListOf("/* ${shape.string("name") ?: ""} */")
        if (wrapper) {
            val declarations = wrapperProperties.mapNotNull { css(it, shape) }.toMutableList()
            val (width, height) = wrapperSize(shape)
            declarations += CSS("width", InspectCSS.pixels(width))
            declarations += CSS("height", InspectCSS.pixels(height))
            if (!isLayoutChild(shape) || !isAbsolute(shape)) declarations += CSS("position", "relative")
            parts += ".$selector-wrapper {\n${lines(declarations)}\n}"
            parts += ".$selector-wrapper > * {\n  position: absolute;\n  left: 50%;\n  top: 50%;\n}"
        }
        val bounds = if (isSVGMarkup(shape)) objectBounds(shape) else null
        val box = selrect(shape)
        if (bounds != null && box != null) {
            val translate = "translate(${InspectCSS.js(bounds.x - box.x)}px,${InspectCSS.js(bounds.y - box.y)}px)"
            parts += ".$selector > svg {\n  position: absolute;\n  top: 0px;\n  left: 0px;\n  transform: $translate;\n}"
        }
        parts += ".$selector {\n${block(properties, shape)}\n}"
        if (isText(shape)) textCSS(shape, selector)?.let { parts += it }
        return parts.joinToString("\n")
    }

    /** `gpo/parent-coords-bounds`: the wrapper's size, the shape's corners in its parent's axes. */
    private fun wrapperSize(shape: JSON): Pair<Double, Double> {
        val child = corners(shape)
        val parentCorners = parent(shape)?.let { corners(it) } ?: emptyList()
        val origin = parentCorners.firstOrNull() ?: Pt.zero
        // The parent's axes as vectors.
        var horizontal = Pt(1.0, 0.0)
        var vertical = Pt(0.0, 1.0)
        if (parentCorners.size >= 4) {
            horizontal = Pt(parentCorners[1].x - origin.x, parentCorners[1].y - origin.y)
            vertical = Pt(parentCorners[3].x - origin.x, parentCorners[3].y - origin.y)
        }
        fun length(v: Pt): Double = hypot(v.x, v.y)
        fun t(p: Pt, along: Pt): Double {
            val squared = along.x * along.x + along.y * along.y
            return if (squared == 0.0) 0.0 else ((p.x - origin.x) * along.x + (p.y - origin.y) * along.y) / squared
        }
        if (child.isEmpty()) return 0.01 to 0.01
        val th = child.map { t(it, horizontal) }
        val tv = child.map { t(it, vertical) }
        return max(0.01, (th.max() - th.min()) * length(horizontal)) to
            max(0.01, (tv.max() - tv.min()) * length(vertical))
    }

    // MARK: Object bounds (`gsb/get-object-bounds`), for an SVG shape's `> svg` rule

    private class Filter(val type: String, val params: JSON)

    private fun filters(shape: JSON): List<Filter> {
        val shadows = shape.objects("shadow").filter { !it.truthy("hidden") }
        val filters = shadows.filter { it.string("style") == "drop-shadow" }.map { Filter("drop-shadow", it) }.toMutableList()
        filters += shadows.filter { it.string("style") == "inner-shadow" }.map { Filter("inner-shadow", it) }
        val blur = shape.obj("blur")
        if (blur != null && !blur.truthy("hidden") && blur.string("type") == "layer-blur") {
            filters += Filter("layer-blur", blur)
        }
        return filters
    }

    private fun filterBounds(rect: Rect, filters: List<Filter>, blur: Double): Rect {
        val rects = mutableListOf(rect)
        for (filter in filters) {
            if (filter.type != "drop-shadow") continue
            val ox = filter.params.num("offsetX") ?: 0.0
            val oy = filter.params.num("offsetY") ?: 0.0
            val spread = filter.params.num("spread") ?: 0.0
            val shadowBlur = filter.params.num("blur") ?: 0.0
            rects += Rect(
                min(rect.x, rect.x + ox - spread - shadowBlur - 5),
                min(rect.y, rect.y + oy - spread - shadowBlur - 5),
                rect.width + abs(ox) + spread * 2 + shadowBlur * 2 + 10,
                rect.height + abs(oy) + spread * 2 + shadowBlur * 2 + 10,
            )
        }
        val delta = blur * 2
        return (Rect.join(rects) ?: rect).grown(delta, delta)
    }

    private fun shapeFilterBounds(shape: JSON): Rect? {
        if (type(shape) == "svg-raw" && shape.obj("content")?.string("tag") != "svg") return selrect(shape)
        val box = Rect.bounding(points(shape)) ?: selrect(shape)
        val blur = shape.obj("blur")?.num("value") ?: 0.0
        box ?: return null
        if (shape.objects("shadow").isEmpty() && blur == 0.0) return box
        return filterBounds(box, filters(shape), blur)
    }

    /** `calculate-base-bounds`, ignoring the stroke margin as `get-object-bounds` does. */
    private fun baseBounds(shape: JSON): Rect? {
        val bounds = shapeFilterBounds(shape) ?: return null
        val shadows = shape.objects("shadow").filter {
            !it.truthy("hidden") && (it.string("style") ?: "drop-shadow") == "drop-shadow"
        }
        fun extent(shadow: JSON, offsetKey: String): Double {
            val offset = abs(shadow.num(offsetKey) ?: 0.0)
            val spread = shadow.num("spread") ?: 0.0
            val blur = shadow.num("blur") ?: 0.0
            return offset + 2 * spread + 2 * blur + 10
        }
        val width = shadows.maxOfOrNull { extent(it, "offsetX") } ?: 0.0
        val height = shadows.maxOfOrNull { extent(it, "offsetY") } ?: 0.0
        return bounds.grown(ceil(max(0.0, width)), ceil(max(0.0, height)))
    }

    private fun objectBounds(shape: JSON): Rect? {
        val base = baseBounds(shape) ?: return null
        val rects = mutableListOf(base)
        val children = shape.strings("shapes")
        val leaf = children.isEmpty() || shape.truthy("maskedGroup") || type(shape) == "bool" ||
            (isFrame(shape) && !shape.truthy("showContent"))
        if (!leaf) {
            val pending = ArrayDeque(children)
            val processed = mutableSetOf<String>()
            while (pending.isNotEmpty()) {
                val id = pending.removeFirst()
                if (!processed.add(id)) continue
                val child = objects[id] ?: continue
                if (!child.truthy("hidden")) baseBounds(child)?.let { rects += it }
                val descends = !child.truthy("hidden") && child.strings("shapes").isNotEmpty() &&
                    (!isFrame(child) || child.truthy("showContent")) &&
                    (type(child) != "group" || !child.truthy("maskedGroup"))
                if (descends) pending.addAll(0, child.strings("shapes"))
            }
        }
        val joined = Rect.join(rects) ?: base
        return filterBounds(joined, filters(shape), shape.obj("blur")?.num("value") ?: 0.0)
    }

    // MARK: Text (`generate-text-css`, `app.main.ui.shapes.text.styles`)

    private fun textCSS(shape: JSON, selector: String): String? {
        val content = shape.obj("content") ?: return null
        val rules = mutableListOf<String>()
        var hasList = false
        fun visit(node: JSON, path: String?, index: Int) {
            val id = (path?.let { "$it-" } ?: "") + (node.string("type") ?: "text") + "-$index"
            val properties = when (node.string("type")) {
                "root" -> rootStyles(node)
                "paragraph-set" -> paragraphSetStyles(shape)
                "paragraph" -> {
                    val styles = paragraphStyles(node).toMutableList()
                    if (isList(node)) styles += "listStyleType" to node["listStyleType"]
                    styles
                }
                else -> textStyles(shape, node)
            }
            rules += nodeRule(".$selector .$id", properties)
            if (node.string("type") == "paragraph" && isList(node)) {
                hasList = true
                val span = node.objects("children").firstOrNull() ?: emptyMap()
                val marker = mutableListOf<Pair<String, Any?>>("fontSize" to "${text(span["fontSize"] ?: "14")}px")
                markerColor(shape, span)?.let { marker += "color" to it }
                rules += nodeRule(".$selector .$id::marker", marker)
            }
            node.objects("children").forEachIndexed { childIndex, child -> visit(child, id, childIndex) }
        }
        visit(content, null, 0)
        if (hasList) rules += ".$selector ul {\n  margin: 0;\n  padding: 0;\n}"
        return rules.joinToString("\n")
    }

    // MARK: Order (`ctst/sort-z-index`)

    private class Chain(val parents: List<String>, val index: Map<String, Int>)

    private fun parentsWithIndex(id: String): Chain {
        val parents = mutableListOf<String>()
        val index = mutableMapOf<String, Int>()
        var current = id
        while (true) {
            val parentID = objects[current]?.string("parentId") ?: break
            if (parentID == current) break
            val parentShape = objects[parentID] ?: break
            if (parentID in parents) break
            parents += parentID
            parentShape.strings("shapes").indexOf(current).takeIf { it >= 0 }?.let { index[parentID] = it }
            current = parentID
        }
        return Chain(parents, index)
    }

    /**
     * The shapes with the topmost sibling first, a parent before its children; in a layout,
     * by z-index, then in the layout's order.
     */
    fun sortedByZIndex(ids: List<String>): List<String> {
        val chains = ids.associateWith { parentsWithIndex(it) }
        fun isOver(a: String, b: String): Boolean {
            val chainA = chains.getValue(a)
            val chainB = chains.getValue(b)
            val setB = (listOf(b) + chainB.parents).toSet()
            val base = (listOf(a) + chainA.parents).firstOrNull { it in setB } ?: InspectCSS.ROOT_ID
            if (base == a) return false
            if (base == b) return true
            val indexA = chainA.index[base] ?: -1
            val indexB = chainB.index[base] ?: -1
            val layered = isAnyLayout(objects[base])
            var zA = 0.0
            var zB = 0.0
            val shapes = objects[base]?.strings("shapes")
            if (layered && shapes != null) {
                fun z(index: Int): Double =
                    if (index in shapes.indices) objects[shapes[index]]?.num("layoutItemZIndex") ?: 0.0 else 0.0
                zA = z(indexA)
                zB = z(indexB)
            }
            if (zA == zB) return if (layered) indexA > indexB else indexA < indexB
            return zA < zB
        }
        // Swift sorts by `a != b && !isOver(a, b)`. Java's sort wants a consistent comparator:
        // two shapes neither is over (siblings the data doesn't index) compare equal.
        return ids.sortedWith { a, b ->
            val over = isOver(a, b)
            when {
                a == b || over == isOver(b, a) -> 0
                over -> 1
                else -> -1
            }
        }
    }

    companion object {
        /** `gsh/calculate-geometry`'s selrect: the unrotated box the points span. */
        fun geometry(points: List<Pt>): Rect? {
            if (points.size < 4) return null
            val box = Rect.bounding(points) ?: return null
            val width = hypot(points[1].x - points[0].x, points[1].y - points[0].y)
            val height = hypot(points[0].x - points[3].x, points[0].y - points[3].y)
            val cx = box.x + box.width / 2
            val cy = box.y + box.height / 2
            return Rect(cx - width / 2, cy - height / 2, width, height)
        }

        /** `get-stroke-data`: null for no stroke or a stroke of style none. */
        fun strokeData(stroke: JSON?): Stroke? {
            if (stroke == null || stroke.string("strokeStyle") == "none") return null
            return Stroke(
                color = Paint(stroke.string("strokeColor"), stroke.num("strokeOpacity"), stroke.obj("strokeColorGradient")),
                style = stroke.string("strokeStyle"),
                width = stroke.num("strokeWidth"),
            )
        }

        /** `stroke-per-side-widths`: top, right, bottom, left when they differ. */
        fun perSideWidths(stroke: JSON?): List<Double?>? {
            stroke ?: return null
            val width = stroke.num("strokeWidth")
            val sides = listOf("strokeWidthTop", "strokeWidthRight", "strokeWidthBottom", "strokeWidthLeft")
                .map { stroke.num(it) ?: width }
            return if (sides.all { it == sides[0] }) null else sides
        }

        fun paint(fill: JSON): Paint = Paint(
            fill.string("fillColor"), fill.num("fillOpacity"), fill.obj("fillColorGradient"), fill.obj("fillImage"),
        )

        private fun isArea(cell: JSON): Boolean =
            cell.string("position") == "area" && !cell.string("areaName").isNullOrEmpty()

        /** `(get shape property)`: a property Penpot reads straight off the shape. */
        private fun plain(value: Any?): Raw? = when (value) {
            is String -> Raw.Keyword(value)
            is Boolean -> Raw.Text(if (value) "true" else "false")
            is Number -> Raw.Number(value.toDouble())
            else -> null
        }

        /** "blend-mode" → "blendMode", the JSON key. */
        fun camel(property: String): String {
            val parts = property.split("-")
            return parts[0] + parts.drop(1).joinToString("") { it.take(1).uppercase() + it.drop(1) }
        }

        private val formatters: Map<String, Formatter> = buildMap {
            putAll(
                mapOf(
                    "left" to Formatter.Position, "top" to Formatter.Position, "background" to Formatter.Color,
                    "border" to Formatter.Border, "border-image" to Formatter.BorderImage,
                    "border-style" to Formatter.BorderStyle,
                    "border-color" to Formatter.BorderColor, "box-shadow" to Formatter.Shadows,
                    "filter" to Formatter.Blur, "backdrop-filter" to Formatter.Blur,
                    "grid-template-rows" to Formatter.Tracks, "grid-template-columns" to Formatter.Tracks,
                ),
            )
            for (key in listOf(
                "width", "height", "max-height", "max-block-size", "min-height", "min-block-size",
                "max-width", "max-inline-size", "min-width", "min-inline-size",
            )) put(key, Formatter.Size)
            for (key in listOf(
                "border-radius", "border-start-start-radius", "border-start-end-radius",
                "border-end-start-radius", "border-end-end-radius",
            )) put(key, Formatter.StringOrSizeArray)
            for (key in listOf(
                "border-width", "border-block-start-width", "border-inline-end-width",
                "border-block-end-width", "border-inline-start-width",
            )) put(key, Formatter.BorderWidth)
            for (key in listOf(
                "gap", "row-gap", "column-gap", "padding", "padding-inline-start", "padding-inline-end",
                "padding-block-start", "padding-block-end", "margin", "margin-block-start",
                "margin-block-end", "margin-inline-start", "margin-inline-end",
            )) put(key, Formatter.SizeArray)
        }

        /** `(if (keyword? value) (d/name value) value)`, as `str` writes it. */
        private fun plainText(raw: Raw): String? = when (raw) {
            is Raw.Number -> InspectCSS.js(raw.value)
            is Raw.Text -> raw.text
            is Raw.Keyword -> raw.name
            is Raw.Numbers -> raw.values.joinToString(" ", transform = InspectCSS::js)
            else -> null
        }

        private fun track(track: JSON): String {
            val value = track.num("value") ?: 0.0
            return when (track.string("type")) {
                "flex" -> InspectCSS.js(InspectCSS.precision(value, 2)) + "fr"
                "percent" -> InspectCSS.js(InspectCSS.precision(value / 100 * 100, 2)) + "%"
                "auto" -> "auto"
                else -> InspectCSS.pixels(value)
            }
        }

        /** `uc/get-gradient-size`: the size of the shape's `selrect`. */
        fun gradientSize(shape: JSON): Pair<Double, Double>? {
            val selrect = shape.obj("selrect") ?: return null
            return (selrect.num("width") ?: 0.0) to (selrect.num("height") ?: 0.0)
        }

        /**
         * `uc/gradient->css`: the gradient's points are relative to a box of [size] (a 1×1 box
         * when null). A linear gradient keeps its angle and where its stops fall on the CSS
         * gradient line; a radial one its centre and the size of its ellipse, turned to the
         * closest axis (CSS can't rotate it). Stops sorted by offset, as CSS needs them.
         */
        fun gradient(gradient: JSON, size: Pair<Double, Double>?): String {
            val width = size?.first ?: 1.0
            val height = size?.second ?: 1.0
            val linear = gradient.string("type") == "linear"
            val line = if (linear) linearGradientLine(gradient, width, height) else null
            val stops = gradient.objects("stops")
                .sortedBy { it.num("offset") ?: 0.0 }
                .joinToString(",") { stop ->
                    val (r, g, b) = rgb(stop.string("color") ?: "")
                    val opacity = stop.num("opacity")?.let(InspectCSS::js) ?: ""
                    val offset = stop.num("offset") ?: 0.0
                    val place = line?.let { it.start + offset * (it.end - it.start) } ?: offset
                    "rgba($r, $g, $b, $opacity) ${InspectCSS.js(InspectCSS.precision(place * 100, 2))}%"
                }
            if (line != null) return "linear-gradient(${InspectCSS.js(InspectCSS.precision(line.angle, 2))}deg, $stops)"
            val (rx, ry, cx, cy) = radialGradientShape(gradient, width, height)
            fun pct(value: Double) = InspectCSS.js(InspectCSS.precision(value, 2)) + "%"
            return "radial-gradient(ellipse ${pct(rx)} ${pct(ry)} at ${pct(cx)} ${pct(cy)}, $stops)"
        }

        private class GradientLine(val angle: Double, val start: Double, val end: Double)

        /**
         * `linear-gradient-line`: the CSS angle in degrees and where the start and end points
         * fall on the CSS gradient line (0 and 1 are its ends). No points: top to bottom.
         */
        private fun linearGradientLine(gradient: JSON, width: Double, height: Double): GradientLine {
            val sx = gradient.num("startX")
            val sy = gradient.num("startY")
            val ex = gradient.num("endX")
            val ey = gradient.num("endY")
            if (sx == null || sy == null || ex == null || ey == null) return GradientLine(180.0, 0.0, 1.0)
            val dx = (ex - sx) * width
            val dy = (ey - sy) * height
            if (dx == 0.0 && dy == 0.0) return GradientLine(180.0, 0.0, 1.0)
            val angle = atan2(dx, -dy)
            val ux = sin(angle)
            val uy = -cos(angle)
            val length = abs(width * ux) + abs(height * uy)
            fun place(x: Double, y: Double) =
                0.5 + ((x * width - width / 2) * ux + (y * height - height / 2) * uy) / length
            // `mod` takes the divisor's sign.
            val degrees = Math.toDegrees(angle)
            return GradientLine(degrees - 360 * floor(degrees / 360), place(sx, sy), place(ex, ey))
        }

        /**
         * `radial-gradient-shape`: the ellipse's radii and centre in percent of the box. One
         * radius runs from the centre to the end point, the other across it, the gradient's
         * `width` (its absolute value) times as long and scaled by the box's proportion.
         */
        private fun radialGradientShape(gradient: JSON, width: Double, height: Double): List<Double> {
            val sx = gradient.num("startX")
            val sy = gradient.num("startY")
            val ex = gradient.num("endX")
            val ey = gradient.num("endY")
            if (sx == null || sy == null || ex == null || ey == null) return listOf(50.0, 50.0, 50.0, 50.0)
            val dx = (ex - sx) * width
            val dy = (ey - sy) * height
            val radius = sqrt(dx * dx + dy * dy)
            val across = radius * abs(gradient.num("width") ?: 1.0) * (width / height)
            val (rx, ry) = if (abs(dx) > abs(dy)) radius to across else across to radius
            return listOf(rx / width * 100, ry / height * 100, sx * 100, sy * 100)
        }

        /** `d/opacity-to-hex`: "ff" for 1. */
        fun opacityHex(opacity: Double): String {
            val text = InspectCSS.jsRound(opacity * 255).toInt().toString(16)
            return if (text.length < 2) "0$text" else text
        }

        /** `cc/hex->rgb`: `parseInt` of what follows the first character. */
        fun rgb(hex: String): Triple<Int, Int, Int> {
            val digits = hex.drop(1).takeWhile { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }.take(15)
            val parsed = digits.toLongOrNull(16) ?: return Triple(0, 0, 0)
            val value = parsed.toInt()
            return Triple(value shr 16, (value shr 8) and 255, value and 255)
        }

        /** `cc/rgb->hsl`: hue in degrees, saturation and lightness in 0…1. */
        fun hsl(rgb: Triple<Int, Int, Int>): Triple<Double, Double, Double> {
            val r = rgb.first / 255.0
            val g = rgb.second / 255.0
            val b = rgb.third / 255.0
            val maximum = maxOf(r, g, b)
            val minimum = minOf(r, g, b)
            val l = (maximum + minimum) / 2
            var h = 0.0
            if (maximum != minimum) {
                h = when {
                    maximum == r -> 60 * ((g - b) / (maximum - minimum))
                    maximum == g -> 120 + 60 * ((b - r) / (maximum - minimum))
                    else -> 240 + 60 * ((r - g) / (maximum - minimum))
                }
            }
            val s = when {
                maximum == minimum -> 0.0
                l <= 0.5 -> (maximum - minimum) / (2 * l)
                else -> (maximum - minimum) / (2 - 2 * l)
            }
            return Triple((h + 360) % 360, s, l)
        }

        private val wrapperProperties = listOf(
            "flex-shrink", "margin-block-start", "margin-block-end", "margin-inline-start",
            "margin-inline-end", "max-height", "min-height", "max-width", "min-width", "align-self",
            "justify-self", "grid-column", "grid-row", "z-index", "top", "left", "position",
        )

        private fun isList(node: JSON): Boolean = node.string("listStyleType") == "disc"

        /** `format-js-styles`: camelCase keys as kebab-case declarations; null values left out. */
        private fun nodeRule(selector: String, properties: List<Pair<String, Any?>>): String {
            val lines = properties.mapNotNull { (key, value) -> value?.let { "  ${kebab(key)}: ${text(it)};" } }
            return "$selector {\n${lines.joinToString("\n")}\n}"
        }

        private fun kebab(key: String): String {
            val out = StringBuilder()
            for (character in key) {
                if (character.isUpperCase()) out.append('-').append(character.lowercase()) else out.append(character)
            }
            return out.toString()
        }

        /** A JSON value as `str` writes it. */
        private fun text(value: Any): String = when (value) {
            is Boolean -> if (value) "true" else "false"
            is Number -> InspectCSS.js(value.toDouble())
            else -> value.toString()
        }

        private fun rootStyles(node: JSON): List<Pair<String, Any?>> {
            val styles = mutableListOf<Pair<String, Any?>>(
                "height" to null, "width" to null, "display" to "flex", "whiteSpace" to "break-spaces",
            )
            when (node.string("verticalAlign") ?: "top") {
                "top" -> styles.add("alignItems" to "flex-start")
                "center" -> styles.add("alignItems" to "center")
                "bottom" -> styles.add("alignItems" to "flex-end")
            }
            return styles
        }

        private fun paragraphSetStyles(shape: JSON): List<Pair<String, Any?>> = listOf(
            "display" to "inline-flex", "flexDirection" to "column", "justifyContent" to "inherit",
            "minWidth" to (if (shape.string("growType") == "auto-width") null else "100%"), "marginRight" to "1px",
            "verticalAlign" to "top",
        )

        private fun paragraphStyles(node: JSON): List<Pair<String, Any?>> {
            var lineHeight = node["lineHeight"]
            if (lineHeight == null || lineHeight == "") lineHeight = "1.2"
            return listOf(
                "fontSize" to 0, "lineHeight" to lineHeight, "margin" to 0,
                "textAlign" to (node["textAlign"] ?: "start"),
            )
        }

        private fun textColor(shape: JSON, data: JSON): Pair<String?, Boolean> {
            val fill = data.objects("fills").firstOrNull()
            val color = fill?.string("fillColor") ?: data.string("fillColor")
            val opacity = fill?.num("fillOpacity") ?: data.num("fillOpacity")
            (fill?.obj("fillColorGradient") ?: data.obj("fillColorGradient"))?.let {
                return gradient(it, gradientSize(shape)) to true
            }
            if (color == null || opacity == null) return null to false
            val (r, g, b) = rgb(color)
            return "rgba($r, $g, $b, ${InspectCSS.js(opacity)})" to false
        }

        /** `generate-text-styles` for a run, in Penpot's key order. */
        private fun textStyles(shape: JSON, data: JSON): List<Pair<String, Any?>> {
            val (color, gradient) = textColor(shape, data)
            val styles = mutableListOf<Pair<String, Any?>>(
                "textDecoration" to data["textDecoration"],
                "textTransform" to data["textTransform"],
                "fontSize" to data["fontSize"],
                "color" to (if (gradient) "transparent" else color),
                "background" to (if (gradient) color else null),
                "caretColor" to (if (!gradient && color != null) color else "black"),
                "overflowWrap" to "initial",
                "lineBreak" to "auto",
                "whiteSpace" to (if (shape.string("growType") == "auto-width") "pre" else "break-spaces"),
                "textRendering" to "geometricPrecision",
            )
            if (data.string("lineHeight") == "0") {
                styles += listOf("display" to "inline-block", "verticalAlign" to "top")
            }
            val spacing = data["letterSpacing"] as? String
            if (!spacing.isNullOrEmpty()) styles += "letterSpacing" to spacing + "px"
            val size = data["fontSize"] as? String
            val index = styles.indexOfFirst { it.first == "fontSize" }
            if (!size.isNullOrEmpty() && index >= 0) styles[index] = "fontSize" to size + "px"
            val fontID = data.string("fontId") ?: "sourcesanspro"
            val family = data.string("fontFamily") ?: if (fontID == "sourcesanspro") "sourcesanspro" else null
            if (family != null) {
                styles += listOf(
                    "fontFamily" to "\"$family\"", "fontStyle" to data["fontStyle"], "fontWeight" to data["fontWeight"],
                )
            }
            return styles
        }

        /** A bullet's color: its span's, the first stop of a gradient. */
        private fun markerColor(shape: JSON, span: JSON): String? {
            val gradient = span.objects("fills").firstOrNull()?.obj("fillColorGradient") ?: span.obj("fillColorGradient")
            val stop = gradient?.objects("stops")?.firstOrNull()
            if (stop != null) {
                val (r, g, b) = rgb(stop.string("color") ?: "")
                return "rgba($r, $g, $b, ${stop.num("opacity")?.let(InspectCSS::js) ?: ""})"
            }
            return textStyles(shape, span).firstOrNull { it.first == "color" }?.second as? String
        }
    }
}

// MARK: - JSON

/** A number (not a boolean): a Double from JSON, an Int or Long in maps built by hand. */
private fun JSON.num(key: String): Double? = (this[key] as? Number)?.toDouble()

/** Clojure's truthiness: present and not false. */
private fun JSON.truthy(key: String): Boolean = this[key].let { it != null && it != false }
