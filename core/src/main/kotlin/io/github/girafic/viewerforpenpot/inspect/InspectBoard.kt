package io.github.girafic.viewerforpenpot.inspect

import io.github.girafic.viewerforpenpot.svg.JSON
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.Rect
import io.github.girafic.viewerforpenpot.svg.Size
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sign

/** The icon Penpot's layer list gives a shape (`util/shape_icon.cljs`), as the app's icon names it. */
enum class LayerIcon {
    Component, ComponentCopy, Variant, Board, FlexHorizontal, FlexVertical, FlexGrid, Image, Rectangle, Ellipse, Path,
    Text, Group, Mask, BooleanDifference, BooleanExclude, BooleanIntersection, BooleanUnion,
}

/**
 * One board's shapes for the Inspect mode, Penpot's view-mode "Inspect" tab (`ui/inspect`),
 * read from the page data the board is drawn from. Ported from the iOS app's `InspectBoard`.
 *
 * Coordinates are the canvas', as in the page data: the board's rect is its `selrect`.
 */
class InspectBoard private constructor(val page: PenpotSVG.Page, val boardID: String, val rect: Rect) {
    val objects: Map<String, JSON> get() = page.objects

    fun shape(id: String): JSON? = objects[id]

    fun name(id: String): String = objects[id]?.get("name") as? String ?: ""

    fun type(id: String): String = objects[id]?.get("type") as? String ?: ""

    // Picking

    /**
     * The innermost visible shape under [point] (canvas coordinates), the one Penpot's inspect
     * hovers there: every shape handles the pointer itself, so the deepest one under it wins,
     * the topmost first. A group is only the sum of its children; a board is picked where none
     * of its children is, and clips them when it clips its content.
     */
    fun shapeAt(point: Pt): String? = pick(boardID, point) ?: if (rect.contains(point)) boardID else null

    private fun pick(id: String, point: Pt): String? {
        val shape = objects[id] ?: return null
        if (shape["hidden"] == true) return null
        val children = children(id)
        return when (shape["type"] as? String) {
            "frame" -> {
                val inside = contains(id, point)
                // `showContent` is Penpot's "clip content" switched off.
                val clips = shape["showContent"] != true
                if (inside || !clips) {
                    for (child in children.asReversed()) pick(child, point)?.let { return it }
                }
                if (inside) id else null
            }
            "group" -> {
                var members = children
                if (shape["maskedGroup"] == true && members.isNotEmpty()) {
                    // The mask is the bottom child; the rest only shows inside it.
                    if (!contains(members.first(), point)) return null
                    members = members.drop(1)
                }
                for (child in members.asReversed()) pick(child, point)?.let { return it }
                null
            }
            // Paths, rects, ellipses, texts, images, boolean groups and imported SVG are drawn
            // as one element each.
            else -> if (contains(id, point)) id else null
        }
    }

    /** The shape's children, the bottom one first (Penpot's `shapes`). */
    fun children(id: String): List<String> = (objects[id]?.get("shapes") as? List<*>)?.filterIsInstance<String>().orEmpty()

    /** The shapes from the board down to [id], both included. */
    fun path(id: String): List<String> {
        val path = ArrayDeque(listOf(id))
        var current = id
        while (current != boardID && path.size < 200) {
            val parent = objects[current]?.get("parentId") as? String ?: break
            if (parent == current || parent == PenpotSVG.ROOT_ID) break
            path.addFirst(parent)
            current = parent
        }
        return if (path.first() == boardID) path.toList() else listOf(boardID) + path.filter { it != boardID }
    }

    // Layers

    /** A row of Penpot's layer list in the view mode's Inspect (`inspect/left_sidebar.cljs`). */
    data class LayerRow(
        val id: String,
        /** The board is 0, its children 1, and so on. */
        val depth: Int,
        val hasChildren: Boolean,
        val isExpanded: Boolean,
        /**
         * A component's copy or main, or a shape inside one, or a variant container: Penpot's
         * `type-comp`, drawn in `--color-accent-secondary`.
         */
        val isComponent: Boolean,
        val isHidden: Boolean,
    )

