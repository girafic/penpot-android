package io.github.girafic.viewerforpenpot.ui.dashboard

import io.github.girafic.viewerforpenpot.ui.viewer.ReadableWidth
import io.github.girafic.viewerforpenpot.ui.viewer.penpotReadableWidth
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.remember
import io.github.girafic.viewerforpenpot.net.createTeam
import io.github.girafic.viewerforpenpot.net.deleteTeam
import io.github.girafic.viewerforpenpot.net.renameTeam
import io.github.girafic.viewerforpenpot.net.updateTeamPhoto
import io.github.girafic.viewerforpenpot.ui.components.ConfirmDialog
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.TextInputDialog
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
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
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.model.Team
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import io.github.girafic.viewerforpenpot.ui.offline.OfflineFileCards
import io.github.girafic.viewerforpenpot.ui.offline.server
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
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

/** The server can't be reached: why, and another try. */
@Composable
private fun ConnectionNotice(message: String, onRetry: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        PenpotIcon(AppIcon.NoConnection, null, tint = Penpot.colors.iconGray)
        Text(message, Modifier.weight(1f), style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText)
        PenpotButton(stringResource(R.string.retry), onRetry, role = ButtonRole.Link)
    }
}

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

    /** The teams were asked for once (with whatever answer): a pending link can go now. */
    var loaded by mutableStateOf(false)
        private set

    init {
        reload()
    }

    fun reload() {
        viewModelScope.launch { load() }
    }

    suspend fun load() {
        val client = appState.client ?: return
        loading = true
        error = null
        try {
            teams = client.teams()
            // Online: the copies kept offline catch up (a 304 each when unchanged).
            ViewerApp.instance.offlineFiles.refresh(client, appState.accountID)
            teams.firstOrNull()?.let { appState.resolveProfileIfNeeded(it.id) }
            // Only the unread badge: a failure here mustn't blank the list.
            unreadThreads = runCatching { client.unreadCommentThreads(teams) }.getOrDefault(emptyList())
        } catch (failure: PenpotError.Unauthorized) {
            appState.logout()
        } catch (failure: Exception) {
            error = failure
        }
        loading = false
        loaded = true
    }
}

/** The dashboard: comments, files kept offline, and the teams (the iOS app's `TeamsView`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeamsScreen(
    onTeam: (Team) -> Unit,
    onSettings: () -> Unit,
    onComments: () -> Unit,
    onOffline: () -> Unit,
    onOpenFile: (FileListItem) -> Unit,
    onFavorites: () -> Unit = {},
    model: TeamsModel = viewModel(),
) {
    val appState = ViewerApp.instance.appState
    val offlineFiles = ViewerApp.instance.offlineFiles.files(appState.accountID, appState.client?.server)
    val scope = rememberCoroutineScope()
    val actions = rememberTeamActions(model)
    var showsOpenLink by remember { mutableStateOf(false) }
    PenpotScaffold(
        title = stringResource(R.string.dashboard),
        subtitle = appState.accountSubtitle,
        largeTitle = true,
        // The account's avatar leads, as in the iOS app; it opens the settings.
        leading = {
            Box(Modifier.padding(start = 12.dp, end = 4.dp)) {
                PenpotAvatar(
                    appState.profile?.photoId, appState.client?.baseURL?.toString()?.trimEnd('/'),
                    size = 36.dp, initials = appState.profile?.displayName ?: appState.lastEmail,
                    modifier = Modifier.clickable(onClick = onSettings),
                )
            }
        },
        actions = {
            PenpotIconButton(AppIcon.ExternalLink, stringResource(R.string.open_link), { showsOpenLink = true })
            PenpotIconButton(AppIcon.Add, stringResource(R.string.new_team), { actions.creating = true })
        },
    ) { padding ->
        val error = model.error
        when {
            model.loading && model.teams.isEmpty() -> LoadingView(Modifier.padding(padding), stringResource(R.string.loading_teams))
            // No server, but files kept offline: those, right away.
            error != null && model.teams.isEmpty() && offlineFiles.isNotEmpty() -> Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
                    .penpotReadableWidth(ReadableWidth.List),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ConnectionNotice(errorMessage(error)) { scope.launch { model.load() } }
                Text(stringResource(R.string.available_offline), Modifier.padding(horizontal = 4.dp),
                    style = workSans(TextRole.Footnote, FontWeight.Medium), color = Penpot.colors.secondaryText)
                OfflineFileCards(offlineFiles, onOpenFile)
            }
            error != null && model.teams.isEmpty() ->
                ErrorStateView(errorMessage(error), Modifier.padding(padding)) { scope.launch { model.load() } }
            model.teams.isEmpty() -> EmptyStateView(stringResource(R.string.no_teams), AppIcon.Teams, Modifier.padding(padding))
            else -> PullToRefreshBox(model.loading, { scope.launch { model.load() } }, Modifier.padding(padding)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
                        .penpotReadableWidth(ReadableWidth.List),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    PenpotCard {
                        PenpotCardRow(
                            onClick = onComments,
                            trailing = if (model.unreadThreads.isNotEmpty()) {
                                { Text("${model.unreadThreads.size}") }
                            } else null,
                        ) {
                            PenpotIcon(AppIcon.Comments, null, tint = Penpot.colors.iconGray)
                            Text(stringResource(R.string.comments))
                        }
                        PenpotCardDivider()
                        PenpotCardRow(
                            onClick = onOffline,
                            trailing = if (offlineFiles.isNotEmpty()) {
                                { Text("${offlineFiles.size}") }
                            } else null,
                        ) {
                            PenpotIcon(AppIcon.Offline, null, tint = Penpot.colors.iconGray)
                            Text(stringResource(R.string.offline))
                        }
                        PenpotCardDivider()
                        val favorites = ViewerApp.instance.favorites.list(appState.accountID).size
                        PenpotCardRow(onClick = onFavorites, trailing = if (favorites > 0) ({ Text("$favorites") }) else null) {
                            PenpotIcon(AppIcon.Star, null, tint = Penpot.colors.iconGray)
                            Text(stringResource(R.string.favorites))
                        }
                    }
                    PenpotCard {
                        model.teams.forEachIndexed { index, team ->
                            if (index > 0) PenpotCardDivider()
                            val isDefault = team.isDefault == true
                            // Rename and delete are hidden for the default team (the server
                            // refuses both); a photo needs admin or owner rights.
                            ContextMenuBox(
                                onClick = { onTeam(team) },
                                menu = if (isDefault) null else { dismiss -> TeamMenuItems(team, actions, dismiss) },
                            ) {
                                PenpotCardRow(showsChevron = true) {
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
    TeamActionDialogs(actions)
    if (showsOpenLink) {
        OpenLinkSheet(onDismiss = { showsOpenLink = false }) { link ->
            showsOpenLink = false
            appState.open(link)
        }
    }
}


/**
 * Creating a team, renaming and deleting one, changing its photo: the dashboard's team rows
 * and the wide dashboard's team selector offer the same, with the same dialogs.
 */
