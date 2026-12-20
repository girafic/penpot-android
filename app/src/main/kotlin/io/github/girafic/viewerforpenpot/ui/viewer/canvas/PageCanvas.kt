package io.github.girafic.viewerforpenpot.ui.viewer.canvas

import androidx.compose.runtime.getValue
import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.toBitmap
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.render.RenderKey
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.Rect
import io.github.girafic.viewerforpenpot.ui.comments.MovableCommentPin
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.mediaURL
import io.github.girafic.viewerforpenpot.ui.components.mouseWheel
import io.github.girafic.viewerforpenpot.ui.theme.WorkSans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** A board or an island on the canvas; an island has its place in the paint order. */
data class CanvasTile(val board: Board, val islandLayer: Int? = null) {
    val id: String get() = board.id
    val rect: Rect get() = Rect(board.selrect.x, board.selrect.y, board.selrect.width, board.selrect.height)
}

/** How sharp a tile is drawn, by its size on screen. */
private enum class TileLevel { Small, Preview, Detail }

private fun level(longSide: Float): TileLevel = when {
    longSide <= 360 -> TileLevel.Small
    longSide <= 1400 -> TileLevel.Preview
    else -> TileLevel.Detail
}

/**
 * The pictures on screen: each tile's render at the level it needs, or Penpot's thumbnail
 * while it is drawn. Tiles that leave the screen give theirs up; small copies of the
 * previews stay for a zoomed-out page of many boards.
 */
private class TileImages {
    val images = mutableStateMapOf<String, ImageBitmap>()
    val thumbnails = mutableStateMapOf<String, ImageBitmap>()
    val small = object : LruCache<String, ImageBitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
}

/**
 * A page at its canvas positions (the iOS app's `PageCanvasUIView`): boards and islands
 * (shapes straight on the canvas) in Penpot's paint order, pinched, panned and double-tapped
 * to zoom; board names, comment pins and other sessions' pointers in screen space so they keep
 * their size. In [placing] mode a tap places a comment on the topmost board under it, or on
 * the page's root outside every board, as in Penpot.
 */
