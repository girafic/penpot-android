package io.github.girafic.viewerforpenpot.ui.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.Team
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.components.PenpotAvatar
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.errorMessage
import kotlinx.coroutines.launch

/** The default team is stored as "Default" and shown as "Personal Projects", as on the web. */
@Composable
fun teamName(name: String, isDefault: Boolean): String =
    if (isDefault) stringResource(R.string.personal_projects) else name

class TeamsModel : ViewModel() {
    private val appState = ViewerApp.instance.appState

    var teams by mutableStateOf<List<Team>>(emptyList())
        private set
    var unreadThreads by mutableStateOf<List<CommentThread>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set

    init {
        viewModelScope.launch { load() }
    }

    suspend fun load() {
        val client = appState.client ?: return
        loading = true
        error = null
        try {
            teams = client.teams()
            teams.firstOrNull()?.let { appState.resolveProfileIfNeeded(it.id) }
            // Only the unread badge: a failure here mustn't blank the list.
            unreadThreads = runCatching { client.unreadCommentThreads(teams) }.getOrDefault(emptyList())
        } catch (failure: PenpotError.Unauthorized) {
            appState.logout()
        } catch (failure: Exception) {
            error = failure
        }
        loading = false
    }
}

/** The dashboard: comments, files kept offline, and the teams (the iOS app's `TeamsView`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeamsScreen(onTeam: (Team) -> Unit, onSettings: () -> Unit, model: TeamsModel = viewModel()) {
    val appState = ViewerApp.instance.appState
    val scope = rememberCoroutineScope()
    PenpotScaffold(
        title = stringResource(R.string.dashboard),
        subtitle = appState.accountSubtitle,
        largeTitle = true,
        actions = {
            Box(Modifier.padding(end = 12.dp)) {
                PenpotAvatar(
                    appState.profile?.photoId, appState.client?.baseURL?.toString()?.trimEnd('/'),
                    size = 36.dp, initials = appState.profile?.displayName ?: appState.lastEmail,
                    modifier = Modifier.clickable(onClick = onSettings),
                )
            }
        },
    ) { padding ->
        val error = model.error
        when {
            model.loading && model.teams.isEmpty() -> LoadingView(Modifier.padding(padding), stringResource(R.string.loading_teams))
            error != null && model.teams.isEmpty() ->
                ErrorStateView(errorMessage(error), Modifier.padding(padding)) { scope.launch { model.load() } }
            model.teams.isEmpty() -> EmptyStateView(stringResource(R.string.no_teams), AppIcon.Teams, Modifier.padding(padding))
            else -> PullToRefreshBox(model.loading, { scope.launch { model.load() } }, Modifier.padding(padding)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    PenpotCard {
                        model.teams.forEachIndexed { index, team ->
                            if (index > 0) PenpotCardDivider()
                            PenpotCardRow(onClick = { onTeam(team) }) {
                                val isDefault = team.isDefault == true
                                PenpotAvatar(
                                    team.photoId, appState.client?.baseURL?.toString()?.trimEnd('/'), size = 28.dp,
                                    fallbackIcon = AppIcon.Teams,
                                    fallbackAsset = if (isDefault) R.drawable.penpot_logo else null,
                                    initials = if (isDefault) null else team.name,
                                )
                                Text(teamName(team.name, isDefault))
                            }
                        }
                    }
                }
            }
        }
    }
}
