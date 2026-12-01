package io.github.girafic.viewerforpenpot.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Project
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import kotlinx.coroutines.launch

class TeamModel(private val teamID: String) : ViewModel() {
    private val client = ViewerApp.instance.appState.client

    var projects by mutableStateOf<List<Project>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set

    init {
        viewModelScope.launch { load() }
    }

    suspend fun load() {
        val client = client ?: return
        loading = true
        error = null
        try {
            // Soft-deleted projects are recoverable for a while: not shown. Drafts first,
            // then pinned ones, then by name, as on the web dashboard.
            projects = client.projects(teamID).filter { it.deletedAt == null }
                .sortedWith(compareByDescending<Project> { it.isDefaultProject }.thenByDescending { it.isPinnedFlag }
                    .thenBy { it.name.lowercase() })
        } catch (failure: Exception) {
            error = failure
        }
        loading = false
    }
}

/** A team's projects (the beginning of the iOS app's `TeamDashboardView`). */
@Composable
fun TeamScreen(teamID: String, name: String, isDefault: Boolean, onBack: () -> Unit) {
    val model: TeamModel = viewModel(key = teamID) { TeamModel(teamID) }
    val scope = rememberCoroutineScope()
    PenpotScaffold(
        title = teamName(name, isDefault),
        subtitle = ViewerApp.instance.appState.accountSubtitle,
        onBack = onBack,
    ) { padding ->
        val error = model.error
        when {
            model.loading && model.projects.isEmpty() ->
                LoadingView(Modifier.padding(padding), stringResource(R.string.loading_projects))
            error != null && model.projects.isEmpty() ->
                ErrorStateView(errorMessage(error), Modifier.padding(padding)) { scope.launch { model.load() } }
            model.projects.isEmpty() -> EmptyStateView(stringResource(R.string.no_projects), AppIcon.Folder, Modifier.padding(padding))
            else -> Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                PenpotCard {
                    model.projects.forEachIndexed { index, project ->
                        if (index > 0) PenpotCardDivider()
                        PenpotCardRow(onClick = {}, trailing = { Text("${project.fileCount}") }) {
                            PenpotIcon(AppIcon.Folder, null, tint = Penpot.colors.iconGray)
                            Text(if (project.isDefaultProject) stringResource(R.string.drafts) else project.name)
                        }
                    }
                }
            }
        }
    }
}
