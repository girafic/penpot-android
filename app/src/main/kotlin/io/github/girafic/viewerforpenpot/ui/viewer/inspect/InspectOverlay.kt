package io.github.girafic.viewerforpenpot.ui.viewer.inspect

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.girafic.viewerforpenpot.inspect.Distance
import io.github.girafic.viewerforpenpot.inspect.InspectBoard
import io.github.girafic.viewerforpenpot.inspect.InspectMeasure
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.Rect
import io.github.girafic.viewerforpenpot.ui.theme.Penpot

/** `$pink-400`, the same on light and dark. */
private val DISTANCE_COLOR = Color(0xFFFF6FE0)

/**
 * Penpot's inspect selection feedback (`ui/inspect/selection_feedback.cljs`,
 * `ui/measurements.cljs`): the selection's box in `--color-accent-tertiary`, its size on a
 * white pill at its bottom, and its distances in `--color-accent-quaternary`. Penpot measures
 * against the shape under the pointer, the board when there is none. Touch has no pointer: a
 * touch and hold picks the shape to measure against ([targetID], see `BoardDetailScreen`),
 * which gets the hover's box and size too.
 *
 * Drawn in screen space ([toScreen]: canvas coordinates to this view's), so lines and labels
 * keep their size under zoom, as Penpot divides them by its zoom.
 */
@Composable
fun InspectOverlay(
    board: InspectBoard,
    selectedID: String,
    toScreen: (Pt) -> Offset,
    modifier: Modifier = Modifier,
    /** The shape measured against, Penpot's hovered one; the board when null. */
    targetID: String? = null,
) {
    val measurer = rememberTextMeasurer()
    val selection = Penpot.colors.accentTertiary
    Canvas(modifier.fillMaxSize()) {
        val box = board.bounds(selectedID)
        if (box.isNull) return@Canvas
        val target = targetID?.takeIf { it != selectedID }?.let(board::bounds)?.takeUnless { it.isNull }
        if (target != null) {
            // `measurement*` with a hovered shape: its box and size, and the distances between the two.
            drawDistances(InspectMeasure.distances(target, box), toScreen, measurer)
            drawBox(target, DISTANCE_COLOR, toScreen, measurer)
        } else if (selectedID != board.boardID) {
            drawDistances(InspectMeasure.distances(board.rect, box), toScreen, measurer)
        }
        drawBox(box, selection, toScreen, measurer)
    }
}

/** A box's outline and, `size-display*`, "W x H" on a white pill, 70 % opaque, inside its bottom edge. */
private fun DrawScope.drawBox(box: Rect, color: Color, toScreen: (Pt) -> Offset, measurer: TextMeasurer) {
    val topLeft = toScreen(Pt(box.minX, box.minY))
    val bottomRight = toScreen(Pt(box.maxX, box.maxY))
    drawRect(color, topLeft, Size(bottomRight.x - topLeft.x, bottomRight.y - topLeft.y), style = Stroke(1.dp.toPx()))
    val label = "${InspectBoard.trim(box.width)} x ${InspectBoard.trim(box.height)}"
    val width = (if (label.length <= 9) 50 else 75).dp.toPx()
    val height = 16.dp.toPx()
    val pill = Offset((topLeft.x + bottomRight.x) / 2 - width / 2, bottomRight.y - height)
    drawRect(Color.White.copy(alpha = 0.7f), pill, Size(width, height))
    drawLabel(measurer, label, Color.Black, pill, Size(width, height))
}

/** Each distance as a line with its length on a pill kept on screen (`distance-pill*`). */
private fun DrawScope.drawDistances(distances: List<Distance>, toScreen: (Pt) -> Offset, measurer: TextMeasurer) {
    val pillWidth = 50.dp.toPx()
    val pillHeight = 16.dp.toPx()
    for (distance in distances) {
        val a = toScreen(distance.from)
        val b = toScreen(distance.to)
        drawLine(DISTANCE_COLOR, a, b, 1.dp.toPx())
        val center = Offset((a.x + b.x) / 2, (a.y + b.y) / 2)
        val origin = Offset(
            (center.x - pillWidth / 2).coerceIn(0f, (size.width - pillWidth).coerceAtLeast(0f)),
            (center.y - pillHeight / 2).coerceIn(0f, (size.height - pillHeight).coerceAtLeast(0f)),
        )
        drawRoundRect(DISTANCE_COLOR, origin, Size(pillWidth, pillHeight), CornerRadius(2.dp.toPx()))
        drawLabel(measurer, "${InspectBoard.trim(distance.length)}px", Color.White, origin, Size(pillWidth, pillHeight))
    }
}

private fun DrawScope.drawLabel(measurer: TextMeasurer, text: String, color: Color, origin: Offset, size: Size) {
    val layout = measurer.measure(text, TextStyle(fontSize = 11.sp, color = color))
    drawText(layout, topLeft = Offset(origin.x + (size.width - layout.size.width) / 2, origin.y + (size.height - layout.size.height) / 2))
}
