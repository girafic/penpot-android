package io.github.girafic.viewerforpenpot.ui.viewer.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotLabel
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.ui.viewer.draggableBoard

/**
 * The page canvas' left sidebar on wide screens, as Penpot's workspace has it (the iOS app's
 * `PageSidebar`): the file's pages, then the page's boards (Penpot's layers, the root boards
 * only). A page opens its canvas, a board is fitted into the view.
 */
@Composable
fun PageSidebar(
    pages: List<PenpotPageSummary>,
    pageID: String,
    onPage: (String) -> Unit,
    boards: List<Board>,
    /** Draws a board dragged into another app. */
    context: (Board) -> RenderContext?,
    onBoard: (Board) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier.background(Penpot.colors.page), contentPadding = PaddingValues(vertical = 8.dp)) {
        if (pages.size > 1) {
            item(key = "pages") { PenpotLabel(stringResource(R.string.pages), Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
            items(pages, key = { "page-${it.id}" }) { page ->
                SidebarRow(page.name, AppIcon.Document, page.id == pageID) { onPage(page.id) }
            }
        }
        if (boards.isNotEmpty()) {
            item(key = "boards") {
                PenpotLabel(stringResource(R.string.boards),
                    Modifier.padding(start = 16.dp, end = 16.dp, top = if (pages.size > 1) 18.dp else 6.dp, bottom = 6.dp))
            }
            items(boards, key = { "board-${it.id}" }) { board ->
                SidebarRow(board.name, if (board.titleIcon == Board.TitleIcon.component) AppIcon.Component else AppIcon.Board, false,
                    Modifier.draggableBoard(board) { context(board) }) {
                    onBoard(board)
                }
            }
        }
    }
}

@Composable
private fun SidebarRow(name: String, icon: AppIcon, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val color = if (selected) Penpot.colors.accent else Penpot.colors.secondaryText
    Row(
        modifier.fillMaxWidth().height(36.dp)
            .background(if (selected) Penpot.colors.surfacePressed else Penpot.colors.page)
            .clickable(onClick = onClick).semantics { this.selected = selected }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PenpotIcon(icon, null, size = 14.dp, tint = color)
        Text(name, style = workSans(TextRole.Footnote, if (selected) FontWeight.SemiBold else FontWeight.Normal), color = color,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
