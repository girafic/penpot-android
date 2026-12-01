package io.github.girafic.viewerforpenpot.ui.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.PenpotLink
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.viewer.prototype.PrototypePlayerScreen

/**
 * What a share link opens, for anyone who has it (the iOS app's `SharedLinkView`): the
 * prototype of the pages it shares, in the app's own player, signed in or not. Penpot hands a
 * share link's file out without a session ([io.github.girafic.viewerforpenpot.net.sharedFile]).
 * An account that can open the file itself takes the usual way instead
 * ([io.github.girafic.viewerforpenpot.AppState.open]).
 *
 * As in Penpot's view mode, a link's viewers outside the team get no comments: Penpot lets
 * them comment only signed in, and only where the link allows it.
 */
@Composable
fun SharedLinkScreen(link: PenpotLink, onClose: () -> Unit) {
    val appState = ViewerApp.instance.appState
    val context = LocalContext.current
    var client by remember { mutableStateOf<PenpotClient?>(null) }
    var start by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(attempt) {
        error = null
        try {
            val loaded = appState.sharedFileClient(link)
            val file = loaded.shared ?: return@LaunchedEffect
            // A link whose pages are gone shares nothing any more.
            val page = file.pages.firstOrNull { it.first == link.pageID } ?: file.pages.firstOrNull()
            if (page == null) {
                error = context.getString(R.string.this_share_link_no_longer_works)
                return@LaunchedEffect
            }
            val board = if (page.first == link.pageID) startBoard(link, page.first, loaded) else null
            start = page.first to board
            client = loaded
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            // Penpot answers a link it no longer has (deleted, or its file) with "not found".
            error = if (failure is PenpotError.Server && failure.status == 404) {
                context.getString(R.string.this_share_link_no_longer_works)
            } else {
                context.errorMessage(failure)
            }
        }
    }

    // The player's model lives as long as this screen.
    val owner = remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }

    val loaded = client
    val shared = loaded?.shared
    val (pageID, boardID) = start ?: (null to null)
    if (loaded != null && shared != null && pageID != null) {
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
            val model: FileViewerModel = viewModel(key = "shared-${shared.fileID}") {
                FileViewerModel(shared.fileID, shared.name, shared.teamID, sharedClient = loaded)
            }
            PrototypePlayerScreen(model, pageID, boardID, onBack = onClose)
        }
    } else {
        Column(Modifier.fillMaxSize().background(Penpot.colors.page)) {
            Box(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp)) {
                PenpotIconButton(AppIcon.Close, stringResource(R.string.done), onClose, Modifier.align(Alignment.CenterStart))
            }
            val message = error
            if (message != null) {
                ErrorStateView(message, Modifier.weight(1f)) { attempt += 1 }
            } else {
                LoadingView(Modifier.weight(1f), stringResource(R.string.loading_file))
            }
        }
    }
}

/**
 * The view mode's board the link names: its `frame-id`, or the frame at its `index` in the view
 * mode's list ([io.github.girafic.viewerforpenpot.model.PenpotPage.viewerFrameIDs]).
 */
private suspend fun startBoard(link: PenpotLink, pageID: String, client: PenpotClient): String? {
    link.frameID?.let { return it }
    val index = link.index ?: return null
    val fileID = link.fileID ?: return null
    return runCatching { client.page(fileID, pageID) }.getOrNull()?.viewerFrameIDs()?.getOrNull(index)
}
