package io.github.girafic.viewerforpenpot.svg

import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A point in canvas units. */
@Serializable
data class Pt(val x: Double, val y: Double) {
    /** IEEE comparison, as CoreGraphics compares points: -0 equals 0. */
    override fun equals(other: Any?): Boolean = other is Pt && x == other.x && y == other.y
    override fun hashCode(): Int = 31 * (x + 0.0).hashCode() + (y + 0.0).hashCode()

    companion object {
        val zero = Pt(0.0, 0.0)
    }
}

/** A size in canvas units. */
@Serializable
data class Size(val width: Double, val height: Double)

/**
 * A rectangle with CoreGraphics' semantics, as the iOS renderer uses them: [NULL] is the
 * empty set (a union with it is the other rect), [insetBy] with negative amounts grows,
 * [integral] rounds outwards, edges that touch count as intersecting.
 */
@Serializable
data class Rect(val x: Double, val y: Double, val width: Double, val height: Double) {
    val minX: Double get() = x
    val minY: Double get() = y
    val maxX: Double get() = x + width
    val maxY: Double get() = y + height
    val midX: Double get() = x + width / 2
    val midY: Double get() = y + height / 2
    val origin: Pt get() = Pt(x, y)
    val size: Size get() = Size(width, height)
    val isNull: Boolean get() = x == Double.POSITIVE_INFINITY

    fun union(other: Rect): Rect {
        if (isNull) return other
        if (other.isNull) return this
        val left = min(minX, other.minX)
        val top = min(minY, other.minY)
        return Rect(left, top, max(maxX, other.maxX) - left, max(maxY, other.maxY) - top)
    }

    fun insetBy(dx: Double, dy: Double): Rect {
        if (isNull) return this
        val width = width - 2 * dx
        val height = height - 2 * dy
        if (width < 0 || height < 0) return NULL
        return Rect(x + dx, y + dy, width, height)
    }

    fun offsetBy(dx: Double, dy: Double): Rect = if (isNull) this else Rect(x + dx, y + dy, width, height)

    val integral: Rect
        get() {
            if (isNull) return this
            val left = floor(minX)
            val top = floor(minY)
            return Rect(left, top, ceil(maxX) - left, ceil(maxY) - top)
        }

    fun intersects(other: Rect): Boolean =
        !isNull && !other.isNull && minX <= other.maxX && other.minX <= maxX && minY <= other.maxY && other.minY <= maxY

    fun intersection(other: Rect): Rect {
        if (!intersects(other)) return NULL
        val left = max(minX, other.minX)
        val top = max(minY, other.minY)
        return Rect(left, top, min(maxX, other.maxX) - left, min(maxY, other.maxY) - top)
    }

    fun contains(other: Rect): Boolean =
        !isNull && !other.isNull && other.minX >= minX && other.minY >= minY && other.maxX <= maxX && other.maxY <= maxY

    fun contains(point: Pt): Boolean = !isNull && point.x >= minX && point.x < maxX && point.y >= minY && point.y < maxY

    companion object {
        val NULL = Rect(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, 0.0, 0.0)
        val zero = Rect(0.0, 0.0, 0.0, 0.0)
    }
}
