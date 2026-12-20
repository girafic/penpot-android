package io.github.girafic.viewerforpenpot.ui.viewer.canvas

import io.github.girafic.viewerforpenpot.ui.theme.PenpotColors
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.VerticalDivider
import io.github.girafic.viewerforpenpot.ui.comments.CommentListSidebar
import io.github.girafic.viewerforpenpot.ui.viewer.WideLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.model.Selrect
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import io.github.girafic.viewerforpenpot.svg.Rect
import io.github.girafic.viewerforpenpot.ui.comments.CommentThreadListSheet
import io.github.girafic.viewerforpenpot.ui.comments.CommentThreadSheet
import io.github.girafic.viewerforpenpot.ui.comments.NewCommentSheet
import io.github.girafic.viewerforpenpot.ui.comments.rememberFileComments
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.IconMenuButton
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PencilLoader
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.model.PenpotShortcut
import io.github.girafic.viewerforpenpot.ui.components.KeyboardShortcuts
import io.github.girafic.viewerforpenpot.ui.theme.PenpotTheme
import io.github.girafic.viewerforpenpot.ui.theme.parseHexColor
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import io.github.girafic.viewerforpenpot.ui.viewer.FileViewerModel
import io.github.girafic.viewerforpenpot.ui.viewer.PageSwitcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A page at its canvas positions, natively (the iOS app's `PageCanvasView`): its boards and
 * the shapes straight on the canvas, on the page's canvas color, whatever the app's
 * appearance; the bar and the status bar follow how light that color is. The page's comment
 * threads show as pins; "New Comment" places one with a tap, touch and hold moves one.
 */
@Composable
fun PageCanvasScreen(
    model: FileViewerModel,
    initialPageID: String,
    onPlay: (String) -> Unit,
    onBack: () -> Unit,
    /** Penpot's workspace, view-only, at a page. */
    onLiveCanvas: (String) -> Unit = {},
) {
    val app = ViewerApp.instance
    val appState = app.appState
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pageID by rememberSaveable { mutableStateOf(initialPageID) }
    val page = model.pages.firstOrNull { it.id == pageID }
    val renderContext = model.renderContext
    // The page as it is now when it changed live: its islands are read again.
    val pageContext = model.pageRenderContext(pageID)

    var placing by remember { mutableStateOf(false) }
    var selectedThread by remember { mutableStateOf<CommentThread?>(null) }
    var newComment by remember { mutableStateOf<Pair<Point, String>?>(null) }
    var showsThreadList by remember { mutableStateOf(false) }
    var showsMoveHint by remember { mutableStateOf(false) }
    val comments = rememberFileComments(model.fileID, model.teamID, paused = selectedThread != null || newComment != null)

    // Another page is another canvas.
    val density = LocalDensity.current.density
    val state = remember(pageID) { CanvasViewState(density) }
    var svgPage by remember(pageID) { mutableStateOf<PenpotSVG.Page?>(null) }
    var islandsLoaded by remember(pageID) { mutableStateOf(false) }
    LaunchedEffect(pageID, pageContext) {
        val renderContext = pageContext ?: return@LaunchedEffect
        svgPage = app.boardRenderer.page(pageID, renderContext)
        islandsLoaded = true
    }
    val tiles = remember(page, svgPage) {
        val boards = page?.boards.orEmpty().map { CanvasTile(it) }
        val islands = svgPage?.islands.orEmpty().map { island ->
            val box = island.bounds
            CanvasTile(Board(island.id, pageID, "", Selrect(box.x, box.y, box.width, box.height)), island.layer)
        }
        boards + islands
    }
    LaunchedEffect(tiles) {
        state.setBounds(tiles.fold(Rect.NULL) { bounds, tile -> bounds.union(tile.rect) })
    }

    val canvasColor = remember(page?.background) { parseHexColor(page?.background) ?: parseHexColor(DEFAULT_CANVAS)!! }
    val isDark = canvasColor.luminance() < 0.5f
    CanvasStatusBar(isDark)
    BackHandler(placing) { placing = false }
    val isWide = WideLayout.isWide(WideLayout.windowWidth())
    // Penpot's workspace shortcuts, those for looking.
    KeyboardShortcuts(mapOf(
        PenpotShortcut.ZoomIn to { scope.launch { state.zoomBy(PenpotShortcut.ZOOM_STEP) }; Unit },
        PenpotShortcut.ZoomOut to { scope.launch { state.zoomBy(1 / PenpotShortcut.ZOOM_STEP) }; Unit },
        PenpotShortcut.ResetZoom to { scope.launch { state.zoomToActualSize() }; Unit },
        PenpotShortcut.FitAll to { scope.launch { state.zoomToFit() }; Unit },
        PenpotShortcut.Play to { onPlay(pageID) },
        PenpotShortcut.Comments to {
            if (isWide) app.settings.showsCommentsList = !app.settings.showsCommentsList else showsThreadList = true
        },
        PenpotShortcut.Cancel to { if (placing) placing = false else onBack() },
    ))

    val pins = app.settings.commentFilters.apply(comments.threads.filter { it.pageId == pageID }, appState.profile?.id)
    // Penpot's "Show comments list": a sidebar beside the canvas on wide screens; the pages
    // and boards on the left where the canvas keeps room enough (a tablet, not a phone).
    val windowWidth = WideLayout.windowWidth()
    val wide = WideLayout.isWide(windowWidth)
    val commentSidebar = wide && app.settings.showsCommentsList
    val pageSidebar = wide &&
        windowWidth - PAGE_SIDEBAR_WIDTH - (if (commentSidebar) WideLayout.sidebarWidth(windowWidth) else 0.dp) >= MIN_CANVAS_WIDTH
    val showThread: (CommentThread) -> Unit = { thread ->
        val position = thread.position
        if (thread.pageId == pageID && position != null) {
            scope.launch { state.focus(io.github.girafic.viewerforpenpot.svg.Pt(position.x, position.y)) }
        }
        selectedThread = thread
    }

    Column(Modifier.fillMaxSize().background(canvasColor)) {
        PenpotTheme(dark = isDark) {
            Box(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp)) {
                PenpotIconButton(AppIcon.Close, stringResource(R.string.done), onBack, Modifier.align(Alignment.CenterStart))
                PageSwitcher(
                    model.pages, pageID,
                    onSelect = {
                        placing = false
                        pageID = it
                    },
                    fallbackTitle = page?.name.orEmpty(),
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 148.dp),
                )
                Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                    if (!placing) PenpotIconButton(AppIcon.Play, stringResource(R.string.play_prototype), { onPlay(pageID) })
                    PenpotIconButton(
                        if (placing) AppIcon.Close else AppIcon.AddComment,
                        stringResource(if (placing) R.string.cancel else R.string.new_comment),
                        { placing = !placing },
                        tint = if (placing) Penpot.colors.accent else Penpot.colors.iconGray,
                    )
                    IconMenuButton(AppIcon.More, stringResource(R.string.options)) { dismiss ->
                        if (wide) {
                            // Penpot's view mode: a sidebar beside the canvas.
                            MenuItem(stringResource(R.string.show_comments_list), AppIcon.Comments, {
                                dismiss()
                                app.settings.showsCommentsList = !app.settings.showsCommentsList
                            }, checked = app.settings.showsCommentsList)
                        } else {
                            MenuItem(stringResource(R.string.comments_in_this_file), AppIcon.Comments, { dismiss(); showsThreadList = true })
                        }
                        MenuItem(stringResource(R.string.open_live_canvas), AppIcon.ExternalLink, { dismiss(); onLiveCanvas(pageID) })
                    }
                }
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
        if (pageSidebar) {
            PageSidebar(
                model.pages, pageID,
                onPage = {
                    placing = false
                    pageID = it
                },
                boards = page?.boards.orEmpty(),
                context = model::renderContext,
                onBoard = { board ->
                    val rect = board.selrect
                    scope.launch { state.fit(rect.x, rect.y, rect.width, rect.height) }
                },
                modifier = Modifier.width(PAGE_SIDEBAR_WIDTH).fillMaxHeight(),
            )
            VerticalDivider(color = Penpot.colors.foreground.copy(alpha = 0.12f))
        }
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            PageCanvas(
                state, tiles, svgPage?.layers.orEmpty(), model.thumbnails.filterKeys { model.live.revision(it) == null }, renderContext,
                { tile -> if (tile.islandLayer != null) pageContext else model.renderContext(tile.board) }, pins, placing,
                onPlaceComment = { position, frameID ->
                    placing = false
                    newComment = position to frameID
                },
                onSelectThread = { selectedThread = it },
                onMoveThread = comments::move,
                // Penpot's live cursors: where the others' pointers are on this page.
                cursors = model.live.pointers.values.filter { it.pageID == pageID }.sortedBy { it.sessionID }.map { pointer ->
                    PresenceCursor(pointer.sessionID, model.live.profiles[pointer.profileID]?.fullname.orEmpty(), pointer.color,
                        pointer.x, pointer.y)
                },
            )
            // Over the canvas, so the page doesn't jump when it shows.
            val hint = when {
                placing -> stringResource(R.string.tap_the_canvas_to_place_a_comment)
                showsMoveHint -> stringResource(R.string.touch_and_hold_a_pin_to_move_it)
                else -> null
            }
            if (hint != null) {
                Text(hint, Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Penpot.colors.surface.copy(alpha = 0.94f)).padding(8.dp),
                    style = workSans(TextRole.Footnote), color = Penpot.colors.foreground, textAlign = TextAlign.Center)
            }
            if (page?.boards.isNullOrEmpty()) {
                when {
                    !islandsLoaded -> PencilLoader(Modifier.width(64.dp))
                    tiles.isEmpty() -> PenpotTheme(dark = isDark) {
                        Text(stringResource(R.string.no_boards_on_this_page), style = workSans(TextRole.Footnote),
                            color = Penpot.colors.secondaryText)
                    }
                }
            }
        }
        if (commentSidebar) {
            VerticalDivider(color = Penpot.colors.foreground.copy(alpha = 0.12f))
            CommentListSidebar(
                comments.threads, comments.profiles, belongsToBoard = { it.pageId == pageID },
                onPick = showThread,
                onClose = { app.settings.showsCommentsList = false },
                modifier = Modifier.width(WideLayout.sidebarWidth(windowWidth)).fillMaxHeight(),
                byPage = true,
                fileID = model.fileID,
            )
        }
        }
    }

    selectedThread?.let { thread ->
        CommentThreadSheet(model.fileID, thread, onDismiss = { selectedThread = null }, profiles = comments.profiles,
            teamID = model.teamID, onChange = comments::reload)
    }
    newComment?.let { (position, frameID) ->
        NewCommentSheet(model.fileID, pageID, frameID, position, model.teamID, onDismiss = { newComment = null },
            onQueued = {},
            onCreated = {
                comments.reload()
                scope.launch {
                    showsMoveHint = true
                    delay(4_000)
                    showsMoveHint = false
                }
            })
    }
    if (showsThreadList) {
        CommentThreadListSheet(
            comments.threads, comments.profiles,
            belongsToBoard = { it.pageId == pageID },
            onPick = { thread ->
                showsThreadList = false
                showThread(thread)
            },
            onDismiss = { showsThreadList = false },
            byPage = true,
            fileID = model.fileID,
        )
    }
    ErrorDialog(comments.moveError?.let { context.errorMessage(it) }) { comments.moveError = null }
}

/** The pages and boards on the left, Penpot's workspace sidebar. */
private val PAGE_SIDEBAR_WIDTH = 260.dp
/** What the canvas keeps beside the pages and boards: room a tablet has, a phone doesn't. */
private val MIN_CANVAS_WIDTH = 640.dp

/** Penpot's canvas color when a page sets none (`clr/canvas`). */
private const val DEFAULT_CANVAS = "#E8E9EA"

/** The status bar's icons follow the canvas color, not the app's appearance. */
@Composable
private fun CanvasStatusBar(isDark: Boolean) {
    val view = LocalView.current
    val controller = remember(view) { (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) } }
    val appIsDark = Penpot.colors === PenpotColors.dark
    val restored by rememberUpdatedState(!appIsDark)
    // Again when the app's appearance changes, which sets the bar for itself.
    LaunchedEffect(isDark, appIsDark) { controller?.isAppearanceLightStatusBars = !isDark }
    DisposableEffect(controller) {
        onDispose { controller?.isAppearanceLightStatusBars = restored }
    }
}
