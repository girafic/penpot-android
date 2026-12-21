package io.github.girafic.viewerforpenpot.ui.viewer

import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.net.requestAccess
import io.github.girafic.viewerforpenpot.RecentFileShortcuts
import io.github.girafic.viewerforpenpot.net.fileExists
import androidx.compose.runtime.snapshotFlow
import io.github.girafic.viewerforpenpot.model.FileStream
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
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.PenpotLink
import io.github.girafic.viewerforpenpot.model.PenpotPage
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.model.SharedFile
import io.github.girafic.viewerforpenpot.offline.OfflineStore
import io.github.girafic.viewerforpenpot.ui.offline.server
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
class FileViewerModel(
    val fileID: String,
    private val givenName: String,
    private val givenTeamID: String?,
    /** The link the file was opened with: where to go once its pages are in ([followLink]). */
    private val link: PenpotLink? = null,
    /** A share link's client ([PenpotClient.shared]): the file is what the link shares, without an account. */
    private val sharedClient: PenpotClient? = null,
) : ViewModel() {
    private val app = ViewerApp.instance

    /** The account's client, or a share link's. */
    val client: PenpotClient? get() = sharedClient ?: app.appState.client

    /** What a share link opens, without an account: no comments, no live changes, no outline cache. */
    val isShareLink: Boolean get() = sharedClient != null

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
    /** The server can't be reached: the grid shows the outline the device had. */
    var isOffline by mutableStateOf(false)
        private set

    /** The file exists, but its team isn't one's own: Penpot's "no permission" page. */
    var noAccess by mutableStateOf(false)
        private set

    /** Where asking for access stands (`create-team-access-request`). */
    var accessRequest by mutableStateOf(AccessRequest.Ask)
        private set
    var accessRequestError by mutableStateOf<Throwable?>(null)
        private set

    enum class AccessRequest { Ask, Sending, Sent, AlreadyRequested }

    /** Mails the team's owner, as Penpot's "Request access" does. */
    fun requestAccess() {
        val client = client ?: return
        accessRequest = AccessRequest.Sending
        accessRequestError = null
        viewModelScope.launch {
            accessRequest = try {
                client.requestAccess(fileID)
                AccessRequest.Sent
            } catch (failure: PenpotError.Unauthorized) {
                app.appState.logout()
                AccessRequest.Ask
            } catch (failure: Exception) {
                if (failure is PenpotError && failure.serverErrorCode == "request-already-sent") {
                    AccessRequest.AlreadyRequested
                } else {
                    accessRequestError = failure
                    AccessRequest.Ask
                }
            }
        }
    }

    /** The file's project, from its outline: for "Available Offline" of a file a link opened. */
    var projectID by mutableStateOf<String?>(null)
        private set

    /** A copy kept offline was brought up to date for this visit (once: live changes reload the outline often). */
    private var offlineRefreshed = false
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
            return client?.let { RenderContext(it, fileID, revision, teamID, it.shared?.shareID) }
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

    /** The file as a dashboard lists it: for keeping it offline and among the favorites. */
    val fileItem: FileListItem get() = FileListItem(fileID, name, projectID, teamID)

    fun reload() {
        viewModelScope.launch { load() }
    }

    suspend fun load() {
        val client = client ?: return
        client.shared?.let { shared ->
            loadShared(shared)
            return
        }
        live.start(client)
        loading = true
        error = null
        // Kept offline: without a network that copy is what the boards were drawn for, and it
        // stays when the caches are emptied.
        val kept = withContext(Dispatchers.IO) { app.offlineStore.outline(client.server, fileID) }
            ?.let { FileOutlineCache.Entry(it.etag, it.outline) }
        val cached = (if (!app.network.isOnline) kept else null) ?: app.outlines.entry(client.baseURL, fileID) ?: kept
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
            val etag = cached?.takeIf { it.outline.isCurrent }?.etag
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
            isOffline = false
            // The newest of the files on the app icon's shortcuts.
            app.appState.accountID?.let { account ->
                RecentFileShortcuts.noteOpened(app, account, client.server, fileID, teamID, name)
            }
            // A copy kept offline catches up (a 304 when unchanged).
            if (!offlineRefreshed) {
                offlineRefreshed = true
                app.offlineFiles.refresh(fileID, client, app.appState.accountID)
            }
        } catch (failure: PenpotError.Unauthorized) {
            app.appState.logout()
        } catch (failure: Exception) {
            isOffline = OfflineStore.isConnectivityError(failure) && pages.isNotEmpty() && !showsFirstPageOnly
            if (isOffline && searchIndex == null) {
                searchIndex = withContext(Dispatchers.IO) { app.offlineStore.search(client.server, fileID) }?.takeIf { it.revision == revision }
            }
            // A cached outline stays up; a lone first page would pass for the whole file.
            if (showsFirstPageOnly) pages = emptyList()
            error = failure
            // Penpot answers "not found" for a file one may not read; it shows its "no
            // permission" page when the file exists (`get-file-info`).
            if (failure is PenpotError && failure.serverErrorCode == "object-not-found" && !hasContent) {
                noAccess = runCatching { client.fileExists(fileID) }.getOrDefault(false)
                // Gone, or no longer one's own: its shortcut leaves.
                app.appState.accountID?.let { RecentFileShortcuts.remove(app, it, fileID) }
            }
        } finally {
            firstPage?.cancel()
            showsFirstPageOnly = false
            loading = false
        }
    }

    /** A share link's file: the pages it shares, from its bundle. */
    private suspend fun loadShared(shared: SharedFile) {
        pages = withContext(Dispatchers.Default) {
            shared.pages.mapNotNull { (id, _) ->
                val json = shared.pageJSON(id) ?: return@mapNotNull null
                runCatching { PenpotPageSummary.of(id, FileStream.page(json)) }.getOrNull()
            }
        }
        revision = shared.revision ?: 0
        loadedName = shared.name
        loadedTeamID = shared.teamID
        loading = false
    }

    // MARK: Following a link

    /** Where a link leads in the file. */
    sealed interface LinkTarget {
        data class Thread(val thread: CommentThread) : LinkTarget
        data class BoardDetail(val board: Board) : LinkTarget
        data class Canvas(val page: PenpotPageSummary) : LinkTarget
        data class Player(val page: PenpotPageSummary, val boardID: String?) : LinkTarget
    }

    private var linkFollowed = false

    /**
     * Where the link the file was opened with leads, once its pages are in (once): a comment's
     * thread, a board (the editor's selection, or the view mode's inspect tab), the player at the
     * view mode's board, or a page's canvas.
     */
    suspend fun followLink(): LinkTarget? {
        val link = link ?: return null
        val client = client ?: return null
        if (linkFollowed || loading || pages.isEmpty() || showsFirstPageOnly) return null
        linkFollowed = true
        val page = link.pageID?.let { id -> pages.firstOrNull { it.id == id } }

        link.commentID?.let { commentID ->
            runCatching { client.commentThreads(fileID) }.getOrNull()?.firstOrNull { it.id == commentID }?.let {
                return LinkTarget.Thread(it)
            }
        }
        return when (val destination = link.destination) {
            PenpotLink.Destination.Workspace -> {
                val board = link.boardIDs.firstOrNull()?.let { board(it, link.pageID) }
                board?.let(LinkTarget::BoardDetail) ?: page?.let(LinkTarget::Canvas)
            }
            is PenpotLink.Destination.Viewer -> if (destination.section == PenpotLink.Section.Inspect) {
                page ?: return null
                viewerBoardID(link, page)?.let { board(it, page.id) }?.let(LinkTarget::BoardDetail)
            } else {
                val shown = page ?: pages.firstOrNull { it.boards.isNotEmpty() } ?: return null
                LinkTarget.Player(shown, viewerBoardID(link, shown))
            }
            PenpotLink.Destination.Dashboard -> null
        }
    }

    /**
     * A board by id: a root board from the outline, or a frame nested in one (what "Copy link"
     * makes of a selected inner board) from its page.
     */
    private suspend fun board(id: String, pageID: String?): Board? {
        pages.asSequence().flatMap { it.boards }.firstOrNull { it.id == id }?.let { return it }
        pageID ?: return null
        val shape = runCatching { client?.page(fileID, pageID, revision) }.getOrNull()?.objects?.get(id) ?: return null
        val rect = shape.selrect?.takeIf { it.width > 0 && it.height > 0 } ?: return null
        return Board(id, pageID, shape.name.orEmpty(), rect)
    }

    /**
     * The view mode's board: its `frame-id`, or the frame at its `index` in the view mode's list
     * ([PenpotPage.viewerFrameIDs]), nested frames counted.
     */
    private suspend fun viewerBoardID(link: PenpotLink, page: PenpotPageSummary): String? {
        link.frameID?.let { return it }
        val index = link.index ?: return null
        page.viewerIndex.entries.firstOrNull { it.value == index }?.let { return it.key }
        return runCatching { client?.page(fileID, page.id, revision) }.getOrNull()?.viewerFrameIDs()?.getOrNull(index)
    }

    private fun apply(outline: io.github.girafic.viewerforpenpot.model.FileOutline) {
        pages = outline.pages
        revision = outline.revision
        assets = outline.assets
        live.rebase(outline.revision)
        loadedName = outline.name
        projectID = outline.projectID
        showsFirstPageOnly = false
        // A file opened from a link without its team: the team is the project's.
        val projectID = outline.projectID
        if (teamID == null && projectID != null) {
            viewModelScope.launch { loadedTeamID = runCatching { client?.project(projectID)?.teamId }.getOrNull() }
        }
    }
}
