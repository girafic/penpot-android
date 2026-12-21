package io.github.girafic.viewerforpenpot.ui.dashboard

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import io.github.girafic.viewerforpenpot.ui.offline.server
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.rememberLoader
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.viewer.WideLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.girafic.viewerforpenpot.ui.comments.CommentsInboxScreen
import io.github.girafic.viewerforpenpot.ui.settings.KeyboardShortcutsScreen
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
import io.github.girafic.viewerforpenpot.model.PenpotShortcut
import io.github.girafic.viewerforpenpot.ui.components.KeyboardShortcuts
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
object FavoritesRoute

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

/** A favorite: its file, or a board in it through a link to the board. */
fun NavController.openFavorite(favorite: io.github.girafic.viewerforpenpot.model.Favorite) {
    val board = favorite.board
    val server = ViewerApp.instance.appState.client?.server
    if (board == null || server == null) return openFile(favorite.file)
    val file = favorite.file
    navigate(FileRoute(file.id, file.name, file.projectId, file.teamId, io.github.girafic.viewerforpenpot.model.Favorite.boardLink(server, file, board)))
}

fun NavController.openProject(project: Project, teamID: String?) =
    navigate(ProjectFilesRoute(project.id, project.teamId ?: teamID, project.name, project.isDefaultProject))

/**
 * The signed-in app: the dashboard and everything pushed over it. On a wide screen (a tablet,
 * a foldable; the iOS app's split view) Penpot's dashboard sidebar sits beside it
 * ([DashboardSidebar]) and the dashboard's own screen is the section picked there; the sidebar
 * goes while a file is open, as Penpot leaves its dashboard for the file.
 */