@Composable
fun PageCanvas(
    state: CanvasViewState,
    tiles: List<CanvasTile>,
    layers: Map<String, Int>,
    thumbnails: Map<String, String>,
    context: RenderContext?,
    /** What a tile is drawn with: at the revision it changed at live, else [context]'s. */
    contextFor: (CanvasTile) -> RenderContext?,
    pins: List<CommentThread>,
    placing: Boolean,
    onPlaceComment: (Point, String) -> Unit,
    onSelectThread: (CommentThread) -> Unit,
    onMoveThread: (CommentThread, Point, String) -> Unit,
    modifier: Modifier = Modifier,
    /** Other sessions' pointers on the page, over everything. */
    cursors: List<PresenceCursor> = emptyList(),
) {
    val density = LocalDensity.current
    val store = remember(context) { TileImages() }
    val ordered = remember(tiles, layers) {
        tiles.withIndex().sortedWith(compareBy({ it.value.islandLayer ?: layers[it.value.id] ?: -1 }, { it.index })).map { it.value }
    }
    val boards = remember(tiles) { tiles.filter { it.islandLayer == null }.map { it.board } }
    state.nameSpace = with(density) { (12.sp.toPx() * 1.3f) + 8.dp.toPx() }

    // Only tiles on or near the screen load, at the level their size there needs.
    val visible by remember(ordered, state) {
        derivedStateOf {
            if (!state.isReady) return@derivedStateOf emptyList()
            val size = state.size
            val margin = Rect(-size.width / 4.0, -size.height / 4.0, size.width * 1.5, size.height * 1.5)
            ordered.mapNotNull { tile ->
                val rect = screenRect(state, tile.rect)
                if (rect.intersects(margin)) tile to level(max(rect.width, rect.height).toFloat()) else null
            }
        }
    }
    if (context != null) {
        for ((tile, level) in visible) {
            key(tile.id) { contextFor(tile)?.let { TileLoader(tile, level, thumbnails[tile.id], it, store) } }
        }
    }

    val placingNow by rememberUpdatedState(placing)
    val place by rememberUpdatedState { point: Offset ->
        val canvas = state.toCanvas(point)
        onPlaceComment(Point(canvas.x, canvas.y), frameID(canvas, boards, layers))
    }
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer(cacheSize = 64)
    val thumbnailIcon = rememberVectorPainter(ImageVector.vectorResource(AppIcon.BoardsThumbnail.res))
    val componentIcon = rememberVectorPainter(ImageVector.vectorResource(AppIcon.Component.res))
    val titleColor = Color(0xFF8F9DA3)
    val titleStyle = TextStyle(fontFamily = WorkSans, fontSize = 12.sp, color = titleColor)
    val minimumNameWidth = with(density) { 48.dp.toPx() }
    val iconSize = with(density) { 12.dp.toPx() }

    Box(modifier.fillMaxSize().clipToBounds().onSizeChanged(state::resize)) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(state) {
                    detectTapGestures(
                        onDoubleTap = { point -> scope.launch { state.doubleTap(point) } },
                        onTap = { point -> if (placingNow) place(point) },
                    )
                }
                .canvasGestures(state)
                .mouseWheel(state, onPan = { state.hasMoved = true; state.pan(it); true }, onZoom = { factor, at ->
                    state.hasMoved = true
                    state.transform(factor, Offset.Zero, at)
                }),
        ) {
            if (!state.isReady) return@Canvas
            val screen = Rect(0.0, 0.0, size.width.toDouble(), size.height.toDouble())
            for (tile in ordered) {
                val rect = screenRect(state, tile.rect)
                if (!rect.intersects(screen)) continue
                val image = store.images[tile.id]
                val thumbnail = store.thumbnails[tile.id]
                when {
                    image != null -> drawTile(image, rect)
                    thumbnail != null -> drawTile(thumbnail, rect, fit = true)
                    tile.islandLayer == null -> drawRect(Color.Black.copy(alpha = 0.06f), Offset(rect.x.toFloat(), rect.y.toFloat()),
                        Size(rect.width.toFloat(), rect.height.toFloat()))
                }
            }
            // Penpot's board titles (`frame-title`): gray on any canvas color, above each
            // board's top-left corner, with an icon for the thumbnail board and components.
            for (tile in ordered) {
                val board = tile.board
                if (tile.islandLayer != null || !board.showsCanvasTitle) continue
                val rect = screenRect(state, tile.rect)
                val width = rect.width.toFloat()
                if (width < minimumNameWidth || rect.maxY < -24 || rect.minY > size.height + 24 ||
                    rect.maxX < 0 || rect.minX > size.width
                ) continue
                val icon = when (board.titleIcon) {
                    Board.TitleIcon.thumbnail -> thumbnailIcon
                    Board.TitleIcon.component -> componentIcon
                    null -> null
                }
                val textStart = if (icon != null) iconSize + 4.dp.toPx() else 0f
                val layout = textMeasurer.measure(
                    board.name, titleStyle, overflow = TextOverflow.Ellipsis, maxLines = 1,
                    constraints = Constraints(maxWidth = max(1, (width - textStart).toInt())),
                )
                val top = rect.y.toFloat() - layout.size.height - 4.dp.toPx()
                if (icon != null) {
                    translate(rect.x.toFloat(), top + (layout.size.height - iconSize) / 2) {
                        with(icon) { draw(Size(iconSize, iconSize), colorFilter = ColorFilter.tint(titleColor)) }
                    }
                }
                drawText(layout, topLeft = Offset(rect.x.toFloat() + textStart, top))
            }
        }
        if (state.isReady) {
            for (thread in pins) {
                val position = thread.position ?: continue
                key(thread.id) {
                    MovableCommentPin(
                        thread,
                        center = { state.toScreen(position.x, position.y) },
                        onTap = { onSelectThread(thread) },
                        onDrop = { point ->
                            val canvas = state.toCanvas(point)
                            onMoveThread(thread, Point(canvas.x, canvas.y), frameID(canvas, boards, layers))
                        },
                    )
                }
            }
            PresenceCursors(cursors, state)
        }
    }
}

private fun screenRect(state: CanvasViewState, rect: Rect): Rect {
    val origin = state.toScreen(rect.x, rect.y)
    return Rect(origin.x.toDouble(), origin.y.toDouble(), rect.width * state.scale, rect.height * state.scale)
}

private fun DrawScope.drawTile(image: ImageBitmap, rect: Rect, fit: Boolean = false) {
    var x = rect.x.toFloat()
    var y = rect.y.toFloat()
    var width = rect.width.toFloat()
    var height = rect.height.toFloat()
    if (fit && image.width > 0 && image.height > 0) {
        val scale = minOf(width / image.width, height / image.height)
        x += (width - image.width * scale) / 2
        y += (height - image.height * scale) / 2
        width = image.width * scale
        height = image.height * scale
    }
    if (width < 1 || height < 1) return
    drawImage(
        image, dstOffset = IntOffset(x.roundToInt(), y.roundToInt()),
        dstSize = IntSize(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1)),
        filterQuality = FilterQuality.Medium,
    )
}

