package io.github.girafic.viewerforpenpot.ui.viewer

import android.content.ClipData
import android.content.ClipDescription
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.core.content.FileProvider
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.boardFileName
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.render.RenderKey
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Dragging a board out of the app (the iOS app's `BoardDrag`): touch and hold, then move, or
 * just pull with a mouse; into a mail, a note or a folder beside the app it drops as a PNG
 * at up to twice the board's size, drawn on the device from the hold on.
 *
 * [onStart]: the drag begins; what the hold opened (a menu) closes. [haptic]: the hold is
 * felt; not where the menu does that already.
 */
@Composable
fun Modifier.draggableBoard(board: Board, haptic: Boolean = true, onStart: () -> Unit = {}, context: () -> RenderContext?): Modifier {
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val start by rememberUpdatedState(onStart)
    val renderContext by rememberUpdatedState(context)
    return pointerInput(board.id) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val slop = viewConfiguration.touchSlop
            if (down.type != PointerType.Mouse) {
                // Lifted or moved before the hold: a tap, or the list scrolls.
                val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed || (change.position - down.position).getDistance() > slop) break
                    }
                }
                if (ended != null) return@awaitEachGesture
            }
            val drag = renderContext()?.let { BoardDrag(board, it) } ?: return@awaitEachGesture
            if (down.type != PointerType.Mouse) {
                drag.prepare()
                if (haptic) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                if (change == null || !change.pressed) return@awaitEachGesture
                if ((change.position - down.position).getDistance() > slop) break
            }
            start()
            drag.start(view)
        }
    }
}

/** One board on its way out. */
private class BoardDrag(private val board: Board, private val context: RenderContext) {
    private val app = ViewerApp.instance
    private val file = File(app.cacheDir, "exports/${UUID.randomUUID()}/${boardFileName(board.name)}.png")
    private var drawn: Deferred<Unit>? = null
    private var picture: Bitmap? = null

    fun prepare() {
        if (drawn != null) return
        // What hangs under the finger: the grid's own picture, there at once.
        app.scope.launch { picture = app.boardRenderer.image(board, context, RenderKey.Kind.Preview) }
        drawn = app.scope.async {
            val image = app.boardRenderer.image(board, context, RenderKey.Kind.Detail) ?: return@async
            withContext(Dispatchers.IO) {
                file.parentFile?.mkdirs()
                file.outputStream().use { scaled(image).compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    /** Twice the board's size at most: a small icon's render is four times as large. */
    private fun scaled(image: Bitmap): Bitmap {
        val width = (board.selrect.width * 2).roundToInt().coerceAtLeast(1)
        val height = (board.selrect.height * 2).roundToInt().coerceAtLeast(1)
        return if (width < image.width) Bitmap.createScaledBitmap(image, width, height, true) else image
    }

    fun start(view: View) {
        prepare()
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
        drawn?.let { ExportFileProvider.pending[uri] = it }
        val clip = ClipData(ClipDescription(board.name, arrayOf("image/png")), ClipData.Item(uri))
        view.startDragAndDrop(clip, Shadow(view, board, picture), null, View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ)
    }

    /** The board's picture under the finger. */
    private class Shadow(view: View, board: Board, private val picture: Bitmap?) : View.DragShadowBuilder(view) {
        private val width: Int
        private val height: Int

        init {
            val side = 160 * view.resources.displayMetrics.density
            val long = max(board.selrect.width, board.selrect.height).coerceAtLeast(1.0)
            width = max(1, (board.selrect.width * side / long).roundToInt())
            height = max(1, (board.selrect.height * side / long).roundToInt())
        }

        override fun onProvideShadowMetrics(size: Point, touch: Point) {
            size.set(width, height)
            touch.set(width / 2, height / 2)
        }

        override fun onDrawShadow(canvas: Canvas) {
            val picture = picture
            if (picture != null) {
                canvas.drawBitmap(picture, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
            } else {
                canvas.drawColor(0xFFE8E9EA.toInt())
            }
        }
    }
}

/**
 * Hands out the files in the cache's `exports`. One still being drawn (a board just dropped) is
 * waited for, on the binder thread it is asked on.
 */
class ExportFileProvider : FileProvider() {
    private fun await(uri: Uri) {
        val drawing = pending[uri] ?: return
        runBlocking { withTimeoutOrNull(DRAWING_TIMEOUT) { drawing.join() } }
        pending.remove(uri)
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        await(uri)
        return super.openFile(uri, mode)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        await(uri)
        return super.query(uri, projection, selection, selectionArgs, sortOrder)
    }

    companion object {
        val pending = ConcurrentHashMap<Uri, Deferred<Unit>>()
        private const val DRAWING_TIMEOUT = 20_000L
    }
}
