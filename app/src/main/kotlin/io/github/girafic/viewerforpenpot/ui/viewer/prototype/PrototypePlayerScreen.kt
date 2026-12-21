package io.github.girafic.viewerforpenpot.ui.viewer.prototype

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import io.github.girafic.viewerforpenpot.ui.comments.CommentListSidebar
import io.github.girafic.viewerforpenpot.ui.viewer.WideLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.prototype.PrototypeInteractionsMode
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.ui.viewer.web.PenpotViewModeScreen
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.PenpotShortcut
import io.github.girafic.viewerforpenpot.model.PinMath
import io.github.girafic.viewerforpenpot.ui.components.KeyboardShortcuts
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.prototype.PrototypeModel
import io.github.girafic.viewerforpenpot.prototype.PrototypeZoom
import io.github.girafic.viewerforpenpot.ui.comments.CommentThreadListSheet
import io.github.girafic.viewerforpenpot.ui.comments.CommentThreadSheet
import io.github.girafic.viewerforpenpot.ui.comments.NewCommentSheet
import io.github.girafic.viewerforpenpot.ui.comments.rememberFileComments
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.IconMenuButton
import io.github.girafic.viewerforpenpot.ui.components.MenuDivider
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PencilLoader
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import io.github.girafic.viewerforpenpot.ui.viewer.FileViewerModel
import io.github.girafic.viewerforpenpot.ui.viewer.PageSwitcher
import java.text.NumberFormat

/**
 * Plays a page's prototype natively (the iOS app's `PrototypePlayerView`): Penpot's clicks,
 * delays, navigation with its transitions, overlays, going back, links and shapes fixed while
 * a board scrolls, on the boards the app renders itself. Penpot's own view mode loads the
 * whole file into a web view, which a design system's size can crash; this needs one page.
 *
 * Every page plays, with or without interactions: the navigation buttons page through its
 * boards. [initialBoardID] is where the first page starts; another page starts at its flow.
 */
