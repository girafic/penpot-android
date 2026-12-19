package io.github.girafic.viewerforpenpot.inspect

import io.github.girafic.viewerforpenpot.svg.JSON
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import io.github.girafic.viewerforpenpot.svg.Pt
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * A text's contrast with what lies behind it, as WCAG 2 measures it (relative luminance,
 * `(L1 + 0.05) / (L2 + 0.05)`), ported from the iOS app's `InspectContrast`. Penpot's Inspect
 * has none; the Styles tab shows it under the text's own panels ([InspectStyles]).
 *
 * What lies behind is read from the page data, not from a render: the shapes painted before
 * the text whose outline holds the text's centre, their fills composited from the first
 * opaque one up (white where nothing is opaque, as a board without a fill exports). An image
 * or an image fill there can't be measured. Gradients count with each stop, and the worst
 * ratio is the one shown.
 */
object InspectContrast {
    data class RGB(val r: Double, val g: Double, val b: Double) {
        val hex: String
            get() {
                fun byte(v: Double) = "%02x".format(Locale.ROOT, (min(1.0, max(0.0, v)) * 255).roundToInt())
                return "#" + byte(r) + byte(g) + byte(b)
            }

        /** `this` with [alpha] over [below]. */
        fun over(below: RGB, alpha: Double): RGB {
            val a = min(1.0, max(0.0, alpha))
            return RGB(r * a + below.r * (1 - a), g * a + below.g * (1 - a), b * a + below.b * (1 - a))
        }

        /** WCAG 2's relative luminance. */
        val luminance: Double
            get() {
                fun channel(c: Double) = if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
                return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
            }

        companion object {
            val WHITE = RGB(1.0, 1.0, 1.0)

            /** `#rgb` or `#rrggbb`. */
            fun of(hex: String): RGB? {
                var text = hex.trim().removePrefix("#")
                if (text.length == 3) text = text.map { "$it$it" }.joinToString("")
                if (text.length != 6) return null
                val value = text.toIntOrNull(16) ?: return null
                return RGB(((value shr 16) and 0xFF) / 255.0, ((value shr 8) and 0xFF) / 255.0, (value and 0xFF) / 255.0)
            }
        }
    }

    fun ratio(a: RGB, b: RGB): Double {
        val l1 = max(a.luminance, b.luminance)
        val l2 = min(a.luminance, b.luminance)
        return (l1 + 0.05) / (l2 + 0.05)
    }

    /** WCAG's large text: 24 px (18 pt), or 18.66 px (14 pt) and bold. */
    fun isLarge(fontSize: Double, weight: Int): Boolean = fontSize >= 24 || (fontSize >= 18.66 && weight >= 700)

    /**
     * The ratio cut (not rounded) to two places, what is shown and judged: 4.499 must not pass
     * as 4.5. A hair added first, so 21 computed as 20.999… stays 21.
     */
    fun cut(ratio: Double): Double = floor((ratio + 1e-9) * 100) / 100

    fun format(ratio: Double): String = "%.2f:1".format(Locale.ROOT, cut(ratio))

    /** AA and AAA's least ratio. */
    fun required(large: Boolean): Pair<Double, Double> = if (large) 3.0 to 4.5 else 4.5 to 7.0

    // Behind the text

    sealed interface Background {
        /** What it can be: one color, or several where a gradient is involved. */
        data class Colors(val colors: List<RGB>) : Background

        /** An image (or an image fill) behind the text. */
        data object Image : Background
    }

    /** One fill, its color(s) and its alpha. */
    private class Layer(val colors: List<RGB>, val alpha: Double) {
        val isOpaque: Boolean get() = alpha >= 1
    }

