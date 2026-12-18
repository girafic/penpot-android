package io.github.girafic.viewerforpenpot.ui.viewer.canvas

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.girafic.viewerforpenpot.model.ParsedColor

/** Another session's pointer on the page (`LiveFile.Pointer`): its canvas point, color and name. */
data class PresenceCursor(val id: String, val name: String, val color: String, val x: Double, val y: Double)

/**
 * The other sessions' pointers, as Penpot's workspace draws them (`session-cursor*`,
 * `viewport/presence.cljs`): its pencil in the session's color at the canvas point, the name
 * beside it, at a fixed size whatever the zoom. A move glides there in 0.12 s. They take no
 * touches. The iOS app's `PresenceCursorView`.
 */
@Composable
fun PresenceCursors(cursors: List<PresenceCursor>, state: CanvasViewState) {
    for (cursor in cursors) {
        key(cursor.id) { PresenceCursorMark(cursor, state) }
    }
}

@Composable
private fun PresenceCursorMark(cursor: PresenceCursor, state: CanvasViewState) {
    // In canvas coordinates, so a pan or zoom doesn't trail behind.
    val x by animateFloatAsState(cursor.x.toFloat(), tween(120, easing = LinearEasing), label = "x")
    val y by animateFloatAsState(cursor.y.toFloat(), tween(120, easing = LinearEasing), label = "y")
    val color = remember(cursor.color) {
        ParsedColor.of(cursor.color)?.let { Color(it.red.toFloat(), it.green.toFloat(), it.blue.toFloat()) } ?: Color(0xFFDEE563)
    }
    // `fullname`, cut as Penpot cuts it.
    val name = if (cursor.name.length > 16) cursor.name.take(12) + "..." else cursor.name
    val measurer = rememberTextMeasurer(cacheSize = 4)
    Canvas(Modifier.fillMaxSize()) {
        if (!state.isReady) return@Canvas
        val point = state.toScreen(x.toDouble(), y.toDouble())
        translate(point.x, point.y) {
            // Penpot's pencil is drawn in CSS pixels: dp here.
            val unit = 1.dp.toPx()
            scale(unit, unit, Offset.Zero) { drawPath(POINTER, color) }
            if (name.isNotEmpty()) {
                val layout = measurer.measure(name, TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color.White))
                val origin = Offset(16.7f * unit, -22.5f * unit)
                val padding = Offset(4 * unit, 2 * unit)
                drawRoundRect(color, origin, Size(layout.size.width + 2 * padding.x, layout.size.height + 2 * padding.y),
                    CornerRadius(4 * unit))
                drawText(layout, topLeft = origin + padding)
            }
        }
    }
}

/** Penpot's `pointer-path`. */
private val POINTER = PathParser().parsePathString(
    "M11.58,-0.47L11.47,-0.35L0.34,10.77L0.30,10.96L-0.46,15.52L4.29,14.72L15.53,3.47L11.58,-0.47ZL11.58," +
        "-0.47ZL11.58,-0.47ZM11.58,1.3C12.31,2.05,13.02,2.742,13.76,3.47L4.0053,13.23C3.27,12.50,2.55," +
        "11.78,1.82,11.05L11.58,1.30ZL11.58,1.30ZM1.37,12.15L2.90,13.68L1.67,13.89L1.165,13.39L1.37,12.15ZL1.37,12.15Z",
).toPath().apply { fillType = PathFillType.EvenOdd }
