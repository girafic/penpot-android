package io.github.girafic.viewerforpenpot.ui.offline

import io.github.girafic.viewerforpenpot.ui.dashboard.FavoriteMenuItem
import io.github.girafic.viewerforpenpot.ui.viewer.ReadableWidth
import io.github.girafic.viewerforpenpot.ui.viewer.penpotReadableWidth
import android.graphics.BitmapFactory
import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.offline.OfflineStore
import io.github.girafic.viewerforpenpot.render.RenderKey
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.components.PenpotSwitch
import io.github.girafic.viewerforpenpot.ui.relativeDate
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The active account's server and id, for the offline copies' state. */
private val activeAccount: Pair<String, String>?
    @Composable get() {
        val appState = ViewerApp.instance.appState
        val server = appState.client?.takeIf { it.shared == null }?.server ?: return null
        val account = appState.accountID ?: return null
        return server to account
    }

/** "Make Available Offline" / "Remove Offline Copy" in a file's context menu. */
@Composable
fun ColumnScope.OfflineMenuItem(file: FileListItem, dismiss: () -> Unit) {
    val appState = ViewerApp.instance.appState
    val offline = ViewerApp.instance.offlineFiles
    val client = appState.client ?: return
    val (server, accountID) = activeAccount ?: return
    if (offline.isKept(file.id, server, accountID)) {
        MenuItem(stringResource(R.string.remove_offline_copy), AppIcon.Delete, { dismiss(); offline.release(file.id, server, accountID) }, destructive = true)
    } else {
        MenuItem(stringResource(R.string.make_available_offline), AppIcon.Offline, { dismiss(); offline.keep(file, client, accountID) })
    }
}

/** On a file's thumbnail: kept offline, or being saved (a ring filling up). */
@Composable
fun OfflineBadge(fileID: String, size: Dp, modifier: Modifier = Modifier) {
    val (server, accountID) = activeAccount ?: return
    val state = ViewerApp.instance.offlineFiles.state(fileID, server, accountID)
    val progress: Float? = when (state) {
        OfflineFiles.State.NotKept -> return
        is OfflineFiles.State.Saved -> null
        is OfflineFiles.State.Saving -> state.progress?.takeIf { it.total > 0 }?.let { it.done.toFloat() / it.total } ?: 0f
        is OfflineFiles.State.Failed -> 0f
    }
    val colors = Penpot.colors
    Box(modifier.size(size).background(colors.page, CircleShape), contentAlignment = Alignment.Center) {
        if (progress == null) {
            PenpotIcon(AppIcon.Offline, stringResource(R.string.available_offline), size = size * 0.8f, tint = colors.accent)
        } else {
            val track = colors.iconGray.copy(alpha = 0.3f)
            val accent = colors.accent
            Canvas(Modifier.fillMaxSize().padding(2.dp)) {
                val stroke = 2.dp.toPx()
                val arc = Size(this.size.width - stroke, this.size.height - stroke)
                val origin = Offset(stroke / 2, stroke / 2)
                drawArc(track, 0f, 360f, false, origin, arc, style = Stroke(stroke))
                drawArc(accent, -90f, 360f * progress, false, origin, arc, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
    }
}

/** What a file's copy is at, in a line: for the info sheet's switch and the offline list. */
@Composable
fun offlineStatusText(state: OfflineFiles.State): String = when (state) {
    OfflineFiles.State.NotKept -> stringResource(R.string.opens_without_a_connection_prototypes_and_inspect_included)
    is OfflineFiles.State.Saving -> state.progress?.takeIf { it.total > 0 }
        ?.let { stringResource(R.string.saving_x_x, it.done, it.total) } ?: stringResource(R.string.saving)
    is OfflineFiles.State.Saved -> stringResource(
        R.string.saved_x_x, relativeDate(state.manifest.savedAt), Formatter.formatShortFileSize(LocalContext.current, state.manifest.bytes),
    )
    is OfflineFiles.State.Failed -> stringResource(R.string.not_saved_completely_saving_continues_when_there_is_a)
}

/** The info sheet's bottom bar: the file's "Available Offline" switch and where it is at. */
@Composable
fun OfflineToggleBar(file: FileListItem) {
    val appState = ViewerApp.instance.appState
    val offline = ViewerApp.instance.offlineFiles
    val client = appState.client ?: return
    val (server, accountID) = activeAccount ?: return
    val state = offline.state(file.id, server, accountID)
    Column(Modifier.fillMaxWidth().background(Penpot.colors.surface).navigationBarsPadding()) {
        HorizontalDivider(color = Penpot.colors.foreground.copy(alpha = 0.1f))
        PenpotSwitch(
            state != OfflineFiles.State.NotKept,
            { keep -> if (keep) offline.keep(file, client, accountID) else offline.release(file.id, server, accountID) },
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                PenpotIcon(AppIcon.Offline, null, tint = Penpot.colors.iconGray)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.available_offline), style = workSans(TextRole.Subheadline, FontWeight.Medium))
                    Text(offlineStatusText(state), style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
                }
            }
        }
    }
}

