package io.github.girafic.viewerforpenpot.ui.viewer.prototype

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.PinMath
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.model.Profile
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.prototype.PrototypeModel
import io.github.girafic.viewerforpenpot.prototype.PrototypeZoom
import io.github.girafic.viewerforpenpot.ui.comments.CommentThreadListSheet
import io.github.girafic.viewerforpenpot.ui.comments.CommentThreadSheet
import io.github.girafic.viewerforpenpot.ui.comments.NewCommentSheet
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

    var threads by remember { mutableStateOf<List<CommentThread>>(emptyList()) }
    var profiles by remember { mutableStateOf<Map<String, Profile>>(emptyMap()) }
    var selectedThread by remember { mutableStateOf<CommentThread?>(null) }
    var newComment by remember { mutableStateOf<Pair<Point, String>?>(null) }
    var showsThreadList by remember { mutableStateOf(false) }
    var commentError by remember { mutableStateOf<String?>(null) }

    val renderContext = model.renderContext
    SideEffect {
        stage.zoom = zoom
        stage.onOpenURL = { url -> runCatching { uriHandler.openUri(url) } }
        stage.onPlaceComment = { position, frameID -> newComment = position to frameID }
    }

    LaunchedEffect(selectedPageID, attempt) {
        val client = appState.client ?: return@LaunchedEffect
        loadFailed = false
        if (prototype?.pageID != selectedPageID) prototype = null
        try {
            prototype = PrototypeModel(selectedPageID, client.page(model.fileID, selectedPageID))
        } catch (failure: PenpotError.Unauthorized) {
            appState.logout()
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            loadFailed = true
        }
    }
    LaunchedEffect(prototype, renderContext) {
        val prototype = prototype ?: return@LaunchedEffect
        val renderContext = renderContext ?: return@LaunchedEffect
        val start = prototype.startBoard(startBoardID) ?: return@LaunchedEffect
        stage.play(prototype, renderContext, start)
    }

    suspend fun loadThreads() {
        val client = appState.client ?: return
        model.teamID?.let { appState.resolveProfileIfNeeded(it) }
        try {
            threads = client.commentThreads(model.fileID)
        } catch (failure: PenpotError.Unauthorized) {
            appState.logout()
        } catch (_: Exception) {
        }
    }
    // Penpot sends no comment events: the threads again every 20 seconds.
    LaunchedEffect(model.fileID) {
        appState.client?.let { client -> profiles = runCatching { client.commentProfiles(model.fileID) }.getOrDefault(emptyMap()) }
        while (true) {
            if (selectedThread == null && newComment == null) loadThreads()
            delay(20_000)
        }
    }

    /** Puts the pin where it was dropped at once, then saves it; on failure only it goes back. */
    fun moveThread(thread: CommentThread, position: Point, frameID: String) {
        val client = appState.client ?: return
        val previous = thread.position
        threads = threads.map { if (it.id == thread.id) it.copy(position = position) else it }
        scope.launch {
            try {
                client.updateThreadPosition(thread.id, frameID, position)
                loadThreads()
            } catch (failure: Exception) {
                threads = threads.map { if (it.id == thread.id) it.copy(position = previous) else it }
                if (failure is PenpotError.Unauthorized) appState.logout() else commentError = context.errorMessage(failure)
            }
        }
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

    val pins = settings.commentFilters.apply(threads.filter { it.pageId == selectedPageID }, appState.profile?.id)
    val startBoard = prototype?.startBoard(startBoardID)

    FullScreenSystemBars(isFullScreen, fullScreenSafeArea)
    BackHandler(isFullScreen) { isFullScreen = false }
    BackHandler(!isFullScreen && stage.isCommenting) { stage.isCommenting = false }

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
                    PenpotIconButton(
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
                        MenuItem(stringResource(R.string.full_screen), null, { dismiss(); fullScreenSafeArea = false; isFullScreen = true })
                        MenuItem(stringResource(R.string.full_screen_within_safe_area), null, { dismiss(); fullScreenSafeArea = true; isFullScreen = true })
                        MenuItem(stringResource(R.string.navigation_buttons), null,
                            { dismiss(); settings.prototypeNavigation = !settings.prototypeNavigation }, checked = settings.prototypeNavigation)
                        MenuItem(stringResource(R.string.boards), null, { dismiss(); showsBoards = !showsBoards }, checked = showsBoards)
                        MenuDivider()
                        MenuItem(stringResource(R.string.comments_in_this_file), AppIcon.Comments, { dismiss(); showsThreadList = true })
                        val flows = prototype?.flows.orEmpty()
                        if (flows.isNotEmpty() && renderContext != null) {
                            MenuDivider()
                            Text(stringResource(R.string.flow_starts), Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
                            for (flow in flows) {
                                MenuItem(flow.name.orEmpty(), AppIcon.Play, {
                                    dismiss()
                                    val start = flow.startingFrame
                                    val current = prototype
                                    if (start != null && current != null) stage.play(current, renderContext, start)
                                })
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
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .then(if (isFullScreen && fullScreenSafeArea) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier),
        ) {
            val hint = rememberStageHint(isFullScreen, stringResource(R.string.touch_and_hold_with_two_fingers_for_2_seconds_to_leave_full))
            PrototypeStageView(
                stage,
                showsNavigation = settings.prototypeNavigation,
                isFullScreen = isFullScreen,
                pins = pins,
                hint = hint,
                onSelectThread = { selectedThread = it },
                onMoveThread = ::moveThread,
                onShowBoards = { showsBoards = !showsBoards },
                onExitFullScreen = { isFullScreen = false },
            )
            when {
                loadFailed -> ErrorStateView(stringResource(R.string.couldn_t_load_the_presentation)) { attempt += 1 }
                // Only for a page with nothing to play at all, never over a board.
                prototype != null && startBoard == null -> EmptyStateView(stringResource(R.string.no_boards_on_this_page), AppIcon.Board)
                prototype != null && stage.renderFailed && stage.current == null && !stage.isLoading ->
                    ErrorStateView(stringResource(R.string.couldn_t_load_the_presentation)) {
                        val current = prototype
                        if (current != null && renderContext != null && startBoard != null) stage.play(current, renderContext, startBoard)
                    }
            }
            // Never over the middle of the design: a small pencil in the corner the navigation leaves free.
            val loading = !loadFailed && (prototype == null || renderContext == null || (stage.isLoading && startBoard != null))
            if (loading) {
                Box(
                    Modifier.align(Alignment.BottomEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                        .padding(8.dp).size(56.dp, 38.dp)
                        .background(Penpot.colors.page, RoundedCornerShape(8.dp))
                        .border(1.dp, Penpot.colors.surface, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) { PencilLoader(Modifier.width(36.dp)) }
            }
        }
        val boards = prototype?.let { current -> current.viewerBoards.mapNotNull(current::board) }.orEmpty()
        AnimatedVisibility(showsBoards && boards.isNotEmpty() && !isFullScreen, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            PrototypeBoardStrip(boards, stage.current?.board?.id, renderContext, model.thumbnails,
                onSelect = stage::go, onClose = { showsBoards = false })
        }
    }

    selectedThread?.let { thread ->
        CommentThreadSheet(model.fileID, thread, onDismiss = { selectedThread = null }, profiles = profiles, teamID = model.teamID,
            onChange = { scope.launch { loadThreads() } })
    }
    newComment?.let { (position, frameID) ->
        NewCommentSheet(model.fileID, selectedPageID, frameID, position, model.teamID, onDismiss = { newComment = null },
            onCreated = { scope.launch { loadThreads() } })
    }
    if (showsThreadList) {
        val board = stage.current?.board
        val rootBoards = prototype?.rootBoardIDs.orEmpty()
        CommentThreadListSheet(
            threads, profiles,
            belongsToBoard = { thread -> board != null && PinMath.isOn(thread, board, rootBoards) },
            onPick = { thread ->
                showsThreadList = false
                showThread(thread)
            },
            onDismiss = { showsThreadList = false },
        )
    }
    ErrorDialog(commentError) { commentError = null }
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
