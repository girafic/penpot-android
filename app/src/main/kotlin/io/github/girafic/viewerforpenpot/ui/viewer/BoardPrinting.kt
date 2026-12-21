package io.github.girafic.viewerforpenpot.ui.viewer

import android.content.Context
import android.graphics.Paint
import android.graphics.Bitmap
import android.graphics.RectF
import android.print.pdf.PrintedPdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.render.RenderKey
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.PencilLoadingBadge
import java.io.FileOutputStream
import java.util.UUID

/**
 * Boards on their way to the system's print dialog (the iOS app's `BoardPrintJob`; Penpot
 * prints nothing): the job's name is the board's, or the file's for several. Each board comes
 * with the render context of its own revision (one may have changed live).
 */
class BoardPrintJob(val name: String, val boards: List<Pair<Board, RenderContext>>) {
    val id: String = UUID.randomUUID().toString()
}

/**
 * The boards' detail renders, pictures, as [localPdf] draws them (Android has no PDF writer
 * that takes a web page's vectors). Null when a board can't be drawn, so a print never lacks one.
 */
suspend fun printableImages(job: BoardPrintJob): List<Bitmap>? {
    val renderer = ViewerApp.instance.boardRenderer
    return job.boards.map { (board, context) -> renderer.image(board, context, RenderKey.Kind.Detail) ?: return null }
}

/**
 * Hands the boards to the system's print dialog, a page each: Android places a finished PDF's
 * page in the paper's top left corner, so the pages are made at the paper's size the dialog
 * asks for, each board fitted into the printable area and centred, as AirPrint does it.
 */
fun Context.printBoards(images: List<Bitmap>, name: String) {
    val manager = getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
    manager.print(name, BoardPrintAdapter(this, images, name), PrintAttributes.Builder().build())
}

private class BoardPrintAdapter(private val context: Context, private val images: List<Bitmap>, private val name: String) :
    PrintDocumentAdapter() {
    private var attributes: PrintAttributes? = null

    override fun onLayout(
        oldAttributes: PrintAttributes?, newAttributes: PrintAttributes, cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback, extras: Bundle?,
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }
        attributes = newAttributes
        val file = name.replace(Regex("[/\\\\:]"), "-").ifBlank { "boards" } + ".pdf"
        val info = PrintDocumentInfo.Builder(file).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(images.size).build()
        callback.onLayoutFinished(info, oldAttributes != newAttributes)
    }

    override fun onWrite(
        ranges: Array<out PageRange>, destination: ParcelFileDescriptor, cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback,
    ) {
        val attributes = attributes ?: return callback.onWriteFailed(null)
        val document = PrintedPdfDocument(context, attributes)
        try {
            images.forEachIndexed { index, image ->
                if (cancellationSignal?.isCanceled == true) {
                    callback.onWriteCancelled()
                    return
                }
                val page = document.startPage(index)
                val area = page.info.contentRect
                val scale = minOf(area.width().toFloat() / image.width, area.height().toFloat() / image.height)
                val width = image.width * scale
                val height = image.height * scale
                val left = area.left + (area.width() - width) / 2
                val top = area.top + (area.height() - height) / 2
                page.canvas.drawBitmap(image, null, RectF(left, top, left + width, top + height), Paint(Paint.FILTER_BITMAP_FLAG))
                document.finishPage(page)
            }
            FileOutputStream(destination.fileDescriptor).use { document.writeTo(it) }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (failure: Exception) {
            callback.onWriteFailed(failure.message)
        } finally {
            document.close()
        }
    }
}

/** Draws [job]'s boards while a pencil says so, then opens the print dialog; [onDone] clears the job. */
@Composable
fun BoardPrinting(job: BoardPrintJob?, onDone: () -> Unit) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    if (job != null) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)).pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent() }
            },
            contentAlignment = Alignment.Center,
        ) { PencilLoadingBadge(stringResource(R.string.preparing_to_print)) }
        LaunchedEffect(job.id) {
            val images = printableImages(job)
            onDone()
            if (images == null) failed = true else context.printBoards(images, job.name)
        }
    }
    ErrorDialog(if (failed) stringResource(R.string.the_boards_couldn_t_be_drawn_for_printing) else null) { failed = false }
}
