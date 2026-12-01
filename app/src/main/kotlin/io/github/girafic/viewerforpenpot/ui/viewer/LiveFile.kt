package io.github.girafic.viewerforpenpot.ui.viewer

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.FileSearchIndex
import io.github.girafic.viewerforpenpot.model.PenpotPage
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.model.Profile
import io.github.girafic.viewerforpenpot.net.LivePage
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.net.PenpotNotifications
import io.github.girafic.viewerforpenpot.net.notifications
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/**
 * A file open in the app, kept current while it is (the iOS app's `LiveFile`): Penpot's
 * notification websocket says when someone saves a change and who else has the file open, as
 * the avatars in Penpot's workspace header do.
 *
 * A change names its pages and shapes. Each touched page is fetched again (`get-page`), and
 * the boards that changed are drawn again under the revision they changed at ([revision]);
 * every other board keeps its cached render. Without the page's earlier data (the first
 * change on it), the boards holding the named shapes are the changed ones; a deleted shape
 * names no board, so then all of the page's boards are.
 *
 * The file's model owns it, so it lives as long as the file is on the back stack, a board
 * pushed over the grid included: exactly when live changes matter.
 */
class LiveFile(
    val fileID: String,
    private val scope: CoroutineScope,
    /** A page as it is now: the model shows it in place of the outline's. */
    private val onPage: (PenpotPageSummary) -> Unit,
) {
    data class Peer(val sessionID: String, val profileID: String)

    /** The other sessions that have the file open, in the order they came. */
    var peers by mutableStateOf<List<Peer>>(emptyList())
        private set
    var profiles by mutableStateOf<Map<String, Profile>>(emptyMap())
        private set

    /** Bumped when the file must be loaded again as a whole: pages changed, a version restored, a reconnect. */
    var reloadCount by mutableIntStateOf(0)
        private set
    var isDeleted by mutableStateOf(false)
        private set

    /** What the search finds on the pages fetched again. */
    var searchEntries by mutableStateOf<Map<String, List<FileSearchIndex.Entry>>>(emptyMap())
        private set

    /** Boards drawn again since the outline was loaded, with the revision they changed at. */
    private val boardRevisions = mutableStateMapOf<String, Int>()
    private val pageRevisions = mutableStateMapOf<String, Int>()
    private val fingerprints = HashMap<String, Map<String, String>>()

    /** The outline's revision: what everything not changed live is drawn at. */
    private var baseRevision: Int? = null

    private class Pending {
        val pages = LinkedHashSet<String>()
        val objects = HashSet<String>()
        var revision: Int? = null
        var pagesChanged = false
        var since: Long? = null
    }

    private var pending = Pending()
    private var flush: Job? = null
    private var connection: Job? = null

    /** The board's render revision, if it changed live after the outline was loaded. */
    fun revision(boardID: String): Int? = boardRevisions[boardID]

    /** The revision the page last changed at live: what its loose shapes are drawn at. */
    fun pageRevision(pageID: String): Int? = pageRevisions[pageID]

    /** The outline was loaded (again) at [revision]: what changed up to it is in there now. */
    fun rebase(revision: Int?) {
        baseRevision = revision
        revision ?: return
        boardRevisions.entries.removeAll { it.value <= revision }
        val stale = pageRevisions.filterValues { it <= revision }.keys
        stale.forEach { pageRevisions.remove(it) }
        searchEntries = searchEntries.filterKeys { it in pageRevisions }
    }

    /**
     * Keeps the file live until its scope ends, reconnecting with a growing pause. What changed
     * while it was away is unknown, so a reconnect loads the file again.
     */
    fun start(client: PenpotClient) {
        if (connection != null) return
        connection = scope.launch {
            var pause = 1_000L
            var connections = 0
            while (!isDeleted) {
                connections += 1
                if (connections > 1) reloadCount += 1
                try {
                    client.notifications(fileID).collect { event ->
                        pause = 1_000L
                        handle(event, client)
                    }
                } catch (failure: CancellationException) {
                    throw failure
                } catch (failure: Exception) {
                    Log.i(TAG, "connection closed: $failure")
                }
                peers = emptyList()
                if (isDeleted) return@launch
                delay(pause)
                pause = min(pause * 2, 60_000L)
            }
        }
    }

    private fun handle(event: PenpotNotifications.Event, client: PenpotClient) {
        when (event) {
            is PenpotNotifications.Event.Present -> {
                if (peers.none { it.sessionID == event.sessionID }) peers = peers + Peer(event.sessionID, event.profileID)
                if (event.profileID !in profiles) scope.launch {
                    runCatching { client.commentProfiles(fileID) }.onSuccess { profiles = profiles + it }
                }
            }
            is PenpotNotifications.Event.Left -> peers = peers.filterNot { it.sessionID == event.sessionID }
            PenpotNotifications.Event.Restored -> {
                boardRevisions.clear()
                pageRevisions.clear()
                fingerprints.clear()
                searchEntries = emptyMap()
                reloadCount += 1
            }
            PenpotNotifications.Event.Deleted -> isDeleted = true
            is PenpotNotifications.Event.FileChange -> {
                pending.pages += event.pageIDs
                pending.objects += event.objectIDs
                pending.revision = max(pending.revision ?: 0, event.revn ?: 0)
                pending.pagesChanged = pending.pagesChanged || event.pagesChanged
                if (pending.since == null) pending.since = System.currentTimeMillis()
                scheduleFlush(client)
            }
        }
    }

    /** Changes come in bursts while someone works: fetched once they pause, at least every two seconds. */
    private fun scheduleFlush(client: PenpotClient) {
        val waited = pending.since?.let { System.currentTimeMillis() - it } ?: 0
        val wait = max(0L, min(600L, 2_000L - waited))
        flush?.cancel()
        flush = scope.launch {
            delay(wait)
            val batch = pending
            pending = Pending()
            if (batch.pagesChanged) reloadCount += 1
            for (pageID in batch.pages) refresh(pageID, batch.objects, batch.revision, client)
        }
    }

    private suspend fun refresh(pageID: String, objects: Set<String>, revision: Int?, client: PenpotClient) {
        val data = try {
            client.pageJSON(fileID, pageID)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            Log.i(TAG, "page $pageID could not be fetched: $failure")
            return
        }
        val earlier = fingerprints[pageID] ?: cachedFingerprints(pageID, client)
        val (state, entries) = withContext(Dispatchers.Default) {
            val page = PenpotPage.decode(PenpotJson.parseToJsonElement(data.toString(Charsets.UTF_8)))
            val plain = PenpotSVG.Page(data, client.baseURL.toString().trimEnd('/')).objects
            LivePage.read(PenpotPageSummary.of(pageID, page), plain, pageID, objects) to FileSearchIndex.entries(page)
        }
        val changedAt = revision?.takeIf { it > 0 } ?: (max(baseRevision ?: 0, boardRevisions.values.maxOrNull() ?: 0) + 1)
        val changed = HashSet(state.touched)
        if (earlier != null) {
            for ((board, print) in state.fingerprints) if (earlier[board] != print) changed += board
        } else if (state.lostShapes) {
            changed += state.summary.boards.map { it.id }
        }
        Log.i(TAG, "page $pageID at revision $changedAt: ${changed.size} of ${state.summary.boards.size} boards changed")
        for (board in changed) boardRevisions[board] = changedAt
        pageRevisions[pageID] = changedAt
        fingerprints[pageID] = state.fingerprints
        searchEntries = searchEntries + (pageID to entries)
        onPage(state.summary)
    }

    /** The page the renderer still holds at the outline's revision: the page as it was before the first change on it. */
    private fun cachedFingerprints(pageID: String, client: PenpotClient): Map<String, String>? {
        val context = RenderContext(client, fileID, baseRevision)
        val page = ViewerApp.instance.boardRenderer.cachedPage(pageID, context) ?: return null
        val roots = (page.objects[PenpotSVG.ROOT_ID]?.get("shapes") as? List<*>).orEmpty().filterIsInstance<String>()
        return LivePage.fingerprints(roots.filter { page.objects[it]?.get("type") == "frame" }, page.objects)
    }

    private companion object {
        const val TAG = "LiveFile"
    }
}
