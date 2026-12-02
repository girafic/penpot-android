package io.github.girafic.viewerforpenpot.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import io.github.girafic.viewerforpenpot.ui.offline.OfflineBadge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.data.FilesLayout
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.mediaURL
import io.github.girafic.viewerforpenpot.ui.relativeDate
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/** The active account's server as a string, for media URLs. */
val activeServer: String? get() = ViewerApp.instance.appState.client?.baseURL?.toString()?.trimEnd('/')

/**
 * A file's preview in a rounded, outlined box: the file's cover (what the web dashboard
 * shows), else a board thumbnail picked deterministically (a map's first value shuffled
 * the covers on iOS). Shared by the card and the row.
 */
@Composable
fun FileThumbnail(file: FileListItem, modifier: Modifier = Modifier, badgeSize: Dp = 28.dp) {
    val colors = Penpot.colors
    val server = activeServer
    var mediaID by remember(file.id) { mutableStateOf(file.thumbnailId) }
    LaunchedEffect(file.id) {
        if (mediaID == null) {
            val client = ViewerApp.instance.appState.client ?: return@LaunchedEffect
            mediaID = runCatching { client.objectThumbnails(file.id) }.getOrNull()
                ?.entries?.minByOrNull { it.key }?.value
        }
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .clip(shape)
            .background(colors.foreground.copy(alpha = 0.05f))
            .border(0.5.dp, colors.foreground.copy(alpha = 0.15f), shape),
    ) {
        if (server != null && mediaID != null) {
            AsyncImage(
                model = mediaURL(server, mediaID!!), contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(6.dp),
            )
        }
        if (file.isShared == true) {
            SharedLibraryBadge(badgeSize, Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        // Kept offline, or being saved.
        OfflineBadge(file.id, badgeSize * 0.8f, Modifier.align(Alignment.BottomEnd).padding(6.dp))
    }
}

/**
 * Penpot's "published as a shared library" badge: the library glyph on the accent. Its 6px
 * radius on a 32px square is the one exception to the 8dp radius, kept as a ratio.
 */
@Composable
fun SharedLibraryBadge(size: Dp, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.shared_library)
    Box(
        modifier
            .size(size)
            .background(Penpot.colors.accent, RoundedCornerShape(size * 6f / 32f))
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        PenpotIcon(AppIcon.Library, null, size = size * 0.5f, tint = Penpot.colors.onAccent)
    }
}

/** A file as a card: the preview and the name with when it changed (the grid). */
@Composable
fun FileCard(file: FileListItem, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FileThumbnail(file, Modifier.fillMaxWidth().height(110.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(file.name, style = workSans(TextRole.Subheadline), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val modified = relativeDate(file.modifiedAt)
            if (modified.isNotEmpty()) {
                Text(modified, style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A file as a compact row with a small preview (the list); [subtitle] before the date. */
@Composable
fun FileRow(file: FileListItem, modifier: Modifier = Modifier, subtitle: String? = null) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        FileThumbnail(file, Modifier.size(width = 72.dp, height = 54.dp), badgeSize = 18.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(file.name, style = workSans(TextRole.Subheadline), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val caption = listOfNotNull(subtitle, relativeDate(file.modifiedAt).ifEmpty { null }).joinToString(" · ")
            if (caption.isNotEmpty()) {
                Text(caption, style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Flips file listings between grid and list; shows the layout it switches to. */
@Composable
fun FilesLayoutToggle() {
    val settings = ViewerApp.instance.settings
    val grid = settings.filesLayout == FilesLayout.Grid
    PenpotIconButton(
        if (grid) AppIcon.ListLayout else AppIcon.GridLayout,
        stringResource(if (grid) R.string.view_as_list else R.string.view_as_grid),
        onClick = { settings.filesLayout = if (grid) FilesLayout.List else FilesLayout.Grid },
    )
}
