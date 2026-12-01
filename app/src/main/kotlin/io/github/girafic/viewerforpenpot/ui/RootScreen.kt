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