    /**
     * The board's layers as Penpot lists them: the board, then every shape's children with
     * the topmost first (`shapes` reversed). Every shape is expanded, as in the view mode,
     * unless [collapsed] holds it; the board can't be collapsed. Hidden shapes are listed.
     */
    fun layerRows(collapsed: Set<String> = emptySet()): List<LayerRow> {
        val rows = mutableListOf<LayerRow>()
        val seen = mutableSetOf<String>()
        fun walk(id: String, depth: Int, inComponent: Boolean) {
            val shape = objects[id] ?: return
            if (depth >= 200 || !seen.add(id)) return
            val children = children(id).filter { it in objects }
            // `component-tree?`: what is inside a component copy or main counts as one.
            val componentTree = inComponent || shape["componentRoot"] == true || shape["componentId"] is String
            val expanded = depth == 0 || id !in collapsed
            rows += LayerRow(
                id, depth, children.isNotEmpty(), expanded,
                isComponent = componentTree || shape["isVariantContainer"] == true,
                isHidden = shape["hidden"] == true,
            )
            if (!expanded) return
            for (child in children.asReversed()) walk(child, depth + 1, componentTree)
        }
        walk(boardID, 0, false)
        return rows
    }

    /** The icon Penpot's layer list gives the shape (`util/shape_icon.cljs`). */
    fun layerIcon(id: String): LayerIcon? {
        val shape = objects[id] ?: return null
        if (shape["componentId"] is String) {
            if (shape["mainInstance"] != true) return LayerIcon.ComponentCopy
            return if (shape["variantId"] is String) LayerIcon.Variant else LayerIcon.Component
        }
        val fills = shape["fills"] as? List<*> ?: emptyList<Any>()
        val strokes = shape["strokes"] as? List<*> ?: emptyList<Any>()
        val hasImages = fills.any { (it as? JSON)?.get("fillImage") != null } || strokes.any { (it as? JSON)?.get("strokeImage") != null }
        return when (shape["type"] as? String) {
            "frame" -> when {
                shape["isVariantContainer"] == true -> LayerIcon.Component
                shape["layout"] == "flex" -> {
                    val direction = shape["layoutFlexDir"] as? String ?: ""
                    when {
                        direction.startsWith("column") -> LayerIcon.FlexHorizontal
                        direction.startsWith("row") -> LayerIcon.FlexVertical
                        else -> LayerIcon.Board
                    }
                }
                shape["layout"] == "grid" -> LayerIcon.FlexGrid
                else -> LayerIcon.Board
            }
            "image", "svg-raw", "svgRaw" -> LayerIcon.Image
            "rect", "line" -> if (hasImages) LayerIcon.Image else LayerIcon.Rectangle
            "circle" -> if (hasImages) LayerIcon.Image else LayerIcon.Ellipse
            "path" -> if (hasImages) LayerIcon.Image else LayerIcon.Path
            "text" -> LayerIcon.Text
            "group" -> if (shape["maskedGroup"] == true) LayerIcon.Mask else LayerIcon.Group
            "bool" -> when (shape["boolType"] as? String) {
                "difference" -> LayerIcon.BooleanDifference
                "exclude" -> LayerIcon.BooleanExclude
                "intersection" -> LayerIcon.BooleanIntersection
                "union" -> LayerIcon.BooleanUnion
                else -> null
            }
            else -> null
        }
    }

    // Geometry

    /** The shape's four corners on the canvas (`points`, rotation included), else its rect. */
    fun outline(id: String): List<Pt> = objects[id]?.let(::outline).orEmpty()

    /** The box around [outline]: what Penpot's selection and its distances measure (`gsh/shapes->rect`). */
    fun bounds(id: String): Rect {
        val points = outline(id)
        val first = points.firstOrNull() ?: return Rect.NULL
        return points.drop(1).fold(Rect(first.x, first.y, 0.0, 0.0)) { box, point -> box.union(Rect(point.x, point.y, 0.0, 0.0)) }
    }

