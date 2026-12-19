package io.github.girafic.viewerforpenpot.ui.dashboard

import io.github.girafic.viewerforpenpot.ui.viewer.ReadableWidth
import io.github.girafic.viewerforpenpot.ui.viewer.penpotReadableWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Project
import io.github.girafic.viewerforpenpot.net.createProject
import io.github.girafic.viewerforpenpot.net.deleteProject
import io.github.girafic.viewerforpenpot.net.duplicateProject
import io.github.girafic.viewerforpenpot.net.moveProject
import io.github.girafic.viewerforpenpot.net.renameProject
import io.github.girafic.viewerforpenpot.net.setProjectPinned
import io.github.girafic.viewerforpenpot.ui.LoaderContent
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ConfirmDialog
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.components.TextInputDialog
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.rememberLoader
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import kotlinx.coroutines.launch

/**
 * A team's projects, pinned first (the iOS app's `ProjectsListView`): a new project, and per
 * project rename, duplicate, move to another team, pin and delete. Drafts stay on the
 * dashboard.
 */
@Composable
fun ProjectsScreen(teamID: String, onOpen: (Project) -> Unit, onBack: (() -> Unit)?) {
    val appState = ViewerApp.instance.appState
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader("projects-$teamID") {
        val client = appState.client ?: error("signed out")
        client.projects(teamID).filter { it.deletedAt == null && !it.isDefaultProject }
            .sortedWith(compareByDescending<Project> { it.isPinnedFlag }.thenBy { it.name.lowercase() })
    }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Project?>(null) }
    var deleting by remember { mutableStateOf<Project?>(null) }
    var moving by remember { mutableStateOf<Project?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun act(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
                loader.load()
            } catch (failure: Exception) {
                error = context.errorMessage(failure)
            }
        }
    }
    fun client() = appState.client ?: error("signed out")

    PenpotScaffold(
        title = stringResource(R.string.projects),
        subtitle = appState.accountSubtitle,
        onBack = onBack,
        actions = { PenpotIconButton(AppIcon.Add, stringResource(R.string.new_project), { creating = true }) },
    ) { padding ->
        LoaderContent(
            loader, padding, stringResource(R.string.loading_projects), isEmpty = { it.isEmpty() },
            empty = { EmptyStateView(stringResource(R.string.no_projects), AppIcon.Folder) },
        ) { projects ->
            PenpotCard(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
                .penpotReadableWidth(ReadableWidth.List)) {
                projects.forEachIndexed { index, project ->
                    if (index > 0) PenpotCardDivider()
                    ContextMenuBox(
                        onClick = { onOpen(project) },
                        menu = { dismiss ->
                            MenuItem(stringResource(R.string.rename), AppIcon.Edit, { dismiss(); renaming = project })
                            MenuItem(stringResource(R.string.duplicate), AppIcon.Duplicate, {
                                dismiss(); act { client().duplicateProject(project.id) }
                            })
                            MenuItem(stringResource(R.string.move_to_team), AppIcon.Folder, { dismiss(); moving = project })
                            MenuItem(
                                stringResource(if (project.isPinnedFlag) R.string.unpin else R.string.pin),
                                if (project.isPinnedFlag) AppIcon.Unpin else AppIcon.Pin,
                                { dismiss(); act { client().setProjectPinned(teamID, project.id, !project.isPinnedFlag) } },
                            )
                            MenuItem(stringResource(R.string.delete), AppIcon.Delete, { dismiss(); deleting = project }, destructive = true)
                        },
                    ) {
                        PenpotCardRow(trailing = { Text("${project.fileCount}") }, showsChevron = true) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                PenpotIcon(if (project.isPinnedFlag) AppIcon.Pin else AppIcon.Folder, null, tint = Penpot.colors.iconGray)
                                Text(project.name)
                            }
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        TextInputDialog(
            stringResource(R.string.new_project), stringResource(R.string.create),
            onConfirm = { name -> act { client().createProject(teamID, name) } }, onDismiss = { creating = false },
            placeholder = stringResource(R.string.project_name), message = stringResource(R.string.enter_a_name_for_the_new_project),
        )
    }
    renaming?.let { project ->
        TextInputDialog(
            stringResource(R.string.rename_project), stringResource(R.string.save),
            onConfirm = { name -> act { client().renameProject(project.id, name) } }, onDismiss = { renaming = null },
            initial = project.name, placeholder = stringResource(R.string.name),
        )
    }
    deleting?.let { project ->
        ConfirmDialog(
            stringResource(R.string.delete_project), stringResource(R.string.x_will_be_moved_to_the_trash, project.name),
            stringResource(R.string.delete), onConfirm = { act { client().deleteProject(project.id) } }, onDismiss = { deleting = null },
        )
    }
    moving?.let { project ->
        MoveSheet(
            title = stringResource(R.string.move_to_team),
            load = {
                client().teams().filter { it.id != teamID }.map { MoveTarget(it.id, if (it.isDefault == true) context.getString(R.string.personal_projects) else it.name) }
            },
            onSelect = { target ->
                client().moveProject(project.id, target.id)
                loader.load()
            },
            onDismiss = { moving = null },
        )
    }
    ErrorDialog(error) { error = null }
}
