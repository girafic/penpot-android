package io.github.girafic.viewerforpenpot.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.AppState
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.ui.auth.AuthFlow
import io.github.girafic.viewerforpenpot.ui.dashboard.DashboardFlow
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import io.github.girafic.viewerforpenpot.model.PenpotLink
import io.github.girafic.viewerforpenpot.ui.auth.LoginScreen
import io.github.girafic.viewerforpenpot.ui.components.ChoiceDialog
import io.github.girafic.viewerforpenpot.ui.components.FullScreenDialog
import io.github.girafic.viewerforpenpot.ui.viewer.SharedLinkScreen
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay

/** Login, or the signed-in app keyed on the active account, so a switch rebuilds it. */
@Composable
fun RootScreen() {
    val appState = ViewerApp.instance.appState
    LaunchedEffect(Unit) {
        if (appState.phase == AppState.Phase.Loading) appState.bootstrap()
    }
    Box(Modifier.fillMaxSize().background(Penpot.colors.page)) {
        when (appState.phase) {
            AppState.Phase.Loading -> Splash()
            AppState.Phase.Login -> AuthFlow()
            AppState.Phase.Authenticated -> key(appState.accountID) { DashboardFlow() }
        }
        // A share link no account can open the file of: what it shares, over whatever is on
        // screen, signed in or not.
        appState.sharedLink?.let { link ->
            val close = { appState.sharedLink = null }
            BackHandler(onBack = close)
            Box(Modifier.fillMaxSize().pointerInput(Unit) {}) {
                key(link) { SharedLinkScreen(link, onClose = close) }
            }
        }
    }
    LinkDialogs()
    CommentOutboxSender()
}

/**
 * Comments written without a connection ([io.github.girafic.viewerforpenpot.data.CommentOutbox]):
 * sent at launch, when the network comes back, when the app comes to the front, and every half
 * minute while some wait.
 */
@Composable
private fun CommentOutboxSender() {
    val app = ViewerApp.instance
    val accountID = app.appState.accountID
    val client = app.appState.client
    val online = app.network.isOnline
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    LaunchedEffect(accountID, client, online, resumed) {
        while (true) {
            if (client != null && accountID != null && online && app.commentOutbox.hasWaiting(accountID)) {
                app.commentOutbox.send(client, accountID)
            }
            delay(30_000)
        }
    }
}

/**
 * A link to a server none of the accounts is on: add an account there (the link opens with it)
 * or open the link in the browser.
 */
@Composable
private fun LinkDialogs() {
    val appState = ViewerApp.instance.appState
    val uriHandler = LocalUriHandler.current
    var addingAccountFor by remember { mutableStateOf<PenpotLink?>(null) }
    appState.unopenableLink?.let { link ->
        ChoiceDialog(
            stringResource(R.string.no_account_on_x, link.serverLabel),
            stringResource(R.string.add_an_account_on_this_server_to_open_the_link_here_or_open),
            listOf(
                stringResource(R.string.add_account) to {
                    appState.pendingLink = link
                    addingAccountFor = link
                },
                stringResource(R.string.open_in_browser) to { runCatching { uriHandler.openUri(link.url) }; Unit },
            ),
            onDismiss = { appState.unopenableLink = null },
        )
    }
    addingAccountFor?.let { link ->
        // The new account is in: its screens take over, and the link with them.
        val accountID = remember { appState.accountID }
        LaunchedEffect(appState.accountID) {
            if (appState.accountID != accountID) addingAccountFor = null
        }
        // No account was added: the active account's cookie back, and the link isn't its to open.
        val close = {
            addingAccountFor = null
            appState.restoreActiveCookie()
            appState.dropLinkOfAnotherServer()
        }
        FullScreenDialog(onDismiss = close) { LoginScreen(isAddingAccount = true, server = link.server, onClose = close) }
    }
}

/**
 * While the session is restored: the launch screen's image in the same place on the whole
 * screen (the iOS app's `SplashView`), so the handover from the system's launch screen
 * doesn't show.
 */
@Composable
private fun Splash() {
    Box(Modifier.fillMaxSize().background(colorResource(R.color.launch_background)), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.launch_logo), "Viewer for Penpot", Modifier.size(104.dp, 114.dp))
    }
}
