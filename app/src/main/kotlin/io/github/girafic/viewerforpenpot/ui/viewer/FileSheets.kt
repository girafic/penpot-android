package io.github.girafic.viewerforpenpot.ui.viewer

import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.model.Board
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.FileSnapshot
import io.github.girafic.viewerforpenpot.model.FileStats
import io.github.girafic.viewerforpenpot.model.PenpotShareLink
import io.github.girafic.viewerforpenpot.model.SnapshotGroup
import io.github.girafic.viewerforpenpot.model.TeamMember
import io.github.girafic.viewerforpenpot.model.TeamRole
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.createFileSnapshot
import io.github.girafic.viewerforpenpot.net.createShareLink
import io.github.girafic.viewerforpenpot.net.deleteFileSnapshot
import io.github.girafic.viewerforpenpot.net.deleteShareLink
import io.github.girafic.viewerforpenpot.net.fileSnapshots
import io.github.girafic.viewerforpenpot.net.fileStats
import io.github.girafic.viewerforpenpot.net.restoreFileSnapshot
import io.github.girafic.viewerforpenpot.net.shareURL
import io.github.girafic.viewerforpenpot.net.updateFileSnapshot
import io.github.girafic.viewerforpenpot.net.viewOnlyBundle
import io.github.girafic.viewerforpenpot.ui.auth.BusyPrimaryButton
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.ButtonSize
import io.github.girafic.viewerforpenpot.ui.components.ConfirmDialog
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotAvatar
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotLabel
import io.github.girafic.viewerforpenpot.ui.components.PenpotMenuPicker
import io.github.girafic.viewerforpenpot.ui.components.PenpotSheet
import io.github.girafic.viewerforpenpot.ui.components.TextInputDialog
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.relativeDate
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** What a sheet that loads one thing shows. */
private sealed interface SheetPhase<out T> {
    data object Loading : SheetPhase<Nothing>
    data class Ready<T>(val value: T) : SheetPhase<T>
    data class Failed(val error: Throwable) : SheetPhase<Nothing>

    /** The server predates the command. */
    data object Unsupported : SheetPhase<Nothing>
}

/** Loads [fetch] for a sheet: a 401 signs out, an unknown command means an older server. */
private suspend fun <T> loadPhase(fetch: suspend () -> T): SheetPhase<T> = try {
    SheetPhase.Ready(fetch())
} catch (failure: PenpotError.Unauthorized) {
    ViewerApp.instance.appState.logout()
    SheetPhase.Loading
} catch (failure: PenpotError) {
    if (failure.isUnknownCommand) SheetPhase.Unsupported else SheetPhase.Failed(failure)
} catch (failure: kotlinx.coroutines.CancellationException) {
    throw failure
} catch (failure: Exception) {
    SheetPhase.Failed(failure)
}

/** A section title above a card. */
@Composable
private fun Section(title: String, rows: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PenpotLabel(title)
        PenpotCard { rows() }
    }
}

@Composable
private fun CountRow(title: String, count: Int?) {
    PenpotCardRow(trailing = { Text(NumberFormat.getIntegerInstance().format(count ?: 0), color = Penpot.colors.secondaryText) }) {
        Text(title)
    }
}

// File info

/**
 * A file's numbers from `get-file-stats` (the iOS app's `FileInfoSheet`): pages, layers by
 * type, assets, libraries and the last change. Counts only, so cheap even for huge files;
 * servers before Penpot 2.17 have none.
 */
