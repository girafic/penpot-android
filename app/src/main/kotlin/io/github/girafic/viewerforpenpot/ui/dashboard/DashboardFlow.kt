package io.github.girafic.viewerforpenpot.ui.dashboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModelProvider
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
import io.github.girafic.viewerforpenpot.ui.viewer.prototype.PrototypePlayerScreen
import io.github.girafic.viewerforpenpot.ui.viewer.canvas.PageCanvasScreen
import io.github.girafic.viewerforpenpot.ui.viewer.FileAssetsScreen
import io.github.girafic.viewerforpenpot.ui.viewer.web.CanvasNativeView
import io.github.girafic.viewerforpenpot.ui.viewer.web.PenpotCanvasScreen
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.NavBackStackEntry
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.model.Project
import kotlinx.serialization.Serializable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.girafic.viewerforpenpot.AppState
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.PenpotLink
import io.github.girafic.viewerforpenpot.model.StoredAccount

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

/** [link]: the Penpot link the file was opened with, followed once its pages are in. */
@Serializable
data class FileRoute(val fileId: String, val name: String, val projectId: String?, val teamId: String?, val link: String? = null)

@Serializable
object CommentsRoute

@Serializable
object OfflineRoute

@Serializable
object SettingsRoute

@Serializable
data class SettingsPageRoute(val page: String)

@Serializable
data class BoardRoute(val fileId: String, val pageId: String, val boardId: String, val inspectShapeId: String? = null)

@Serializable
data class PrototypeRoute(val fileId: String, val pageId: String, val boardId: String? = null)

@Serializable
data class CanvasRoute(val fileId: String, val pageId: String)

@Serializable
data class AssetsRoute(val fileId: String)

@Serializable
data class LiveCanvasRoute(val fileId: String, val pageId: String)

@Serializable
data class ComponentRoute(val fileId: String, val componentId: String)

@Serializable
data class MembersRoute(val teamId: String, val name: String)

@Serializable
data class DeletedFilesRoute(val teamId: String)

@Serializable
data class TeamSearchRoute(val teamId: String)

@Serializable
data class FontsRoute(val teamId: String, val isDefault: Boolean)

fun NavController.openFile(file: FileListItem) =
    navigate(FileRoute(file.id, file.name, file.projectId, file.teamId))

fun NavController.openProject(project: Project, teamID: String?) =
    navigate(ProjectFilesRoute(project.id, project.teamId ?: teamID, project.name, project.isDefaultProject))

