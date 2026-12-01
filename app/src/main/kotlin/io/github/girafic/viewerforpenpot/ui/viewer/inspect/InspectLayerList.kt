package io.github.girafic.viewerforpenpot.ui.viewer.inspect

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.inspect.InspectBoard
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/**
 * The layer list of Penpot's view-mode Inspect (`inspect/left_sidebar.cljs`, its rows the
 * workspace's `layer_item.cljs` read-only): the board and everything in it, the topmost layer
 * first, every shape expanded until someone collapses it.
 *
 * Penpot shows it beside the inspect sidebar; a phone has room for one of them, so it is the
 * panel's first tab. A tap selects a shape, as a tap on the board does; a tap on the selected
 * one goes on to its Info. A shape picked on the board is scrolled to, its parents opened.
 */
@Composable
fun InspectLayerList(
    board: InspectBoard,
    selectedID: String,
    onSelect: (String) -> Unit,
    collapsed: Set<String>,
    onCollapsedChange: (Set<String>) -> Unit,
    onShowInfo: () -> Unit,
) {
    val rows = board.layerRows(collapsed)
    val inside = rowsInside(selectedID, rows, board.boardID)
    val list = rememberLazyListState()
    val haptics = LocalHapticFeedback.current
    val latestCollapsed by rememberUpdatedState(collapsed)
    // Opens the shape's parents and scrolls it into view, only as far as needed.
    LaunchedEffect(selectedID) {
        val parents = board.path(selectedID).dropLast(1).toSet()
        if (latestCollapsed.any { it in parents }) onCollapsedChange(latestCollapsed - parents)
    }
    LaunchedEffect(selectedID, rows.size) {
        val index = rows.indexOfFirst { it.id == selectedID }
        if (index < 0) return@LaunchedEffect
        val visible = list.layoutInfo.visibleItemsInfo
        val fullyVisible = visible.any { it.index == index && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset }
        if (!fullyVisible) list.animateScrollToItem(maxOf(0, index - 2))
    }
    val toggle: (InspectBoard.LayerRow) -> Unit = { row ->
        onCollapsedChange(if (row.id in collapsed) collapsed - row.id else collapsed + row.id)
    }
    val expandLabel = stringResource(R.string.expand)
    val collapseLabel = stringResource(R.string.collapse)
    val expandedText = stringResource(R.string.expanded)
    val collapsedText = stringResource(R.string.collapsed)
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(vertical = 4.dp)) {
        items(rows, key = { it.id }) { row ->
            val isSelected = row.id == selectedID
            // `type-comp` wins over `selected` in Penpot's rules, as it comes later.
            val color = when {
                row.isComponent -> Penpot.colors.accentSecondary
                isSelected -> Penpot.colors.accent
                else -> Penpot.colors.foregroundSecondary
            }
            val name = board.name(row.id)
            val togglable = row.hasChildren && row.depth > 0
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(ROW_HEIGHT)
                    .background(
                        when {
                            isSelected -> Penpot.colors.surfacePressed
                            row.id in inside -> Penpot.colors.surface
                            else -> androidx.compose.ui.graphics.Color.Transparent
                        },
                    )
                    .clickable {
                        if (isSelected) {
                            onShowInfo()
                        } else {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelect(row.id)
                        }
                    }
                    .semantics {
                        selected = isSelected
                        if (togglable) {
                            stateDescription = if (row.isExpanded) expandedText else collapsedText
                            customActions = listOf(
                                CustomAccessibilityAction(if (row.isExpanded) collapseLabel else expandLabel) { toggle(row); true },
                            )
                        }
                    }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (row.depth > 0) {
                    Spacer(Modifier.width(STEP * (row.depth - 1)))
                    Box(
                        Modifier.width(STEP).height(ROW_HEIGHT).then(if (row.hasChildren) Modifier.clickable { toggle(row) } else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (row.hasChildren) {
                            PenpotIcon(AppIcon.ChevronRight, null, Modifier.rotate(if (row.isExpanded) 90f else 0f), size = 12.dp, tint = color)
                        }
                    }
                }
                Box(Modifier.width(20.dp).alpha(if (row.isHidden) 0.7f else 1f), contentAlignment = Alignment.Center) {
                    board.layerIcon(row.id)?.let { icon -> PenpotIcon(AppIcon.valueOf(icon.name), null, Modifier.size(14.dp), size = 14.dp, tint = color) }
                }
                Text(
                    name,
                    Modifier.weight(1f).padding(start = 6.dp).alpha(if (row.isHidden) 0.7f else 1f),
                    style = workSans(TextRole.Footnote), color = color, maxLines = 1,
                    // A name with a path ("Button / Primary") keeps its end, as in Penpot.
                    overflow = if ("/" in name) TextOverflow.StartEllipsis else TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Penpot's rows are 32 px with 12 px text; a finger gets a little more. */
private val ROW_HEIGHT = 36.dp

/** The toggle's width, and each level's indentation (Penpot: 24 px both). */
private val STEP = 22.dp

/**
 * The rows below the selected shape: Penpot's `parent-selected`, a shade lighter. Not for the
 * board, which the app selects where Penpot selects nothing.
 */
private fun rowsInside(id: String, rows: List<InspectBoard.LayerRow>, boardID: String): Set<String> {
    if (id == boardID) return emptySet()
    val index = rows.indexOfFirst { it.id == id }
    if (index < 0) return emptySet()
    val depth = rows[index].depth
    return rows.drop(index + 1).takeWhile { it.depth > depth }.map { it.id }.toSet()
}
