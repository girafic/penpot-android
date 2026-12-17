package io.github.girafic.viewerforpenpot.ui.viewer.web

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ErrorAlternative
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.PencilLoadingBadge
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import io.github.girafic.viewerforpenpot.ui.viewer.FileViewerModel
import io.github.girafic.viewerforpenpot.ui.viewer.PageSwitcher
import io.github.girafic.viewerforpenpot.web.PenpotWeb
import kotlinx.coroutines.delay

/**
 * Penpot's prototype **view mode** (`#/view`) in a web view (the iOS app's
 * `PenpotViewModeView`), over the screen that opened it: the hotspots navigate between boards,
 * the viewer's header and thumbnails are hidden so only the presented board shows. The native
 * player's fallback, in its menu.
 *
 * No input is swallowed: the view mode is Penpot's read-only presentation, and hotspots need
 * real taps. A route guard bounces anything that leaves the viewer, except the auth screens
 * (an expired session, shown natively). A share link's view mode goes without the session:
 * Penpot shows it to anyone the link allows.
 */
@Composable
fun PenpotViewModeScreen(
    model: FileViewerModel,
    initialPageID: String,
    initialFrameID: String?,
    initialIndex: Int,
    onClose: () -> Unit,
) {
    val client = model.client ?: return
    val server = client.baseURL.toString().trimEnd('/')
    val shareID = client.shared?.shareID
    var pageID by rememberSaveable { mutableStateOf(initialPageID) }
    var frameID by rememberSaveable { mutableStateOf(initialFrameID) }
    var index by rememberSaveable { mutableIntStateOf(initialIndex) }
    var isLoading by rememberSaveable { mutableStateOf(true) }
    var failed by rememberSaveable { mutableStateOf(false) }
    var sessionExpired by rememberSaveable { mutableStateOf(false) }
    /** Android ended the renderer: the view mode loads the whole file, and a large one outgrows a web view. */
    var ranOutOfMemory by rememberSaveable { mutableStateOf(false) }
    /** Bumped by "Retry" to build a new web view: the same address alone wouldn't load again. */
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    fun retry() {
        failed = false
        ranOutOfMemory = false
        isLoading = true
        attempt += 1
    }

    val url = PenpotWeb.viewModeURL(server, model.fileID, pageID, frameID, index, shareID)
    val pageName = model.pages.firstOrNull { it.id == pageID }?.name ?: model.name
    BackHandler(onBack = onClose)
    WebScreen(
        pages = model.pages, pageID = pageID, title = model.name, onClose = onClose,
        onPage = { page ->
            if (page != pageID) {
                // The starting board belonged to the first page; another starts at the top.
                pageID = page
                frameID = null
                index = 0
                if (failed) retry()
            }
        },
    ) {
        if (!failed && !sessionExpired) {
            key(url, attempt) {
                PenpotWebView(
                    url, server,
                    // A share link's server may be no account's: no session.
                    token = if (shareID == null) ViewerApp.instance.cookies.sessionToken(server) else null,
                    css = PenpotWeb.VIEW_MODE_CSS,
                    modifier = Modifier.fillMaxSize(),
                    extraScripts = listOf(PenpotWeb.VIEW_ROUTE_GUARD_JS),
                    onLoading = { isLoading = it },
                    onFailed = { failed = true },
                    onRouteChange = { route -> if (route.startsWith("auth")) sessionExpired = true },
                    onProcessGone = {
                        ranOutOfMemory = true
                        failed = true
                    },
                )
            }
        }
        when {
            // Deliberately no logout: only the web view's cookie was refused, the app's session may be fine.
            sessionExpired -> ErrorStateView(stringResource(R.string.your_session_has_expired_please_sign_in_again))
            failed -> ErrorStateView(
                stringResource(if (ranOutOfMemory) R.string.this_file_is_too_large_to_present_on_this_device_you_can else R.string.couldn_t_load_the_presentation),
            ) { retry() }
            isLoading -> PencilLoadingBadge(stringResource(R.string.loading_x, pageName), Modifier.align(Alignment.Center))
        }
    }
}

/**
 * The live canvas (the iOS app's `PenpotCanvasView`): Penpot's **workspace** in a web view,
 * signed in with the session's cookie, its panels and toolbars hidden so only the canvas
 * shows, every edit blocked ([PenpotWeb.READ_ONLY_GUARD_JS]). One finger pans, two zoom. The
 * page switcher loads the workspace again (Penpot doesn't route on a page id changed in place).
 */
