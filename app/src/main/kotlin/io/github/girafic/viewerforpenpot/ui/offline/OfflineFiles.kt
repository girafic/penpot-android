package io.github.girafic.viewerforpenpot.ui.offline

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.girafic.viewerforpenpot.data.FileOutlineCache
import io.github.girafic.viewerforpenpot.data.NetworkStatus
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.model.FileOutline
import io.github.girafic.viewerforpenpot.model.PenpotPage
import io.github.girafic.viewerforpenpot.model.Selrect
import io.github.girafic.viewerforpenpot.model.searchIndex
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.net.fontVariants
import io.github.girafic.viewerforpenpot.net.project
import io.github.girafic.viewerforpenpot.offline.OfflineStore
import io.github.girafic.viewerforpenpot.prototype.PrototypeModel
import io.github.girafic.viewerforpenpot.render.BoardImageCache
import io.github.girafic.viewerforpenpot.render.BoardRenderer
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.render.RenderKey
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant

/**
 * "Available Offline" (the iOS app's `OfflineFiles`): files saved whole on the device
 * ([OfflineStore]), so the grid, the page canvas, a board with Inspect, the player, the search
 * and the assets open without a connection. Comments, versions, sharing and export still need
 * the server.
 *
 * Saving a file loads its outline and every page, and has what those screens show drawn (or
 * taken from the cache): each board as a preview and in detail, the canvas' islands, the
 * boards and fixed layers the player shows, the assets' pictures. One file at a time, two
 * drawings at once beside whatever is on screen: the renderer serves the newest request first,
 * so the screens' own boards don't wait long.
 *
 * A kept file catches up where the app is online anyway: when the dashboard loads and when the
 * file opens; an unchanged one costs a 304. Copies belong to accounts: the user's own Log Out
 * removes theirs ([forget]). Observable by Compose; used on the main thread.
 */
