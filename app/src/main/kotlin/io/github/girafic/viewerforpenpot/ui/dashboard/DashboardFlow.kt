package io.github.girafic.viewerforpenpot.ui.dashboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.girafic.viewerforpenpot.ui.comments.CommentsInboxScreen
import io.github.girafic.viewerforpenpot.ui.settings.AboutScreen
import io.github.girafic.viewerforpenpot.ui.settings.AccessTokensScreen
import io.github.girafic.viewerforpenpot.ui.settings.AppearanceScreen
import io.github.girafic.viewerforpenpot.ui.settings.ChangeEmailScreen
import io.github.girafic.viewerforpenpot.ui.settings.DeleteAccountScreen
import io.github.girafic.viewerforpenpot.ui.settings.NotificationsScreen
import io.github.girafic.viewerforpenpot.ui.settings.PasswordScreen
import io.github.girafic.viewerforpenpot.ui.settings.ProfileScreen
import io.github.girafic.viewerforpenpot.ui.settings.SettingsPage
import io.github.girafic.viewerforpenpot.ui.settings.SettingsScreen
import io.github.girafic.viewerforpenpot.ui.viewer.BoardDetailScreen
import io.github.girafic.viewerforpenpot.ui.viewer.FileViewerModel
import io.github.girafic.viewerforpenpot.ui.viewer.FileViewerScreen
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.model.Project
import kotlinx.serialization.Serializable

// The signed-in screens' routes.

@Serializable
object TeamsRoute

@Serializable
data class TeamRoute(val teamId: String, val name: String, val isDefault: Boolean)

@Serializable
data class ProjectsRoute(val teamId: String)

@Serializable
data class ProjectFilesRoute(val projectId: String, val teamId: String?, val name: String, val isDefault: Boolean)

@Serializable
data class LibrariesRoute(val teamId: String)

@Serializable
data class RecentFilesRoute(val teamId: String)

@Serializable
data class TemplatesRoute(val teamId: String)

@Serializable
data class FileRoute(val fileId: String, val name: String, val projectId: String?, val teamId: String?)

@Serializable
object CommentsRoute

@Serializable
object SettingsRoute

@Serializable
data class SettingsPageRoute(val page: String)

@Serializable
data class BoardRoute(val fileId: String, val pageId: String, val boardId: String)

fun NavController.openFile(file: FileListItem) =
    navigate(FileRoute(file.id, file.name, file.projectId, file.teamId))

fun NavController.openProject(project: Project, teamID: String?) =
    navigate(ProjectFilesRoute(project.id, project.teamId ?: teamID, project.name, project.isDefaultProject))

/** The signed-in app: the dashboard and everything pushed over it. */
@Composable
fun DashboardFlow() {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(nav, startDestination = TeamsRoute) {
        composable<TeamsRoute> {
            TeamsScreen(
                onTeam = { team -> nav.navigate(TeamRoute(team.id, team.name, team.isDefault == true)) },
                onSettings = { nav.navigate(SettingsRoute) },
                onComments = { nav.navigate(CommentsRoute) },
            )
        }
        composable<TeamRoute> { entry ->
            val route = entry.toRoute<TeamRoute>()
            TeamScreen(route.teamId, route.name, route.isDefault, onBack = back, navigation = object : TeamNavigation {
                override fun openFile(file: FileListItem) = nav.openFile(file)
                override fun openProjects() = nav.navigate(ProjectsRoute(route.teamId))
                override fun openProject(project: Project) = nav.openProject(project, route.teamId)
                override fun openMembers() {}
                override fun openFonts() {}
                override fun openLibraries() = nav.navigate(LibrariesRoute(route.teamId))
                override fun openTemplates() = nav.navigate(TemplatesRoute(route.teamId))
                override fun openDeleted() {}
                override fun openRecentFiles() = nav.navigate(RecentFilesRoute(route.teamId))
                override fun openSearch() {}
            })
        }
        composable<ProjectsRoute> { entry ->
            val route = entry.toRoute<ProjectsRoute>()
            ProjectsScreen(route.teamId, onOpen = { nav.openProject(it, route.teamId) }, onBack = back)
        }
        composable<ProjectFilesRoute> { entry ->
            val route = entry.toRoute<ProjectFilesRoute>()
            val title = if (route.isDefault) stringResource(R.string.drafts) else route.name
            ProjectFilesScreen(route.projectId, route.teamId, title, onOpen = nav::openFile, onBack = back)
        }
        composable<LibrariesRoute> { entry ->
            LibrariesScreen(entry.toRoute<LibrariesRoute>().teamId, onOpen = nav::openFile, onBack = back)
        }
        composable<RecentFilesRoute> { entry ->
            RecentFilesScreen(entry.toRoute<RecentFilesRoute>().teamId, onOpen = nav::openFile, onBack = back)
        }
        composable<TemplatesRoute> { entry ->
            TemplatesScreen(entry.toRoute<TemplatesRoute>().teamId, onBack = back)
        }
        composable<CommentsRoute> { CommentsInboxScreen(onBack = back) }
        composable<SettingsRoute> {
            SettingsScreen(onOpen = { nav.navigate(SettingsPageRoute(it.name)) }, onBack = back)
        }
        composable<SettingsPageRoute> { entry ->
            val open: (SettingsPage) -> Unit = { nav.navigate(SettingsPageRoute(it.name)) }
            when (SettingsPage.valueOf(entry.toRoute<SettingsPageRoute>().page)) {
                SettingsPage.Profile -> ProfileScreen(open, back)
                SettingsPage.Password -> PasswordScreen(back)
                SettingsPage.Notifications -> NotificationsScreen(back)
                SettingsPage.AccessTokens -> AccessTokensScreen(back)
                SettingsPage.Appearance -> AppearanceScreen(back)
                SettingsPage.About -> AboutScreen(back)
                SettingsPage.ChangeEmail -> ChangeEmailScreen(back)
                SettingsPage.DeleteAccount -> DeleteAccountScreen(back)
            }
        }
        composable<FileRoute> { entry ->
            val route = entry.toRoute<FileRoute>()
            val model: FileViewerModel = viewModel(key = "file-${route.fileId}") {
                FileViewerModel(route.fileId, route.name, route.teamId)
            }
            FileViewerScreen(model, onBoard = { board -> nav.navigate(BoardRoute(route.fileId, board.pageID, board.id)) }, onBack = back)
        }
        composable<BoardRoute> { entry ->
            val route = entry.toRoute<BoardRoute>()
            // The file's model, from the file screen under this one.
            val owner = remember(entry) { nav.previousBackStackEntry } ?: return@composable
            val model: FileViewerModel = viewModel(owner, key = "file-${route.fileId}") {
                FileViewerModel(route.fileId, "", null)
            }
            BoardDetailScreen(model, route.boardId, route.pageId, onBack = back)
        }
    }
}