@Composable
fun PenpotCanvasScreen(
    model: FileViewerModel,
    initialPageID: String,
    onClose: () -> Unit,
    /** What the app draws itself behind this canvas: where it fails, the error leads there. */
    nativeView: CanvasNativeView? = null,
) {
    val client = model.client ?: return
    val settings = ViewerApp.instance.settings
    val server = client.baseURL.toString().trimEnd('/')
    var pageID by rememberSaveable { mutableStateOf(initialPageID) }
    var isLoading by rememberSaveable { mutableStateOf(true) }
    var failed by rememberSaveable { mutableStateOf(false) }
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    /** The canvas died with WebGL on: the rest of this visit uses the classic renderer (the setting stays). */
    var webGLFallback by rememberSaveable { mutableStateOf(false) }
    var showsWebGLNotice by rememberSaveable { mutableStateOf(false) }
    /** The renderer died even without WebGL: the page is too heavy for a web view. */
    var ranOutOfMemory by rememberSaveable { mutableStateOf(false) }
    val usesWebGL = settings.webGLRendering && !webGLFallback
    fun retry() {
        failed = false
        ranOutOfMemory = false
        isLoading = true
        attempt += 1
    }

    val url = PenpotWeb.workspaceURL(server, model.fileID, model.teamID, pageID, usesWebGL)
    val pageName = model.pages.firstOrNull { it.id == pageID }?.name ?: model.name
    BackHandler(onBack = onClose)
    WebScreen(
        model.pages, pageID, model.name, onClose,
        onPage = { page ->
            if (page != pageID) {
                pageID = page
                // The failure belonged to the last page.
                if (failed) retry()
            }
        },
    ) {
        if (!failed) {
            key(url, attempt) {
                PenpotWebView(
                    url, server, token = ViewerApp.instance.cookies.sessionToken(server), css = PenpotWeb.WORKSPACE_CSS,
                    modifier = Modifier.fillMaxSize(),
                    bridgeTouchToWheel = true, swallowInput = true,
                    onLoading = { isLoading = it },
                    onFailed = { failed = true },
                    onProcessGone = {
                        // Penpot's WebGL renderer outgrows a phone web view's memory within
                        // seconds: once more with the classic one. Dying without it, the page
                        // itself is too heavy.
                        if (usesWebGL) {
                            webGLFallback = true
                            isLoading = true
                            showsWebGLNotice = true
                        } else {
                            ranOutOfMemory = true
                            failed = true
                        }
                    },
                )
            }
        }
        if (failed) {
            ErrorStateView(
                stringResource(if (ranOutOfMemory) R.string.this_page_is_too_large_for_the_live_canvas_on_this_device else R.string.couldn_t_load_the_canvas),
                // A page too heavy for the web view fails again on a retry: there the app's own view comes first.
                alternative = when (nativeView) {
                    is CanvasNativeView.Board -> ErrorAlternative(stringResource(R.string.show_board), ranOutOfMemory, onClose)
                    is CanvasNativeView.Page -> ErrorAlternative(stringResource(R.string.show_page), ranOutOfMemory) { nativeView.show(pageID) }
                    null -> null
                },
            ) { retry() }
        } else if (isLoading) {
            PencilLoadingBadge(stringResource(R.string.loading_x, pageName), Modifier.align(Alignment.Center))
        }
        AnimatedVisibility(
            showsWebGLNotice, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it }, exit = fadeOut(),
        ) {
            LaunchedEffect(Unit) {
                delay(6_000)
                showsWebGLNotice = false
            }
            Row(
                Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)
                    .background(Penpot.colors.surface, RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                PenpotIcon(AppIcon.Info, null, Modifier.size(16.dp), tint = Penpot.colors.foreground)
                Text(stringResource(R.string.webgl_rendering_needed_more_memory_than_this_device_allows),
                    style = workSans(TextRole.Footnote), color = Penpot.colors.foreground)
            }
        }
    }
}

/**
 * The app's own view behind the live canvas. The canvas' error names it, so nobody has to
 * know that there are two renderers to get on.
 */
sealed interface CanvasNativeView {
    /** The board the canvas was opened from. */
    data object Board : CanvasNativeView
    /** The page canvas, told the page the live canvas was at. */
    class Page(val show: (String) -> Unit) : CanvasNativeView
}

/** A full screen with a close button and the page switcher above a web page. */
@Composable
private fun WebScreen(
    pages: List<PenpotPageSummary>,
    pageID: String,
    title: String,
    onClose: () -> Unit,
    onPage: (String) -> Unit,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    // Over the screen that opened it: its touches stay here.
    Column(Modifier.fillMaxSize().background(Penpot.colors.page).pointerInput(Unit) {}) {
        Box(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp)) {
            PenpotIconButton(AppIcon.Close, stringResource(R.string.done), onClose, Modifier.align(Alignment.CenterStart))
            PageSwitcher(pages, pageID, onPage, fallbackTitle = title, modifier = Modifier.align(Alignment.Center).padding(horizontal = 56.dp))
        }
        // Edge to edge below the bar, as the iOS app's web views ignore the bottom safe area.
        Box(Modifier.weight(1f).fillMaxWidth(), content = content)
    }
}