class OfflineFiles(
    private val store: OfflineStore,
    private val network: NetworkStatus,
    private val renderer: BoardRenderer,
    private val cache: BoardImageCache,
    private val outlines: FileOutlineCache,
    private val scope: CoroutineScope,
) {
    data class Progress(val done: Int = 0, /** 0 while the file and its pages load. */ val total: Int = 0)

    /** Where a file stands for an account. */
    sealed interface State {
        data object NotKept : State

        /** Being saved, or waiting to be. */
        data class Saving(val progress: Progress?) : State
        data class Saved(val manifest: OfflineStore.Manifest) : State

        /** The last save stopped (no connection, a server error); what it kept stays. */
        data class Failed(val message: String) : State
    }

    /** What is kept, by [key]. */
    var manifests by mutableStateOf<Map<String, OfflineStore.Manifest>>(emptyMap())
        private set
    private var progress by mutableStateOf<Map<String, Progress>>(emptyMap())
    private var failures by mutableStateOf<Map<String, String>>(emptyMap())
    private var queued by mutableStateOf<List<String>>(emptyList())

    private class Task(val key: String, val file: FileListItem, val client: PenpotClient)

    private val queue = ArrayDeque<Task>()
    private var current: Pair<String, Job>? = null

    init {
        scope.launch {
            val kept = withContext(Dispatchers.IO) { store.manifests() }
            manifests = kept.associateBy { key(it.server, it.file.id) } + manifests
        }
    }

    // Reading

    fun state(fileID: String, server: String, accountID: String?): State {
        val key = key(server, fileID)
        val manifest = manifests[key]
        if (accountID == null || manifest == null || accountID !in manifest.accounts) return State.NotKept
        progress[key]?.let { return State.Saving(it) }
        if (key in queued) return State.Saving(null)
        failures[key]?.let { return State.Failed(it) }
        return if (manifest.complete) State.Saved(manifest) else State.Saving(null)
    }

    fun isKept(fileID: String, server: String, accountID: String?) = state(fileID, server, accountID) != State.NotKept

    /** The account's files kept on its server, by name. */
    fun files(accountID: String?, server: String?): List<OfflineStore.Manifest> {
        if (accountID == null || server == null) return emptyList()
        return manifests.values.filter { it.server == server && accountID in it.accounts }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.file.name })
    }

    // Keeping

    /** Saves the file for the account, or brings its copy up to date. */
    fun keep(file: FileListItem, client: PenpotClient, accountID: String) {
        val server = client.server
        val key = key(server, file.id)
        var manifest = manifests[key] ?: OfflineStore.Manifest(file, server, emptyList())
        if (accountID !in manifest.accounts) manifest = manifest.copy(accounts = manifest.accounts + accountID)
        // A link opens a file without its team; the dashboard knows it.
        if (file.teamId != null || manifest.file.teamId == null) manifest = manifest.copy(file = file)
        put(manifest)
        failures = failures - key
        enqueue(Task(key, manifest.file, client))
    }

    /** Lets go of the account's copy; the files go when no account keeps them. */
    fun release(fileID: String, server: String, accountID: String) {
        val key = key(server, fileID)
        val manifest = manifests[key] ?: return
        val remaining = manifest.copy(accounts = manifest.accounts - accountID)
        if (remaining.accounts.isNotEmpty()) {
            put(remaining)
            return
        }
        manifests = manifests - key
        failures = failures - key
        queue.removeAll { it.key == key }
        queued = queue.map { it.key }
        val running = current?.takeIf { it.first == key }?.second
        scope.launch {
            // Only once the save has stopped writing.
            running?.let {
                it.cancel()
                it.join()
            }
            withContext(Dispatchers.IO) { store.remove(server, fileID) }
        }
    }

    /** Brings the account's copies on the client's server up to date, those not complete first finished. */
    fun refresh(client: PenpotClient, accountID: String?) {
        if (!network.isOnline || client.shared != null) return
        for (manifest in files(accountID, client.server)) refresh(manifest.file.id, client, accountID)
    }

    /** Brings one file's copy up to date, if the account keeps it. */
    fun refresh(fileID: String, client: PenpotClient, accountID: String?) {
        val key = key(client.server, fileID)
        val manifest = manifests[key] ?: return
        if (!network.isOnline || accountID == null || accountID !in manifest.accounts) return
        enqueue(Task(key, manifest.file, client))
    }

    /** The user's own Log Out: nothing of the account stays. */
    fun forget(accountID: String) {
        for (manifest in manifests.values.filter { accountID in it.accounts }) release(manifest.file.id, manifest.server, accountID)
    }

    // Saving

    private fun put(manifest: OfflineStore.Manifest) {
        manifests = manifests + (key(manifest.server, manifest.file.id) to manifest)
        scope.launch(Dispatchers.IO) { store.write(manifest) }
    }

    private fun enqueue(task: Task) {
        if (current?.first == task.key || queue.any { it.key == task.key }) return
        queue.addLast(task)
        queued = queue.map { it.key }
        runNext()
    }

    private fun runNext() {
        if (current != null) return
        val task = queue.removeFirstOrNull() ?: return
        queued = queue.map { it.key }
        val job = scope.launch { save(task) }
        current = task.key to job
        job.invokeOnCompletion {
            scope.launch {
                if (current?.second == job) current = null
                runNext()
            }
        }
    }

    private suspend fun save(task: Task) {
        progress = progress + (task.key to Progress())
        try {
            save(task.file, task.client, task.key)
            failures = failures - task.key
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (task.key !in manifests) return
            Log.w(TAG, "${task.file.name} not saved", failure)
            failures = failures + (task.key to (failure.message ?: failure.toString()))
        } finally {
            progress = progress - task.key
        }
    }

    private suspend fun save(given: FileListItem, client: PenpotClient, key: String) = coroutineScope {
        val server = client.server

        // The outline: unchanged since the last save costs a 304. The file screen may have
        // loaded a newer one just now; that one is asked about then.
        val kept = withContext(Dispatchers.IO) { store.outline(server, given.id) }
        val cached = outlines.entry(client.baseURL, given.id)?.let { OfflineStore.KeptOutline(it.etag, it.outline) }
        val base = listOfNotNull(cached, kept).filter { it.outline.assets != null && it.etag.isNotEmpty() }
            .maxByOrNull { it.outline.revision ?: -1 }
        val outline: FileOutline
        val etag: String
        when (val result = client.fileOutline(given.id, base?.etag)) {
            PenpotClient.FileOutlineResult.NotModified -> {
                base ?: throw IOException("304 without an outline")
                val manifest = manifests[key]
                if (manifest != null && manifest.complete && manifest.revision == base.outline.revision &&
                    manifest.renderVersion == RenderKey.RENDER_VERSION
                ) return@coroutineScope
                outline = base.outline
                etag = base.etag
                outlines.search(client.baseURL, given.id)?.takeIf { it.revision == outline.revision }?.let { index ->
                    withContext(Dispatchers.IO) { store.store(index, server, given.id) }
                }
            }
            is PenpotClient.FileOutlineResult.Loaded -> {
                outline = result.outline
                etag = result.etag.orEmpty()
                val index = withContext(Dispatchers.Default) { result.file.searchIndex }
                result.etag?.let { outlines.store(FileOutlineCache.Entry(it, outline), client.baseURL, given.id) }
                outlines.storeSearch(index, client.baseURL, given.id)
                withContext(Dispatchers.IO) { store.store(index, server, given.id) }
            }
        }
        ensureActive()
        val revision = outline.revision ?: 0
        // Without its team, text in the team's fonts would be drawn, and cached, in another.
        var file = given
        if (file.teamId == null || file.name.isEmpty()) {
            val projectID = file.projectId ?: outline.projectID
            val teamID = file.teamId ?: projectID?.let { runCatching { client.project(it).teamId }.getOrNull() }
            file = file.copy(name = file.name.ifEmpty { outline.name.orEmpty() }, projectId = projectID, teamId = teamID)
        }

        // Every page, as the renderer and the player read it.
        for (summary in outline.pages) {
            ensureActive()
            val json = client.pageJSON(file.id, summary.id, revision)
            withContext(Dispatchers.IO) { store.store(json, server, file.id, summary.id, revision) }
        }
        withContext(Dispatchers.IO) { store.store(OfflineStore.KeptOutline(etag, outline), server, file.id) }
        val started = manifests[key] ?: throw CancellationException()
        put(started.copy(file = file, revision = revision, complete = false))

        // What the screens draw.
        val context = RenderContext(client, file.id, revision, file.teamId)
        val work = drawings(outline, context)
        progress = progress + (key to Progress(0, work.size))
        var done = 0
        var missing = 0
        val lanes = Semaphore(2)
        work.map { drawing ->
            async {
                lanes.withPermit {
                    ensureActive()
                    // Without a connection nothing more can be drawn: the save stops, and the
                    // next one goes on from what is in.
                    if (!network.isOnline) throw IOException("no connection")
                    val drawn = drawing.draw(renderer, context) != null
                    // From the cache into the copy, as it comes.
                    if (drawn) withContext(Dispatchers.IO) {
                        val source = cache.file(drawing.key(context))
                        if (source.exists()) store.storeRender(source, server, file.id, drawing.id, revision, RenderKey.RENDER_VERSION, drawing.kind.offlineName)
                    }
                    done += 1
                    if (!drawn) missing += 1
                    progress = progress + (key to Progress(done, work.size))
                }
            }
        }.awaitAll()
        ensureActive()
        withContext(Dispatchers.IO) { store.keepOnly(revision, outline.pages.map { it.id }.toSet(), RenderKey.RENDER_VERSION, server, file.id) }
        val finished = manifests[key] ?: throw CancellationException()
        val bytes = withContext(Dispatchers.IO) { store.size(server, file.id) }
        put(finished.copy(complete = true, renderVersion = RenderKey.RENDER_VERSION, savedAt = Instant.now().toString(), bytes = bytes))
        if (missing > 0) Log.w(TAG, "${file.name}: $missing of ${work.size} drawings failed")
    }

    /** One thing a screen draws, and the cache key it lands under. */
    private class Drawing(
        val id: String,
        val kind: RenderKey.Kind,
        val board: Board? = null,
        val picture: (() -> PenpotSVG.Drawing)? = null,
    ) {
        fun key(context: RenderContext) = context.key(id, kind)

        suspend fun draw(renderer: BoardRenderer, context: RenderContext) = when {
            board != null -> renderer.image(board, context, kind)
            picture != null -> renderer.image(picture.invoke(), id, context, kind)
            else -> null
        }
    }

    /**
     * Everything the file's screens draw: the grid's and the board detail's boards, the canvas'
     * islands, the boards the player can reach (nested ones too) or, where shapes stay fixed
     * when scrolling, their two layers, and the assets' pictures. Components keep their
     * previews only: a design system has hundreds, and their detail would take hundreds of MB.
     */
    private suspend fun drawings(outline: FileOutline, context: RenderContext): List<Drawing> {
        val work = mutableListOf<Drawing>()
        val server = context.server
        for (summary in outline.pages) {
            for (board in summary.boards) {
                work += Drawing(board.id, RenderKey.Kind.Preview, board)
                work += Drawing(board.id, RenderKey.Kind.Detail, board)
            }
            renderer.page(summary.id, context)?.islands.orEmpty().forEach { island ->
                val box = island.bounds
                work += Drawing(island.id, RenderKey.Kind.Preview, Board(island.id, summary.id, "", Selrect(box.x, box.y, box.width, box.height)))
            }
            // One page at a time: a design system's pages together are hundreds of MB.
            val json = withContext(Dispatchers.IO) { store.page(server, context.fileID, summary.id, context.revision) } ?: continue
            val page = runCatching {
                withContext(Dispatchers.Default) { PenpotPage.decode(PenpotJson.parseToJsonElement(json.decodeToString())) }
            }.getOrNull() ?: continue
            val model = PrototypeModel(summary.id, page)
            for (id in playable(model)) {
                val board = model.board(id) ?: continue
                if (model.fixedShapes(id).isNotEmpty()) {
                    for (prefix in listOf(PenpotSVG.Page.SCROLL_LAYER_PREFIX, PenpotSVG.Page.FIXED_LAYER_PREFIX)) {
                        val layer = board.copy(id = prefix + id)
                        work += Drawing(layer.id, RenderKey.Kind.Prototype, layer)
                    }
                } else {
                    work += Drawing(id, RenderKey.Kind.Prototype, board)
                }
            }
        }
        val assets = outline.assets ?: return work
        for (component in assets.components) {
            val board = component.mainInstance ?: continue
            work += Drawing(board.id, RenderKey.Kind.Preview, board)
        }
        for (media in assets.media.filter { it.isSVG }) {
            val url = media.url(context.client.baseURL).toString()
            work += Drawing("media-${media.id}", RenderKey.Kind.Preview, picture = { PenpotSVG.mediaDrawing(url, media.width, media.height) })
        }
        val teamID = context.teamID
        val customFonts = if (teamID != null && assets.typographies.any { it.fontId.startsWith("custom-") }) {
            runCatching { context.client.fontVariants(teamID) }.getOrDefault(emptyList())
        } else emptyList()
        for (typography in assets.typographies) {
            work += Drawing("typography-${typography.id}", RenderKey.Kind.Preview, picture = {
                PenpotSVG.typographySample(
                    typography.fontId, typography.fontFamily, typography.fontVariantId, typography.fontWeight, typography.fontStyle,
                    server, customFonts,
                )
            })
        }
        return work
    }

    companion object {
        private const val TAG = "OfflineFiles"

        fun key(server: String, fileID: String) = "$server|$fileID"

        /** The boards the player can show on the page: those it pages through, the flows' starts, and every board their interactions lead to, and on. */
        private fun playable(model: PrototypeModel): List<String> {
            val seen = HashSet<String>()
            val stack = ArrayDeque(model.viewerBoards + model.flows.mapNotNull { it.startingFrame })
            val order = mutableListOf<String>()
            while (stack.isNotEmpty()) {
                val id = stack.removeLast()
                if (model.board(id) == null || !seen.add(id)) continue
                order += id
                stack.addAll(model.destinations(id))
            }
            return order
        }
    }
}

/** The server as the offline copies name it: the client's address without a trailing slash. */
val PenpotClient.server: String get() = baseURL.toString().trimEnd('/')