@Composable
fun FileInfoSheet(
    fileID: String,
    fileName: String,
    /** The file for its "Available Offline" switch, under whatever the statistics do: it works without a connection. */
    file: io.github.girafic.viewerforpenpot.model.FileListItem? = null,
    onDismiss: () -> Unit,
) {
    val client = ViewerApp.instance.appState.client
    var phase by remember { mutableStateOf<SheetPhase<FileStats>>(SheetPhase.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        if (client != null) phase = loadPhase { client.fileStats(fileID) }
    }
    PenpotSheet(
        stringResource(R.string.file_info), onDismiss,
        bottomBar = {
            if (file != null) androidx.compose.foundation.layout.Column {
                io.github.girafic.viewerforpenpot.ui.dashboard.FavoriteToggleBar(file)
                io.github.girafic.viewerforpenpot.ui.offline.OfflineToggleBar(file)
            }
        },
    ) { padding ->
        when (val current = phase) {
            SheetPhase.Loading -> LoadingView(Modifier.padding(padding))
            is SheetPhase.Failed -> ErrorStateView(LocalContext.current.errorMessage(current.error), Modifier.padding(padding)) { attempt += 1 }
            SheetPhase.Unsupported -> EmptyStateView(
                stringResource(R.string.file_info_unavailable), AppIcon.Info, Modifier.padding(padding),
                description = stringResource(R.string.this_penpot_server_doesn_t_support_file_statistics_requires),
            )
            is SheetPhase.Ready -> {
                val stats = current.value
                LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    item { Text(fileName, style = workSans(TextRole.Title3, FontWeight.Bold)) }
                    item {
                        Section(stringResource(R.string.contents)) {
                            CountRow(stringResource(R.string.pages), stats.pageCount)
                            PenpotCardDivider()
                            CountRow(stringResource(R.string.layers), stats.shapeCounts?.total)
                            PenpotCardDivider()
                            CountRow(stringResource(R.string.components), stats.componentCount)
                            PenpotCardDivider()
                            CountRow(stringResource(R.string.colors), stats.colorCount)
                            PenpotCardDivider()
                            CountRow(stringResource(R.string.typographies), stats.typographyCount)
                        }
                    }
                    if (stats.layerTypes.isNotEmpty()) item {
                        Section(stringResource(R.string.layers_by_type)) {
                            stats.layerTypes.forEachIndexed { index, (type, count) ->
                                if (index > 0) PenpotCardDivider()
                                CountRow(layerTypeName(type), count)
                            }
                        }
                    }
                    item {
                        Section(stringResource(R.string.libraries)) {
                            CountRow(stringResource(R.string.connected_libraries), stats.libraryCount)
                            // Only a shared library has any; zero for every other file.
                            val referencedBy = stats.referencedByCount ?: 0
                            if (referencedBy > 0) {
                                PenpotCardDivider()
                                CountRow(stringResource(R.string.files_using_this_library), referencedBy)
                            }
                        }
                    }
                    item {
                        Section(stringResource(R.string.details)) {
                            PenpotCardRow(trailing = { Text(relativeDate(stats.updatedAt), color = Penpot.colors.secondaryText) }) {
                                Text(stringResource(R.string.last_modified))
                            }
                            stats.revn?.let { revn ->
                                PenpotCardDivider()
                                CountRow(stringResource(R.string.revision), revn)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Penpot's own names for its shape types (a board is a `frame` inside). */
@Composable
private fun layerTypeName(type: String): String = when (type) {
    "frame" -> stringResource(R.string.boards)
    "rect" -> stringResource(R.string.rectangles)
    "circle" -> stringResource(R.string.ellipses)
    "text" -> stringResource(R.string.texts)
    "path" -> stringResource(R.string.paths)
    "group" -> stringResource(R.string.groups)
    "bool" -> stringResource(R.string.boolean_groups)
    "image" -> stringResource(R.string.images)
    "svgRaw", "svg-raw" -> stringResource(R.string.svgs)
    else -> type
}

// Versions

/**
 * A file's version history, as the web workspace's History tab (the iOS app's
 * `VersionsSheet`): named versions one by one (author, label, lock), autosaves bundled per
 * day; save, rename, pin, restore and delete, in a row's menu (touch and hold). Servers
 * before Penpot 2.4 have none. [onRestored] reloads the file.
 */
@Composable
fun VersionsSheet(
    fileID: String,
    teamID: String?,
    onRestored: () -> Unit,
    /** What a board of the file now is drawn with: a version's preview compares with it. */
    currentContext: (Board) -> RenderContext? = { null },
    onDismiss: () -> Unit,
) {
    val appState = ViewerApp.instance.appState
    val client = appState.client
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = LocalConfiguration.current.locales[0]
    var phase by remember { mutableStateOf<SheetPhase<Unit>>(SheetPhase.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    var snapshots by remember { mutableStateOf<List<FileSnapshot>>(emptyList()) }
    var members by remember { mutableStateOf<Map<String, TeamMember>>(emptyMap()) }
    /** Only what the screen offers: the server checks the rights itself (a 404 `object-not-found`). */
    var canEdit by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf<FileSnapshot?>(null) }
    var deleting by remember { mutableStateOf<FileSnapshot?>(null) }
    var renaming by remember { mutableStateOf<FileSnapshot?>(null) }
    var retrying by remember { mutableStateOf<FileSnapshot?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var previewing by remember { mutableStateOf<FileSnapshot?>(null) }
    var expandedDays by remember { mutableStateOf(emptySet<String>()) }
    val dateTime = remember(locale) { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale) }
    val date = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    val time = remember(locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
    fun format(formatter: DateTimeFormatter, instant: Instant) = formatter.format(instant.atZone(ZoneId.systemDefault()))

    LaunchedEffect(attempt) {
        client ?: return@LaunchedEffect
        phase = loadPhase {
            snapshots = client.fileSnapshots(fileID)
            if (teamID != null && members.isEmpty()) {
                // Authors' avatars and the edit gate; a failure only loses those.
                val team = runCatching { client.teamMembers(teamID) }.getOrDefault(emptyList())
                members = team.associateBy { it.profileId ?: it.id }
                val me = team.firstOrNull { member ->
                    val myID = appState.profile?.id
                    (myID != null && (member.id == myID || member.profileId == myID)) ||
                        (appState.lastEmail != null && member.email.equals(appState.lastEmail, ignoreCase = true))
                }
                if (me != null) canEdit = me.role != TeamRole.VIEWER
            }
        }
    }
    /** Mutation answers differ between servers and are never trusted: the list comes again. */
    suspend fun refetch() {
        client?.let { runCatching { it.fileSnapshots(fileID) }.onSuccess { snapshots = it } }
    }
    fun act(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (failure: PenpotError.Unauthorized) {
                appState.logout()
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                actionError = context.errorMessage(failure)
            }
        }
    }
    fun restoreNow(snapshot: FileSnapshot) {
        scope.launch {
            try {
                client?.restoreFileSnapshot(fileID, snapshot.id)
                // The sheet stays: the backup of the state before shows up as a new autosave.
                refetch()
                onRestored()
            } catch (failure: PenpotError) {
                when {
                    failure is PenpotError.Unauthorized -> appState.logout()
                    failure.serverErrorCode == "file-modified" || failure.serverErrorCode == "file-locked" -> retrying = snapshot
                    else -> actionError = context.errorMessage(failure)
                }
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                actionError = context.errorMessage(failure)
            }
        }
    }
    fun displayName(snapshot: FileSnapshot) = snapshot.label?.takeIf { it.isNotEmpty() } ?: relativeDate(snapshot.createdAt, locale)
    /** What Penpot's preview banner calls a version: its name, or "Autosaved" and the date. */
    fun previewTitle(snapshot: FileSnapshot) =
        if (snapshot.isUserVersion) displayName(snapshot) else context.getString(R.string.autosaved_x, format(dateTime, snapshot.sortKey))

    PenpotSheet(stringResource(R.string.versions), onDismiss) { padding ->
        when (val current = phase) {
            SheetPhase.Loading -> LoadingView(Modifier.padding(padding))
            is SheetPhase.Failed -> ErrorStateView(context.errorMessage(current.error), Modifier.padding(padding)) { attempt += 1 }
            SheetPhase.Unsupported -> EmptyStateView(
                stringResource(R.string.version_history_unavailable), AppIcon.History, Modifier.padding(padding),
                description = stringResource(R.string.this_penpot_server_doesn_t_support_version_history_requires),
            )
            is SheetPhase.Ready -> {
                val groups = SnapshotGroup.build(snapshots)
                LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (canEdit) item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            BusyPrimaryButton(stringResource(R.string.save_version), saving, !saving) {
                                saving = true
                                act {
                                    try {
                                        val id = client?.createFileSnapshot(fileID, format(dateTime, Instant.now()))
                                        refetch()
                                        // As on the web, a version just saved is named at once.
                                        renaming = snapshots.firstOrNull { it.id == id }
                                    } finally {
                                        saving = false
                                    }
                                }
                            }
                            Text(stringResource(R.string.saves_the_current_state_of_the_file_as_a_named_version),
                                style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
                        }
                    }
                    item {
                        PenpotCard {
                            if (groups.isEmpty()) {
                                PenpotCardRow { Text(stringResource(R.string.no_versions_have_been_saved_for_this_file), color = Penpot.colors.secondaryText) }
                            }
                            groups.forEachIndexed { index, group ->
                                if (index > 0) PenpotCardDivider()
                                when (group) {
                                    is SnapshotGroup.Version -> {
                                        val snapshot = group.snapshot
                                        val author = members[snapshot.profileId.orEmpty()]
                                        val lockedByOther = snapshot.lockedBy != null && snapshot.lockedBy != appState.profile?.id
                                        ContextMenuBox(
                                            onClick = { previewing = snapshot },
                                            menu = { dismiss ->
                                                MenuItem(stringResource(R.string.preview_version), AppIcon.Shown, { dismiss(); previewing = snapshot })
                                                if (canEdit) MenuItem(stringResource(R.string.restore), AppIcon.Restore, { dismiss(); restoring = snapshot })
                                                if (canEdit) MenuItem(stringResource(R.string.rename_version), AppIcon.Edit, { dismiss(); renaming = snapshot })
                                                if (canEdit && !lockedByOther) {
                                                    MenuItem(stringResource(R.string.delete), AppIcon.Delete, { dismiss(); deleting = snapshot }, destructive = true)
                                                }
                                            },
                                        ) {
                                            PenpotCardRow(showsChevron = true, trailing = {
                                                if (snapshot.lockedBy != null) {
                                                    PenpotIcon(AppIcon.Lock, stringResource(R.string.locked_version), size = 14.dp, tint = Penpot.colors.secondaryText)
                                                }
                                            }) {
                                                PenpotAvatar(author?.photoId, client?.baseURL?.toString(), size = 28.dp, initials = author?.displayName)
                                                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                                                    Text(displayName(snapshot), style = workSans(TextRole.Subheadline), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(relativeDate(snapshot.createdAt, locale), style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
                                                }
                                            }
                                        }
                                    }
                                    is SnapshotGroup.Autosaves -> {
                                        val expanded = group.id in expandedDays
                                        PenpotCardRow(onClick = { expandedDays = if (expanded) expandedDays - group.id else expandedDays + group.id },
                                            showsChevron = false, trailing = {
                                                PenpotIcon(AppIcon.ChevronRight, null, Modifier.rotate(if (expanded) 90f else 0f), size = 14.dp,
                                                    tint = Penpot.colors.secondaryText)
                                            }) {
                                            Column {
                                                Text(stringResource(R.string.autosaved_versions), style = workSans(TextRole.Subheadline))
                                                Text(group.items.firstOrNull()?.let { format(date, it.sortKey) }.orEmpty(),
                                                    style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
                                            }
                                        }
                                        if (expanded) {
                                            for (snapshot in group.items) {
                                                ContextMenuBox(
                                                    onClick = { previewing = snapshot },
                                                    menu = { dismiss ->
                                                        MenuItem(stringResource(R.string.preview_version), AppIcon.Shown, { dismiss(); previewing = snapshot })
                                                        if (canEdit) MenuItem(stringResource(R.string.restore), AppIcon.Restore, { dismiss(); restoring = snapshot })
                                                        if (canEdit) MenuItem(stringResource(R.string.pin_as_version), AppIcon.Pin, {
                                                            dismiss()
                                                            // The server makes it the user's and clears its expiry.
                                                            act {
                                                                client?.updateFileSnapshot(fileID, snapshot.id, format(dateTime, snapshot.sortKey))
                                                                refetch()
                                                            }
                                                        })
                                                    },
                                                ) {
                                                    // The time of day: the group carries the date.
                                                    Text(format(time, snapshot.sortKey), Modifier.fillMaxWidth().padding(start = 28.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                                                        style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText)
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

    previewing?.let { snapshot ->
        VersionPreview(
            fileID, teamID, snapshot, previewTitle(snapshot), currentContext, canRestore = canEdit,
            // The preview asked already: straight to the restore.
            onRestore = { restoreNow(snapshot) },
            onDismiss = { previewing = null },
        )
    }
    restoring?.let { snapshot ->
        ConfirmDialog(
            stringResource(R.string.restore_this_version), stringResource(R.string.the_file_s_current_content_will_be_replaced_by_this_version),
            stringResource(R.string.restore),
            onConfirm = {
                restoring = null
                restoreNow(snapshot)
            },
            onDismiss = { restoring = null },
        )
    }
    retrying?.let { snapshot ->
        ConfirmDialog(
            stringResource(R.string.file_busy), stringResource(R.string.the_file_was_modified_while_restoring_try_again),
            stringResource(R.string.retry),
            onConfirm = {
                retrying = null
                restoring = snapshot
            },
            onDismiss = { retrying = null }, destructive = false,
        )
    }
    deleting?.let { snapshot ->
        ConfirmDialog(
            stringResource(R.string.delete_version), stringResource(R.string.the_version_x_will_be_deleted, displayName(snapshot)),
            stringResource(R.string.delete),
            onConfirm = {
                deleting = null
                act {
                    client?.deleteFileSnapshot(fileID, snapshot.id)
                    refetch()
                }
            },
            onDismiss = { deleting = null },
        )
    }
    renaming?.let { snapshot ->
        TextInputDialog(
            stringResource(R.string.rename_version), stringResource(R.string.save),
            onConfirm = { text ->
                renaming = null
                val label = text.trim()
                if (label.isNotEmpty()) act {
                    client?.updateFileSnapshot(fileID, snapshot.id, label)
                    refetch()
                }
            },
            onDismiss = { renaming = null }, initial = snapshot.label.orEmpty(), placeholder = stringResource(R.string.name),
        )
    }
    ErrorDialog(actionError) { actionError = null }
}

// Share links

/**
 * A file's public share links (the iOS app's `ShareLinksSheet`): a new one with the web
 * dialog's options (who may comment, who may inspect), copying or sharing one, revoking it
 * from its menu. A link shares every page, as the web dialog does by default.
 * [fallbackPageIDs] stand in when the bundle's page list can't be read.
 */
@Composable
fun ShareLinksSheet(fileID: String, fallbackPageIDs: List<String>, onDismiss: () -> Unit) {
    val appState = ViewerApp.instance.appState
    val client = appState.client
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf<SheetPhase<Unit>>(SheetPhase.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    var links by remember { mutableStateOf<List<PenpotShareLink>>(emptyList()) }
    var pageIDs by remember { mutableStateOf<List<String>>(emptyList()) }
    var whoComment by remember { mutableStateOf("team") }
    var whoInspect by remember { mutableStateOf("team") }
    var creating by remember { mutableStateOf(false) }
    var copiedID by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<PenpotShareLink?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(attempt) {
        client ?: return@LaunchedEffect
        phase = loadPhase {
            val bundle = client.viewOnlyBundle(fileID)
            links = bundle.shareLinks.orEmpty()
            pageIDs = bundle.pageIDs.ifEmpty { fallbackPageIDs }
        }
    }
    LaunchedEffect(copiedID) {
        if (copiedID == null) return@LaunchedEffect
        delay(2_000)
        copiedID = null
    }
    fun url(link: PenpotShareLink) = client?.shareURL(fileID, link.pages?.firstOrNull() ?: pageIDs.firstOrNull(), link.id)
    val audiences = listOf("team" to stringResource(R.string.only_team_members), "all" to stringResource(R.string.all_users))
    val canComment = stringResource(R.string.can_comment)
    val canInspect = stringResource(R.string.can_inspect_code)

    PenpotSheet(stringResource(R.string.share_links), onDismiss) { padding ->
        when (val current = phase) {
            SheetPhase.Loading -> LoadingView(Modifier.padding(padding))
            is SheetPhase.Failed -> ErrorStateView(context.errorMessage(current.error), Modifier.padding(padding)) { attempt += 1 }
            SheetPhase.Unsupported -> ErrorStateView(context.errorMessage(PenpotError.InvalidResponse), Modifier.padding(padding)) { attempt += 1 }
            is SheetPhase.Ready -> LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PenpotCard {
                            PenpotCardRow(trailing = { PenpotMenuPicker(whoComment, audiences, { whoComment = it }) }) { Text(canComment) }
                            PenpotCardDivider()
                            PenpotCardRow(trailing = { PenpotMenuPicker(whoInspect, audiences, { whoInspect = it }) }) { Text(canInspect) }
                        }
                        BusyPrimaryButton(stringResource(R.string.get_link), creating, !creating && pageIDs.isNotEmpty()) {
                            creating = true
                            scope.launch {
                                try {
                                    client?.createShareLink(fileID, whoComment, whoInspect, pageIDs)?.let { links = links + it }
                                } catch (failure: PenpotError.Unauthorized) {
                                    appState.logout()
                                } catch (failure: Exception) {
                                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                                    actionError = context.errorMessage(failure)
                                }
                                creating = false
                            }
                        }
                        Text(stringResource(R.string.anyone_with_the_link_can_view_this_file), style = workSans(TextRole.Caption),
                            color = Penpot.colors.secondaryText)
                    }
                }
                item {
                    Section(stringResource(R.string.share_links)) {
                        if (links.isEmpty()) {
                            PenpotCardRow { Text(stringResource(R.string.no_share_links_yet), color = Penpot.colors.secondaryText) }
                        }
                        links.forEachIndexed { index, link ->
                            if (index > 0) PenpotCardDivider()
                            ContextMenuBox(onClick = {}, menu = { dismiss ->
                                MenuItem(stringResource(R.string.delete), AppIcon.Delete, { dismiss(); deleting = link }, destructive = true)
                            }) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val comment = audiences.first { it.first == (if (link.allowsExternalComments) "all" else "team") }.second
                                    val inspect = audiences.first { it.first == (if (link.allowsExternalInspect) "all" else "team") }.second
                                    Text("$canComment: $comment · $canInspect: $inspect", style = workSans(TextRole.Subheadline))
                                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                                        PenpotButton(
                                            if (copiedID == link.id) stringResource(R.string.link_copied) else stringResource(R.string.copy_link),
                                            {
                                                url(link)?.let { address ->
                                                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newRawUri("", android.net.Uri.parse(address)))
                                                    copiedID = link.id
                                                }
                                            },
                                            role = ButtonRole.Ghost, size = ButtonSize.Compact, icon = AppIcon.Copy,
                                        )
                                        PenpotButton(stringResource(R.string.share), {
                                            url(link)?.let { address ->
                                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, address)
                                                context.startActivity(Intent.createChooser(send, null))
                                            }
                                        }, role = ButtonRole.Ghost, size = ButtonSize.Compact, icon = AppIcon.Share)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleting?.let { link ->
        ConfirmDialog(
            stringResource(R.string.delete_link), stringResource(R.string.the_link_will_stop_working_for_everyone), stringResource(R.string.delete),
            onConfirm = {
                deleting = null
                // Gone at once; back, with the error, when the server refuses.
                val before = links
                links = links.filter { it.id != link.id }
                scope.launch {
                    try {
                        client?.deleteShareLink(link.id)
                    } catch (failure: PenpotError.Unauthorized) {
                        appState.logout()
                    } catch (failure: Exception) {
                        if (failure is kotlinx.coroutines.CancellationException) throw failure
                        links = before
                        actionError = context.errorMessage(failure)
                    }
                }
            },
            onDismiss = { deleting = null },
        )
    }
    ErrorDialog(actionError) { actionError = null }
}
