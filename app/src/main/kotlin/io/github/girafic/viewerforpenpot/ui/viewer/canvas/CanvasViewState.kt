package io.github.girafic.viewerforpenpot.ui.viewer.canvas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.Rect
import kotlin.math.max
import kotlin.math.min

/**
 * Where the page canvas looks: the page's bounds (boards and islands, canvas units) fitted
 * into the screen at zoom 1 ([baseScale] pixels per unit), then zoomed and panned. A page
 * smaller than the screen stays centred; a larger one can't be dragged off it.
 */
class CanvasViewState(private val density: Float) {
    var size by mutableStateOf(IntSize.Zero)
        private set

    /** Boards and islands together, in canvas units. */
    var pageBounds by mutableStateOf(Rect.NULL)
        private set

    /** Pixels per canvas unit at zoom 1, which fits the page; 0 until it is laid out. */
    var baseScale by mutableFloatStateOf(0f)
        private set
    var zoom by mutableFloatStateOf(1f)
        private set

    /** Where the page bounds' top-left corner is on screen. */
    var offset by mutableStateOf(Offset.Zero)
        private set

    /** Set once the person zoomed or scrolled: islands arriving later then keep the view. */
    var hasMoved = false

    /** Room above the topmost boards for their names, in pixels. */
    var nameSpace = 0f

    val scale: Float get() = baseScale * zoom
    val isReady: Boolean get() = baseScale > 0

    /** Up to 2 dp per canvas unit: past real size, where Penpot's own canvas stops being useful too. */
    private val maxZoom: Float get() = max(4f, 2 * density / max(baseScale, 0.0001f))

    /** The whole page on screen again (after a size change), or zoom 1. */
    private val minZoom: Float
        get() {
            if (baseScale <= 0) return 1f
            val fit = min(size.width / (pageBounds.width.toFloat() * baseScale), size.height / (pageBounds.height.toFloat() * baseScale))
            return min(1f, fit)
        }

    fun toScreen(x: Double, y: Double): Offset =
        Offset(offset.x + ((x - pageBounds.minX) * scale).toFloat(), offset.y + ((y - pageBounds.minY) * scale).toFloat())

    fun toCanvas(point: Offset): Pt =
        Pt((point.x - offset.x) / scale + pageBounds.minX, (point.y - offset.y) / scale + pageBounds.minY)

    fun resize(size: IntSize) {
        if (size == this.size) return
        this.size = size
        if (!isReady) fit() else clamp()
    }

    /**
     * The page's bounds changed (islands arrived, the page changed live). Before the person
     * moved, the page is fitted again around them; after, the view stays where it is and the
     * page grows around it.
     */
    fun setBounds(bounds: Rect) {
        if (bounds.isNull || bounds.width <= 0 || bounds.height <= 0) return
        val old = pageBounds
        pageBounds = bounds
        if (!isReady || !hasMoved || old.isNull) {
            baseScale = 0f
            fit()
        } else {
            offset = Offset(
                offset.x + ((bounds.minX - old.minX) * scale).toFloat(),
                offset.y + ((bounds.minY - old.minY) * scale).toFloat(),
            )
            clamp()
        }
    }

    /** The scale that fits the whole page, with room for the names above the boards. */
    private fun fit() {
        if (size.width <= 0 || size.height <= 0 || pageBounds.isNull || pageBounds.width <= 0 || pageBounds.height <= 0) return
        baseScale = min(size.width / pageBounds.width.toFloat(), (size.height - nameSpace) / pageBounds.height.toFloat()) * 0.92f
        zoom = 1f
        offset = Offset.Zero
        clamp()
    }

    /** Pinching and panning: the canvas point under [focus] follows it. */
    fun transform(factor: Float, pan: Offset, focus: Offset) {
        if (!isReady) return
        val point = toCanvas(focus)
        zoom = (zoom * factor).coerceIn(minZoom * 0.98f, maxZoom)
        offset = Offset(
            focus.x - ((point.x - pageBounds.minX) * scale).toFloat() + pan.x,
            focus.y - ((point.y - pageBounds.minY) * scale).toFloat() + pan.y,
        )
        clamp()
    }

    fun pan(delta: Offset) {
        offset += delta
        clamp()
    }

    /** A page smaller than the screen stays centred; a larger one covers the screen's edges. */
    private fun clamp() {
        if (!isReady) return
        zoom = zoom.coerceIn(minZoom * 0.98f, maxZoom)
        val width = (pageBounds.width * scale).toFloat()
        val height = (pageBounds.height * scale).toFloat()
        offset = Offset(
            if (width <= size.width) (size.width - width) / 2 else offset.x.coerceIn(size.width - width, 0f),
            if (height <= size.height) (size.height - height) / 2 else offset.y.coerceIn(size.height - height, 0f),
        )
    }

    /** Double tap: back to the whole page when zoomed in, else three times closer at [point]. */
    suspend fun doubleTap(point: Offset) {
        hasMoved = true
        if (zoom > minZoom * 1.01f) {
            animate(minZoom, toCanvas(Offset(size.width / 2f, size.height / 2f)), Offset(size.width / 2f, size.height / 2f))
        } else {
            animate(min(zoom * 3, maxZoom), toCanvas(point), Offset(size.width / 2f, size.height / 2f))
        }
    }

    /** Real size (or a closer zoom kept) with [position] (canvas units) in the middle. */
    suspend fun focus(position: Pt) {
        if (!isReady) return
        hasMoved = true
        val target = min(maxZoom, max(zoom, density / baseScale))
        animate(target, position, Offset(size.width / 2f, size.height / 2f))
    }

    /** Fits a board (canvas units) into the screen, with a little room around it. */
    suspend fun fit(x: Double, y: Double, width: Double, height: Double) {
        if (!isReady || width <= 0 || height <= 0) return
        hasMoved = true
        val fitted = min(size.width / (width * 1.16), size.height / (height * 1.16)).toFloat()
        val target = (fitted / baseScale).coerceIn(minZoom, maxZoom)
        animate(target, Pt(x + width / 2, y + height / 2), Offset(size.width / 2f, size.height / 2f))
    }

    /** The keyboard's zoom, around the middle of the screen. */
    suspend fun zoomBy(factor: Float) = zoomTo(zoom * factor)

    /** A canvas unit as large as a dp, Penpot's 100 %. */
    suspend fun zoomToActualSize() = zoomTo(density / max(baseScale, 0.0001f))

    /** The whole page in view. */
    suspend fun zoomToFit() = zoomTo(minZoom)

    private suspend fun zoomTo(target: Float) {
        if (!isReady) return
        hasMoved = true
        val middle = Offset(size.width / 2f, size.height / 2f)
        animate(target.coerceIn(minZoom, maxZoom), toCanvas(middle), middle)
    }

    /** Zooms to [target] while [point] (canvas units) moves to [to] on screen. */
    private suspend fun animate(target: Float, point: Pt, to: Offset) {
        val startZoom = zoom
        val from = toScreen(point.x, point.y)
        val progress = Animatable(0f)
        progress.animateTo(1f, tween(300)) {
            zoom = startZoom + (target - startZoom) * value
            val screen = from + (to - from) * value
            offset = Offset(
                screen.x - ((point.x - pageBounds.minX) * scale).toFloat(),
                screen.y - ((point.y - pageBounds.minY) * scale).toFloat(),
            )
        }
        clamp()
    }
}