    /** What lies behind shape [id]'s centre. */
    fun background(id: String, objects: Map<String, JSON>): Background {
        val shape = objects[id] ?: return Background.Colors(listOf(RGB.WHITE))
        val rect = InspectBoard.selrect(shape)
        val center = Pt(rect.midX, rect.midY)
        val order = paintOrder(rootBoard(id, objects), objects)
        val index = order.indexOf(id)
        if (index < 0) return Background.Colors(listOf(RGB.WHITE))
        val layers = mutableListOf<Layer>()
        search@ for (candidate in order.subList(0, index).asReversed()) {
            val below = objects[candidate] ?: continue
            val type = below["type"] as? String
            if (type == "text" || type == "group" || !InspectBoard.contains(below, center)) continue
            if (type == "image") return Background.Image
            val opacity = InspectBoard.number(below["opacity"]) ?: 1.0
            for (fill in (below["fills"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()) {
                @Suppress("UNCHECKED_CAST")
                val paint = InspectBoard.paint(fill as JSON, "fill") ?: continue
                val layer = layer(paint, opacity) ?: return Background.Image
                if (layer.colors.isEmpty()) continue
                layers.add(layer)
                if (layer.isOpaque) break@search
            }
        }
        var results = listOf(RGB.WHITE)
        for (layer in layers.asReversed()) {
            val next = results.flatMap { base -> layer.colors.map { it.over(base, layer.alpha) } }
            // Two gradients over each other: their stops, not every combination.
            results = next.distinct().sortedBy { it.hex }.take(16)
        }
        return Background.Colors(results)
    }

    /** A text block's fill as colors with its alpha; null for an image. */
    fun foreground(fill: JSON, opacity: Double): Pair<List<RGB>, Double>? {
        val paint = InspectBoard.paint(fill, "fill") ?: return null
        val layer = layer(paint, opacity) ?: return null
        return layer.colors to layer.alpha
    }

    /** The worst ratio of a text's colors over its background's. */
    fun worstRatio(foreground: List<RGB>, alpha: Double, background: List<RGB>): Double? {
        var worst: Double? = null
        for (base in background) {
            for (color in foreground) {
                val value = ratio(color.over(base, alpha), base)
                worst = min(worst ?: value, value)
            }
        }
        return worst
    }

    private fun layer(paint: InspectBoard.Paint, opacity: Double): Layer? = when (val kind = paint.kind) {
        is InspectBoard.Paint.Kind.Color -> Layer(listOfNotNull(RGB.of(kind.hex)), paint.opacity * opacity)
        // A stop's own opacity counts as its color over the layers below; taking the gradient's
        // least opaque stop for all of them keeps it simple and errs low.
        is InspectBoard.Paint.Kind.LinearGradient -> gradient(kind.stops, paint.opacity * opacity)
        is InspectBoard.Paint.Kind.RadialGradient -> gradient(kind.stops, paint.opacity * opacity)
        is InspectBoard.Paint.Kind.Image -> null
    }

    private fun gradient(stops: List<InspectBoard.Paint.Stop>, alpha: Double) =
        Layer(stops.mapNotNull { RGB.of(it.color) }, (stops.minOfOrNull { it.opacity } ?: 1.0) * alpha)

    /** The root board holding shape [id] (the shape itself outside any board). */
    private fun rootBoard(id: String, objects: Map<String, JSON>): String {
        var current = id
        val seen = mutableSetOf<String>()
        while (true) {
            val parent = objects[current]?.get("parentId") as? String ?: break
            if (parent == PenpotSVG.ROOT_ID || !seen.add(parent)) break
            current = parent
        }
        return current
    }

    /** The subtree of [root] in paint order, the bottom first; hidden shapes left out. */
    private fun paintOrder(root: String, objects: Map<String, JSON>): List<String> {
        val order = mutableListOf<String>()
        fun walk(id: String) {
            val shape = objects[id] ?: return
            if (shape["hidden"] == true) return
            order.add(id)
            (shape["shapes"] as? List<*>).orEmpty().filterIsInstance<String>().forEach(::walk)
        }
        walk(root)
        return order
    }
}
