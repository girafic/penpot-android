package io.github.girafic.viewerforpenpot.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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
import io.github.girafic.viewerforpenpot.data.FilesLayout
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.deleteFile
import io.github.girafic.viewerforpenpot.net.duplicateFile
import io.github.girafic.viewerforpenpot.net.moveFiles
import io.github.girafic.viewerforpenpot.net.renameFile
import io.github.girafic.viewerforpenpot.net.setFileShared
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ConfirmDialog
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.TextInputDialog
import io.github.girafic.viewerforpenpot.ui.errorMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What a file's menu offers on a screen. */
enum class FileAction { Rename, Duplicate, Publish, Unpublish, Move, Delete }

/**
 * The dialogs and requests behind a file's long-press menu, shared by every file listing:
 * rename, duplicate, publish or unpublish as a library, move, delete. [reload] runs after
 * each change.
 */
@Stable
class FileActionsState(
    private val scope: CoroutineScope,
    private val context: android.content.Context,
    val reload: suspend () -> Unit,
) {
    var renaming by mutableStateOf<FileListItem?>(null)
    var deleting by mutableStateOf<FileListItem?>(null)
    var unpublishing by mutableStateOf<FileListItem?>(null)
    var moving by mutableStateOf<FileListItem?>(null)
    var error by mutableStateOf<String?>(null)

    fun run(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
                reload()
            } catch (failure: PenpotError.Unauthorized) {
                ViewerApp.instance.appState.logout()
            } catch (failure: Exception) {
                error = context.errorMessage(failure)
            }
        }
    }

    private val client get() = ViewerApp.instance.appState.client

    fun rename(file: FileListItem, name: String) = run { client?.renameFile(file.id, name) }
    fun duplicate(file: FileListItem) = run { client?.duplicateFile(file.id) }

    /** Publishes the file as a shared library: it stays in its project and joins Libraries. */
    fun publish(file: FileListItem) = run { client?.setFileShared(file.id, true) }

    /** Unpublishes it; its assets go into the files that use it. */
    fun unpublish(file: FileListItem) = run { client?.setFileShared(file.id, false) }
    fun delete(file: FileListItem) = run { client?.deleteFile(file.id) }
}

@Composable
fun rememberFileActions(reload: suspend () -> Unit): FileActionsState {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember { FileActionsState(scope, context, reload) }
}

/** The menu entries for [file]. */
@Composable
fun ColumnScope.FileMenu(file: FileListItem, state: FileActionsState, actions: Set<FileAction>, dismiss: () -> Unit) {
    fun pick(block: () -> Unit) = { dismiss(); block() }
    if (FileAction.Rename in actions) MenuItem(stringResource(R.string.rename), AppIcon.Edit, pick { state.renaming = file })
    if (FileAction.Duplicate in actions) MenuItem(stringResource(R.string.duplicate), AppIcon.Duplicate, pick { state.duplicate(file) })
    if (file.isShared == true) {
        if (FileAction.Unpublish in actions) {
            MenuItem(stringResource(R.string.unpublish_library), AppIcon.Unpublish, pick { state.unpublishing = file }, destructive = true)
        }
    } else if (FileAction.Publish in actions) {
        MenuItem(stringResource(R.string.add_as_shared_library), AppIcon.Library, pick { state.publish(file) })
    }
    if (FileAction.Move in actions) MenuItem(stringResource(R.string.move_to_project), AppIcon.Folder, pick { state.moving = file })
    if (FileAction.Delete in actions) {
        MenuItem(stringResource(R.string.delete), AppIcon.Delete, pick { state.deleting = file }, destructive = true)
    }
}

/**
 * The dialogs of [state]. [moveTargets] lists the projects a file can move to (the other
 * projects of its team).
 */
@Composable
fun FileActionDialogs(state: FileActionsState, moveTargets: (suspend (FileListItem) -> List<MoveTarget>)? = null) {
    state.renaming?.let { file ->
        TextInputDialog(
            title = stringResource(R.string.rename_file), confirmLabel = stringResource(R.string.save),
            initial = file.name, placeholder = stringResource(R.string.name),
            onConfirm = { state.rename(file, it) }, onDismiss = { state.renaming = null },
        )
    }
    state.deleting?.let { file ->
        ConfirmDialog(
            stringResource(R.string.delete_file), stringResource(R.string.x_will_be_moved_to_the_trash, file.name),
            stringResource(R.string.delete), onConfirm = { state.delete(file) }, onDismiss = { state.deleting = null },
        )
    }
    state.unpublishing?.let { file ->
        ConfirmDialog(
            stringResource(R.string.unpublish_library), stringResource(R.string.x_will_stop_being_a_shared_library, file.name),
            stringResource(R.string.unpublish), onConfirm = { state.unpublish(file) }, onDismiss = { state.unpublishing = null },
        )
    }
    val moving = state.moving
    if (moving != null && moveTargets != null) {
        MoveSheet(
            title = stringResource(R.string.move_to_project),
            load = { moveTargets(moving) },
            onSelect = { target ->
                ViewerApp.instance.appState.client?.moveFiles(listOf(moving.id), target.id)
                state.reload()
            },
            onDismiss = { state.moving = null },
        )
    }
    ErrorDialog(state.error) { state.error = null }
}

/**
 * Files as cards in a grid or as rows, by the user's layout setting; a tap opens one, a long
 * press shows [menu].
 */
@Composable
fun FilesList(
    files: List<FileListItem>,
    onOpen: (FileListItem) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    subtitle: (FileListItem) -> String? = { null },
    /** A fixed layout instead of the user's setting (recent files are always rows). */
    layout: FilesLayout = ViewerApp.instance.settings.filesLayout,
    menu: (@Composable ColumnScope.(FileListItem, () -> Unit) -> Unit)? = null,
) {
    val itemMenu: (FileListItem) -> (@Composable ColumnScope.(() -> Unit) -> Unit)? = { file ->
        menu?.let { m -> { dismiss -> m(file, dismiss) } }
    }
    when (layout) {
        FilesLayout.Grid -> LazyVerticalGrid(
            GridCells.Adaptive(150.dp), modifier.fillMaxSize(), contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(files, key = { it.id }) { file ->
                ContextMenuBox(onClick = { onOpen(file) }, menu = itemMenu(file)) { FileCard(file) }
            }
        }
        FilesLayout.List -> LazyColumn(
            modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(files, key = { it.id }) { file ->
                ContextMenuBox(onClick = { onOpen(file) }, menu = itemMenu(file)) { FileRow(file, subtitle = subtitle(file)) }
            }
        }
    }
}
