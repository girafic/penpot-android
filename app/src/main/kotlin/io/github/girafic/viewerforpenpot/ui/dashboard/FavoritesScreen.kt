package io.github.girafic.viewerforpenpot.ui.dashboard

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.Favorite
import io.github.girafic.viewerforpenpot.model.FavoritesStore
import io.github.girafic.viewerforpenpot.model.FileListItem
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
import io.github.girafic.viewerforpenpot.ui.components.mediaURL
import io.github.girafic.viewerforpenpot.ui.offline.server
import io.github.girafic.viewerforpenpot.ui.viewer.ReadableWidth
import io.github.girafic.viewerforpenpot.ui.viewer.penpotReadableWidth
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

/**
 * The files and boards kept at hand (the iOS app's `Favorites`), for the screens: what
 * [FavoritesStore] keeps on the device, observed by Compose. The user's own Log Out and
 * removing an account forget them.
 */
class Favorites(private val store: FavoritesStore) {
    /** Bumped on every change: what reads the favorites reads it too. */
    private var version by mutableIntStateOf(0)

    fun list(accountID: String?): List<Favorite> {
        version
        return accountID?.let(store::list).orEmpty()
    }

    fun contains(accountID: String?, fileID: String, boardID: String? = null): Boolean {
        version
        return accountID != null && store.contains(accountID, fileID, boardID)
    }

    fun toggle(accountID: String?, file: FileListItem, board: Board? = null) {
        accountID ?: return
        store.toggle(accountID, file, board, Instant.now().toString())
        version += 1
    }

    fun remove(accountID: String?, id: String) {
        accountID ?: return
        store.remove(accountID, id)
        version += 1
    }

    /** A file that opened takes its favorites' names and boards as they are now. */
    fun refresh(accountID: String?, fileID: String, name: String, boards: List<Board>) {
        if (accountID != null && store.refresh(accountID, fileID, name, boards)) version += 1
    }

    fun forget(accountID: String) {
        store.forget(accountID)
        version += 1
    }
}

/** "Add to Favorites" or "Remove from Favorites" in a file's or a board's menu. */
@Composable
fun ColumnScope.FavoriteMenuItem(file: FileListItem, dismiss: () -> Unit, board: Board? = null) {
    val app = ViewerApp.instance
    val accountID = app.appState.accountID ?: return
    val isFavorite = app.favorites.contains(accountID, file.id, board?.id)
    MenuItem(
        stringResource(if (isFavorite) R.string.remove_from_favorites else R.string.add_to_favorites), AppIcon.Star,
        { dismiss(); app.favorites.toggle(accountID, file, board) },
    )
}

/** File info's switch, above "Available Offline". */
@Composable
fun FavoriteToggleBar(file: FileListItem) {
    val app = ViewerApp.instance
    val accountID = app.appState.accountID ?: return
    PenpotSwitch(app.favorites.contains(accountID, file.id), { app.favorites.toggle(accountID, file) },
        Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        PenpotIcon(AppIcon.Star, null, tint = Penpot.colors.iconGray)
        Text(stringResource(R.string.favorite), Modifier.weight(1f).padding(start = 12.dp),
            style = workSans(TextRole.Subheadline, FontWeight.Medium))
    }
}

/** Dashboard → Favorites: the files and boards kept at hand. A board opens in its file. */
@Composable
fun FavoritesScreen(onOpen: (Favorite) -> Unit, onBack: (() -> Unit)?) {
    val app = ViewerApp.instance
    val appState = app.appState
    val favorites = app.favorites.list(appState.accountID)
    // Penpot's own thumbnails (media ids by board id) of the files whose favorite boards the
    // app never drew: where Penpot has one, the file's grid shows that instead. One request
    // per file, however many of its boards are favorites.
    val client = appState.client
    val boardsByFile = favorites.filter { it.board != null }.groupBy({ it.file.id }, { it.board!!.id })
    val thumbnails by produceState(emptyMap<String, Map<String, String>>(), boardsByFile, client) {
        if (client == null) return@produceState
        for ((fileID, boards) in boardsByFile) {
            val drawn = withContext(Dispatchers.IO) { boards.all { app.boardCache.newestPreview(client.server, fileID, it) != null } }
            if (drawn) continue
            value = value + (fileID to (runCatching { client.objectThumbnails(fileID) }.getOrNull() ?: continue))
        }
    }
    PenpotScaffold(stringResource(R.string.favorites), subtitle = appState.accountSubtitle, onBack = onBack) { padding ->
        if (favorites.isEmpty()) {
            EmptyStateView(stringResource(R.string.no_favorites), AppIcon.Star, Modifier.padding(padding),
                description = stringResource(R.string.touch_and_hold_a_file_or_a_board_and_choose_add_to_favorites))
        } else {
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
                    .penpotReadableWidth(ReadableWidth.List),
            ) {
                PenpotCard {
                    favorites.forEachIndexed { index, favorite ->
                        if (index > 0) PenpotCardDivider()
                        ContextMenuBox(onClick = { onOpen(favorite) }, menu = { dismiss ->
                            MenuItem(stringResource(R.string.remove_from_favorites), AppIcon.Delete,
                                { dismiss(); app.favorites.remove(appState.accountID, favorite.id) }, destructive = true)
                        }) {
                            PenpotCardRow(showsChevron = true) {
                                FavoritePicture(favorite, thumbnails[favorite.file.id]?.get(favorite.board?.id), Modifier.size(56.dp, 42.dp))
                                Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(favorite.board?.name ?: favorite.file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (favorite.board != null) {
                                        Text(favorite.file.name, style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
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

/** A board's newest preview the app drew, else Penpot's thumbnail [mediaID] (its icon where there is neither); a file's cover. */
@Composable
private fun FavoritePicture(favorite: Favorite, mediaID: String?, modifier: Modifier) {
    val server = ViewerApp.instance.appState.client?.server
    // A file: its cover, as the dashboard shows it.
    val board = favorite.board ?: return FileThumbnail(favorite.file, modifier, badgeSize = 18.dp)
    val image by produceState<ImageBitmap?>(null, favorite.id, server) {
        if (server == null) return@produceState
        value = withContext(Dispatchers.IO) {
            ViewerApp.instance.boardCache.newestPreview(server, favorite.file.id, board.id)
                ?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
        }
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.clip(shape).background(Penpot.colors.foreground.copy(alpha = 0.05f))
            .border(0.5.dp, Penpot.colors.foreground.copy(alpha = 0.15f), shape),
        contentAlignment = Alignment.Center,
    ) {
        val picture = image
        if (picture != null) {
            Image(picture, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
        } else {
            var loaded by remember(mediaID) { mutableStateOf(false) }
            if (!loaded) PenpotIcon(AppIcon.Board, null, tint = Penpot.colors.iconGray)
            if (server != null && mediaID != null) {
                AsyncImage(mediaURL(server, mediaID), null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit,
                    onSuccess = { loaded = true })
            }
        }
    }
}