@Composable
fun DashboardFlow() {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    val wide = WideLayout.windowWidth() >= DASHBOARD_SIDEBAR_LAYOUT
    val dashboard = rememberWideDashboard()
    OpensPendingLink(nav, if (wide) dashboard else null)
    val stack by nav.currentBackStack.collectAsState()
    val current = stack.lastOrNull()?.destination
    val inFile = current != null && FILE_ROUTES.any { current.hasRoute(it) }
    val teamsModel = stack.firstOrNull { it.destination.hasRoute<TeamsRoute>() }?.let { ViewModelProvider(it)[TeamsModel::class.java] }
    val showsSidebar = wide && !inFile && teamsModel != null && teamsModel.teams.isNotEmpty()
    // Penpot's dashboard shortcuts, where its sidebar is.
    val pick = { section: DashboardSection ->
        dashboard.select(section, null)
        nav.popBackStack(TeamsRoute, inclusive = false)
        Unit
    }
    KeyboardShortcuts(mapOf(
        PenpotShortcut.Search to { pick(DashboardSection.Search) },
        PenpotShortcut.Drafts to { pick(DashboardSection.Drafts) },
        PenpotShortcut.Libraries to { pick(DashboardSection.Libraries) },
    ), isActive = showsSidebar)
    Row(Modifier.fillMaxSize()) {
        if (showsSidebar && teamsModel != null) {
            WideDashboardSidebar(dashboard, teamsModel, nav, Modifier.width(DASHBOARD_SIDEBAR_WIDTH).fillMaxHeight())
            VerticalDivider(color = Penpot.colors.foreground.copy(alpha = 0.12f))
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
    NavHost(nav, startDestination = TeamsRoute) {
        composable<TeamsRoute> {
            val model: TeamsModel = viewModel()
            if (wide && model.teams.isNotEmpty()) {
                // The section the sidebar picked, without a way back: it is the dashboard.
                WideDashboardSection(dashboard, model, nav)
            } else {
                TeamsScreen(
                    onTeam = { team -> nav.navigate(TeamRoute(team.id, team.name, team.isDefault == true)) },
                    onSettings = { nav.navigate(SettingsRoute) },
                    onComments = { nav.navigate(CommentsRoute) },
                    onOffline = { nav.navigate(OfflineRoute) },
                    onFavorites = { nav.navigate(FavoritesRoute) },
                    onOpenFile = nav::openFile,
                    model = model,
                )
            }
        }
        composable<OfflineRoute> {
            io.github.girafic.viewerforpenpot.ui.offline.OfflineFilesScreen(onOpen = nav::openFile, onBack = back)
        }
        composable<FavoritesRoute> { FavoritesScreen(onOpen = nav::openFavorite, onBack = back) }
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
                SettingsPage.Shortcuts -> KeyboardShortcutsScreen(back)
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
    }
}

/**
 * Opens the link the app was handed ([AppState.open]) once the teams are in: its team, then
 * its file over it, so going back leads through the team. Only while these screens' account
 * is the active one and on the link's server: during a switch the next account is set up while
 * these screens are still there, and they would take the link along when they go.
 */
@Composable
private fun OpensPendingLink(nav: NavHostController, dashboard: WideDashboard?) {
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
        val team = teams.teams.firstOrNull { it.id == link.teamID }
        if (dashboard != null) {
            // The team is the sidebar's; the file opens beside it.
            team?.let { dashboard.teamID = it.id }
            if (team != null || !dashboard.section.isTeamSection) dashboard.select(DashboardSection.Projects, null)
        } else {
            team?.let { nav.navigate(TeamRoute(it.id, it.name, it.isDefault == true)) }
        }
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


/** The sidebar's width and the window width from which the dashboard has it (the iOS app's 700 pt). */
private val DASHBOARD_SIDEBAR_WIDTH = 300.dp
private val DASHBOARD_SIDEBAR_LAYOUT = 700.dp

/** A file's screens: the dashboard's sidebar steps aside for them. */
private val FILE_ROUTES = listOf(
    FileRoute::class, BoardRoute::class, CanvasRoute::class, PrototypeRoute::class, AssetsRoute::class,
    ComponentRoute::class, LiveCanvasRoute::class,
)

/** What the wide dashboard's sidebar has picked: a team and one of its sections, or the account's. */
class WideDashboard {
    var teamID by mutableStateOf<String?>(null)
    var section by mutableStateOf(DashboardSection.Projects)
        private set
    /** The pinned project of [DashboardSection.Project]. */
    var projectID by mutableStateOf<String?>(null)
        private set

    fun select(section: DashboardSection, projectID: String?) {
        this.section = section
        this.projectID = projectID
    }
}

/** Kept across rotation and the activity being made anew, as the screens below it are. */
@Composable
private fun rememberWideDashboard(): WideDashboard = rememberSaveable(saver = listSaver(
    save = { listOf(it.teamID.orEmpty(), it.section.name, it.projectID.orEmpty()) },
    restore = { saved ->
        WideDashboard().apply {
            teamID = saved[0].ifEmpty { null }
            select(DashboardSection.valueOf(saved[1]), saved[2].ifEmpty { null })
        }
    },
)) { WideDashboard() }

/** The sidebar of [dashboard], its team's overview loaded beside it. */
@Composable
private fun WideDashboardSidebar(dashboard: WideDashboard, model: TeamsModel, nav: NavHostController, modifier: Modifier) {
    val appState = ViewerApp.instance.appState
    val team = model.teams.firstOrNull { it.id == dashboard.teamID } ?: model.teams.firstOrNull()
    val overview = team?.let { rememberLoader("sidebar-team-${it.id}") { loadTeamOverview(it.id, it.isDefault == true) }.value }
    val actions = rememberTeamActions(model)
    var showsOpenLink by remember { mutableStateOf(false) }
    val offlineCount = ViewerApp.instance.offlineFiles.files(appState.accountID, appState.client?.server).size
    // Another pick is another dashboard: nothing pushed over the last one stays.
    val pick: () -> Unit = { nav.popBackStack(TeamsRoute, inclusive = false) }
    DashboardSidebar(
        model.teams, team, overview, dashboard.section, dashboard.projectID,
        unreadCount = model.unreadThreads.size, offlineCount = offlineCount, actions = actions,
        onSelectTeam = { item ->
            if (item.id != team?.id || !dashboard.section.isTeamSection) {
                dashboard.teamID = item.id
                dashboard.select(DashboardSection.Projects, null)
                pick()
            }
        },
        onSelect = { section, project ->
            dashboard.select(section, project)
            pick()
        },
        onOpenLink = { showsOpenLink = true },
        modifier = modifier,
    )
    TeamActionDialogs(actions)
    if (showsOpenLink) {
        OpenLinkSheet(onDismiss = { showsOpenLink = false }) { link ->
            showsOpenLink = false
            appState.open(link)
        }
    }
}

/** The section the sidebar picked, the dashboard's own screen on a wide screen. */
@Composable
private fun WideDashboardSection(dashboard: WideDashboard, model: TeamsModel, nav: NavHostController) {
    val team = model.teams.firstOrNull { it.id == dashboard.teamID } ?: model.teams.firstOrNull() ?: return
    val isDefault = team.isDefault == true
    val overview = rememberLoader("sidebar-team-${team.id}") { loadTeamOverview(team.id, isDefault) }
    key(team.id, dashboard.section, dashboard.projectID) {
        when (dashboard.section) {
            DashboardSection.Comments -> CommentsInboxScreen(onBack = null)
            DashboardSection.Offline -> io.github.girafic.viewerforpenpot.ui.offline.OfflineFilesScreen(onOpen = nav::openFile, onBack = null)
            DashboardSection.Favorites -> FavoritesScreen(onOpen = nav::openFavorite, onBack = null)
            DashboardSection.Settings -> SettingsScreen(onOpen = { nav.navigate(SettingsPageRoute(it.name)) }, onBack = null)
            DashboardSection.Search -> TeamSearchScreen(team.id, onOpen = nav::openFile, onBack = null)
            DashboardSection.Recent -> RecentFilesScreen(team.id, onOpen = nav::openFile, onBack = null)
            DashboardSection.Members -> MembersScreen(team.id, teamName(team.name, isDefault), onBack = null, onTeamLeft = {
                dashboard.teamID = null
                dashboard.select(DashboardSection.Projects, null)
                model.reload()
            })
            DashboardSection.Fonts -> FontsScreen(team.id, isDefault, onBack = null)
            DashboardSection.Libraries -> LibrariesScreen(team.id, onOpen = nav::openFile, onBack = null)
            DashboardSection.Templates -> TemplatesScreen(team.id, onBack = null)
            DashboardSection.Deleted -> DeletedFilesScreen(team.id, onBack = null)
            DashboardSection.Drafts, DashboardSection.Project -> {
                val project = overview.value?.let { value ->
                    if (dashboard.section == DashboardSection.Drafts) value.drafts else value.active.firstOrNull { it.id == dashboard.projectID }
                }
                if (project == null) {
                    LoadingView(Modifier.fillMaxSize(), stringResource(R.string.loading_projects))
                } else {
                    val title = if (project.isDefaultProject) stringResource(R.string.drafts) else project.name
                    ProjectFilesScreen(project.id, team.id, title, onOpen = nav::openFile, onBack = null)
                }
            }
            DashboardSection.Projects -> ProjectsScreen(team.id, onOpen = { nav.openProject(it, team.id) }, onBack = null)
        }
    }
}
