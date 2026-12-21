package io.github.girafic.viewerforpenpot.ui.viewer

import io.github.girafic.viewerforpenpot.ui.dashboard.FavoriteMenuItem
import androidx.compose.animation.core.tween
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import io.github.girafic.viewerforpenpot.model.PenpotShortcut
import io.github.girafic.viewerforpenpot.ui.components.KeyboardShortcuts
import io.github.girafic.viewerforpenpot.ui.components.mouseWheel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import io.github.girafic.viewerforpenpot.ui.comments.PendingPin
import io.github.girafic.viewerforpenpot.ui.comments.PendingCommentDialog
import io.github.girafic.viewerforpenpot.model.PendingComments
import io.github.girafic.viewerforpenpot.model.PendingComment
import io.github.girafic.viewerforpenpot.inspect.LayoutGuides
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.PinMath
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.render.RenderKey
import io.github.girafic.viewerforpenpot.ui.comments.CommentThreadListSheet
import io.github.girafic.viewerforpenpot.ui.comments.CommentThreadSheet
import io.github.girafic.viewerforpenpot.ui.comments.NewCommentSheet
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.IconMenuButton
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import io.github.girafic.viewerforpenpot.ui.comments.MovableCommentPin
import io.github.girafic.viewerforpenpot.ui.comments.rememberFileComments
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.errorMessage
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.key
import io.github.girafic.viewerforpenpot.inspect.InspectBoard
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.ui.viewer.inspect.InspectOverlay
import io.github.girafic.viewerforpenpot.ui.viewer.inspect.InspectExportTarget
import io.github.girafic.viewerforpenpot.ui.viewer.inspect.InspectPanel
import io.github.girafic.viewerforpenpot.ui.components.PencilLoader
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.max
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.min
import io.github.girafic.viewerforpenpot.ui.comments.CommentListSidebar
import io.github.girafic.viewerforpenpot.ui.viewer.inspect.InspectLayerList

/**
 * A board on its own, as large as it goes, its page's other boards a swipe away, with the
 * comment pins over it (the iOS app's `BoardDetailView`). "New Comment" places a comment
 * with a tap; the file's threads are a menu away.
 *
 * On a wide screen (a tablet, a foldable, landscape) the board has sidebars as in Penpot's
 * view mode: on the left the page's boards, or the layers while inspecting
 * (`inspect/left_sidebar.cljs`) where there is room for both sidebars; on the right the
 * inspect panel, or the comments list (Penpot's "Show comments list").
 */
