package io.github.girafic.viewerforpenpot.ui.viewer.prototype

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import io.github.girafic.viewerforpenpot.ui.viewer.BoardImage

/**
 * Penpot's thumbnails panel in the viewer (`viewer/thumbnails.cljs`): the page's boards in
 * the viewer's order, to jump to one. "n boards" and a close button above a row of previews
 * with the board's name under each; the board on screen is marked. Picking one keeps the
 * panel open, as Penpot does.
 */
@Composable
fun PrototypeBoardStrip(
    boards: List<Board>,
    currentID: String?,
    context: RenderContext?,
    thumbnails: Map<String, String>,
    onSelect: (String) -> Unit,
    onClose: () -> Unit,
) {
    val list = rememberLazyListState()
    LaunchedEffect(currentID) {
        val index = boards.indexOfFirst { it.id == currentID }
        if (index >= 0) list.animateScrollToItem(maxOf(0, index - 1))
    }
    Column(
        Modifier.background(Penpot.colors.surface)
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            .padding(top = 8.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(pluralStringResource(R.plurals.x_boards, boards.size, boards.size),
                style = workSans(TextRole.Footnote), color = Penpot.colors.foregroundSecondary)
            Spacer(Modifier.weight(1f))
            PenpotIconButton(AppIcon.Close, stringResource(R.string.close), onClose, tint = Penpot.colors.foregroundSecondary)
        }
        LazyRow(state = list, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(boards, key = { _, board -> board.id }) { _, board ->
                val isCurrent = board.id == currentID
                // Penpot's 132 px previews, smaller for a phone.
                Column(
                    Modifier.semantics { selected = isCurrent }.clickable { onSelect(board.id) }.padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BoardImage(
                        board, thumbnails[board.id], context,
                        Modifier.background(if (isCurrent) Penpot.colors.accent.copy(alpha = 0.2f) else Color.Transparent, RoundedCornerShape(8.dp))
                            .padding(4.dp).size(88.dp),
                    )
                    Text(board.name, Modifier.width(96.dp), style = workSans(TextRole.Caption), color = Penpot.colors.foregroundSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