@Composable
fun PrototypePlayerScreen(model: FileViewerModel, initialPageID: String, initialBoardID: String?, onBack: () -> Unit) {
    val app = ViewerApp.instance
    val appState = app.appState
    val settings = app.settings
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val stage = remember { PrototypeStage(scope, density) }

    var selectedPageID by rememberSaveable { mutableStateOf(initialPageID) }
    var startBoardID by rememberSaveable { mutableStateOf(initialBoardID) }
    var prototype by remember { mutableStateOf<PrototypeModel?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    var zoom by rememberSaveable { mutableStateOf(PrototypeZoom.Fit) }
    var isFullScreen by rememberSaveable { mutableStateOf(false) }
    /** Full screen keeps the prototype clear of the cutout and the system bars' places. */
    var fullScreenSafeArea by rememberSaveable { mutableStateOf(false) }
    var showsBoards by rememberSaveable { mutableStateOf(false) }
    /** Penpot's own view mode over the player, at the board on screen. */
    var viewMode by remember { mutableStateOf<Pair<String?, Int>?>(null) }
    /**
     * "Play automatically", the app's own (Penpot has none): the next board every so many
     * seconds, after the last the first again, for a stand or a screen nobody touches; 0 is
     * off. Not in comments mode, nor while a sheet covers the player.
     */
    var autoAdvance by rememberSaveable { mutableIntStateOf(0) }
    /** When the presenter's panel came ([PresenterPanel]'s timer). */
    var presentationStart by remember { mutableLongStateOf(System.currentTimeMillis()) }

    var selectedThread by remember { mutableStateOf<CommentThread?>(null) }
    var newComment by remember { mutableStateOf<Pair<Point, String>?>(null) }
    var showsThreadList by remember { mutableStateOf(false) }
    // A share link's viewers get no comments: Penpot lets them comment only signed in.
    val comments = rememberFileComments(model.fileID, model.teamID, paused = selectedThread != null || newComment != null || model.isShareLink)

    // The page as it is now when it changed live.
    val renderContext = model.pageRenderContext(selectedPageID)
    // Not in the effect below: read only there, a new style waited for something else to change.
    LaunchedEffect(zoom) { stage.zoom = zoom }
    SideEffect {
        stage.onOpenURL = { url -> runCatching { uriHandler.openUri(url) } }
        stage.onPlaceComment = { position, frameID -> newComment = position to frameID }
    }

    LaunchedEffect(selectedPageID, attempt) {
        val client = model.client ?: return@LaunchedEffect
        loadFailed = false
        if (prototype?.pageID != selectedPageID) prototype = null
        try {
            // At the file's revision: a file kept offline answers from its copy.
            prototype = PrototypeModel(selectedPageID, client.page(model.fileID, selectedPageID, model.revision))
        } catch (failure: PenpotError.Unauthorized) {
            if (model.isShareLink) loadFailed = true else appState.logout()
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            loadFailed = true
        }
    }
    // Played from the start once per page; a live change only redraws in place (below).
    LaunchedEffect(prototype?.pageID, renderContext != null) {
        val prototype = prototype ?: return@LaunchedEffect
        val renderContext = renderContext ?: return@LaunchedEffect
        val start = prototype.startBoard(startBoardID) ?: return@LaunchedEffect
        stage.play(prototype, renderContext, start)
    }
    // Someone changed the page: the model and what changed again, in place.
    val liveRevision = model.live.pageRevision(selectedPageID)
    LaunchedEffect(liveRevision) {
        val client = model.client ?: return@LaunchedEffect
        if (liveRevision == null || prototype?.pageID != selectedPageID) return@LaunchedEffect
        val page = runCatching { client.page(model.fileID, selectedPageID) }.getOrNull() ?: return@LaunchedEffect
        val updated = PrototypeModel(selectedPageID, page)
        prototype = updated
        renderContext?.let { stage.update(updated, it) }
    }

    /** A thread picked from the file's list: its board, with the pins showing, and the thread open. */
    fun showThread(thread: CommentThread) {
        val prototype = prototype
        if (thread.pageId == selectedPageID && prototype != null) {
            prototype.viewerBoards.firstOrNull { id ->
                prototype.board(id)?.let { PinMath.isOn(thread, it, prototype.rootBoardIDs) } ?: false
            }?.let { boardID ->
                stage.go(boardID)
                stage.isCommenting = true
            }
        }
        selectedThread = thread
    }

    val pins = settings.commentFilters.apply(comments.threads.filter { it.pageId == selectedPageID }, appState.profile?.id)
    val startBoard = prototype?.startBoard(startBoardID)

    // The prototype alone on an external display, following this stage.
    val hasExternalDisplay = ExternalDisplayMirror(stage, settings.prototypeOnExternalDisplay)
    // The presenter's panel: the prototype is on an external display, the phone drives it.
    // Full screen and comments mode show what they always do.
    val showsPresenter = hasExternalDisplay && settings.prototypeOnExternalDisplay && settings.prototypePresenterView &&
        !isFullScreen && !stage.isCommenting && prototype != null
    LaunchedEffect(showsPresenter) { if (showsPresenter) presentationStart = System.currentTimeMillis() }
    // "Play automatically": counted from when the board is on screen and drawn.
    val covered = selectedThread != null || newComment != null || showsThreadList || viewMode != null
    LaunchedEffect(autoAdvance, stage.current?.board?.id, stage.isLoading, stage.isCommenting, covered) {
        if (autoAdvance <= 0 || stage.current == null || stage.isLoading || stage.isCommenting || covered) return@LaunchedEffect
        kotlinx.coroutines.delay(autoAdvance * 1_000L)
        stage.advance()
    }
    // A slideshow or a presentation keeps the screen on.
    val hostView = LocalView.current
    DisposableEffect(autoAdvance > 0 || showsPresenter) {
        hostView.keepScreenOn = autoAdvance > 0 || showsPresenter
        onDispose { hostView.keepScreenOn = false }
    }
    FullScreenSystemBars(isFullScreen, fullScreenSafeArea)
    BackHandler(isFullScreen) { isFullScreen = false }
    BackHandler(!isFullScreen && stage.isCommenting) { stage.isCommenting = false }
    // Penpot's view mode shortcuts. Esc goes the way back does: out of full screen, the
    // comments, the player.
    fun setZoom(style: PrototypeZoom) {
        if (zoom == style) stage.refit() else zoom = style
    }
    KeyboardShortcuts(buildMap {
        put(PenpotShortcut.ZoomIn) { stage.zoomBy(PenpotShortcut.ZOOM_STEP) }
        put(PenpotShortcut.ZoomOut) { stage.zoomBy(1 / PenpotShortcut.ZOOM_STEP) }
        put(PenpotShortcut.ResetZoom) { setZoom(PrototypeZoom.Actual) }
        put(PenpotShortcut.ZoomStyle) { setZoom(if (zoom == PrototypeZoom.Fit) PrototypeZoom.Fill else PrototypeZoom.Fit) }
        put(PenpotShortcut.FullScreen) {
            fullScreenSafeArea = false
            isFullScreen = !isFullScreen
        }
        put(PenpotShortcut.PreviousBoard) { stage.step(-1) }
        put(PenpotShortcut.NextBoard) { stage.step(1) }
        // Penpot's interactions section: out of the comments again.
        put(PenpotShortcut.Play) { stage.isCommenting = false }
        if (!model.isShareLink && !isFullScreen) put(PenpotShortcut.Comments) { stage.isCommenting = true }
        put(PenpotShortcut.Cancel) {
            if (isFullScreen) isFullScreen = false else if (stage.isCommenting) stage.isCommenting = false else onBack()
        }
    }, isActive = viewMode == null)

    /** The presenter's panel beside the stage, or under it on a phone. */
    @Composable
    fun Presenter(isSidebar: Boolean, modifier: Modifier = Modifier) {
        val current = prototype
        val board = stage.current?.board
        PresenterPanel(
            boards = current?.let { it.viewerBoards.mapNotNull(it::board) }.orEmpty(),
            currentID = board?.id,
            // The board's threads as notes; a share link has no comments.
            threads = if (model.isShareLink) null else if (board == null || current == null) emptyList() else
                pins.filter { PinMath.isOn(it, board, current.rootBoardIDs) }.sortedBy { it.seqn ?: 0 },
            context = renderContext, thumbnails = model.thumbnails, isSidebar = isSidebar,
            start = presentationStart, onResetTimer = { presentationStart = System.currentTimeMillis() },
            onNext = { stage.step(1) }, onSelectThread = { selectedThread = it }, modifier = modifier,
        )
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Penpot.colors.page)) {
            if (!isFullScreen) {
                Box(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp)) {
                    PenpotIconButton(AppIcon.Close, stringResource(R.string.done), onBack, Modifier.align(Alignment.CenterStart))
                    // The page's name in the middle, as iOS centres its titles, clear of the buttons.
                    PageSwitcher(
                        model.pages, selectedPageID,
                        onSelect = { page ->
                            if (page != selectedPageID) {
                                // The starting board belonged to the first page; another starts at its flow.
                                startBoardID = null
                                selectedPageID = page
                            }
                        },
                        fallbackTitle = model.name, modifier = Modifier.align(Alignment.Center).padding(horizontal = 104.dp),
                    )
                    Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                        if (!model.isShareLink) PenpotIconButton(
                            AppIcon.Comments, stringResource(R.string.comments), { stage.isCommenting = !stage.isCommenting },
                            tint = if (stage.isCommenting) Penpot.colors.accent else Penpot.colors.iconGray,
                        )
                        IconMenuButton(AppIcon.More, stringResource(R.string.prototype_options)) { dismiss ->
                            val percent = NumberFormat.getPercentInstance().format(1)
                            for ((value, label) in listOf(
                                PrototypeZoom.Fit to stringResource(R.string.fit_scale_down_to_fit),
                                PrototypeZoom.Fill to stringResource(R.string.fill_scale_to_fill),
                                PrototypeZoom.Actual to percent,
                            )) {
                                MenuItem(label, null, { dismiss(); zoom = value }, checked = zoom == value)
                            }
                            MenuDivider()
                            Text(stringResource(R.string.interactions), Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
                            for ((value, label) in listOf(
                                PrototypeInteractionsMode.Hide to stringResource(R.string.don_t_show_interactions),
                                PrototypeInteractionsMode.Show to stringResource(R.string.show_interactions),
                                PrototypeInteractionsMode.ShowOnClick to stringResource(R.string.show_interactions_on_click),
                            )) {
                                MenuItem(label, null, { dismiss(); settings.prototypeInteractions = value },
                                    checked = settings.prototypeInteractions == value)
                            }
                            MenuDivider()
                            MenuItem(stringResource(R.string.full_screen), null, { dismiss(); fullScreenSafeArea = false; isFullScreen = true })
                            MenuItem(stringResource(R.string.full_screen_within_safe_area), null, { dismiss(); fullScreenSafeArea = true; isFullScreen = true })
                            MenuItem(stringResource(R.string.navigation_buttons), null,
                                { dismiss(); settings.prototypeNavigation = !settings.prototypeNavigation }, checked = settings.prototypeNavigation)
                            MenuItem(stringResource(R.string.boards), null, { dismiss(); showsBoards = !showsBoards }, checked = showsBoards)
                            if (hasExternalDisplay) {
                                MenuItem(stringResource(R.string.show_on_external_display), null, {
                                    dismiss()
                                    settings.prototypeOnExternalDisplay = !settings.prototypeOnExternalDisplay
                                }, checked = settings.prototypeOnExternalDisplay)
                                if (settings.prototypeOnExternalDisplay) {
                                    MenuItem(stringResource(R.string.presenter_view), null, {
                                        dismiss()
                                        settings.prototypePresenterView = !settings.prototypePresenterView
                                    }, checked = settings.prototypePresenterView)
                                }
                            }
                            MenuDivider()
                            Text(stringResource(R.string.play_automatically), Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
                            val locale = context.resources.configuration.locales[0]
                            for (seconds in AUTO_ADVANCE_CHOICES) {
                                MenuItem(if (seconds == 0) stringResource(R.string.off) else autoAdvanceLabel(seconds, locale), null,
                                    { dismiss(); autoAdvance = seconds }, checked = autoAdvance == seconds)
                            }
                            MenuDivider()
                            MenuItem(stringResource(R.string.open_in_penpot_s_view_mode), AppIcon.ExternalLink, {
                                dismiss()
                                val board = stage.current?.board?.id
                                viewMode = board to (board?.let { prototype?.page?.viewerFrameIDs()?.indexOf(it)?.takeIf { i -> i >= 0 } } ?: 0)
                            })
                            if (!model.isShareLink) {
                                MenuDivider()
                                if (WideLayout.isWide(WideLayout.windowWidth())) {
                                    // Penpot's view mode: a sidebar beside the stage, in comments mode.
                                    MenuItem(stringResource(R.string.show_comments_list), AppIcon.Comments, {
                                        dismiss()
                                        settings.showsCommentsList = !settings.showsCommentsList
                                        if (settings.showsCommentsList) stage.isCommenting = true
                                    }, checked = settings.showsCommentsList)
                                } else {
                                    MenuItem(stringResource(R.string.comments_in_this_file), AppIcon.Comments, { dismiss(); showsThreadList = true })
                                }
                            }
                            // With the navigation showing, the flows have their own menu at the bottom.
                            val flows = prototype?.flows.orEmpty()
                            if (flows.isNotEmpty() && renderContext != null && !settings.prototypeNavigation) {
                                MenuDivider()
                                Text(stringResource(R.string.flow_starts), Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
                                for (flow in flows) {
                                    MenuItem(flow.name.orEmpty(), AppIcon.Play, { dismiss(); stage.start(flow) })
                                }
                            }
                        }
                    }
                }
                if (stage.isCommenting) {
                    Text(
                        stringResource(R.string.tap_the_board_to_place_a_comment),
                        Modifier.fillMaxWidth().background(Penpot.colors.surface).padding(8.dp),
                        style = workSans(TextRole.Footnote), color = Penpot.colors.foreground, textAlign = TextAlign.Center,
                    )
                }
            }
            // As in Penpot's view mode, the comments list only in comments mode; full screen shows
            // the prototype alone.
            val windowWidth = WideLayout.windowWidth()
            val commentSidebar = stage.isCommenting && !isFullScreen && !model.isShareLink &&
                WideLayout.isWide(windowWidth) && settings.showsCommentsList
            Row(Modifier.weight(1f).fillMaxWidth()) {
            Box(
                Modifier.weight(1f).fillMaxHeight()
                    .then(if (isFullScreen && fullScreenSafeArea) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier),
            ) {
                // When a display joins: the laser pointer's gesture.
                val pointerHint = rememberStageHint(
                    hasExternalDisplay && settings.prototypeOnExternalDisplay,
                    stringResource(R.string.touch_and_hold_the_prototype_to_point_at_it_on_the_external),
                )
                val hint = rememberStageHint(isFullScreen, stringResource(R.string.touch_and_hold_with_two_fingers_for_2_seconds_to_leave_full))
                    ?: pointerHint
                // Nothing to play where the view mode shows no board, as in Penpot (while the page
                // loads, the last one stays).
                LaunchedEffect(settings.prototypeInteractions) { stage.interactionsMode = settings.prototypeInteractions }
                if (prototype == null || startBoard != null) {
                    PrototypeStageView(
                        stage,
                        showsNavigation = settings.prototypeNavigation,
                        isFullScreen = isFullScreen,
                        pins = pins,
                        hint = hint,
                        onSelectThread = { selectedThread = it },
                        onMoveThread = comments::move,
                        onShowBoards = { showsBoards = !showsBoards },
                        onExitFullScreen = { isFullScreen = false },
                    )
                }
                when {
                    loadFailed -> ErrorStateView(stringResource(R.string.couldn_t_load_the_presentation)) { attempt += 1 }
                    // Penpot's "No boards found on the page.": every board of the page is hidden in the
                    // view mode (or there is none), whatever was played from.
                    prototype != null && startBoard == null -> EmptyStateView(stringResource(R.string.no_boards_on_this_page), AppIcon.Board)
                    prototype != null && stage.renderFailed && stage.current == null && !stage.isLoading ->
                        ErrorStateView(stringResource(R.string.couldn_t_load_the_presentation)) {
                            val current = prototype
                            if (current != null && renderContext != null && startBoard != null) stage.play(current, renderContext, startBoard)
                        }
                }
                // Never over the middle of the design: a small pencil in the corner the navigation leaves free.
                val loading = !loadFailed && (prototype == null || renderContext == null || (stage.isLoading && startBoard != null))
                // Above the flow menu, which has that corner: the stage's, which still shows the
                // last page while the next one loads.
                val stageModel = stage.model
                val showsFlowMenu = settings.prototypeNavigation && stage.current != null &&
                    stageModel != null && stageModel.flows.isNotEmpty() && stageModel.viewerBoards.isNotEmpty()
                if (loading) {
                    Box(
                        Modifier.align(Alignment.BottomEnd)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                            .padding(8.dp).padding(bottom = if (showsFlowMenu) 46.dp else 0.dp).size(56.dp, 38.dp)
                            .background(Penpot.colors.page, RoundedCornerShape(8.dp))
                            .border(1.dp, Penpot.colors.surface, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) { PencilLoader(Modifier.width(36.dp)) }
                }
            }
            if (showsPresenter && !commentSidebar && WideLayout.isWide(windowWidth)) {
                VerticalDivider(color = Penpot.colors.foreground.copy(alpha = 0.12f))
                Presenter(true, Modifier.width(WideLayout.sidebarWidth(windowWidth)).fillMaxHeight())
            }
            if (commentSidebar) {
                VerticalDivider(color = Penpot.colors.foreground.copy(alpha = 0.12f))
                CommentListSidebar(
                    comments.threads, comments.profiles, belongsToBoard = { thread -> thread.pageId == selectedPageID },
                    onPick = ::showThread,
                    onClose = { settings.showsCommentsList = false },
                    modifier = Modifier.width(WideLayout.sidebarWidth(windowWidth)).fillMaxHeight(),
                    byPage = true,
                    fileID = model.fileID,
                )
            }
            }
            if (showsPresenter && !WideLayout.isWide(windowWidth)) {
                HorizontalDivider(color = Penpot.colors.foreground.copy(alpha = 0.12f))
                Presenter(false)
            }
            val boards = prototype?.let { current -> current.viewerBoards.mapNotNull(current::board) }.orEmpty()
            AnimatedVisibility(showsBoards && boards.isNotEmpty() && !isFullScreen, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                PrototypeBoardStrip(boards, stage.current?.board?.id, renderContext, model.thumbnails,
                    onSelect = stage::go, onClose = { showsBoards = false })
            }
        }
        viewMode?.let { (boardID, index) ->
            PenpotViewModeScreen(model, selectedPageID, boardID, index, onClose = { viewMode = null })
        }
    }

    selectedThread?.let { thread ->
        CommentThreadSheet(model.fileID, thread, onDismiss = { selectedThread = null }, profiles = comments.profiles,
            teamID = model.teamID, onChange = comments::reload)
    }
    newComment?.let { (position, frameID) ->
        NewCommentSheet(model.fileID, selectedPageID, frameID, position, model.teamID, onDismiss = { newComment = null },
            onCreated = comments::reload)
    }
    if (showsThreadList) {
        CommentThreadListSheet(
            comments.threads, comments.profiles,
            belongsToBoard = { thread -> thread.pageId == selectedPageID },
            byPage = true,
            onPick = { thread ->
                showsThreadList = false
                showThread(thread)
            },
            onDismiss = { showsThreadList = false },
            fileID = model.fileID,
        )
    }
    ErrorDialog(comments.moveError?.let { context.errorMessage(it) }) { comments.moveError = null }
}

/** The slideshow's intervals in seconds; 0 is off. */
private val AUTO_ADVANCE_CHOICES = listOf(0, 5, 10, 30, 60)

/** "5 sec", "1 min", in the app's language. */
private fun autoAdvanceLabel(seconds: Int, locale: java.util.Locale): String {
    val format = android.icu.text.MeasureFormat.getInstance(locale, android.icu.text.MeasureFormat.FormatWidth.SHORT)
    return if (seconds % 60 == 0) format.format(android.icu.util.Measure(seconds / 60, android.icu.util.MeasureUnit.MINUTE))
    else format.format(android.icu.util.Measure(seconds, android.icu.util.MeasureUnit.SECOND))
}

/**
 * Full screen hides the system bars (a swipe from the edge shows them for a moment); within
 * the safe area the status bar stays, in the strip the cutout leaves anyway.
 */
@Composable
private fun FullScreenSystemBars(isFullScreen: Boolean, safeArea: Boolean) {
    val view = LocalView.current
    DisposableEffect(isFullScreen, safeArea) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (controller != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            when {
                !isFullScreen -> controller.show(WindowInsetsCompat.Type.systemBars())
                safeArea -> {
                    controller.show(WindowInsetsCompat.Type.statusBars())
                    controller.hide(WindowInsetsCompat.Type.navigationBars())
                }
                else -> controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}
