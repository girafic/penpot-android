package io.github.girafic.viewerforpenpot.ui.viewer

import androidx.compose.runtime.snapshotFlow
import io.github.girafic.viewerforpenpot.model.Board
import kotlinx.coroutines.flow.drop
import io.github.girafic.viewerforpenpot.model.FileAssets
import io.github.girafic.viewerforpenpot.model.FileSearchIndex
import io.github.girafic.viewerforpenpot.model.searchIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.data.FileOutlineCache
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.project
import io.github.girafic.viewerforpenpot.render.RenderContext
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * A file's pages and boards (the iOS app's `FileViewerView` state). A big file takes
 * `get-file` tens of seconds, so a file opened before shows its cached outline at once and
 * is only revalidated (a 304 when unchanged); a file opened for the first time shows its
 * first page alone while the whole file loads.
 */
class FileViewerModel(val fileID: String, private val givenName: String, private val givenTeamID: String?) : ViewModel() {
    private val app = ViewerApp.instance
    private val client: PenpotClient? get() = app.appState.client

    var pages by mutableStateOf<List<PenpotPageSummary>>(emptyList())
        private set

    /** Board id → Penpot's thumbnail media id. */
    var thumbnails by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** The file's library (components, colors, typographies, graphics, tokens). */
    var assets by mutableStateOf<FileAssets?>(null)
        private set

    /** What the file's search finds below the boards; null until loaded (then searched page by page). */
    var searchIndex by mutableStateOf<FileSearchIndex?>(null)
        private set

    /** The file's `revn`: keys the renders of boards without a thumbnail. */
    var revision by mutableStateOf<Int?>(null)
        private set

    /** Only the first page is shown so far; the whole file is still loading. */
    var showsFirstPageOnly by mutableStateOf(false)
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    private var loadedName by mutableStateOf<String?>(null)
    private var loadedTeamID by mutableStateOf<String?>(null)

    val name: String get() = givenName.ifEmpty { loadedName.orEmpty() }
    val teamID: String? get() = givenTeamID ?: loadedTeamID
    val hasContent: Boolean get() = pages.any { it.hasContent }

    /**
     * What boards are drawn with; none while the file's revision is unknown (its first page
     * alone), or every board would be drawn twice: once without, once with it.
     */
    val renderContext: RenderContext?
        get() {
            val revision = revision ?: return null
            return client?.let { RenderContext(it, fileID, revision, teamID) }
        }

    /** Live changes and who else has the file open, while the file is on the back stack. */
    val live = LiveFile(fileID, viewModelScope) { summary ->
        pages = pages.map { if (it.id == summary.id) summary else it }
    }

    init {
        viewModelScope.launch { load() }
        // Pages added or moved, a restored version, a reconnect: the file loads again.
        viewModelScope.launch { snapshotFlow { live.reloadCount }.drop(1).collect { load() } }
    }

    /** What [board] is drawn with: at the revision it changed at live, else the file's. */
    fun renderContext(board: Board): RenderContext? {
        val context = renderContext ?: return null
        return live.revision(board.id)?.let { context.copy(revision = it) } ?: context
    }

    /** What a page's loose shapes and prototype are drawn with: at its live revision, else the file's. */
    fun pageRenderContext(pageID: String): RenderContext? {
        val context = renderContext ?: return null
        return live.pageRevision(pageID)?.let { context.copy(revision = it) } ?: context
    }

    /** Penpot's thumbnail of [board], unless the board changed live (then it is stale). */
    fun thumbnail(board: Board): String? = if (live.revision(board.id) != null) null else thumbnails[board.id]

    fun reload() {
        viewModelScope.launch { load() }
    }

    suspend fun load() {
        val client = client ?: return
        live.start(client)
        loading = true
        error = null
        val cached = app.outlines.entry(client.baseURL, fileID)
        if (pages.isEmpty() && cached != null) apply(cached.outline)
        val firstPage = if (pages.isEmpty()) viewModelScope.async {
            runCatching { client.firstPage(fileID) }.getOrNull()?.let { page ->
                if (pages.isEmpty()) {
                    pages = listOf(page)
                    showsFirstPageOnly = true
                }
            }
        } else null
        try {
            val thumbs = viewModelScope.async { client.objectThumbnails(fileID) }
            // An outline cached before the name, project and library were kept is loaded anew once.
            val etag = cached?.takeIf { it.outline.name != null && it.outline.assets != null }?.etag
            when (val result = client.fileOutline(fileID, etag)) {
                PenpotClient.FileOutlineResult.NotModified -> {
                    if (searchIndex == null) searchIndex = app.outlines.search(client.baseURL, fileID)?.takeIf { it.revision == revision }
                }
                is PenpotClient.FileOutlineResult.Loaded -> {
                    firstPage?.cancel()
                    val outline = result.outline
                    apply(outline)
                    val index = withContext(Dispatchers.Default) { result.file.searchIndex }
                    searchIndex = index
                    result.etag?.let {
                        app.outlines.store(FileOutlineCache.Entry(it, outline), client.baseURL, fileID)
                        app.outlines.storeSearch(index, client.baseURL, fileID)
                    }
                }
            }
            thumbnails = thumbs.await()
        } catch (failure: PenpotError.Unauthorized) {
            app.appState.logout()
        } catch (failure: Exception) {
            // A cached outline stays up; a lone first page would pass for the whole file.
            if (showsFirstPageOnly) pages = emptyList()
            error = failure
        } finally {
            firstPage?.cancel()
            showsFirstPageOnly = false
            loading = false
        }
    }

    private fun apply(outline: io.github.girafic.viewerforpenpot.model.FileOutline) {
        pages = outline.pages
        revision = outline.revision
        assets = outline.assets
        live.rebase(outline.revision)
        loadedName = outline.name
        showsFirstPageOnly = false
        // A file opened from a link without its team: the team is the project's.
        val projectID = outline.projectID
        if (teamID == null && projectID != null) {
            viewModelScope.launch { loadedTeamID = runCatching { client?.project(projectID)?.teamId }.getOrNull() }
        }
    }
}
