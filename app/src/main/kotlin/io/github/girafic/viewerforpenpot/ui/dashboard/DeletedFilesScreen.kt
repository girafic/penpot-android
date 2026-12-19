package io.github.girafic.viewerforpenpot.ui.dashboard

import io.github.girafic.viewerforpenpot.ui.viewer.ReadableWidth
import io.github.girafic.viewerforpenpot.ui.viewer.readableListPadding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.DeletedFile
import io.github.girafic.viewerforpenpot.model.Project
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.deletedFiles
import io.github.girafic.viewerforpenpot.net.permanentlyDeleteFiles
import io.github.girafic.viewerforpenpot.net.restoreDeletedFiles
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ConfirmDialog
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotLabel
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.relativeDate
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * A team's trash, as the web dashboard's "Recently deleted" (the iOS app's
 * `DeletedFilesView`): deleted files by project, restorable until their permanent deletion
 * (touch and hold a file). Restoring a file restores its project too, on the server.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeletedFilesScreen(teamID: String, onBack: (() -> Unit)?) {
    val appState = ViewerApp.instance.appState
    val client = appState.client
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf<List<DeletedFile>>(emptyList()) }
    var projects by remember { mutableStateOf<List<Project>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<Throwable?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<DeletedFile?>(null) }
    LaunchedEffect(attempt) {
        client ?: return@LaunchedEffect
        loading = true
        loadError = null
        try {
            val all = async { client.projects(teamID) }
            files = client.deletedFiles(teamID)
            projects = all.await()
        } catch (failure: PenpotError.Unauthorized) {
            appState.logout()
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            loadError = failure
        }
        loading = false
    }
    fun act(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
                attempt += 1
            } catch (failure: PenpotError.Unauthorized) {
                appState.logout()
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                actionError = context.errorMessage(failure)
            }
        }
    }
    // By project, in the server's order (most recently changed first). Deleted projects
    // without files to restore are left out: nothing restores them.
    val groups = files.groupBy { it.projectId.orEmpty() }.toList()

    PenpotScaffold(stringResource(R.string.recently_deleted), subtitle = appState.accountSubtitle, onBack = onBack) { padding ->
        when {
            loading && groups.isEmpty() -> LoadingView(Modifier.padding(padding), stringResource(R.string.loading_deleted_files))
            loadError != null && groups.isEmpty() -> ErrorStateView(context.errorMessage(loadError!!), Modifier.padding(padding)) { attempt += 1 }
            groups.isEmpty() -> EmptyStateView(
                stringResource(R.string.no_deleted_items), AppIcon.Delete, Modifier.padding(padding),
                description = stringResource(R.string.deleted_files_can_be_restored_here_for_a_limited_time),
            )
            else -> PullToRefreshBox(loading, { attempt += 1 }, Modifier.padding(padding)) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = readableListPadding(maxWidth, ReadableWidth.List), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(groups, key = { it.first }) { (projectID, group) ->
                            val project = projects.firstOrNull { it.id == projectID }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                PenpotLabel(when {
                                    project == null -> stringResource(R.string.project)
                                    project.isDefaultProject -> stringResource(R.string.drafts)
                                    else -> project.name
                                })
                                PenpotCard {
                                    group.forEachIndexed { index, file ->
                                        if (index > 0) PenpotCardDivider()
                                        ContextMenuBox(onClick = {}, menu = { dismiss ->
                                            MenuItem(stringResource(R.string.restore), AppIcon.Restore, {
                                                dismiss()
                                                act { client?.restoreDeletedFiles(teamID, listOf(file.id)) }
                                            })
                                            MenuItem(stringResource(R.string.delete_forever), AppIcon.Delete, { dismiss(); deleting = file }, destructive = true)
                                        }) {
                                            PenpotCardRow {
                                                Column {
                                                    Text(file.name)
                                                    Text(stringResource(R.string.will_be_permanently_deleted_x, relativeDate(file.willBeDeletedAt)),
                                                        style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleting?.let { file ->
        ConfirmDialog(stringResource(R.string.delete_forever), stringResource(R.string.x_will_be_permanently_deleted_this_cannot_be_undone, file.name),
            stringResource(R.string.delete_forever), onConfirm = {
                deleting = null
                act { client?.permanentlyDeleteFiles(teamID, listOf(file.id)) }
            }, onDismiss = { deleting = null })
    }
    ErrorDialog(actionError) { actionError = null }
}
