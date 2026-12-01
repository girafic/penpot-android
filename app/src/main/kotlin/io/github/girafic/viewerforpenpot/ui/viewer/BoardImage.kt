package io.github.girafic.viewerforpenpot.ui.viewer

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.render.RenderKey
import io.github.girafic.viewerforpenpot.ui.components.PencilLoader
import io.github.girafic.viewerforpenpot.ui.components.mediaURL

/** The board rendered on the device at [kind]'s size: null while it renders, or when it can't. */
@Composable
fun rememberBoardRender(board: Board, context: RenderContext?, kind: RenderKey.Kind = RenderKey.Kind.Preview): Bitmap? {
    val key = context?.key(board.id, kind)
    val bitmap by produceState(key?.let { ViewerApp.instance.boardCache.memoryImage(it) }, key) {
        if (context == null || value != null) return@produceState
        value = ViewerApp.instance.boardRenderer.image(board, context, kind)
    }
    return bitmap
}

/**
 * A board's picture: Penpot's thumbnail when it has one (the web editor makes them, imported
 * files have none), else the board drawn on the device. The pencil while neither is in.
 */
@Composable
fun BoardImage(board: Board, mediaID: String?, context: RenderContext?, modifier: Modifier = Modifier) {
    val server = context?.server
    Box(modifier, contentAlignment = Alignment.Center) {
        if (mediaID != null && server != null) {
            SubcomposeAsyncImage(
                model = mediaURL(server, mediaID), contentDescription = board.name, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                loading = { PencilLoader(Modifier.width(44.dp)) },
                error = { RenderedBoard(board, context) },
            )
        } else {
            RenderedBoard(board, context)
        }
    }
}

@Composable
private fun RenderedBoard(board: Board, context: RenderContext?) {
    val bitmap = rememberBoardRender(board, context)
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), board.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    } else {
        PencilLoader(Modifier.width(44.dp))
    }
}
