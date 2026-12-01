package io.github.girafic.viewerforpenpot.ui.dashboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.model.Project
import io.github.girafic.viewerforpenpot.net.createFile
import io.github.girafic.viewerforpenpot.net.recentFiles
import io.github.girafic.viewerforpenpot.net.sharedLibraries
import io.github.girafic.viewerforpenpot.ui.LoaderContent
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.components.TextInputDialog
import io.github.girafic.viewerforpenpot.ui.rememberLoader

private val client get() = ViewerApp.instance.appState.client ?: error("signed out")

/** "Drafts" for the team's default project, the name for the others. */
@Composable
fun projectName(project: Project): String = if (project.isDefaultProject) stringResource(R.string.drafts) else project.name

/** The other active projects of the team, as move destinations. */
@Composable
fun projectTargets(teamID: String?, excluding: String?): suspend (FileListItem) -> List<MoveTarget> {
    val drafts = stringResource(R.string.drafts)
    return {
        if (teamID == null) emptyList() else client.projects(teamID)
            .filter { it.deletedAt == null && it.id != excluding }
            .map { MoveTarget(it.id, if (it.isDefaultProject) drafts else it.name) }
    }
}

/**
 * A project's files as cards or rows (the iOS app's `ProjectFilesView`): a new file, and
 * per file rename, duplicate, publish, move and delete.
 */
@Composable
fun ProjectFilesScreen(
    projectID: String,
    teamID: String?,
    title: String,
    onOpen: (FileListItem) -> Unit,
    onBack: () -> Unit,
) {
    val loader = rememberLoader("project-$projectID") { client.projectFiles(projectID) }
    val actions = rememberFileActions { loader.load() }
    var creating by remember { mutableStateOf(false) }
    PenpotScaffold(
        title = title,
        subtitle = ViewerApp.instance.appState.accountSubtitle,
        onBack = onBack,
        actions = {
            FilesLayoutToggle()
            PenpotIconButton(AppIcon.Add, stringResource(R.string.new_file), { creating = true })
        },
    ) { padding ->
        LoaderContent(
            loader, padding, stringResource(R.string.loading_files), isEmpty = { it.isEmpty() },
            empty = {
                EmptyStateView(stringResource(R.string.no_files), AppIcon.Document,
                    description = stringResource(R.string.this_project_has_no_files_yet))
            },
        ) { files ->
            FilesList(files, onOpen) { file, dismiss ->
                FileMenu(file, actions, FileAction.entries.toSet(), dismiss)
            }
        }
    }
    if (creating) {
        TextInputDialog(
            title = stringResource(R.string.new_file), confirmLabel = stringResource(R.string.create),
            placeholder = stringResource(R.string.file_name), message = stringResource(R.string.enter_a_name_for_the_new_file),
            onConfirm = { name -> actions.run { client.createFile(projectID, name) } },
            onDismiss = { creating = false },
        )
    }
    FileActionDialogs(actions, projectTargets(teamID, projectID))
}

/** The team's shared libraries (`get-team-shared-files`): rename, duplicate, unpublish. */
@Composable
fun LibrariesScreen(teamID: String, onOpen: (FileListItem) -> Unit, onBack: () -> Unit) {
    val loader = rememberLoader("libraries-$teamID") { client.sharedLibraries(teamID) }
    val actions = rememberFileActions { loader.load() }
    PenpotScaffold(
        title = stringResource(R.string.libraries),
        subtitle = ViewerApp.instance.appState.accountSubtitle,
        onBack = onBack,
        actions = { FilesLayoutToggle() },
    ) { padding ->
        LoaderContent(
            loader, padding, stringResource(R.string.loading_libraries), isEmpty = { it.isEmpty() },
            empty = {
                EmptyStateView(stringResource(R.string.no_shared_libraries), AppIcon.Library,
                    description = stringResource(R.string.shared_libraries_for_this_team_will_appear_here))
            },
        ) { files ->
            FilesList(files, onOpen) { file, dismiss ->
                FileMenu(file, actions, setOf(FileAction.Rename, FileAction.Duplicate, FileAction.Unpublish), dismiss)
            }
        }
    }
    FileActionDialogs(actions)
}

/** Every recent file of the team, each with its project (the dashboard's "Show All"). */
@Composable
fun RecentFilesScreen(teamID: String, onOpen: (FileListItem) -> Unit, onBack: () -> Unit) {
    val loader = rememberLoader("recent-$teamID") {
        client.recentFiles(teamID) to client.projects(teamID)
    }
    val drafts = stringResource(R.string.drafts)
    PenpotScaffold(
        title = stringResource(R.string.recent_files),
        subtitle = ViewerApp.instance.appState.accountSubtitle,
        onBack = onBack,
    ) { padding ->
        LoaderContent(loader, padding) { (files, projects) ->
            FilesList(
                files, onOpen, layout = io.github.girafic.viewerforpenpot.data.FilesLayout.List,
                subtitle = { file ->
                    projects.firstOrNull { it.id == file.projectId }?.let { if (it.isDefaultProject) drafts else it.name }
                },
            )
        }
    }
}
