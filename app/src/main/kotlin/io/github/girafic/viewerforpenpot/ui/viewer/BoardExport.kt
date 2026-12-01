package io.github.girafic.viewerforpenpot.ui.viewer

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.net.BoardExportFormat
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.render.RenderKey
import io.github.girafic.viewerforpenpot.ui.comments.BarActionText
import io.github.girafic.viewerforpenpot.ui.components.PencilLoadingBadge
import io.github.girafic.viewerforpenpot.ui.components.PenpotSegmentedPicker
import io.github.girafic.viewerforpenpot.ui.components.PenpotSheet
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** An exported file, to share. */
class ExportedFile(val data: ByteArray, val filename: String, val mimeType: String)

/**
 * Options for exporting boards (the iOS app's `ExportBoardSheet`): the format and, for
 * bitmaps, a pixel density. Several boards become one PDF with a page each, or a ZIP of
 * their images, as in Penpot.
 */
@Composable
fun ExportBoardSheet(boards: List<Board>, onExport: (BoardExportFormat, Int) -> Unit, onDismiss: () -> Unit) {
    var format by remember { mutableStateOf(BoardExportFormat.Png) }
    var scale by remember { mutableIntStateOf(1) }
    PenpotSheet(
        stringResource(if (boards.size == 1) R.string.export_board else R.string.export_boards), onDismiss,
        actions = {
            TextButton({
                onDismiss()
                onExport(format, scale)
            }) { BarActionText(stringResource(R.string.export), enabled = true) }
        },
    ) { padding ->
        Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Format names stay as they are in every language.
            PenpotSegmentedPicker(format, { format = it }, BoardExportFormat.entries.map { it to it.displayName })
            if (format.supportsScale) PenpotSegmentedPicker(scale, { scale = it }, listOf(1, 2, 3).map { it to "${it}x" })
            val caption = when {
                // "1920 × 1080 px": numbers only.
                boards.size == 1 && format.supportsScale -> boards.first().selrect.let {
                    "${it.width.toInt() * scale} × ${it.height.toInt() * scale} px"
                }
                boards.size > 1 -> stringResource(
                    if (format == BoardExportFormat.Pdf) R.string.one_pdf_with_a_page_for_each_board else R.string.a_zip_archive_with_a_file_for_each_board,
                )
                else -> null
            }
            caption?.let { Text(it, style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText) }
        }
    }
}

/** "Preparing download…" over the screen, which takes no touches meanwhile. */
@Composable
fun ExportingOverlay() {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)).pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent() }
        },
        contentAlignment = Alignment.Center,
    ) { PencilLoadingBadge(stringResource(R.string.preparing_download)) }
}

/**
 * Hands [files] to the system's share sheet, each under its own name (two pages may each have
 * a "Home"), from the app's cache through its FileProvider.
 */
suspend fun Context.shareFiles(files: List<ExportedFile>) {
    if (files.isEmpty()) return
    val uris = withContext(Dispatchers.IO) {
        val folder = File(cacheDir, "exports/${UUID.randomUUID()}").apply { mkdirs() }
        val used = HashSet<String>()
        files.map { file ->
            val cleaned = file.filename.replace(Regex("[/\\\\:]"), "-").ifBlank { "export" }
            var name = cleaned
            var copy = 2
            while (!used.add(name.lowercase())) {
                name = "${cleaned.substringBeforeLast('.')} $copy.${cleaned.substringAfterLast('.', "")}".trimEnd('.')
                copy += 1
            }
            val target = File(folder, name).apply { writeBytes(file.data) }
            FileProvider.getUriForFile(this@shareFiles, "$packageName.files", target)
        }
    }
    val mime = files.map { it.mimeType }.distinct().singleOrNull() ?: "*/*"
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    send.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    startActivity(Intent.createChooser(send, null))
}

/**
 * The boards as one PDF drawn on the device, a page each at the board's size, where the
 * exporter can't make it (none on the server, a server before 2.19, a timeout). Its pages are
 * the detail renders, pictures, where the iOS app draws vectors: Android has no PDF writer
 * that takes a web page's vectors.
 */
suspend fun localPdf(boards: List<Board>, context: RenderContext): ByteArray? {
    val renderer = ViewerApp.instance.boardRenderer
    val images = boards.map { board -> renderer.image(board, context, RenderKey.Kind.Detail) ?: return null }
    return withContext(Dispatchers.Default) {
        val document = PdfDocument()
        try {
            boards.zip(images).forEachIndexed { index, (board, image) ->
                val width = board.selrect.width.toInt().coerceAtLeast(1)
                val height = board.selrect.height.toInt().coerceAtLeast(1)
                val page = document.startPage(PdfDocument.PageInfo.Builder(width, height, index + 1).create())
                page.canvas.drawBitmap(image, null, Rect(0, 0, width, height), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                document.finishPage(page)
            }
            ByteArrayOutputStream().also { document.writeTo(it) }.toByteArray()
        } finally {
            document.close()
        }
    }
}
