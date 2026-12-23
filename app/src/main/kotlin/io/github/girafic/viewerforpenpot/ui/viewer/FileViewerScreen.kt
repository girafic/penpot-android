package io.github.girafic.viewerforpenpot.ui.viewer

import io.github.girafic.viewerforpenpot.ui.components.PenpotAvatar
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.ImeAction
import io.github.girafic.viewerforpenpot.ui.components.PenpotField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import io.github.girafic.viewerforpenpot.model.FileAssets
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.net.BoardExportFormat
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.PenpotExport
import io.github.girafic.viewerforpenpot.net.exportBoards
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.ui.components.ButtonSize
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import kotlinx.coroutines.launch
import java.util.UUID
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.model.PenpotShortcut
import io.github.girafic.viewerforpenpot.ui.components.KeyboardShortcuts
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.ui.comments.CommentThreadSheet
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.dashboard.FavoriteMenuItem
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
    onBoard: (Board, String?) -> Unit,
    onPlay: (PenpotPageSummary) -> Unit,
    onCanvas: (PenpotPageSummary) -> Unit,
    onAssets: () -> Unit,
    onBack: () -> Unit,
    /** The player at a board a link named (the view mode's). */
    onPlayBoard: (PenpotPageSummary, String?) -> Unit = { page, _ -> onPlay(page) },
    /** Penpot's workspace, view-only, at a page. */
    onLiveCanvas: (PenpotPageSummary) -> Unit = {},
) {
    // Where the link the file was opened with leads, once its pages are in.
    var linkedThread by remember { mutableStateOf<CommentThread?>(null) }
    // A favorite of this file or its boards takes their names as they are now.
    LaunchedEffect(model.name, model.pages) {
        if (!model.isShareLink && model.pages.isNotEmpty()) {
            ViewerApp.instance.favorites.refresh(ViewerApp.instance.appState.accountID, model.fileID, model.name, model.pages.flatMap { it.boards })
        }
    }
    LaunchedEffect(model.loading, model.pages) {
        when (val target = model.followLink()) {
            is FileViewerModel.LinkTarget.Thread -> linkedThread = target.thread
            is FileViewerModel.LinkTarget.BoardDetail -> onBoard(target.board, null)
            is FileViewerModel.LinkTarget.Canvas -> onCanvas(target.page)
            is FileViewerModel.LinkTarget.Player -> onPlayBoard(target.page, target.boardID)
            null -> Unit
        }
    }
    linkedThread?.let { thread ->
        CommentThreadSheet(model.fileID, thread, onDismiss = { linkedThread = null }, teamID = model.teamID)
    }
    var showsInfo by remember { mutableStateOf(false) }
    var showsVersions by remember { mutableStateOf(false) }
    var showsShareLinks by remember { mutableStateOf(false) }
    /** Boards picked for one export; null while the grid isn't selecting. */
    var selection by remember { mutableStateOf<Set<String>?>(null) }
    var exportTargets by remember { mutableStateOf<List<Board>?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var exportError by remember { mutableStateOf<String?>(null) }
    /** What others saved while the file is open ([FileChangesSheet]). */
    var showsChanges by remember { mutableStateOf(false) }
    /** Boards on their way to the print dialog ([BoardPrinting]). */
    var printJob by remember { mutableStateOf<BoardPrintJob?>(null) }
    /** The boards, as they are now, to the print dialog: one under its own name, several under the file's. */
    fun print(boards: List<Board>) {
        val items = boards.mapNotNull { board -> model.renderContext(board)?.let { board to it } }
        if (items.isNotEmpty()) printJob = BoardPrintJob(if (boards.size == 1) boards[0].name else model.name, items)
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler(selection != null) { selection = null }
    val searchFocus = remember { FocusRequester() }
    KeyboardShortcuts(buildMap {
        selection?.let { selected ->
            put(PenpotShortcut.Cancel) { selection = null }
            if (selected.isNotEmpty()) put(PenpotShortcut.Print) { print(model.pages.flatMap { it.boards }.filter { it.id in selected }) }
        }
        if (selection != null) Unit
        else if (model.hasContent) put(PenpotShortcut.Search) { runCatching { searchFocus.requestFocus() } }
    })
    fun toggle(board: Board) {
        val current = selection ?: return
        selection = if (board.id in current) current - board.id else current + board.id
    }
    fun export(boards: List<Board>, format: BoardExportFormat, scale: Int) {
        val renderContext = model.renderContext ?: return
        exporting = true
        scope.launch {
            try {
                context.shareFiles(exportFiles(model, boards, format, scale, renderContext))
                selection = null
            } catch (failure: PenpotError.Unauthorized) {
                ViewerApp.instance.appState.logout()
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                exportError = context.errorMessage(failure)
            } finally {
                exporting = false
            }
        }
    }
    val selecting = selection
    // The file's search: texts, layers, boards, pages and components.
    var query by rememberSaveable { mutableStateOf("") }
    val search = remember { FileSearchModel() }
    val searching = query.isNotBlank() && selecting == null
    LaunchedEffect(searching, model.searchIndex, model.pages) {
        if (searching) search.prepare(model, model.searchIndex, model.pages)
    }
    LaunchedEffect(query, search.version, model.pages, model.assets, model.live.searchEntries) {
        search.run(query, model.pages, model.assets?.components.orEmpty(), model.live.searchEntries)
    }
    PenpotScaffold(
        title = model.name,
        // While selecting, the way back ends the selection.
        onBack = if (selecting != null) ({ selection = null }) else onBack,
        actions = {
            if (model.noAccess && !model.hasContent) {
                // A file one can't read has no actions.
            } else if (selecting == null) {
                PenpotIconButton(AppIcon.Info, stringResource(R.string.file_info), { showsInfo = true })
                PenpotIconButton(AppIcon.History, stringResource(R.string.version_history), { showsVersions = true })
                PenpotIconButton(AppIcon.Share, stringResource(R.string.share_links), { showsShareLinks = true })
            }
        },
        bottomBar = {
            if (selecting != null) {
                val picked = model.pages.flatMap { it.boards }.filter { it.id in selecting }
                Column {
                    // On the page color: on the surface color, Print's tonal fill would vanish.
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(Penpot.colors.foreground.copy(alpha = 0.15f)))
                    SelectionBar(
                        selecting.size, onPrint = { print(picked) }, onExport = { exportTargets = picked },
                        modifier = Modifier.fillMaxWidth().background(Penpot.colors.page).navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp).penpotReadableWidth(ReadableWidth.Form),
                    )
                }
            }
        },
    ) { padding ->
        val error = model.error
        when {
            model.loading && model.pages.isEmpty() -> LoadingView(Modifier.padding(padding), stringResource(R.string.loading_file))
            model.noAccess && !model.hasContent -> RequestAccessView(model, Modifier.padding(padding))
            error != null && !model.hasContent -> ErrorStateView(errorMessage(error), Modifier.padding(padding)) { model.reload() }
            // The canvas stays reachable, so an empty file (or one whose pages the app can't
            // read) isn't a dead end.
            !model.hasContent -> EmptyStateView(
                stringResource(R.string.file_is_empty), AppIcon.Board, Modifier.padding(padding),
                description = stringResource(R.string.this_file_has_no_boards_or_objects_yet_use_penpot_on_your),
                actions = model.pages.firstOrNull()?.takeIf { !model.isShareLink }?.let { first ->
                    {
                        PenpotButton(onClick = { onLiveCanvas(first) }, size = ButtonSize.Compact) {
                            PenpotIcon(AppIcon.Expand, null, Modifier.size(16.dp))
                            Text(stringResource(R.string.open_canvas))
                        }
                    }
                },
            )
            else -> Column(Modifier.padding(padding)) {
                if (selecting == null) {
                    PenpotField(query, { query = it }, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).focusRequester(searchFocus),
                        placeholder = stringResource(R.string.search_2),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
                }
                if (searching) {
                    FileSearchResultsView(
                        search, query, model.pages,
                        boardTile = { board -> BoardCard(board, model.thumbnail(board), model, Modifier.clickable { onBoard(board, null) }) },
                        onBoard = onBoard, onCanvas = onCanvas,
                    )
                } else PullToRefreshBox(model.loading, model::reload) {
                    // The library arrives with the whole file, after the first page: at the top, it
                    // shows, where the grid would otherwise keep its first page in place.
                    val grid = rememberLazyGridState()
                    val hasAssets = model.assets?.isEmpty == false
                    // By the time the row is in, the grid has kept its first item in place and the
                    // row sits above it, unseen: unless the user scrolled, the grid goes to the top.
                    var userScrolled by remember { mutableStateOf(false) }
                    LaunchedEffect(grid) {
                        snapshotFlow { grid.isScrollInProgress }.collect { if (it) userScrolled = true }
                    }
                    LaunchedEffect(hasAssets) {
                        if (hasAssets && !userScrolled) grid.scrollToItem(0)
                    }
                    LazyVerticalGrid(
                        GridCells.Adaptive(160.dp), Modifier.fillMaxSize(), state = grid, contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (model.isOffline) {
                        item(key = "offline", span = { GridItemSpan(maxLineSpan) }) { OfflineNotice(model) }
                    }
                        if (model.live.peers.isNotEmpty() && selecting == null) {
                        item(key = "peers", span = { GridItemSpan(maxLineSpan) }) { PeersRow(model.live) }
                    }
                        if (model.live.changes.isNotEmpty() && selecting == null) {
                        item(key = "changes", span = { GridItemSpan(maxLineSpan) }) { FileChangesRow(model.live) { showsChanges = true } }
                    }
                    model.assets?.takeIf { !it.isEmpty && selecting == null }?.let { assets ->
                            item(key = "assets", span = { GridItemSpan(maxLineSpan) }) { AssetsRow(assets, onAssets) }
                        }
                        for ((index, page) in model.pages.withIndex()) {
                            item(key = "page-${page.id}", span = { GridItemSpan(maxLineSpan) }) {
                                PageHeader(
                                    page, { onPlay(page) }, { onCanvas(page) },
                                    onExport = { selection = page.boards.map { it.id }.toSet() },
                                    selection = selecting,
                                    onSelectAll = { all ->
                                        val ids = page.boards.map { it.id }.toSet()
                                        selection = selecting.orEmpty().let { if (all) it + ids else it - ids }
                                    },
                                    modifier = Modifier.padding(top = if (index == 0) 0.dp else 12.dp),
                                )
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
                                if (selecting != null) {
                                    BoardCard(board, model.thumbnail(board), model, Modifier.clickable { toggle(board) }, selected = board.id in selecting)
                                } else {
                                    ContextMenuBox(onClick = { onBoard(board, null) }, draggable = { close ->
                                        Modifier.draggableBoard(board, haptic = false, onStart = close) { model.renderContext(board) }
                                    }, menu = { dismiss ->
                                        MenuItem(stringResource(R.string.export_board_2), AppIcon.Download, { dismiss(); exportTargets = listOf(board) })
                                        MenuItem(stringResource(R.string.print_2), AppIcon.Printer, { dismiss(); print(listOf(board)) })
                                        MenuItem(stringResource(R.string.select), AppIcon.Tick, { dismiss(); selection = setOf(board.id) })
                                        if (!model.isShareLink) FavoriteMenuItem(model.fileItem, dismiss, board)
                                    }) {
                                        BoardCard(board, model.thumbnail(board), model)
                                    }
                                }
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
    }
    if (showsInfo) {
        // The file as "Available Offline" keeps it: its name, project and team from the outline
        // where a link opened it without them. A share link's file is no account's to keep.
        val kept = if (model.isShareLink) null else model.fileItem
        FileInfoSheet(model.fileID, model.name, kept) { showsInfo = false }
    }
    // A restore bumps the revision and drops the thumbnails: the file loads again.
    if (showsVersions) VersionsSheet(model.fileID, model.teamID, onRestored = model::reload, currentContext = model::renderContext) { showsVersions = false }
    if (showsShareLinks) ShareLinksSheet(model.fileID, model.pages.map { it.id }) { showsShareLinks = false }
    exportTargets?.let { boards ->
        ExportBoardSheet(boards, onExport = { format, scale -> export(boards, format, scale) }, onDismiss = { exportTargets = null })
    }
    if (exporting) ExportingOverlay()
    if (showsChanges) {
        FileChangesSheet(model.live, onOpen = { board ->
            showsChanges = false
            onBoard(model.pages.flatMap { it.boards }.firstOrNull { it.id == board.id } ?: board, null)
        }, onDismiss = { showsChanges = false })
    }
    BoardPrinting(printJob) { printJob = null }
    ErrorDialog(exportError) { exportError = null }
}

/**
 * The boards through Penpot's exporter: a PDF with a page each, or their images. One job per
 * page, since the exporter renders a job's boards on the page of its first (`prepare-exports`
 * groups by type and scale only); Penpot itself only exports one page's selection. Each page
 * comes as its own file: one board's image, a ZIP of several, a page's PDF. (The iOS app joins
 * the pages' PDFs; Android has no PDF writer that keeps theirs vectors.) A PDF the exporter
 * can't make is drawn on the device instead.
 */
private suspend fun exportFiles(
    model: FileViewerModel,
    boards: List<Board>,
    format: BoardExportFormat,
    scale: Int,
    renderContext: RenderContext,
): List<ExportedFile> {
    val appState = ViewerApp.instance.appState
    val client = renderContext.client
    model.teamID?.let { appState.resolveProfileIfNeeded(it) }
    // Only the exporter's progress topic, never checked: any id does for a cold session.
    val profileID = appState.profile?.id ?: UUID.randomUUID().toString()
    val name = model.name.ifEmpty { "Penpot" }
    val groups = boards.groupBy { it.pageID }.values.toList()
    return try {
        groups.map { group ->
            val page = model.pages.firstOrNull { it.id == group.first().pageID }?.name.orEmpty()
            val jobName = if (groups.size > 1 && page.isNotEmpty()) "$name – $page" else name
            val items = group.map { PenpotExport.Item(it.pageID, it.id, it.name) }
            val (data, filename) = client.exportBoards(model.fileID, items, jobName, profileID, format, scale)
            ExportedFile(data, filename, if (filename.endsWith(".zip")) "application/zip" else format.mimeType)
        }
    } catch (failure: Exception) {
        if (failure is PenpotError.Unauthorized || failure is kotlinx.coroutines.CancellationException || format != BoardExportFormat.Pdf) throw failure
        val pdf = localPdf(boards, renderContext) ?: throw failure
        listOf(ExportedFile(pdf, "$name.pdf", format.mimeType))
    }
}

@Composable
private fun PageHeader(
    page: PenpotPageSummary,
    onPlay: () -> Unit,
    onCanvas: () -> Unit,
    onExport: () -> Unit,
    selection: Set<String>?,
    onSelectAll: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // Two lines for a long page name, 8 dp clear of the count (iOS: an HStack's spacing).
        Text(page.name, Modifier.weight(1f).padding(end = 8.dp), style = workSans(TextRole.Title3, FontWeight.Bold), maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        if (selection != null) {
            if (page.boards.isNotEmpty()) {
                val all = page.boards.all { it.id in selection }
                TextButton({ onSelectAll(!all) }) {
                    Text(stringResource(if (all) R.string.deselect_all else R.string.select_all), color = Penpot.colors.accent)
                }
            }
            return@Row
        }
        Text(pluralStringResource(R.plurals.x_boards, page.boards.size, page.boards.size),
            Modifier.padding(end = 4.dp), style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
        // As close as the iOS app's: 18 dp icons 8 dp apart, each touch target the full 48 dp tall.
        val compact = Modifier.width(26.dp)
        // The page's boards, picked for one export.
        if (page.boards.isNotEmpty()) PenpotIconButton(AppIcon.Download, stringResource(R.string.export_boards), onExport, compact, iconSize = 18.dp)
        // As in Penpot, every page with boards plays: one without interactions pages through them.
        if (page.boards.isNotEmpty()) PenpotIconButton(AppIcon.Play, stringResource(R.string.play_prototype), onPlay, compact, iconSize = 18.dp)
        // The native canvas shows boards and loose shapes alike.
        if (page.hasContent) PenpotIconButton(AppIcon.Expand, stringResource(R.string.open_canvas), onCanvas, compact, iconSize = 18.dp)
    }
}

/**
 * How many boards are picked, and the way on to printing or exporting them. On one row
 * "Print" is its icon alone: spelled out beside the count and "Export", the count broke
 * inside the word on a phone. Where even that doesn't fit (large text), the buttons go
 * under the count, both spelled out, side by side or one under the other.
 */
@Composable
private fun SelectionBar(count: Int, onPrint: () -> Unit, onExport: () -> Unit, modifier: Modifier = Modifier) {
    val enabled = count > 0
    val counted: @Composable (Modifier) -> Unit = {
        Text(pluralStringResource(R.plurals.x_boards, count, count), it, style = workSans(TextRole.Subheadline, FontWeight.Medium))
    }
    val print: @Composable (Modifier) -> Unit = {
        PenpotButton(stringResource(R.string.print), onPrint, it, ButtonRole.Secondary, ButtonSize.Compact, enabled,
            fullWidth = true, besidePrimary = true)
    }
    val export: @Composable (Modifier) -> Unit = {
        PenpotButton(stringResource(R.string.export), onExport, it, size = ButtonSize.Compact, enabled = enabled, fullWidth = true)
    }
    FirstThatFits(
        modifier,
        {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                counted(Modifier.weight(1f))
                PenpotButton(onPrint, role = ButtonRole.Secondary, size = ButtonSize.Compact, enabled = enabled) {
                    PenpotIcon(AppIcon.Printer, stringResource(R.string.print), size = 18.dp)
                }
                PenpotButton(stringResource(R.string.export), onExport, size = ButtonSize.Compact, enabled = enabled)
            }
        },
        {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                counted(Modifier)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { print(Modifier.weight(1f)); export(Modifier.weight(1f)) }
            }
        },
        {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { counted(Modifier); print(Modifier); export(Modifier) }
        },
    )
}

/** The first of [layouts] whose ideal width fits, else the last (SwiftUI's `ViewThatFits`). Each is one element. */
@Composable
private fun FirstThatFits(modifier: Modifier, vararg layouts: @Composable () -> Unit) {
    SubcomposeLayout(modifier) { constraints ->
        val placeable = layouts.indices.firstNotNullOf { index ->
            subcompose(index, layouts[index]).single()
                .takeIf { index == layouts.lastIndex || it.maxIntrinsicWidth(Constraints.Infinity) <= constraints.maxWidth }
        }.measure(constraints.copy(minHeight = 0))
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

/** A board in the grid: its picture on the page color and its name. */
@Composable
private fun BoardCard(board: Board, mediaID: String?, model: FileViewerModel, modifier: Modifier = Modifier, selected: Boolean? = null) {
    val colors = Penpot.colors
    val shape = RoundedCornerShape(8.dp)
    Column(modifier.semantics { if (selected != null) this.selected = selected }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            BoardImage(
                board, mediaID, model.renderContext(board),
                Modifier.fillMaxWidth().height(140.dp).clip(shape).background(colors.page)
                    .border(0.5.dp, colors.foreground.copy(alpha = 0.15f), shape).padding(8.dp),
            )
            if (selected != null) SelectionMark(selected, Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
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

/** The round mark on a board while the grid selects: Penpot's tick on the accent when picked, an empty ring when not. */
@Composable
private fun SelectionMark(isOn: Boolean, modifier: Modifier = Modifier) {
    val colors = Penpot.colors
    Box(
        modifier.size(26.dp).background(if (isOn) colors.accent else colors.page.copy(alpha = 0.85f), CircleShape)
            .border(1.5.dp, if (isOn) colors.accent else colors.iconGray, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (isOn) PenpotIcon(AppIcon.Tick, null, size = 16.dp, tint = colors.page)
    }
}

/** The file's library, a tap away, with how much of each it holds. */
@Composable
private fun AssetsRow(assets: FileAssets, onOpen: () -> Unit) {
    val counts = listOf(
        AppIcon.Component to assets.components.size, AppIcon.Image to assets.media.size,
        AppIcon.Swatches to assets.colors.size, AppIcon.Typography to assets.typographies.size,
        AppIcon.Tokens to (assets.tokens?.sets?.sumOf { it.tokens.size } ?: 0),
    ).filter { it.second > 0 }
    PenpotCard {
        PenpotCardRow(onClick = onOpen) {
            AssetsSummary(counts)
        }
    }
}

/**
 * "Assets" with its counts beside it where they fit, under its text otherwise, wrapping
 * between the counts, never inside one, the icon centred on both lines. A design system's
 * counts don't fit beside it on a narrow phone (Carbon: 4,592 components, 6,466 tokens),
 * and squeezed there the label broke.
 */
@Composable
private fun AssetsSummary(counts: List<Pair<AppIcon, Int>>) {
    Layout(
        content = {
            PenpotIcon(AppIcon.Library, null, size = 18.dp, tint = Penpot.colors.foreground)
            Text(stringResource(R.string.assets), maxLines = 1, overflow = TextOverflow.Ellipsis)
            for ((icon, count) in counts) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    PenpotIcon(icon, null, size = 13.dp, tint = Penpot.colors.secondaryText)
                    // Unformatted, as Penpot's assets panel shows them (`num-assets`).
                    Text(count.toString(), style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText,
                        maxLines = 1, softWrap = false)
                }
            }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val icon = measurables[0].measure(loose)
        val indent = icon.width + 12.dp.roundToPx()
        val title = measurables[1].measure(loose.copy(maxWidth = (loose.maxWidth - indent).coerceAtLeast(0)))
        val items = measurables.drop(2).map { it.measure(Constraints()) }
        val gap = 10.dp.roundToPx()
        val width = constraints.maxWidth
        val countsWidth = items.sumOf { it.width } + gap * (items.size - 1).coerceAtLeast(0)
        if (indent + title.width + 8.dp.roundToPx() + countsWidth <= width) {
            val height = maxOf(icon.height, title.height, items.maxOfOrNull { it.height } ?: 0)
            layout(width, height) {
                icon.place(0, (height - icon.height) / 2)
                title.place(indent, (height - title.height) / 2)
                var x = width - countsWidth
                for (item in items) {
                    item.place(x, (height - item.height) / 2)
                    x += item.width + gap
                }
            }
        } else {
            // Under the title, in lines that break between counts.
            val lines = mutableListOf(mutableListOf<Placeable>())
            var lineWidth = 0
            for (item in items) {
                val line = lines.last()
                if (line.isNotEmpty() && indent + lineWidth + gap + item.width > width) {
                    lines += mutableListOf(item)
                    lineWidth = item.width
                } else {
                    lineWidth += (if (line.isEmpty()) 0 else gap) + item.width
                    line += item
                }
            }
            val lineGap = 2.dp.roundToPx()
            val lineHeights = lines.map { line -> line.maxOf { it.height } }
            val top = title.height + 4.dp.roundToPx()
            val height = maxOf(icon.height, top + lineHeights.sum() + lineGap * (lines.size - 1))
            layout(width, height) {
                icon.place(0, (height - icon.height) / 2)
                title.place(indent, 0)
                var y = top
                lines.forEachIndexed { index, line ->
                    var x = indent
                    for (item in line) {
                        item.place(x, y + (lineHeights[index] - item.height) / 2)
                        x += item.width + gap
                    }
                    y += lineHeights[index] + lineGap
                }
            }
        }
    }
}

/** The others who have the file open now, as the avatars in Penpot's workspace header. */
@Composable
private fun PeersRow(live: LiveFile) {
    val people = live.peers.distinctBy { it.profileID }
    val names = people.mapNotNull { live.profiles[it.profileID]?.displayName }
    val server = ViewerApp.instance.appState.client?.baseURL?.toString()?.trimEnd('/')
    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
            for (peer in people.take(5)) {
                val profile = live.profiles[peer.profileID]
                PenpotAvatar(profile?.photoId, server, Modifier.border(2.dp, Penpot.colors.page, CircleShape), size = 26.dp, initials = profile?.displayName)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(stringResource(R.string.also_in_this_file), style = workSans(TextRole.Caption, FontWeight.SemiBold), color = Penpot.colors.iconGray)
            if (names.isNotEmpty()) Text(names.joinToString(", "), style = workSans(TextRole.Footnote), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** No connection: which copy the grid shows. */
@Composable
private fun OfflineNotice(model: FileViewerModel) {
    val app = ViewerApp.instance
    val server = model.client?.baseURL?.toString()?.trimEnd('/')
    val state = server?.let { app.offlineFiles.state(model.fileID, it, app.appState.accountID) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        PenpotIcon(AppIcon.NoConnection, null, tint = Penpot.colors.iconGray)
        Text(
            if (state is io.github.girafic.viewerforpenpot.ui.offline.OfflineFiles.State.Saved) {
                stringResource(R.string.no_connection_this_is_the_copy_saved_x, io.github.girafic.viewerforpenpot.ui.relativeDate(state.manifest.savedAt))
            } else {
                stringResource(R.string.no_connection_this_is_the_file_as_it_was_last_loaded)
            },
            style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText,
        )
    }
}

/**
 * Penpot's "no permission" page for a file (`request-access*` in `ui/static.cljs`): a link led
 * to a file of a team one isn't in. "Request access" mails the team's owner, who can invite one
 * in; asked once already (a day), it says so, as Penpot does.
 */
@Composable
private fun RequestAccessView(model: FileViewerModel, modifier: Modifier) {
    val ifApproves = stringResource(R.string.if_the_owner_allows_it_you_re_going_to_be_invited_to_the)
    when (model.accessRequest) {
        FileViewerModel.AccessRequest.Sent ->
            EmptyStateView(stringResource(R.string.your_request_has_been_sent_correctly), AppIcon.Tick, modifier, description = ifApproves)
        FileViewerModel.AccessRequest.AlreadyRequested ->
            EmptyStateView(stringResource(R.string.you_have_already_requested_access_to_this_file), AppIcon.Tick, modifier, description = ifApproves)
        else -> {
            val failure = model.accessRequestError?.let { errorMessage(it) }
            EmptyStateView(
                stringResource(R.string.you_don_t_have_access_to_this_file), AppIcon.Lock, modifier,
                description = listOfNotNull(stringResource(R.string.to_access_this_file_you_can_ask_the_team_owner), ifApproves, failure)
                    .joinToString("\n\n"),
                actions = {
                    PenpotButton(stringResource(R.string.request_access), { model.requestAccess() }, size = ButtonSize.Compact,
                        enabled = model.accessRequest != FileViewerModel.AccessRequest.Sending)
                },
            )
        }
    }
}