@Composable
fun BoardDetailScreen(
    model: FileViewerModel,
    boardID: String,
    pageID: String,
    onPlay: (Board) -> Unit,
    onBack: () -> Unit,
    /** A component's main copy, usually a frame inside a board: shown alone. */
    component: Board? = null,
    /** A shape the file's search found in the board: Inspect opens on it. */
    inspectShapeID: String? = null,
    /** Penpot's workspace, view-only, at a page. */
    onLiveCanvas: (String) -> Unit = {},
) {
    val appState = ViewerApp.instance.appState
    val page = model.pages.firstOrNull { it.id == pageID }
    val boards = if (component != null) listOf(component)
    else page?.boards.orEmpty().ifEmpty { model.pages.flatMap { it.boards }.filter { it.id == boardID } }
    val pageBoardIDs = page?.boards.orEmpty().map { it.id }.toSet()
    val pager = rememberPagerState(boards.indexOfFirst { it.id == boardID }.coerceAtLeast(0)) { boards.size }
    val scope = rememberCoroutineScope()
    val current = boards.getOrNull(pager.currentPage)
    var zoomed by remember { mutableStateOf(false) }
    var addMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<CommentThread?>(null) }
    var placing by remember { mutableStateOf<Pair<Board, Point>?>(null) }
    var listing by remember { mutableStateOf(false) }
    // Penpot's view-mode Inspect: a tap picks the shape under the finger.
    var inspecting by rememberSaveable { mutableStateOf(inspectShapeID != null) }
    var inspectSelection by remember { mutableStateOf(inspectShapeID ?: "") }
    var inspectBoard by remember { mutableStateOf<InspectBoard?>(null) }
    // The shape the selection is measured against, Penpot's hovered one: picked by a touch
    // and hold, kept after the finger lifts until the selection changes.
    var measureTarget by remember { mutableStateOf<String?>(null) }
    var showMeasureHint by remember { mutableStateOf(false) }
    // A mouse's pointer is over the board: it measures by hovering, and needs no hint.
    var hasPointer by remember { mutableStateOf(false) }
    // The keyboard's zoom, for the board on screen: a factor, 0 for the fitted board.
    val zoomRequests = remember { MutableSharedFlow<Float>(extraBufferCapacity = 8) }
    // A comment written without a connection, its pin tapped.
    var pendingSelection by remember { mutableStateOf<PendingComment?>(null) }
    // The layer sidebar's collapsed shapes.
    var collapsedLayers by remember(current?.id) { mutableStateOf(emptySet<String>()) }
    val settings = ViewerApp.instance.settings
    // The menu's comments entry: a sidebar where there is room for one.
    val wideWindow = LocalConfiguration.current.screenWidthDp.dp >= WIDE_LAYOUT
    val comments = rememberFileComments(model.fileID, model.teamID, paused = selected != null || placing != null)
    val context = LocalContext.current
    val filters = ViewerApp.instance.settings.commentFilters
    val renderContext = current?.let(model::renderContext)
    // The page data the board is drawn from, read for its shapes.
    val showsGuides = settings.showsGuides
    LaunchedEffect(current?.id, renderContext, inspecting || showsGuides) {
        inspectBoard = null
        if (!(inspecting || showsGuides) || current == null || renderContext == null) return@LaunchedEffect
        inspectBoard = ViewerApp.instance.boardRenderer.page(current.pageID, renderContext)?.let { InspectBoard.of(it, current.id) }
    }
    // The grids and guides of the board on screen, worked out once per load.
    val guides = remember(inspectBoard) {
        inspectBoard?.let { board ->
            BoardGuides(board.boardID, LayoutGuides.grids(board.boardID, board.objects),
                LayoutGuides.guideLines(board.page.guides, board.boardID, board.objects))
        }
    }
    // Another board starts with itself selected (the board opened, with what the search found).
    var openedBoard by remember { mutableStateOf(boardID) }
    LaunchedEffect(current?.id) {
        val board = current ?: return@LaunchedEffect
        if (board.id != openedBoard || inspectShapeID == null) inspectSelection = board.id
        openedBoard = ""
    }
    // Another selection measures against the board again; picking a layer says how to measure
    // the first three times, until someone did.
    LaunchedEffect(inspectSelection, inspecting) {
        measureTarget = null
        showMeasureHint = false
        if (!inspecting || addMode || inspectSelection.isEmpty() || inspectSelection == current?.id) return@LaunchedEffect
        if (settings.measureHints >= MEASURE_HINT_LIMIT || hasPointer) return@LaunchedEffect
        settings.measureHints += 1
        showMeasureHint = true
        delay(4000)
        showMeasureHint = false
    }

    val toggleInspecting = {
        inspecting = !inspecting
        if (inspecting) {
            addMode = false
            current?.let { inspectSelection = it.id }
        }
    }
    // Penpot's "Show comments list", or the list as a sheet where a sidebar has no room.
    val toggleComments = {
        if (wideWindow) {
            settings.showsCommentsList = !settings.showsCommentsList
            if (settings.showsCommentsList) inspecting = false
        } else {
            listing = true
        }
    }
    fun step(by: Int) {
        val target = pager.currentPage + by
        if (target !in boards.indices) return
        addMode = false
        scope.launch { pager.scrollToPage(target) }
    }
    /** The board on its way to the print dialog ([BoardPrinting]). */
    var printJob by remember { mutableStateOf<BoardPrintJob?>(null) }
    fun printCurrent() {
        val board = current ?: return
        val context = model.renderContext(board) ?: return
        printJob = BoardPrintJob(board.name, listOf(board to context))
    }
    // Penpot's view mode shortcuts. Esc leaves what is on.
    KeyboardShortcuts(buildMap {
        put(PenpotShortcut.ZoomIn) { zoomRequests.tryEmit(PenpotShortcut.ZOOM_STEP) }
        put(PenpotShortcut.ZoomOut) { zoomRequests.tryEmit(1 / PenpotShortcut.ZOOM_STEP) }
        put(PenpotShortcut.ResetZoom) { zoomRequests.tryEmit(0f) }
        put(PenpotShortcut.PreviousBoard) { step(-1) }
        put(PenpotShortcut.NextBoard) { step(1) }
        if (current != null) put(PenpotShortcut.Play) { onPlay(current) }
        put(PenpotShortcut.Inspect, toggleInspecting)
        put(PenpotShortcut.Comments, toggleComments)
        put(PenpotShortcut.Guides) { settings.showsGuides = !settings.showsGuides }
        put(PenpotShortcut.Print) { printCurrent() }
        if (addMode) put(PenpotShortcut.Cancel) { addMode = false }
        else if (inspecting) put(PenpotShortcut.Cancel) { inspecting = false }
    })

    PenpotScaffold(
        title = current?.name.orEmpty(),
        onBack = onBack,
        actions = {
            if (!addMode && current != null) PenpotIconButton(AppIcon.Play, stringResource(R.string.play_prototype), { onPlay(current) })
            PenpotIconButton(
                if (addMode) AppIcon.Close else AppIcon.AddComment,
                stringResource(if (addMode) R.string.cancel else R.string.new_comment),
                {
                    addMode = !addMode
                    if (addMode) inspecting = false
                },
                tint = if (addMode) Penpot.colors.accent else Penpot.colors.iconGray,
            )
            IconMenuButton(AppIcon.More, stringResource(R.string.comments)) { dismiss ->
                MenuItem(stringResource(R.string.inspect), AppIcon.Code, {
                    dismiss()
                    toggleInspecting()
                }, checked = inspecting)
                MenuItem(stringResource(if (showsGuides) R.string.hide_guides else R.string.show_guides), AppIcon.LayoutGuides,
                    { dismiss(); settings.showsGuides = !showsGuides })
                if (wideWindow) {
                    // Penpot's view mode: a sidebar beside the board.
                    MenuItem(stringResource(R.string.show_comments_list), AppIcon.Comments, {
                        dismiss()
                        toggleComments()
                    }, checked = settings.showsCommentsList)
                } else {
                    MenuItem(stringResource(R.string.comments_in_this_file), AppIcon.Comments, { dismiss(); listing = true })
                }
                MenuItem(stringResource(R.string.open_live_canvas), AppIcon.Expand, { dismiss(); onLiveCanvas(current?.pageID ?: pageID) })
                MenuItem(stringResource(R.string.print_2), AppIcon.Printer, { dismiss(); printCurrent() })
                if (current != null && !model.isShareLink && component == null) {
                    FavoriteMenuItem(model.fileItem, dismiss, current)
                }
            }
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val panelHeight = max(240.dp, maxHeight * 0.45f)
            val wide = maxWidth >= WIDE_LAYOUT
            val commentSidebar = wide && settings.showsCommentsList && !inspecting
            // Inspecting with room for both of Penpot's sidebars: the layers on the left, the
            // panel's other tabs on the right.
            val layerSidebar = wide && inspecting && maxWidth - SIDEBAR_WIDTH * 2 >= MIN_BOARD_WIDTH
            // With the layers as its fourth tab, the panel needs a little more than Penpot's
            // sidebar: the tabs and the color space menu share a row here.
            val rightWidth = when {
                inspecting && !layerSidebar -> min(INSPECT_PANEL_WIDTH, maxWidth * 0.45f)
                else -> min(SIDEBAR_WIDTH, maxWidth * 0.45f)
            }
            val boardColumn = wide && boards.size > 1 && !layerSidebar &&
                maxWidth - BOARD_COLUMN_WIDTH - (if (inspecting || commentSidebar) rightWidth else 0.dp) >= MIN_BOARD_WIDTH
            val divider = Penpot.colors.foreground.copy(alpha = 0.12f)
            val boardArea = @Composable { modifier: Modifier ->
                Box(modifier.background(Penpot.colors.surface)) {
                    HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed && !addMode && !inspecting, key = { boards[it].id }) { index ->
                        val board = boards[index]
                        val pins = filters.apply(comments.threads.filter { PinMath.isOn(it, board, pageBoardIDs) }, appState.profile?.id)
                        BoardPage(
                            board, model, pins,
                            addMode = addMode,
                            onPin = { selected = it },
                            onMove = { thread, position -> comments.move(thread, position, board.id) },
                            onPlace = { position ->
                                placing = board to position
                                addMode = false
                            },
                            onZoomChange = { if (index == pager.currentPage) zoomed = it },
                            inspect = inspectBoard?.takeIf { inspecting && it.boardID == board.id },
                            guides = guides?.takeIf { showsGuides && it.boardID == board.id },
                            pending = if (inspecting) emptyList() else PendingComments.threads(
                                ViewerApp.instance.commentOutbox.items, appState.accountID, model.fileID, board.pageID,
                            ).filter { item ->
                                val thread = item.thread ?: return@filter false
                                val rect = board.selrect
                                thread.frameID == board.id || (thread.position.x in rect.x..rect.x + rect.width
                                    && thread.position.y in rect.y..rect.y + rect.height)
                            },
                            onPending = { pendingSelection = it },
                            selection = inspectSelection,
                            onInspect = { picked ->
                                if (picked == inspectSelection) measureTarget = null
                                inspectSelection = picked
                            },
                            target = measureTarget,
                            onHover = { isOver, picked ->
                                hasPointer = isOver
                                if (isOver) showMeasureHint = false
                                measureTarget = picked
                            },
                            zoomRequests = zoomRequests.takeIf { index == pager.currentPage },
                            onMeasure = { picked ->
                                measureTarget = picked
                                if (picked != null) {
                                    settings.measureHints = MEASURE_HINT_LIMIT
                                    showMeasureHint = false
                                }
                            },
                        )
                    }
                    if (addMode) {
                        Text(
                            stringResource(R.string.tap_the_board_to_place_a_comment),
                            Modifier.align(Alignment.BottomCenter).padding(16.dp)
                                .background(Penpot.colors.page, RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                            style = workSans(TextRole.Footnote),
                        )
                    } else if (showMeasureHint && inspecting) {
                        // Over the board: it never moves under a finger that is measuring.
                        Text(
                            stringResource(R.string.touch_and_hold_another_layer_to_measure_the_distance_to_it),
                            Modifier.align(Alignment.BottomCenter).padding(16.dp)
                                .background(Penpot.colors.page, RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                            style = workSans(TextRole.Footnote),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            val inspectPanel = @Composable { modifier: Modifier ->
                val inspect = inspectBoard
                if (inspect != null && inspect.boardID == current?.id) {
                    InspectPanel(inspect, inspectSelection.ifEmpty { inspect.boardID }, { inspectSelection = it }, { inspecting = false },
                        modifier, exportTarget = current?.let { InspectExportTarget(model.fileID, it.pageID, model.teamID) },
                        showsLayersTab = !layerSidebar)
                } else {
                    Box(modifier.background(Penpot.colors.page), contentAlignment = Alignment.Center) {
                        PencilLoader(Modifier.width(44.dp))
                    }
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    if (layerSidebar) {
                        Box(Modifier.width(SIDEBAR_WIDTH).fillMaxHeight().background(Penpot.colors.page)) {
                            val inspect = inspectBoard
                            // The panel beside it shows the selection: a second tap has nothing to open.
                            if (inspect != null && inspect.boardID == current?.id) {
                                InspectLayerList(inspect, inspectSelection.ifEmpty { inspect.boardID }, { inspectSelection = it },
                                    collapsedLayers, { collapsedLayers = it }, onShowInfo = {})
                            }
                        }
                        VerticalDivider(color = divider)
                    } else if (boardColumn) {
                        BoardColumn(boards, current?.id, model, Modifier.width(BOARD_COLUMN_WIDTH).fillMaxHeight()) { index ->
                            addMode = false
                            scope.launch { pager.scrollToPage(index) }
                        }
                        VerticalDivider(color = divider)
                    }
                    boardArea(Modifier.weight(1f).fillMaxHeight())
                    if (inspecting) {
                        VerticalDivider(color = divider)
                        inspectPanel(Modifier.width(rightWidth).fillMaxHeight())
                    } else if (commentSidebar && current != null) {
                        VerticalDivider(color = divider)
                        CommentListSidebar(
                            comments.threads, comments.profiles, belongsToBoard = { PinMath.isOn(it, current, pageBoardIDs) },
                            onPick = { thread ->
                                val target = boards.indexOfFirst { PinMath.isOn(thread, it, pageBoardIDs) }
                                if (target >= 0) scope.launch { pager.scrollToPage(target) }
                                selected = thread
                            },
                            onClose = { settings.showsCommentsList = false },
                            modifier = Modifier.width(rightWidth).fillMaxHeight(),
                            fileID = model.fileID,
                        )
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    boardArea(Modifier.weight(1f).fillMaxWidth())
                    if (inspecting) {
                        HorizontalDivider(color = divider)
                        // The board keeps the larger part, the panel scrolls.
                        inspectPanel(Modifier.fillMaxWidth().height(panelHeight))
                    }
                }
            }
        }
    }

    ErrorDialog(comments.moveError?.let { context.errorMessage(it) }) { comments.moveError = null }
    BoardPrinting(printJob) { printJob = null }
    selected?.let { thread ->
        CommentThreadSheet(model.fileID, thread, onDismiss = { selected = null }, profiles = comments.profiles,
            teamID = model.teamID, onChange = comments::reload)
    }
    placing?.let { (board, position) ->
        NewCommentSheet(model.fileID, board.pageID, board.id, position, model.teamID, onDismiss = { placing = null },
            onQueued = {}, onCreated = comments::reload)
    }
    pendingSelection?.let { item ->
        PendingCommentDialog(item) { pendingSelection = null }
    }
    if (listing && current != null) {
        CommentThreadListSheet(
            comments.threads, comments.profiles, belongsToBoard = { PinMath.isOn(it, current, pageBoardIDs) },
            onPick = { thread ->
                listing = false
                val target = boards.indexOfFirst { PinMath.isOn(thread, it, pageBoardIDs) }
                if (target >= 0) scope.launch { pager.scrollToPage(target) }
                selected = thread
            },
            onDismiss = { listing = false },
            fileID = model.fileID,
        )
    }
}

private val SIDEBAR_WIDTH = WideLayout.sidebarWidth
/** The inspect panel with its layers tab. */
private val INSPECT_PANEL_WIDTH = 360.dp
private val BOARD_COLUMN_WIDTH = 200.dp
/** Wide enough for a sidebar: a tablet, a foldable, landscape. */
private val WIDE_LAYOUT = WideLayout.minimumWidth
/** What the board keeps at least beside the sidebars. */
private val MIN_BOARD_WIDTH = 360.dp

/** The page's boards, a tap away (wide screens only). */
@Composable
private fun BoardColumn(boards: List<Board>, currentID: String?, model: FileViewerModel, modifier: Modifier, onPick: (Int) -> Unit) {
    val colors = Penpot.colors
    val shape = RoundedCornerShape(8.dp)
    val list = rememberLazyListState(boards.indexOfFirst { it.id == currentID }.coerceAtLeast(0))
    LaunchedEffect(currentID) {
        val index = boards.indexOfFirst { it.id == currentID }
        if (index >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.animateScrollToItem(index)
    }
    LazyColumn(modifier.background(colors.page), list, contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(boards, key = { _, board -> board.id }) { index, board ->
            val isCurrent = board.id == currentID
            Column(Modifier.fillMaxWidth().draggableBoard(board) { model.renderContext(board) }
                .clickable { onPick(index) }.semantics { selected = isCurrent },
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BoardImage(
                    board, model.thumbnail(board), model.renderContext(board),
                    Modifier.fillMaxWidth().height(96.dp).clip(shape).background(colors.surface)
                        .border(if (isCurrent) 2.dp else 1.dp, if (isCurrent) colors.accent else colors.foreground.copy(alpha = 0.15f), shape)
                        .padding(8.dp),
                )
                Text(board.name, style = workSans(TextRole.Caption, if (isCurrent) FontWeight.SemiBold else FontWeight.Normal),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun BoardPage(
    board: Board,
    model: FileViewerModel,
    pins: List<CommentThread>,
    addMode: Boolean,
    onPin: (CommentThread) -> Unit,
    onMove: (CommentThread, Point) -> Unit,
    onPlace: (Point) -> Unit,
    onZoomChange: (Boolean) -> Unit,
    inspect: InspectBoard?,
    selection: String,
    onInspect: (String) -> Unit,
    target: String?,
    onMeasure: (String?) -> Unit,
    onHover: (Boolean, String?) -> Unit,
    zoomRequests: SharedFlow<Float>?,
    guides: BoardGuides?,
    pending: List<PendingComment>,
    onPending: (PendingComment) -> Unit,
) {
    val context = model.renderContext(board)
    val detail = rememberBoardRender(board, context, RenderKey.Kind.Detail)
    ZoomableBoard(board, pins, addMode, onPin, onMove, onPlace, onZoomChange, inspect, selection, onInspect, target, onMeasure,
        onHover, zoomRequests, guides, pending, onPending, Modifier.padding(16.dp)) {
        if (detail != null) {
            Image(detail.asImageBitmap(), board.name, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        } else {
            // The preview (or Penpot's thumbnail) while the detail renders.
            BoardImage(board, model.thumbnail(board), context, Modifier.fillMaxSize())
        }
    }
}

/**
 * The board fitted into the space, pinching and panning (double tap: fit or 3×), with its
 * pins in screen space over it so they keep their size. In [addMode] a tap on the board
 * places a comment there (canvas coordinates); touch and hold moves a pin on the board.
 * Inspecting ([inspect]), a tap picks the innermost shape under it and the selection's box
 * and distances show instead of the pins (Penpot's inspect shows no comments). A touch and
 * hold measures from the selection to the shape under the finger, Penpot's hover, and
 * sliding on measures to the shapes it passes ([onMeasure]); the last one stays ([target]).
 */
@Composable
private fun ZoomableBoard(
    board: Board,
    pins: List<CommentThread>,
    addMode: Boolean,
    onPin: (CommentThread) -> Unit,
    onMove: (CommentThread, Point) -> Unit,
    onPlace: (Point) -> Unit,
    onZoomChange: (Boolean) -> Unit,
    inspect: InspectBoard?,
    selection: String,
    onInspect: (String) -> Unit,
    target: String?,
    onMeasure: (String?) -> Unit,
    onHover: (Boolean, String?) -> Unit,
    zoomRequests: SharedFlow<Float>?,
    guides: BoardGuides?,
    pending: List<PendingComment>,
    onPending: (PendingComment) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val rect = board.selrect
        val fit = if (rect.width > 0 && rect.height > 0) minOf(width / rect.width.toFloat(), height / rect.height.toFloat()) else 1f
        val fittedWidth = rect.width.toFloat() * fit
        val fittedHeight = rect.height.toFloat() * fit
        val origin = Offset((width - fittedWidth) / 2, (height - fittedHeight) / 2)
        val center = Offset(width / 2, height / 2)
        // Until the board's edge meets the screen's; a side that fits stays centred.
        fun clamp(value: Offset, scale: Float): Offset {
            val x = maxOf(0f, (fittedWidth * scale - width) / 2)
            val y = maxOf(0f, (fittedHeight * scale - height) / 2)
            return Offset(value.x.coerceIn(-x, x), value.y.coerceIn(-y, y))
        }
        // A sidebar came or went, the device was turned.
        LaunchedEffect(width, height) { offset = clamp(offset, scale) }
        LaunchedEffect(zoomRequests, width, height, rect) {
            zoomRequests?.collect { factor ->
                val start = scale
                val startOffset = offset
                val target = (start * factor).coerceIn(1f, MAX_ZOOM)
                val targetOffset = clamp(offset * (target / start), target)
                animate(0f, 1f, animationSpec = tween(150)) { progress, _ ->
                    scale = start + (target - start) * progress
                    offset = startOffset + (targetOffset - startOffset) * progress
                }
                onZoomChange(scale > 1.01f)
            }
        }
        // A point on screen as a point of the board (0…1), and back.
        fun toBoard(point: Offset): Offset {
            val unscaled = (point - offset - center) / scale + center
            return Offset((unscaled.x - origin.x) / fittedWidth, (unscaled.y - origin.y) / fittedHeight)
        }
        fun toScreen(normalized: Offset): Offset {
            val point = Offset(origin.x + normalized.x * fittedWidth, origin.y + normalized.y * fittedHeight)
            return center + (point - center) * scale + offset
        }

        // The shape to measure against at a point on screen; none on the selection or the board.
        fun pick(at: Offset): String? {
            val point = toBoard(at)
            val picked = inspect?.shapeAt(Pt(rect.x + point.x * rect.width, rect.y + point.y * rect.height))
            return picked?.takeUnless { it == selection.ifEmpty { board.id } || it == board.id }
        }

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(addMode, inspect, width, height) {
                    detectTapGestures(
                        onTap = { tap ->
                            val point = toBoard(tap)
                            if (inspect != null) {
                                val canvas = Pt(rect.x + point.x * rect.width, rect.y + point.y * rect.height)
                                onInspect(inspect.shapeAt(canvas) ?: board.id)
                                return@detectTapGestures
                            }
                            if (!addMode) return@detectTapGestures
                            if (point.x in 0f..1f && point.y in 0f..1f) {
                                onPlace(PinMath.canvasPosition(Point(point.x.toDouble(), point.y.toDouble()), board.selrect))
                            }
                        },
                        onDoubleTap = { tap ->
                            val target = if (scale > 1.01f) 1f else 3f
                            val start = scale
                            val startOffset = offset
                            val targetOffset = if (target == 1f) Offset.Zero else clamp((center - tap) * (target - 1), target)
                            scope.launch {
                                animate(0f, 1f) { progress, _ ->
                                    scale = start + (target - start) * progress
                                    offset = startOffset + (targetOffset - startOffset) * progress
                                }
                                onZoomChange(scale > 1.01f)
                            }
                        },
                    )
                }
                .pointerInput(width, height, rect) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        // One finger pans a zoomed board only past the touch slop: a finger held
                        // still always trembles a little, and that moved the board and ended
                        // Inspect's touch and hold.
                        var travel = Offset.Zero
                        var panning = false
                        do {
                            val event = awaitPointerEvent()
                            // A finger that is measuring (Inspect's touch and hold) isn't panning.
                            if (event.changes.any { it.isConsumed }) continue
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (event.changes.size > 1) panning = true
                            if (!panning && scale > 1.01f) {
                                travel += pan
                                if (travel.getDistance() < viewConfiguration.touchSlop) continue
                                panning = true
                            }
                            if (event.changes.size > 1 || scale > 1.01f) {
                                val newScale = (scale * zoom).coerceIn(1f, MAX_ZOOM)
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
                // Inspect's touch and hold, last in the chain: it sees the finger before the
                // pan and the tap above, which leave it alone once it measures.
                .pointerInput(inspect, selection, width, height) {
                    if (inspect == null) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                        // Two fingers resting before they pinch are no touch and hold.
                        if (currentEvent.changes.count { it.pressed } > 1) return@awaitEachGesture
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        var last = pick(held.position)
                        onMeasure(last)
                        drag(held.id) { change ->
                            change.consume()
                            val picked = pick(change.position)
                            if (picked != last) {
                                last = picked
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onMeasure(picked)
                            }
                        }
                        // The tap above must not take the lift for a tap.
                        currentEvent.changes.forEach { if (it.changedToUp()) it.consume() }
                    }
                }
                // A pointer does what it does in Penpot: it measures from the selection to the
                // shape it is over, and to the board again once it is gone.
                .pointerInput(inspect, selection, width, height) {
                    if (inspect == null) return@pointerInput
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull()?.takeIf { it.type == PointerType.Mouse || it.type == PointerType.Stylus } ?: continue
                            when (event.type) {
                                PointerEventType.Enter, PointerEventType.Move -> if (!change.pressed) onHover(true, pick(change.position))
                                PointerEventType.Exit -> onHover(false, null)
                            }
                        }
                    }
                }
                .mouseWheel(width, height, rect, onPan = { distance ->
                    if (scale > 1.01f) offset = clamp(offset + distance, scale)
                    scale > 1.01f
                }, onZoom = { factor, at ->
                    val newScale = (scale * factor).coerceIn(1f, MAX_ZOOM)
                    // What is under the pointer stays there.
                    offset = clamp((at - center) + (offset - (at - center)) * (newScale / scale), newScale)
                    scale = newScale
                    onZoomChange(scale > 1.01f)
                }),
        ) {
            Box(
                Modifier
                    .offset { IntOffset(origin.x.roundToInt(), origin.y.roundToInt()) }
                    .size(with(density) { fittedWidth.toDp() }, with(density) { fittedHeight.toDp() })
                    .graphicsLayer {
                        // Scaled around the whole space's center, as the pins are.
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(
                            (center.x - origin.x) / fittedWidth.coerceAtLeast(1f),
                            (center.y - origin.y) / fittedHeight.coerceAtLeast(1f),
                        )
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            ) { content() }
            if (guides != null) {
                LayoutGuidesOverlay(guides) { point ->
                    toScreen(Offset(((point.x - rect.x) / rect.width).toFloat(), ((point.y - rect.y) / rect.height).toFloat()))
                }
            }
            if (inspect != null) {
                InspectOverlay(inspect, selection.ifEmpty { board.id }, toScreen = { point ->
                    toScreen(Offset(((point.x - rect.x) / rect.width).toFloat(), ((point.y - rect.y) / rect.height).toFloat()))
                }, targetID = target)
            }
            for (item in pending) {
                val position = item.thread?.position ?: continue
                key(item.id) {
                    PendingPin(item, center = {
                        val normalized = PinMath.normalized(position, board.selrect)
                        toScreen(Offset(normalized.x.toFloat(), normalized.y.toFloat()))
                    }, onTap = { onPending(item) })
                }
            }
            for (thread in if (inspect == null) pins else emptyList()) {
                val position = thread.position ?: continue
                key(thread.id) {
                    MovableCommentPin(
                        thread,
                        center = {
                            val normalized = PinMath.normalized(position, board.selrect)
                            toScreen(Offset(normalized.x.toFloat(), normalized.y.toFloat()))
                        },
                        onTap = { onPin(thread) },
                        onDrop = { dropped ->
                            val point = toBoard(dropped)
                            if (point.x in 0f..1f && point.y in 0f..1f) {
                                onMove(thread, PinMath.canvasPosition(Point(point.x.toDouble(), point.y.toDouble()), board.selrect))
                            }
                        },
                    )
                }
            }
        }
    }
}

/** How far a board zooms in, from fitted. */
private const val MAX_ZOOM = 8f

/** The measuring hint shows the first three times a layer is picked, until someone measured. */
private const val MEASURE_HINT_LIMIT = 3

/** A board's layout grids and guides ([LayoutGuides]), for "Show guides". */
private class BoardGuides(val boardID: String, val drawings: List<LayoutGuides.Drawing>, val lines: List<LayoutGuides.GuideLine>)

/** The grids and guides over the board, in screen space like the Inspect overlay, 1 dp wide at any zoom. */
@Composable
private fun LayoutGuidesOverlay(guides: BoardGuides, toScreen: (io.github.girafic.viewerforpenpot.svg.Pt) -> Offset) {
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        fun color(hex: String, opacity: Double) =
            (runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull() ?: Color.Magenta).copy(alpha = opacity.toFloat())
        for (drawing in guides.drawings) {
            val color = color(drawing.color, drawing.opacity)
            val topLeft = toScreen(io.github.girafic.viewerforpenpot.svg.Pt(drawing.clip.minX, drawing.clip.minY))
            val bottomRight = toScreen(io.github.girafic.viewerforpenpot.svg.Pt(drawing.clip.maxX, drawing.clip.maxY))
            clipRect(topLeft.x, topLeft.y, bottomRight.x, bottomRight.y) {
                for (mark in drawing.marks) {
                    when (mark) {
                        is LayoutGuides.Mark.Area -> {
                            val a = toScreen(io.github.girafic.viewerforpenpot.svg.Pt(mark.rect.minX, mark.rect.minY))
                            val b = toScreen(io.github.girafic.viewerforpenpot.svg.Pt(mark.rect.maxX, mark.rect.maxY))
                            drawRect(color, a, androidx.compose.ui.geometry.Size(b.x - a.x, b.y - a.y))
                        }
                        is LayoutGuides.Mark.Line -> drawLine(color, toScreen(mark.from), toScreen(mark.to), strokeWidth = 1.dp.toPx())
                    }
                }
            }
        }
        for (line in guides.lines) {
            drawLine(color(line.guide.color ?: LayoutGuides.GUIDE_COLOR, LayoutGuides.GUIDE_OPACITY),
                toScreen(line.from), toScreen(line.to), strokeWidth = 1.dp.toPx())
        }
    }
}
