package io.github.girafic.viewerforpenpot.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.AppState
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.ui.auth.AuthFlow
import io.github.girafic.viewerforpenpot.ui.components.PencilLoader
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
            AppState.Phase.Loading -> PencilLoader(Modifier.width(100.dp).align(Alignment.Center))
            AppState.Phase.Login -> AuthFlow()
            AppState.Phase.Authenticated -> key(appState.accountID) { DashboardFlow() }
        }
    }
}
