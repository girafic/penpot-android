package io.github.girafic.viewerforpenpot.inspect

import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.Rect
import kotlin.math.hypot

/** A measured distance, in canvas coordinates. */
data class Distance(val from: Pt, val to: Pt) {
    val length: Double get() = hypot(to.x - from.x, to.y - from.y)
}

/**
 * Penpot's measurements between the hovered shape and the selection (`ui/measurements.cljs`);
 * the iOS app's `InspectOverlay.distances(from:to:)`.
 */
object InspectMeasure {
    /**
     * `distance-display*`: the distances between the hovered shape [from] and the selection
     * [to], vertical lines first. They run through the selection's middle when [from] holds
     * it whole (a board, a parent), else through [from]'s middle.
     */
    fun distances(from: Rect, to: Rect): List<Distance> {
        val contained = from.minX <= to.minX && from.maxX >= to.maxX && from.minY <= to.minY && from.maxY >= to.maxY
        val fixedX = if (contained) to.midX else from.midX
        val fixedY = if (contained) to.midY else from.midY
        val vertical = lines(from.minY, from.maxY, to.minY, to.maxY).map { (start, end) -> Distance(Pt(fixedX, start), Pt(fixedX, end)) }
        val horizontal = lines(from.minX, from.maxX, to.minX, to.maxX).map { (start, end) -> Distance(Pt(start, fixedY), Pt(end, fixedY)) }
        // `mth/almost-zero?`
        return (vertical + horizontal).filter { it.length >= 1e-4 }
    }

    /**
     * `calculate-distance-lines`: on one axis, the gaps from the edges of `from` to the
     * nearest edges of `to`, as Penpot picks them.
     */
    fun lines(fromStart: Double, fromEnd: Double, toStart: Double, toEnd: Double): List<Pair<Double, Double>> {
        val ss = toStart - fromStart
        val se = toEnd - fromStart
        val es = toStart - fromEnd
        val ee = toEnd - fromEnd
        val lines = mutableListOf<Pair<Double, Double>>()
        if ((ss < 0 && se > 0) || (ss > 0 && ee < 0) || (ss < 0 && ss > se)) lines += fromStart to fromStart + ss
        if (se < 0 && ss <= se) lines += fromStart to fromStart + se
        if (es > 0 && es <= ee) lines += fromEnd to fromEnd + es
        if ((ee > 0 && es < 0) || (ee < 0 && ss > 0) || (ee > 0 && ee < es)) lines += fromEnd to fromEnd + ee
        return lines
    }
}
