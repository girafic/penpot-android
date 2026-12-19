package io.github.girafic.viewerforpenpot.ui.dashboard

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.model.PenpotDate
import io.github.girafic.viewerforpenpot.model.Project
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.searchFiles
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.ButtonSize
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.IconMenuButton
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.components.MenuDivider
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotField
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotLabel
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import kotlinx.coroutines.delay

/**
 * Recent search terms on the device, per team (the search is a team's): the latest first,
 * each once whatever its case, at most [MAX] of them.
 */
object SearchHistory {
    private const val MAX = 8
    private const val PREFIX = "search.history."

    private fun prefs(context: Context) = context.getSharedPreferences("search-history", Context.MODE_PRIVATE)

    fun entries(context: Context, teamID: String): List<String> =
        prefs(context).getString(PREFIX + teamID, null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()

    fun record(context: Context, term: String, teamID: String): List<String> {
        val trimmed = term.trim()
        if (trimmed.isEmpty()) return entries(context, teamID)
        val list = (listOf(trimmed) + entries(context, teamID).filterNot { it.equals(trimmed, ignoreCase = true) }).take(MAX)
        store(context, teamID, list)
        return list
    }

    fun remove(context: Context, term: String, teamID: String): List<String> =
        entries(context, teamID).filterNot { it == term }.also { store(context, teamID, it) }

    fun clear(context: Context, teamID: String) = prefs(context).edit().remove(PREFIX + teamID).apply()

    /** Every team's history, for logging out and a deleted account. */
    fun clearAll(context: Context) = prefs(context).edit().clear().apply()

    private fun store(context: Context, teamID: String, list: List<String>) =
        prefs(context).edit().putString(PREFIX + teamID, list.joinToString("\n")).apply()
}

/** Narrowing the results on the device: `search-files` knows only the term. */
data class SearchFilters(val projectID: String? = null, val librariesOnly: Boolean = false) {
    val isNarrowing: Boolean get() = projectID != null || librariesOnly

    fun apply(files: List<FileListItem>): List<FileListItem> = files.filter { file ->
        (projectID == null || file.projectId == projectID) && (!librariesOnly || file.isShared == true)
    }
}

/**
 * A team's file search (the iOS app's `TeamSearchView`): the field up top with the keyboard
 * at once, recent terms while it is empty, results narrowed by project or to shared
 * libraries. A term is kept when searched for and when a result opens.
 */
@Composable
fun TeamSearchScreen(teamID: String, onOpen: (FileListItem) -> Unit, onBack: (() -> Unit)?) {
    val appState = ViewerApp.instance.appState
    val context = LocalContext.current
    /** The team's projects: the results' captions and the project filter. */
    var projects by remember { mutableStateOf<List<Project>>(emptyList()) }
    LaunchedEffect(teamID) {
        appState.client?.let { client -> runCatching { client.projects(teamID) }.onSuccess { projects = it } }
    }
    var text by rememberSaveable { mutableStateOf("") }
    var filters by remember { mutableStateOf(SearchFilters()) }
    var history by remember { mutableStateOf(SearchHistory.entries(context, teamID)) }
    var results by remember { mutableStateOf<List<FileListItem>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val term = text.trim()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(term, attempt) {
        val client = appState.client ?: return@LaunchedEffect
        if (term.isEmpty()) {
            results = null
            error = null
            return@LaunchedEffect
        }
        // A new keystroke cancels this while it waits: the debounce.
        delay(350)
        searching = true
        try {
            // The server sends creation order without `teamId`: the team goes in (the viewer
            // needs it), newest change first.
            results = client.searchFiles(teamID, term).map { it.copy(teamId = teamID) }
                .sortedByDescending { PenpotDate.sortKey(it.modifiedAt) }
            error = null
        } catch (failure: PenpotError.Unauthorized) {
            appState.logout()
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            if (results == null) error = failure
        } finally {
            searching = false
        }
    }
    fun projectName(file: FileListItem): String? = projects.firstOrNull { it.id == file.projectId }?.let {
        if (it.isDefaultProject) context.getString(R.string.drafts) else it.name
    }

    PenpotScaffold(
        stringResource(R.string.search_files), subtitle = appState.accountSubtitle, onBack = onBack,
        actions = {
            IconMenuButton(if (filters.isNarrowing) AppIcon.FilterActive else AppIcon.Filter, stringResource(R.string.filter_results)) { dismiss ->
                MenuItem(stringResource(R.string.all_projects), null, { dismiss(); filters = filters.copy(projectID = null) },
                    checked = filters.projectID == null)
                for (project in projects) {
                    MenuItem(if (project.isDefaultProject) stringResource(R.string.drafts) else project.name, null,
                        { dismiss(); filters = filters.copy(projectID = project.id) }, checked = filters.projectID == project.id)
                }
                MenuDivider()
                MenuItem(stringResource(R.string.only_shared_libraries), null,
                    { dismiss(); filters = filters.copy(librariesOnly = !filters.librariesOnly) }, checked = filters.librariesOnly)
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PenpotField(
                text, { text = it }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
                placeholder = stringResource(R.string.search_files),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { history = SearchHistory.record(context, term, teamID) }),
            )
            if (searching && results != null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Penpot.colors.accent)
            val current = results
            Box(Modifier.weight(1f)) {
                when {
                    term.isEmpty() && history.isEmpty() -> EmptyStateView(stringResource(R.string.search_files), AppIcon.Search,
                        description = stringResource(R.string.find_files_across_this_team_s_projects_and_drafts))
                    term.isEmpty() -> LazyColumn(contentPadding = PaddingValues(16.dp)) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PenpotLabel(stringResource(R.string.recently_searched))
                                    Spacer(Modifier.weight(1f))
                                    TextButton({
                                        SearchHistory.clear(context, teamID)
                                        history = emptyList()
                                    }) { Text(stringResource(R.string.clear), color = Penpot.colors.accent) }
                                }
                                PenpotCard {
                                    history.forEachIndexed { index, entry ->
                                        if (index > 0) PenpotCardDivider()
                                        ContextMenuBox(onClick = {
                                            text = entry
                                            history = SearchHistory.record(context, entry, teamID)
                                        }, menu = { dismiss ->
                                            MenuItem(stringResource(R.string.delete), AppIcon.Delete, {
                                                dismiss()
                                                history = SearchHistory.remove(context, entry, teamID)
                                            }, destructive = true)
                                        }) {
                                            PenpotCardRow {
                                                PenpotIcon(AppIcon.Recent, null, size = 16.dp, tint = Penpot.colors.secondaryText)
                                                Text(entry, Modifier.padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    current == null && error != null -> ErrorStateView(context.errorMessage(error!!)) { attempt += 1 }
                    current == null -> LoadingView()
                    else -> {
                        val visible = filters.apply(current)
                        when {
                            visible.isNotEmpty() -> FilesList(visible, onOpen = { file ->
                                history = SearchHistory.record(context, term, teamID)
                                onOpen(file)
                            }, subtitle = ::projectName)
                            current.isEmpty() -> EmptyStateView(stringResource(R.string.no_results), AppIcon.Document,
                                description = stringResource(R.string.try_a_different_search_term))
                            // Matches exist, the filters hide them.
                            else -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                                EmptyStateView(stringResource(R.string.no_results), AppIcon.Document, Modifier.weight(1f, fill = false))
                                PenpotButton(stringResource(R.string.reset_filters), { filters = SearchFilters() },
                                    role = ButtonRole.Secondary, size = ButtonSize.Compact)
                            }
                        }
                    }
                }
            }
        }
    }
}