    /** The shape's own width and height, unrotated: what its size label shows. */
    fun size(id: String): Size = objects[id]?.let { selrect(it).size } ?: Size(0.0, 0.0)

    private fun contains(id: String, point: Pt): Boolean = objects[id]?.let { contains(it, point) } ?: false

    // Attributes

    /** A fill or a stroke's paint, as Penpot's `color-row` shows it. */
    data class Paint(val kind: Kind, val opacity: Double) {
        sealed interface Kind {
            /** `#rrggbb`. */
            data class Color(val hex: String) : Kind
            data class LinearGradient(val stops: List<Stop>) : Kind
            data class RadialGradient(val stops: List<Stop>) : Kind

            /** An image fill: its file name and size. */
            data class Image(val name: String, val width: Double, val height: Double) : Kind
        }

        data class Stop(val color: String, val opacity: Double, val offset: Double)
    }

    /** A fill or a stroke, and its JSON for [InspectCSS]. */
    data class Layer(val paint: Paint, val raw: JSON)

    /** The shape's fills, the topmost first as Penpot lists them. A text's fills belong to its runs ([TextRun]). */
    fun fills(id: String): List<Layer> {
        val shape = objects[id] ?: return emptyList()
        if (type(id) == "text") return emptyList()
        return (shape["fills"] as? List<*>).orEmpty().mapNotNull { item ->
            val fill = item as? JSON ?: return@mapNotNull null
            paint(fill, "fill")?.let { Layer(it, fill) }
        }
    }

    fun strokes(id: String): List<Layer> = (objects[id]?.get("strokes") as? List<*>).orEmpty().mapNotNull { item ->
        val stroke = item as? JSON ?: return@mapNotNull null
        paint(stroke, "stroke")?.let { Layer(it, stroke) }
    }

    data class Shadow(val inner: Boolean, val offsetX: Double, val offsetY: Double, val blur: Double, val spread: Double, val paint: Paint)

    fun shadows(id: String): List<Shadow> = (objects[id]?.get("shadow") as? List<*>).orEmpty().mapNotNull { item ->
        val shadow = item as? JSON ?: return@mapNotNull null
        if (shadow["hidden"] == true) return@mapNotNull null
        val color = shadow["color"] as? JSON ?: return@mapNotNull null
        val hex = color["color"] as? String ?: return@mapNotNull null
        Shadow(
            inner = shadow["style"] == "inner-shadow",
            offsetX = number(shadow["offsetX"]) ?: 0.0, offsetY = number(shadow["offsetY"]) ?: 0.0,
            blur = number(shadow["blur"]) ?: 0.0, spread = number(shadow["spread"]) ?: 0.0,
            paint = Paint(Paint.Kind.Color(hex), number(color["opacity"]) ?: 1.0),
        )
    }

    /** The layer blur's value, and the background blur's (WebGL renderer only). */
    fun blurs(id: String): Pair<Double?, Double?> {
        val shape = objects[id] ?: return null to null
        fun value(key: String): Double? {
            val blur = shape[key] as? JSON ?: return null
            if (blur["hidden"] == true) return null
            return number(blur["value"])?.takeIf { it > 0 }
        }
        return value("blur") to value("backgroundBlur")
    }

    // Text

    /**
     * A stretch of a text in one style, as Penpot's typography block lists them
     * (`content->text+styles`, defaults from `get-default-text-attrs`).
     */
    data class TextRun(
        val id: Int,
        val text: String,
        val fontName: String,
        val fontFamily: String,
        val fontStyle: String,
        val fontWeight: String,
        val fontSize: Double,
        val lineHeight: Double,
        val letterSpacing: Double,
        val textDecoration: String,
        val textTransform: String,
        /** "disc" for a list paragraph's run (`txt/list-paragraph?`), else "none". */
        val listStyleType: String = "none",
        val fills: List<Paint>,
    )