/** The signed-in app: the dashboard and everything pushed over it. */
@Composable
fun DashboardFlow() {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    OpensPendingLink(nav)
    NavHost(nav, startDestination = TeamsRoute) {
        composable<TeamsRoute> {
            TeamsScreen(
                onTeam = { team -> nav.navigate(TeamRoute(team.id, team.name, team.isDefault == true)) },
                onSettings = { nav.navigate(SettingsRoute) },
                onComments = { nav.navigate(CommentsRoute) },
                onOffline = { nav.navigate(OfflineRoute) },
                onOpenFile = nav::openFile,
            )
        }
        composable<OfflineRoute> {
            io.github.girafic.viewerforpenpot.ui.offline.OfflineFilesScreen(onOpen = nav::openFile, onBack = back)
        }
        composable<TeamRoute> { entry ->
            val route = entry.toRoute<TeamRoute>()
            val teamName = teamName(route.name, route.isDefault)
            TeamScreen(route.teamId, route.name, route.isDefault, onBack = back, navigation = object : TeamNavigation {
                override fun openFile(file: FileListItem) = nav.openFile(file)
                override fun openProjects() = nav.navigate(ProjectsRoute(route.teamId))
                override fun openProject(project: Project) = nav.openProject(project, route.teamId)
                override fun openMembers() = nav.navigate(MembersRoute(route.teamId, teamName))
                override fun openFonts() = nav.navigate(FontsRoute(route.teamId, route.isDefault))
                override fun openLibraries() = nav.navigate(LibrariesRoute(route.teamId))
                override fun openTemplates() = nav.navigate(TemplatesRoute(route.teamId))
                override fun openDeleted() = nav.navigate(DeletedFilesRoute(route.teamId))
                override fun openRecentFiles() = nav.navigate(RecentFilesRoute(route.teamId))
                override fun openSearch() = nav.navigate(TeamSearchRoute(route.teamId))
            })
        }
        composable<MembersRoute> { entry ->
            val route = entry.toRoute<MembersRoute>()
            MembersScreen(route.teamId, route.name, onBack = back, onTeamLeft = {
                // Back to the teams, which no longer have this one.
                nav.popBackStack(TeamsRoute, inclusive = false)
                ViewModelProvider(nav.getBackStackEntry(TeamsRoute))[TeamsModel::class.java].reload()
            })
        }
        composable<FontsRoute> { entry ->
            val route = entry.toRoute<FontsRoute>()
            FontsScreen(route.teamId, route.isDefault, onBack = back)
        }
        composable<DeletedFilesRoute> { entry ->
            DeletedFilesScreen(entry.toRoute<DeletedFilesRoute>().teamId, onBack = back)
        }
        composable<TeamSearchRoute> { entry ->
            TeamSearchScreen(entry.toRoute<TeamSearchRoute>().teamId, onOpen = nav::openFile, onBack = back)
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
                FileViewerModel(route.fileId, route.name, route.teamId, link = route.link?.let(PenpotLink::of))
            }
            FileViewerScreen(
                model,
                onBoard = { board, shape -> nav.navigate(BoardRoute(route.fileId, board.pageID, board.id, shape)) },
                onPlay = { page -> nav.navigate(PrototypeRoute(route.fileId, page.id)) },
                onCanvas = { page -> nav.navigate(CanvasRoute(route.fileId, page.id)) },
                onAssets = { nav.navigate(AssetsRoute(route.fileId)) },
                onBack = back,
                onPlayBoard = { page, board -> nav.navigate(PrototypeRoute(route.fileId, page.id, board)) },
                onLiveCanvas = { page -> nav.navigate(LiveCanvasRoute(route.fileId, page.id)) },
            )
        }
        composable<BoardRoute> { entry ->
            val route = entry.toRoute<BoardRoute>()
            val model = fileModel(nav, entry, route.fileId) ?: return@composable
            BoardDetailScreen(model, route.boardId, route.pageId,
                onPlay = { board -> nav.navigate(PrototypeRoute(route.fileId, board.pageID, board.id)) }, onBack = back,
                inspectShapeID = route.inspectShapeId,
                onLiveCanvas = { page -> nav.navigate(LiveCanvasRoute(route.fileId, page)) })
        }
        composable<AssetsRoute> { entry ->
            val route = entry.toRoute<AssetsRoute>()
            val model = fileModel(nav, entry, route.fileId) ?: return@composable
            FileAssetsScreen(model, onComponent = { board ->
                model.assets?.components?.firstOrNull { it.mainInstance?.id == board.id }?.let {
                    nav.navigate(ComponentRoute(route.fileId, it.id))
                }
            }, onBack = back)
        }
        composable<ComponentRoute> { entry ->
            val route = entry.toRoute<ComponentRoute>()
            val model = fileModel(nav, entry, route.fileId) ?: return@composable
            val board = model.assets?.components?.firstOrNull { it.id == route.componentId }?.mainInstance ?: return@composable
            BoardDetailScreen(model, board.id, board.pageID, component = board,
                onPlay = { nav.navigate(PrototypeRoute(route.fileId, it.pageID)) }, onBack = back)
        }
        composable<CanvasRoute> { entry ->
            val route = entry.toRoute<CanvasRoute>()
            val model = fileModel(nav, entry, route.fileId) ?: return@composable
            PageCanvasScreen(model, route.pageId, onPlay = { page -> nav.navigate(PrototypeRoute(route.fileId, page)) }, onBack = back,
                onLiveCanvas = { page -> nav.navigate(LiveCanvasRoute(route.fileId, page)) })
        }
        composable<LiveCanvasRoute> { entry ->
            val route = entry.toRoute<LiveCanvasRoute>()
            val model = fileModel(nav, entry, route.fileId) ?: return@composable
            val origin = remember { nav.previousBackStackEntry?.destination }
            PenpotCanvasScreen(model, route.pageId, onClose = back, nativeView = when {
                origin == null -> null
                origin.hasRoute<BoardRoute>() -> CanvasNativeView.Board
                origin.hasRoute<CanvasRoute>() -> CanvasNativeView.Page { page ->
                    // Another page is another canvas.
                    if (page == route.pageId) back()
                    else nav.navigate(CanvasRoute(route.fileId, page)) { popUpTo<CanvasRoute> { inclusive = true } }
                }
                // An empty file has nothing else to show.
                else -> null
            })
        }
        composable<PrototypeRoute> { entry ->
            val route = entry.toRoute<PrototypeRoute>()
            val model = fileModel(nav, entry, route.fileId) ?: return@composable
            PrototypePlayerScreen(model, route.pageId, route.boardId, onBack = back)
        }
    }
}

/**
 * Opens the link the app was handed ([AppState.open]) once the teams are in: its team, then
 * its file over it, so going back leads through the team. Only while these screens' account
 * is the active one and on the link's server: during a switch the next account is set up while
 * these screens are still there, and they would take the link along when they go.
 */
@Composable
private fun OpensPendingLink(nav: NavHostController) {
    val appState = ViewerApp.instance.appState
    val accountID = remember { appState.accountID }
    val stack by nav.currentBackStack.collectAsState()
    val teams = stack.firstOrNull { it.destination.hasRoute<TeamsRoute>() }?.let { ViewModelProvider(it)[TeamsModel::class.java] }
    val link = appState.pendingLink
    val ready = teams?.loaded == true && appState.phase == AppState.Phase.Authenticated && appState.accountID == accountID
    LaunchedEffect(link, ready) {
        if (link == null || teams == null || !ready) return@LaunchedEffect
        val account = appState.accounts.firstOrNull { it.id == accountID } ?: return@LaunchedEffect
        if (!StoredAccount.sameServer(account.server, link.server)) return@LaunchedEffect
        appState.pendingLink = null
        nav.popBackStack(TeamsRoute, inclusive = false)
        teams.teams.firstOrNull { it.id == link.teamID }?.let { nav.navigate(TeamRoute(it.id, it.name, it.isDefault == true)) }
        link.fileID?.let { nav.navigate(FileRoute(it, "", link.projectID, link.teamID, link.url)) }
    }
}

/** The file's model, kept by the file screen under [entry] (the nearest one of that file). */
@Composable
private fun fileModel(nav: NavHostController, entry: NavBackStackEntry, fileId: String): FileViewerModel? {
    val owner = remember(entry) {
        nav.currentBackStack.value.lastOrNull { candidate ->
            candidate.destination.hasRoute<FileRoute>() && candidate.toRoute<FileRoute>().fileId == fileId
        }
    } ?: return null
    return viewModel(owner, key = "file-$fileId") { FileViewerModel(fileId, "", null) }
}