/** The account's files kept offline, as rows that open them: on their own screen and on the dashboard when the server can't be reached. */
@Composable
fun OfflineFileCards(files: List<OfflineStore.Manifest>, onOpen: (FileListItem) -> Unit) {
    val offline = ViewerApp.instance.offlineFiles
    val accountID = ViewerApp.instance.appState.accountID
    PenpotCard {
        files.forEachIndexed { index, manifest ->
            if (index > 0) PenpotCardDivider()
            ContextMenuBox(onClick = { onOpen(manifest.file) }, menu = { dismiss ->
                OfflineMenuItem(manifest.file, dismiss)
                FavoriteMenuItem(manifest.file, dismiss)
            }) {
                PenpotCardRow {
                    KeptFileThumbnail(manifest, Modifier.size(56.dp, 42.dp))
                    Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(manifest.file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            offlineStatusText(offline.state(manifest.file.id, manifest.server, accountID)),
                            style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText, maxLines = 2,
                        )
                    }
                }
            }
        }
    }
}

/** A kept file's first board, from its copy: no request, so it shows offline too. */
@Composable
private fun KeptFileThumbnail(manifest: OfflineStore.Manifest, modifier: Modifier = Modifier) {
    val image by produceState<ImageBitmap?>(null, manifest.revision) {
        value = withContext(Dispatchers.IO) {
            val store = ViewerApp.instance.offlineStore
            val board = store.outline(manifest.server, manifest.file.id)?.outline?.pages?.firstNotNullOfOrNull { it.boards.firstOrNull() }
                ?: return@withContext null
            store.render(manifest.server, manifest.file.id, board.id, manifest.revision ?: 0, RenderKey.RENDER_VERSION,
                RenderKey.Kind.Preview.offlineName, anyRevision = true)
                ?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
        }
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.clip(shape).background(Penpot.colors.foreground.copy(alpha = 0.05f))
            .border(0.5.dp, Penpot.colors.foreground.copy(alpha = 0.15f), shape),
    ) {
        image?.let { Image(it, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit) }
    }
}

/** The account's files kept offline (the dashboard's "Offline" row). */
@Composable
fun OfflineFilesScreen(onOpen: (FileListItem) -> Unit, onBack: (() -> Unit)?) {
    val appState = ViewerApp.instance.appState
    val files = ViewerApp.instance.offlineFiles.files(appState.accountID, appState.client?.server)
    PenpotScaffold(stringResource(R.string.offline), subtitle = appState.accountSubtitle, onBack = onBack) { padding ->
        if (files.isEmpty()) {
            EmptyStateView(
                stringResource(R.string.no_offline_files), AppIcon.Offline, Modifier.padding(padding),
                description = stringResource(R.string.touch_and_hold_a_file_and_choose_make_available_offline_it),
            )
        } else {
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
                    .penpotReadableWidth(ReadableWidth.List),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OfflineFileCards(files, onOpen)
                Text(
                    stringResource(R.string.comments_versions_and_sharing_need_a_connection),
                    Modifier.padding(horizontal = 4.dp), style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText,
                )
            }
        }
    }
}