    fun textRuns(id: String): List<TextRun> {
        if (type(id) != "text") return emptyList()
        val content = objects[id]?.get("content") as? JSON ?: return emptyList()
        class Run(val style: Map<String, String>, val fills: List<Paint>, var text: String)
        val runs = mutableListOf<Run>()
        fun walk(node: JSON, inherited: Map<String, String>) {
            val style = inherited.toMutableMap()
            for (key in TEXT_STYLE_KEYS) {
                val value = node[key] ?: continue
                (value as? String ?: number(value)?.let(::trim))?.let { style[key] = it }
            }
            val text = node["text"] as? String
            if (text != null) {
                val fills = (node["fills"] as? List<*>).orEmpty().mapNotNull { (it as? JSON)?.let { fill -> paint(fill, "fill") } }
                val last = runs.lastOrNull()
                if (last != null && last.style == style && last.fills == fills) last.text += text else runs += Run(style, fills, text)
                return
            }
            val children = (node["children"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map {
                @Suppress("UNCHECKED_CAST")
                it as JSON
            }
            children.forEachIndexed { index, child ->
                walk(child, style)
                // Paragraphs end in a line break, as in the text's content.
                if (node["type"] == "paragraph-set" && index < children.size - 1 && runs.isNotEmpty()) runs.last().text += "\n"
            }
        }
        walk(content, emptyMap())
        return runs.mapIndexedNotNull { index, run ->
            val text = run.text.trim()
            if (text.isEmpty()) return@mapIndexedNotNull null
            val style = run.style
            val family = style["fontFamily"] ?: "sourcesanspro"
            val fontID = style["fontId"] ?: "sourcesanspro"
            TextRun(
                id = index, text = text,
                fontName = if (fontID == "sourcesanspro" || family == "sourcesanspro") "Source Sans Pro" else family,
                fontFamily = family,
                fontStyle = style["fontStyle"] ?: "normal",
                fontWeight = style["fontWeight"] ?: "400",
                fontSize = style["fontSize"]?.toDoubleOrNull() ?: 14.0,
                lineHeight = style["lineHeight"]?.toDoubleOrNull() ?: 1.2,
                letterSpacing = style["letterSpacing"]?.toDoubleOrNull() ?: 0.0,
                textDecoration = style["textDecoration"] ?: "none",
                textTransform = style["textTransform"] ?: "none",
                listStyleType = if (style["listStyleType"] == "disc") "disc" else "none",
                fills = run.fills.ifEmpty { listOf(Paint(Paint.Kind.Color("#000000"), 1.0)) },
            )
        }
    }

    companion object {
        /** The board's shapes from its page, or null when the page has no such shape. */
        fun of(page: PenpotSVG.Page, boardID: String): InspectBoard? {
            val board = page.objects[boardID] ?: return null
            return InspectBoard(page, boardID, selrect(board))
        }

        private val TEXT_STYLE_KEYS = listOf(
            "fontId", "fontFamily", "fontStyle", "fontWeight", "fontSize", "lineHeight", "letterSpacing", "textDecoration", "textTransform",
            "listStyleType",
        )

        /** The shape's four corners on the canvas (`points`, rotation included), else its rect. */
        fun outline(shape: JSON): List<Pt> {
            val points = (shape["points"] as? List<*>)?.mapNotNull { item ->
                val point = item as? JSON ?: return@mapNotNull null
                val x = number(point["x"]) ?: return@mapNotNull null
                val y = number(point["y"]) ?: return@mapNotNull null
                Pt(x, y)
            }.orEmpty()
            if (points.size == 4) return points
            val rect = selrect(shape)
            return listOf(Pt(rect.minX, rect.minY), Pt(rect.maxX, rect.minY), Pt(rect.maxX, rect.maxY), Pt(rect.minX, rect.maxY))
        }

        /** Whether the shape's outline (an ellipse's own curve) holds [point]. */
        fun contains(shape: JSON, point: Pt): Boolean {
            val corners = outline(shape)
            if (corners.size < 3) return false
            if (shape["type"] == "circle") {
                // An ellipse: test in its own, unrotated coordinates.
                val rect = selrect(shape)
                if (rect.width <= 0 || rect.height <= 0) return false
                val local = unrotate(point, shape, Pt(rect.midX, rect.midY))
                val dx = (local.x - rect.midX) / (rect.width / 2)
                val dy = (local.y - rect.midY) / (rect.height / 2)
                return dx * dx + dy * dy <= 1
            }
            // Even-odd ray casting; the four corners are convex, so this is exact.
            var inside = false
            var j = corners.size - 1
            for (i in corners.indices) {
                val a = corners[i]
                val b = corners[j]
                if ((a.y > point.y) != (b.y > point.y) && point.x < (b.x - a.x) * (point.y - a.y) / (b.y - a.y) + a.x) {
                    inside = !inside
                }
                j = i
            }
            return inside
        }

        fun selrect(shape: JSON): Rect {
            val sel = shape["selrect"] as? JSON
            if (sel != null) {
                val x = number(sel["x"])
                val y = number(sel["y"])
                val w = number(sel["width"])
                val h = number(sel["height"])
                if (x != null && y != null && w != null && h != null) return Rect(x, y, w, h)
            }
            return Rect(number(shape["x"]) ?: 0.0, number(shape["y"]) ?: 0.0, number(shape["width"]) ?: 0.0, number(shape["height"]) ?: 0.0)
        }

        fun number(value: Any?): Double? = when (value) {
            is Number -> value.toDouble()
            is String -> value.toDoubleOrNull()
            else -> null
        }

        fun paint(item: JSON, prefix: String): Paint? {
            val opacity = number(item["${prefix}Opacity"]) ?: 1.0
            (item["${prefix}ColorGradient"] as? JSON)?.let { gradient ->
                val stops = (gradient["stops"] as? List<*>).orEmpty().mapNotNull { entry ->
                    val stop = entry as? JSON ?: return@mapNotNull null
                    val color = stop["color"] as? String ?: return@mapNotNull null
                    Paint.Stop(color, number(stop["opacity"]) ?: 1.0, number(stop["offset"]) ?: 0.0)
                }
                val kind = if (gradient["type"] == "radial") Paint.Kind.RadialGradient(stops) else Paint.Kind.LinearGradient(stops)
                return Paint(kind, opacity)
            }
            (item["${prefix}Image"] as? JSON)?.let { image ->
                return Paint(
                    Paint.Kind.Image(image["name"] as? String ?: "", number(image["width"]) ?: 0.0, number(image["height"]) ?: 0.0),
                    opacity,
                )
            }
            return (item["${prefix}Color"] as? String)?.let { Paint(Paint.Kind.Color(it), opacity) }
        }

        /** [point] taken back through the shape's `transform` around its centre. */
        private fun unrotate(point: Pt, shape: JSON, center: Pt): Pt {
            val t = shape["transformInverse"] as? JSON ?: return point
            val a = number(t["a"]) ?: return point
            val b = number(t["b"]) ?: return point
            val c = number(t["c"]) ?: return point
            val d = number(t["d"]) ?: return point
            val x = point.x - center.x
            val y = point.y - center.y
            return Pt(center.x + a * x + c * y, center.y + b * x + d * y)
        }

        /** A number as Penpot's `fmt/format-number` writes it: at most two decimals, no trailing zeros. */
        fun trim(value: Double): String {
            // Rounded half away from zero, as Swift's `rounded()`.
            val rounded = sign(value) * floor(abs(value * 100) + 0.5) / 100
            if (rounded == floor(rounded)) return rounded.toLong().toString()
            return String.format(Locale.ROOT, "%.2f", rounded).trimEnd('0')
        }
    }
}
