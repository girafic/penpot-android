package io.github.girafic.viewerforpenpot.render

import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.model.FileVersion
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.net.fontVariants
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.serializer
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** What a board render needs to know about its file. */
data class RenderContext(
    val client: PenpotClient,
    val fileID: String,
    /** The file's `revn`, keying the renders. */
    val revision: Int?,
    /** For text in the team's own fonts (`get-font-variants`). */
    val teamID: String? = null,
    /** A share link's id, for the images of a page it shares. */
    val shareID: String? = null,
    /**
     * A version of the file ([FileVersion]): its boards are drawn from its pages, cached apart
     * from the file's, at revision 0 (a version never changes).
     */
    val version: FileVersion? = null,
) {
    val server: String get() = client.baseURL.toString().trimEnd('/')

    /** The name the renders are cached under: a version's apart from the file's. */
    val cacheFileID: String get() = version?.let { "$fileID@${it.id}" } ?: fileID

    fun key(id: String, kind: RenderKey.Kind) =
        RenderKey(server, cacheFileID, id, if (version != null) 0 else revision ?: 0, kind)
}

/**
 * Draws boards on the device, as the iOS app's `LocalBoardRenderer` does: the page's
 * `get-page` data becomes an SVG document per board ([PenpotSVG]), a web view lays it out
 * (texts from their content, like Penpot's editor, with their fonts) and is drawn into a
 * bitmap, cached per file revision ([BoardImageCache]).
 *
 * Two boards render at a time, each in its own web view, the most recently requested first:
 * that is what is on screen. A request whose screen went away leaves the queue. A page's
 * data is fetched and parsed once for its boards; the last two pages stay in memory.
 *
 * The web views sit in the window under the app's own views ([attach]): detached, Chromium
 * stops drawing them. Everything here runs on the main thread.
 */
