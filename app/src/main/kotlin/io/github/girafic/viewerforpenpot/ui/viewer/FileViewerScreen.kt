package io.github.girafic.viewerforpenpot.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.components.PencilLoader
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/** A file's boards, page by page, as a grid of pictures (the iOS app's `FileViewerView`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileViewerScreen(
    model: FileViewerModel,
    onBoard: (Board) -> Unit,
    onPlay: (PenpotPageSummary) -> Unit,
    onCanvas: (PenpotPageSummary) -> Unit,
    onBack: () -> Unit,
) {
    var showsInfo by remember { mutableStateOf(false) }
    var showsVersions by remember { mutableStateOf(false) }
    var showsShareLinks by remember { mutableStateOf(false) }
    PenpotScaffold(
        title = model.name,
        onBack = onBack,
        actions = {
            PenpotIconButton(AppIcon.Info, stringResource(R.string.file_info), { showsInfo = true })
            PenpotIconButton(AppIcon.History, stringResource(R.string.version_history), { showsVersions = true })
            PenpotIconButton(AppIcon.Share, stringResource(R.string.share_links), { showsShareLinks = true })
        },
    ) { padding ->
        val error = model.error
        when {
            model.loading && model.pages.isEmpty() -> LoadingView(Modifier.padding(padding), stringResource(R.string.loading_file))
            error != null && !model.hasContent -> ErrorStateView(errorMessage(error), Modifier.padding(padding)) { model.reload() }
            !model.hasContent -> EmptyStateView(
                stringResource(R.string.file_is_empty), AppIcon.Board, Modifier.padding(padding),
                description = stringResource(R.string.this_file_has_no_boards_or_objects_yet_use_penpot_on_your),
            )
            else -> PullToRefreshBox(model.loading, model::reload, Modifier.padding(padding)) {
                LazyVerticalGrid(
                    GridCells.Adaptive(160.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    for ((index, page) in model.pages.withIndex()) {
                        item(key = "page-${page.id}", span = { GridItemSpan(maxLineSpan) }) {
                            PageHeader(page, { onPlay(page) }, { onCanvas(page) }, Modifier.padding(top = if (index == 0) 0.dp else 12.dp))
                        }
                        if (page.boards.isEmpty()) {
                            item(key = "empty-${page.id}", span = { GridItemSpan(maxLineSpan) }) {
                                if (page.canvasObjectCount > 0) CanvasContentCard(page) { onCanvas(page) } else {
                                    Text(stringResource(R.string.no_boards_on_this_page), style = workSans(TextRole.Footnote),
                                        color = Penpot.colors.secondaryText)
                                }
                            }
                        }
                        items(page.boards, key = { "${page.id}-${it.id}" }) { board ->
                            BoardCard(board, model.thumbnails[board.id], model, Modifier.clickable { onBoard(board) })
                        }
                    }
                    if (model.showsFirstPageOnly) {
                        item(key = "loading-more", span = { GridItemSpan(maxLineSpan) }) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically) {
                                PencilLoader(Modifier.width(44.dp))
                                Text(stringResource(R.string.loading_file), style = workSans(TextRole.Footnote),
                                    color = Penpot.colors.secondaryText)
                            }
                        }
                    }
                }
            }
        }
    }
    if (showsInfo) FileInfoSheet(model.fileID, model.name) { showsInfo = false }
    // A restore bumps the revision and drops the thumbnails: the file loads again.
    if (showsVersions) VersionsSheet(model.fileID, model.teamID, onRestored = model::reload) { showsVersions = false }
    if (showsShareLinks) ShareLinksSheet(model.fileID, model.pages.map { it.id }) { showsShareLinks = false }
}

@Composable
private fun PageHeader(page: PenpotPageSummary, onPlay: () -> Unit, onCanvas: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(page.name, Modifier.weight(1f), style = workSans(TextRole.Title3, FontWeight.Bold), maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Text(pluralStringResource(R.plurals.x_boards, page.boards.size, page.boards.size),
            style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
        // As in Penpot, every page with boards plays: one without interactions pages through them.
        if (page.boards.isNotEmpty()) PenpotIconButton(AppIcon.Play, stringResource(R.string.play_prototype), onPlay)
        // The native canvas shows boards and loose shapes alike.
        if (page.hasContent) PenpotIconButton(AppIcon.Expand, stringResource(R.string.open_canvas), onCanvas)
    }
}

/** A board in the grid: its picture on the page color and its name. */
@Composable
private fun BoardCard(board: Board, mediaID: String?, model: FileViewerModel, modifier: Modifier = Modifier) {
    val colors = Penpot.colors
    val shape = RoundedCornerShape(8.dp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoardImage(
            board, mediaID, model.renderContext,
            Modifier.fillMaxWidth().height(140.dp).clip(shape).background(colors.page)
                .border(0.5.dp, colors.foreground.copy(alpha = 0.15f), shape).padding(8.dp),
        )
        Text(board.name, style = workSans(TextRole.Subheadline), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A page whose only content lies on the canvas, outside any board. */
@Composable
private fun CanvasContentCard(page: PenpotPageSummary, onOpen: () -> Unit) {
    val colors = Penpot.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(1.dp, colors.foreground.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
            .clickable(onClick = onOpen)
            .padding(vertical = 20.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PenpotIcon(AppIcon.Board, null, tint = colors.secondaryText)
        Text(pluralStringResource(R.plurals.x_objects_on_the_canvas, page.canvasObjectCount, page.canvasObjectCount),
            style = workSans(TextRole.Subheadline, FontWeight.Medium))
        Text(stringResource(R.string.not_inside_a_board_open_the_canvas_to_view_them), style = workSans(TextRole.Footnote),
            color = colors.secondaryText, textAlign = TextAlign.Center)
    }
}
