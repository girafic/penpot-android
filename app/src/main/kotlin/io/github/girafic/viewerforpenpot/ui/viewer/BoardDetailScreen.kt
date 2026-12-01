package io.github.girafic.viewerforpenpot.ui.viewer

import androidx.compose.animation.core.animate
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.render.RenderKey
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import kotlinx.coroutines.launch

/**
 * A board on its own, as large as it goes, with its page's other boards a swipe away (the
 * iOS app's `BoardDetailView`): drawn on the device at detail size, zoomable.
 */
@Composable
fun BoardDetailScreen(model: FileViewerModel, boardID: String, pageID: String, onBack: () -> Unit) {
    val boards = model.pages.firstOrNull { it.id == pageID }?.boards.orEmpty().ifEmpty {
        model.pages.flatMap { it.boards }.filter { it.id == boardID }
    }
    val pager = rememberPagerState(boards.indexOfFirst { it.id == boardID }.coerceAtLeast(0)) { boards.size }
    val current = boards.getOrNull(pager.currentPage)
    var zoomed by remember { mutableStateOf(false) }
    PenpotScaffold(title = current?.name.orEmpty(), onBack = onBack) { padding ->
        HorizontalPager(
            pager, Modifier.fillMaxSize().padding(padding).background(Penpot.colors.surface),
            userScrollEnabled = !zoomed, key = { boards[it].id },
        ) { index ->
            BoardPage(boards[index], model, onZoomChange = { if (index == pager.currentPage) zoomed = it })
        }
    }
}

@Composable
private fun BoardPage(board: Board, model: FileViewerModel, onZoomChange: (Boolean) -> Unit) {
    val context = model.renderContext
    val detail = rememberBoardRender(board, context, RenderKey.Kind.Detail)
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        if (detail != null) {
            ZoomableImage(detail.asImageBitmap(), board.name, onZoomChange)
        } else {
            // The preview (or Penpot's thumbnail) while the detail renders.
            BoardImage(board, model.thumbnails[board.id], context, Modifier.fillMaxSize())
        }
    }
}

/**
 * An image that pinches and pans, and double-taps between fit and 3×. While zoomed it keeps
 * the swipes for itself, so the pager doesn't page.
 */
@Composable
private fun ZoomableImage(bitmap: androidx.compose.ui.graphics.ImageBitmap, description: String, onZoomChange: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()
    fun clamp(value: Offset, scale: Float): Offset {
        val maxX = size.width * (scale - 1) / 2
        val maxY = size.height * (scale - 1) / 2
        return Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))
    }
    Image(
        bitmap, description,
        Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { tap ->
                    val target = if (scale > 1.01f) 1f else 3f
                    val start = scale
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val startOffset = offset
                    val targetOffset = if (target == 1f) Offset.Zero else clamp((center - tap) * (target - 1), target)
                    scope.launch {
                        animate(0f, 1f) { progress, _ ->
                            scale = start + (target - start) * progress
                            offset = startOffset + (targetOffset - startOffset) * progress
                        }
                        onZoomChange(scale > 1.01f)
                    }
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        val multitouch = event.changes.size > 1
                        if (multitouch || scale > 1.01f) {
                            val newScale = (scale * zoom).coerceIn(1f, 8f)
                            offset = clamp(offset * (newScale / scale) + pan, newScale)
                            scale = newScale
                            onZoomChange(scale > 1.01f)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (scale <= 1.01f) {
                        scale = 1f
                        offset = Offset.Zero
                        onZoomChange(false)
                    }
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        contentScale = ContentScale.Fit,
    )
}