class BoardRenderer(
    private val cache: BoardImageCache,
    private val sessionToken: (String) -> String?,
    /** Without a network nothing is drawn: fonts and images come from the server, and a board drawn without them would be cached wrong for its revision. */
    private val isOnline: () -> Boolean = { true },
) {
    private class Job(val context: RenderContext, val board: Board?, val drawing: PenpotSVG.Drawing?) {
        val waiters = mutableListOf<CancellableContinuation<Bitmap?>>()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = HashMap<RenderKey, Job>()

    /** Pending keys, oldest first; the newest runs next. */
    private val order = ArrayDeque<RenderKey>()
    private val workers = 2
    private var running = 0
    private val pages = LinkedHashMap<String, Deferred<PenpotSVG.Page>>()
    private val idle = mutableListOf<WebView>()
    private var host: ViewGroup? = null

    /** The window's container the web views live in, behind the app's views. */
    fun attach(container: ViewGroup) {
        host = container
    }

    /** The board drawn at [kind]'s size, from the cache or rendered now. */
    suspend fun image(board: Board, context: RenderContext, kind: RenderKey.Kind = RenderKey.Kind.Preview): Bitmap? =
        image(context.key(board.id, kind), Job(context, board, null))

    /** A document made elsewhere (an asset's sample), drawn and cached under [id]. */
    suspend fun image(drawing: PenpotSVG.Drawing, id: String, context: RenderContext, kind: RenderKey.Kind = RenderKey.Kind.Preview): Bitmap? =
        image(context.key(id, kind), Job(context, null, drawing))

    /** The parsed page a board is drawn from (the Inspect mode reads it too). */
    suspend fun page(pageID: String, context: RenderContext): PenpotSVG.Page? =
        withContext(Dispatchers.Main.immediate) { runCatching { loadPage(pageID, context) }.getOrNull() }

    private suspend fun image(key: RenderKey, job: Job): Bitmap? {
        cache.image(key)?.let { return it }
        if (!isOnline()) return null
        return withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                val existing = jobs[key]
                if (existing != null) {
                    existing.waiters += continuation
                    order.remove(key)
                } else {
                    jobs[key] = job.also { it.waiters += continuation }
                }
                order.addLast(key)
                continuation.invokeOnCancellation {
                    scope.launch { leave(key, continuation) }
                }
                runNext()
            }
        }
    }

    /** A caller went away: a job nobody waits for leaves the queue. */
    private fun leave(key: RenderKey, continuation: CancellableContinuation<Bitmap?>) {
        val job = jobs[key] ?: return
        job.waiters.remove(continuation)
        if (job.waiters.isEmpty() && key in order) {
            jobs.remove(key)
            order.remove(key)
        }
    }

    private fun runNext() {
        while (running < workers && order.isNotEmpty()) {
            val key = order.removeLast()
            val job = jobs[key] ?: continue
            val host = host ?: return
            running += 1
            val webView = if (idle.isNotEmpty()) idle.removeAt(idle.size - 1) else makeWebView(host)
            scope.launch {
                val bitmap = try {
                    render(job, key, webView)
                } catch (error: Exception) {
                    Log.w(TAG, "${job.board?.name ?: key.boardID} failed", error)
                    null
                }
                if (bitmap != null) cache.store(bitmap, key)
                jobs.remove(key)?.waiters?.forEach { if (it.isActive) it.resume(bitmap) }
                idle += webView
                running -= 1
                runNext()
                if (running == 0 && order.isEmpty()) releaseIdle()
            }
        }
    }

    /** The queue ran dry: the web views (and their renderer processes' memory) go. */
    private fun releaseIdle() {
        for (webView in idle) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        }
        idle.clear()
    }

    // MARK: Rendering

    private suspend fun render(job: Job, key: RenderKey, webView: WebView): Bitmap? {
        val started = System.currentTimeMillis()
        val context = job.context
        val drawing = job.drawing ?: run {
            val board = job.board ?: return null
            val page = loadPage(board.pageID, context)
            // Texts Penpot's editor never laid out have stale sizes, and so have the flex
            // layouts around them: the web view lays the board out first, as the editor would.
            var layout = emptyMap<String, io.github.girafic.viewerforpenpot.svg.Rect>()
            val probe = if (page.needsLayout(board.id)) page.layoutProbe(board.id) else null
            if (probe != null) {
                load(webView, probe, context, 1.0, 1024, 1024)
                val measured = evaluate(webView, PenpotSVG.LAYOUT_SCRIPT)
                if (measured != null) layout = page.layout(measured, board.id)
            }
            page.drawing(board.id, layout) ?: return null
        }
        val width = drawing.size.width
        val height = drawing.size.height
        if (width <= 0 || height <= 0) return null
        // Pixels per canvas unit: the kind's long side, never past the bitmap budget.
        val longSide = key.kind.longSide.toDouble()
        val budget = when (key.kind) {
            RenderKey.Kind.Preview -> 2_000_000.0
            RenderKey.Kind.Detail -> 12_000_000.0
            RenderKey.Kind.Prototype -> 10_000_000.0
        }
        val across = if (key.kind == RenderKey.Kind.Prototype) width else max(width, height)
        var scale = min(longSide / across, 4.0)
        scale = min(scale, sqrt(budget / (width * height)))
        scale = min(scale, 8192 / max(width, height))
        val pixelWidth = max(1, ceil(width * scale).toInt())
        val pixelHeight = max(1, ceil(height * scale).toInt())
        load(webView, drawing.html, context, scale, pixelWidth, pixelHeight)
        val bitmap = capture(webView, pixelWidth, pixelHeight)
        Log.i(TAG, "${job.board?.name ?: key.boardID} in ${System.currentTimeMillis() - started} ms (${drawing.html.length / 1000} KB, ${pixelWidth}×$pixelHeight)")
        return bitmap
    }

    /**
     * Loads [html] at [scale] pixels per canvas unit into a [width]×[height] px web view and
     * waits for its fonts: text laid out before they arrive would be drawn in a fallback face.
     * A font that never loads mustn't hold the board.
     */
    private suspend fun load(webView: WebView, html: String, context: RenderContext, scale: Double, width: Int, height: Int) {
        sessionToken(context.server)?.let { token ->
            CookieManager.getInstance().setCookie(context.server, "auth-token=$token; Path=/")
        }
        val density = webView.resources.displayMetrics.density
        val zoom = scale / density
        val document = html.replaceFirst("</head>", "<style>html{zoom:$zoom}</style></head>")
        webView.layoutParams = FrameLayout.LayoutParams(width, height)
        webView.requestLayout()
        val finished = CompletableDeferred<Unit>()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                finished.complete(Unit)
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                finished.completeExceptionally(IllegalStateException("render process gone"))
                return true
            }
        }
        webView.loadDataWithBaseURL("${context.server}/", document, "text/html", "utf-8", null)
        withTimeoutOrNull(30_000) { finished.await() } ?: error("page load timed out")
        // Layout first, which is what requests the fonts; then wait for them (5 s at most).
        evaluate(webView, "document.body.getBoundingClientRect(); document.fonts.ready.then(() => window.__fontsReady = true); true")
        withTimeoutOrNull(5_000) {
            while (evaluate(webView, "window.__fontsReady === true") != "true") delay(50)
        }
    }

    /** The web view's pixels once what it shows has been laid out and painted. */
    private suspend fun capture(webView: WebView, width: Int, height: Int): Bitmap {
        suspendCancellableCoroutine { continuation ->
            webView.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    if (continuation.isActive) continuation.resume(Unit)
                }
            })
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        webView.draw(Canvas(bitmap))
        return bitmap
    }

    /** A script's result: a JSON value, decoded when it is a string. */
    private suspend fun evaluate(webView: WebView, script: String): String? = suspendCancellableCoroutine { continuation ->
        webView.evaluateJavascript(script) { result ->
            val value = if (result == null || result == "null") null
            else if (result.startsWith("\"")) runCatching { PenpotJson.decodeFromString(String.serializer(), result) }.getOrNull()
            else result
            if (continuation.isActive) continuation.resume(value)
        }
    }

    /** The parsed page if it is in memory already, without a request: the page before a live change. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun cachedPage(pageID: String, context: RenderContext): PenpotSVG.Page? {
        val task = pages[pageKey(pageID, context)] ?: return null
        return if (task.isCompleted && !task.isCancelled) runCatching { task.getCompleted() }.getOrNull() else null
    }

    private fun pageKey(pageID: String, context: RenderContext) =
        "${context.server}|${context.cacheFileID}|$pageID|${context.revision}|${context.shareID ?: ""}"

    /** The parsed page, fetched once for all its boards; the last two stay. */
    private suspend fun loadPage(pageID: String, context: RenderContext): PenpotSVG.Page {
        val key = pageKey(pageID, context)
        pages.remove(key)?.let { existing ->
            pages[key] = existing
            return existing.await()
        }
        val task = scope.async {
            val version = context.version
            val json = if (version != null) {
                version.pageJSON[pageID] ?: throw PenpotError.Server(404, null)
            } else {
                context.client.pageJSON(context.fileID, pageID, context.revision)
            }
            val page = withContext(Dispatchers.Default) { PenpotSVG.Page(json, context.server) }
            page.shareID = context.shareID
            val teamID = context.teamID
            if (teamID != null && page.customFontIDs.isNotEmpty()) {
                page.customFonts = runCatching { context.client.fontVariants(teamID) }.getOrDefault(emptyList())
            }
            page
        }
        pages[key] = task
        while (pages.size > 2) pages.remove(pages.keys.first())
        return try {
            task.await()
        } catch (error: Exception) {
            pages.remove(key)
            throw error
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun makeWebView(host: ViewGroup): WebView = WebView(host.context).apply {
        settings.javaScriptEnabled = true
        settings.loadsImagesAutomatically = true
        settings.blockNetworkImage = false
        // The design's own sizes, whatever the phone's: a web view scales text by the system
        // font size (130 % wrapped "Shop all" onto two lines) and raises any text under 8 px.
        settings.textZoom = 100
        settings.minimumFontSize = 1
        settings.minimumLogicalFontSize = 1
        // An opaque web view paints white under the page: boards without a fill, islands and
        // the prototype's fixed layers would show white boxes.
        setBackgroundColor(Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        host.addView(this, 0, FrameLayout.LayoutParams(1024, 1024))
    }

    private companion object {
        const val TAG = "BoardRenderer"
    }
}
