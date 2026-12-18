package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.inspect.Distance
import io.github.girafic.viewerforpenpot.inspect.InspectMeasure
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.Rect
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Ported from the iOS app's `MeasureAndShortcutsTests` (Inspect's distances between two shapes). */
class InspectMeasureTest {
    private fun lengths(distances: List<Distance>) = distances.map { (it.length * 100).roundToInt() / 100.0 }

    /** Without a shape to measure against, the board: from each edge of the selection to its. */
    @Test
    fun boardHoldsTheSelection() {
        val distances = InspectMeasure.distances(Rect(0.0, 0.0, 400.0, 800.0), Rect(50.0, 100.0, 100.0, 40.0))
        assertEquals(
            listOf(
                Distance(Pt(100.0, 0.0), Pt(100.0, 100.0)),
                Distance(Pt(100.0, 800.0), Pt(100.0, 140.0)),
                Distance(Pt(0.0, 120.0), Pt(50.0, 120.0)),
                Distance(Pt(400.0, 120.0), Pt(150.0, 120.0)),
            ),
            distances,
        )
    }

    /** Two rows of a list, one under the other: only the gap (the Café Linde menu: 92 px). */
    @Test
    fun shapesAboveEachOther() {
        val distances = InspectMeasure.distances(Rect(20.0, 240.0, 354.0, 68.0), Rect(20.0, 80.0, 354.0, 68.0))
        assertEquals(listOf(Distance(Pt(197.0, 240.0), Pt(197.0, 148.0))), distances)
        assertEquals(listOf(92.0), lengths(distances))
    }

    @Test
    fun shapesSideBySide() {
        val distances = InspectMeasure.distances(Rect(300.0, 100.0, 50.0, 50.0), Rect(100.0, 100.0, 100.0, 50.0))
        assertEquals(listOf(Distance(Pt(300.0, 125.0), Pt(200.0, 125.0))), distances)
    }

    /** A shape inside the selection: from its edges to the selection's. */
    @Test
    fun shapeInsideTheSelection() {
        val distances = InspectMeasure.distances(Rect(120.0, 120.0, 20.0, 20.0), Rect(100.0, 100.0, 100.0, 100.0))
        assertEquals(listOf(20.0, 60.0, 20.0, 60.0), lengths(distances))
        assertEquals(Distance(Pt(130.0, 120.0), Pt(130.0, 100.0)), distances.first())
    }

    @Test
    fun alignedEdgesHaveNoDistance() {
        assertTrue(InspectMeasure.distances(Rect(0.0, 0.0, 100.0, 100.0), Rect(0.0, 0.0, 100.0, 100.0)).isEmpty())
    }
}