/** The topmost board containing [point] (canvas units), else the page's root frame, as in Penpot. */
fun frameID(point: Pt, boards: List<Board>, layers: Map<String, Int>): String =
    boards.filter { Rect(it.selrect.x, it.selrect.y, it.selrect.width, it.selrect.height).contains(point) }
        .maxByOrNull { layers[it.id] ?: -1 }?.id ?: Board.ROOT_FRAME_ID

/** Loads a tile's picture while it is on (or near) the screen; leaving, it gives it up. */
@Composable
private fun TileLoader(tile: CanvasTile, level: TileLevel, mediaID: String?, context: RenderContext, store: TileImages) {
    val androidContext = LocalContext.current
    DisposableEffect(tile.id) {
        onDispose {
            store.images.remove(tile.id)
            store.thumbnails.remove(tile.id)
        }
    }
    // Penpot's thumbnail stands in while the board is drawn (an island has none).
    if (mediaID != null) {
        LaunchedEffect(tile.id) {
            if (store.images[tile.id] != null) return@LaunchedEffect
            thumbnail(androidContext, mediaURL(context.server, mediaID))?.let {
                if (store.images[tile.id] == null) store.thumbnails[tile.id] = it
            }
        }
    }
    LaunchedEffect(tile.id, level, context) {
        val renderer = ViewerApp.instance.boardRenderer
        val image = when (level) {
            TileLevel.Small -> {
                val key = "${tile.id}|${context.revision}"
                store.small.get(key) ?: renderer.image(tile.board, context, RenderKey.Kind.Preview)?.let { preview ->
                    withContext(Dispatchers.Default) { scaled(preview, 360) }.also { store.small.put(key, it) }
                }
            }
            TileLevel.Preview -> renderer.image(tile.board, context, RenderKey.Kind.Preview)?.asImageBitmap()
            TileLevel.Detail -> renderer.image(tile.board, context, RenderKey.Kind.Detail)?.asImageBitmap()
        }
        if (image != null) {
            store.images[tile.id] = image
            store.thumbnails.remove(tile.id)
        }
    }
}

private fun scaled(bitmap: Bitmap, longSide: Int): ImageBitmap {
    val scale = longSide.toFloat() / max(bitmap.width, bitmap.height)
    if (scale >= 1) return bitmap.asImageBitmap()
    return Bitmap.createScaledBitmap(bitmap, max(1, (bitmap.width * scale).roundToInt()), max(1, (bitmap.height * scale).roundToInt()), true)
        .asImageBitmap()
}

private suspend fun thumbnail(context: Context, url: String): ImageBitmap? = runCatching {
    SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(url).build()).image?.toBitmap()?.asImageBitmap()
}.getOrNull()

/** Panning (with a fling) and pinching; taps are left to the tap detector. */
private fun Modifier.canvasGestures(state: CanvasViewState): Modifier = pointerInput(state) {
    val decay = splineBasedDecay<Offset>(this)
    var fling: Job? = null
    kotlinx.coroutines.coroutineScope {
        val scope = this
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            fling?.cancel()
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var moving = false
            var pinched = false
            var travel = Offset.Zero
            while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) break
                if (pressed.size > 1) pinched = true
                val pan = event.calculatePan()
                val zoom = event.calculateZoom()
                if (!moving) {
                    travel += pan
                    if (travel.getDistance() > viewConfiguration.touchSlop || pressed.size > 1 && abs(zoom - 1) > 0.01f) moving = true
                }
                if (moving) {
                    state.hasMoved = true
                    val centroid = event.calculateCentroid()
                    if (pressed.size > 1 && centroid != Offset.Unspecified) state.transform(zoom, pan, centroid) else state.pan(pan)
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
                tracker.addPosition(pressed.first().uptimeMillis, pressed.first().position)
            }
            if (moving && !pinched) {
                val velocity = tracker.calculateVelocity()
                fling = scope.launch {
                    val animation = Animatable(Offset.Zero, Offset.VectorConverter)
                    var last = Offset.Zero
                    animation.animateDecay(Offset(velocity.x, velocity.y), decay) {
                        state.pan(value - last)
                        last = value
                    }
                }
            }
        }
    }
}
