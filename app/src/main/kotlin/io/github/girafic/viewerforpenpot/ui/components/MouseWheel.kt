package io.github.girafic.viewerforpenpot.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.exp

/**
 * A mouse's wheel pans ([onPan], in pixels; with Shift sideways) or, with Ctrl held, zooms
 * around the pointer ([onZoom], the factor and where), as on Penpot's canvas. For the views
 * that move by their own gestures, which a wheel isn't one of. [onPan] says whether it moved
 * anything: what didn't is left to the view around it.
 */
fun Modifier.mouseWheel(vararg keys: Any?, onPan: (Offset) -> Boolean, onZoom: (Float, Offset) -> Unit): Modifier =
    pointerInput(*keys) {
        val notch = WHEEL_NOTCH.toPx()
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type != PointerEventType.Scroll) continue
                val change = event.changes.firstOrNull { !it.isConsumed } ?: continue
                val modifiers = event.keyboardModifiers
                val moved = if (modifiers.isCtrlPressed || modifiers.isMetaPressed) {
                    onZoom(wheelZoom(change.scrollDelta.y), change.position)
                    true
                } else {
                    val delta = change.scrollDelta
                    onPan((if (modifiers.isShiftPressed && delta.x == 0f) Offset(delta.y, 0f) else delta) * -notch)
                }
                if (moved) event.changes.forEach { it.consume() }
            }
        }
    }

/** What Compose's own lists scroll by per notch of the wheel. */
private val WHEEL_NOTCH = 64.dp

/** A notch towards the person zooms out, away from them in: a step the eye can follow. */
private fun wheelZoom(delta: Float): Float = exp(-delta * 0.15f)