class TeamActions internal constructor(
    private val act: (suspend (io.github.girafic.viewerforpenpot.net.PenpotClient) -> Unit) -> Unit,
    private val pickPhoto: (Team) -> Unit,
) {
    var creating by mutableStateOf(false)
    var renaming by mutableStateOf<Team?>(null)
    var deleting by mutableStateOf<Team?>(null)
    var error by mutableStateOf<String?>(null)

    fun create(name: String) = act { it.createTeam(name) }
    fun rename(team: Team, name: String) = act { it.renameTeam(team.id, name) }
    fun delete(team: Team) = act { it.deleteTeam(team.id) }
    fun changePhoto(team: Team) = pickPhoto(team)
}

/** The team actions of [model]'s teams; they load the teams again when done. */
@Composable
fun rememberTeamActions(model: TeamsModel): TeamActions {
    val appState = ViewerApp.instance.appState
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var photoTeam by remember { mutableStateOf<Team?>(null) }
    var actions: TeamActions? = null
    val act: (suspend (io.github.girafic.viewerforpenpot.net.PenpotClient) -> Unit) -> Unit = { action ->
        appState.client?.let { client ->
            scope.launch {
                try {
                    action(client)
                    model.load()
                } catch (failure: PenpotError.Unauthorized) {
                    appState.logout()
                } catch (failure: Exception) {
                    actions?.error = context.errorMessage(failure)
                }
            }
        }
    }
    // Penpot's team photo: a real image type, re-encoded by the server; admins and owners only.
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val team = photoTeam
        photoTeam = null
        if (uri == null || team == null) return@rememberLauncherForActivityResult
        act { client ->
            val jpeg = withContext(Dispatchers.IO) {
                val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
            }
            client.updateTeamPhoto(team.id, jpeg, "image/jpeg", "team.jpg")
        }
    }
    return remember(model) {
        TeamActions(act) { team ->
            photoTeam = team
            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }.also { actions = it }
}

/** Rename, change the photo, delete: hidden for the default team, which the server keeps as it is. */
@Composable
fun TeamMenuItems(team: Team, actions: TeamActions, dismiss: () -> Unit) {
    if (team.isDefault == true) return
    MenuItem(stringResource(R.string.rename), AppIcon.Edit, { dismiss(); actions.renaming = team })
    if (team.permissions?.isAdminOrOwner == true) {
        MenuItem(stringResource(R.string.change_photo), AppIcon.Image, { dismiss(); actions.changePhoto(team) })
    }
    MenuItem(stringResource(R.string.delete), AppIcon.Delete, { dismiss(); actions.deleting = team }, destructive = true)
}

@Composable
fun TeamActionDialogs(actions: TeamActions) {
    if (actions.creating) {
        TextInputDialog(
            stringResource(R.string.new_team), stringResource(R.string.create),
            onConfirm = { name -> actions.create(name) }, onDismiss = { actions.creating = false },
            placeholder = stringResource(R.string.team_name), message = stringResource(R.string.enter_a_name_for_the_new_team),
        )
    }
    actions.renaming?.let { team ->
        TextInputDialog(
            stringResource(R.string.rename_team), stringResource(R.string.save),
            onConfirm = { name -> actions.rename(team, name) }, onDismiss = { actions.renaming = null },
            initial = team.name, placeholder = stringResource(R.string.name),
        )
    }
    actions.deleting?.let { team ->
        ConfirmDialog(
            stringResource(R.string.delete_team), stringResource(R.string.x_and_all_of_its_projects_and_files_will_be_deleted, team.name),
            stringResource(R.string.delete), onConfirm = { actions.delete(team) }, onDismiss = { actions.deleting = null },
        )
    }
    ErrorDialog(actions.error) { actions.error = null }
}
