package io.github.girafic.viewerforpenpot.render

import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.model.FileVersion
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.Build
import android.view.Choreographer
import android.view.View
import androidx.annotation.RequiresApi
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
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlin.coroutines.resume
import kotlin.math.abs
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
                val render = try {
                    render(job, key, webView)
                } catch (error: Exception) {
                    Log.w(TAG, "${job.board?.name ?: key.boardID} failed", error)
                    null
                }
                // An incomplete board is shown but not kept: drawn again next time, it has
                // what was missing.
                if (render != null && render.complete) cache.store(render.bitmap, key)
                val bitmap = render?.bitmap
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

    /**
     * A board drawn, and whether everything it shows had arrived. Only a complete one is
     * cached: one missing an image would stay that way for the file's revision.
     */
    private class Render(val bitmap: Bitmap, val complete: Boolean)

    private suspend fun render(job: Job, key: RenderKey, webView: WebView): Render? {
        val started = System.currentTimeMillis()
        val context = job.context
        val name = job.board?.name ?: key.boardID
        val missing = mutableListOf<String>()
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
        // By the GPU a window-sized piece at a time where it can, else in software at once.
        val view = gpuViewport(pixelWidth, pixelHeight)
        val (viewWidth, viewHeight) = view ?: (pixelWidth to pixelHeight)
        missing += loadFully(webView, drawing.html, context, scale, viewWidth, viewHeight, name)
        if (!awaitSize(webView, viewWidth, viewHeight)) missing += "its size"
        var bitmap = if (view != null) captureByGPU(webView, pixelWidth, pixelHeight, viewWidth, viewHeight) else null
        val byGPU = bitmap != null
        if (bitmap == null) {
            if (view != null) {
                Log.w(TAG, "$name: the GPU gave no picture, drawn in software")
                resize(webView, pixelWidth, pixelHeight)
                if (!awaitSize(webView, pixelWidth, pixelHeight)) missing += "its size"
            }
            bitmap = capture(webView, pixelWidth, pixelHeight)
        }
        Log.i(TAG, "$name in ${System.currentTimeMillis() - started} ms (${drawing.html.length / 1000} KB, ${pixelWidth}×$pixelHeight" +
            "${if (byGPU) ", GPU" else ""})")
        if (missing.isNotEmpty()) Log.w(TAG, "$name drawn without ${missing.joinToString()}: not cached")
        return Render(bitmap, missing.isEmpty())
    }

    /**
     * [load], and once more where something didn't arrive: an image whose connection broke
     * off is usually whole the second time.
     */
    private suspend fun loadFully(
        webView: WebView, html: String, context: RenderContext, scale: Double, width: Int, height: Int, name: String,
    ): List<String> {
        val missing = load(webView, html, context, scale, width, height)
        if (missing.isEmpty()) return missing
        Log.w(TAG, "$name: ${missing.joinToString()} didn't arrive, loading it again")
        return load(webView, html, context, scale, width, height)
    }

    /**
     * Loads [html] at [scale] pixels per canvas unit into a [width]×[height] px web view and
     * waits for its fonts: text laid out before they arrive would be drawn in a fallback face.
     * A font that never loads mustn't hold the board.
     *
     * Returns the images that didn't arrive ([CHECK_SCRIPT]). The page finishes loading once
     * every image has arrived or failed, but one whose connection broke off is still drawn as
     * far as it came: a PNG down to the rows that arrived, an interlaced one blurred, and the
     * board was cached like that for its revision.
     */
    private suspend fun load(webView: WebView, html: String, context: RenderContext, scale: Double, width: Int, height: Int): List<String> {
        sessionToken(context.server)?.let { token ->
            CookieManager.getInstance().setCookie(context.server, "auth-token=$token; Path=/")
        }
        val density = webView.resources.displayMetrics.density
        val zoom = scale / density
        val document = html.replaceFirst("</head>", "$FIXED_SCALE<style>html{zoom:$zoom}</style><script>$WATCH_SCRIPT</script></head>")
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
        evaluate(webView, "document.body.getBoundingClientRect(); true")
        withTimeoutOrNull(5_000) {
            while (evaluate(webView, "document.fonts.status") != "loaded") delay(50)
        }
        val missing = evaluate(webView, CHECK_SCRIPT) ?: return listOf("the page")
        return runCatching { PenpotJson.decodeFromString(ListSerializer(String.serializer()), missing) }
            .getOrElse { listOf("the page") }
    }

    /**
     * Whether the web view and the page in it are [width]×[height] px. The view takes its new
     * size at the next layout pass and the page after that; drawn before, the board would be
     * cut off at the old size. The page's own size is in whole CSS pixels, and its scale is 1
     * ([FIXED_SCALE]).
     */
    private suspend fun awaitSize(webView: WebView, width: Int, height: Int): Boolean {
        val slack = webView.resources.displayMetrics.density + 1
        suspend fun sized(): Boolean {
            if (webView.width != width || webView.height != height) return false
            val page = evaluate(webView, "[Math.round(innerWidth * devicePixelRatio), Math.round(innerHeight * devicePixelRatio), " +
                "Math.round((window.visualViewport ? visualViewport.scale : 1) * 1000)]")
                ?.trim('[', ']')?.split(',')?.mapNotNull { it.trim().toIntOrNull() }
            return page != null && page.size == 3 && abs(page[0] - width) <= slack && abs(page[1] - height) <= slack && page[2] == 1000
        }
        return withTimeoutOrNull(2_000) {
            while (!sized()) delay(16)
            true
        } ?: false
    }

    private fun resize(webView: WebView, width: Int, height: Int) {
        webView.layoutParams = FrameLayout.LayoutParams(width, height)
        webView.requestLayout()
    }

    /**
     * The size the web view takes for drawing a [width]×[height] px board by the GPU
     * ([captureByGPU]), or null where the software draw has to do (Android 9, no window).
     * The window's size at most: the web view rasters only what is on or near the window.
     * Whole CSS pixels, so the pieces meet without a seam.
     */
    private fun gpuViewport(width: Int, height: Int): Pair<Int, Int>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        // A window in the background draws nothing, and the pieces would never come.
        val host = host?.takeIf { it.isAttachedToWindow && it.windowVisibility == View.VISIBLE && it.width > 0 && it.height > 0 }
            ?: return null
        val step = cssPixelStep(host.resources.displayMetrics.density)
        fun side(length: Int, room: Int): Int {
            if (room < step) return length
            val whole = ceil(length / step.toDouble()).toInt() * step
            return if (whole <= room) whole else room / step * step
        }
        return side(width, host.width) to side(height, host.height)
    }

    /**
     * The board drawn by the GPU: the web view's own frames, a window-sized piece at a time,
     * the document scrolled to each. The software draw ([capture]) rasters the whole document
     * again on the main thread: a board whose shadows have a spread (`feMorphology`, its cost
     * grows with the radius) took 9 s there and froze the app; by the GPU 0.6 s. Null where the
     * GPU gives no picture.
     */
    private suspend fun captureByGPU(webView: WebView, width: Int, height: Int, viewWidth: Int, viewHeight: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val density = webView.resources.displayMetrics.density
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                val wanted = max(0, min(x, width - viewWidth)) to max(0, min(y, height - viewHeight))
                // Where it scrolled to: the last piece of a side ends at the document's end.
                val at = evaluate(webView, "scrollTo(${wanted.first / density},${wanted.second / density});" +
                    "[Math.round(scrollX*devicePixelRatio),Math.round(scrollY*devicePixelRatio)]")
                    ?.trim('[', ']')?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.takeIf { it.size == 2 } ?: return null
                // Ready to be drawn, then drawn in the window: only then is the frame scrolled.
                // The app going to the background stops the frames: then the software draw.
                withTimeoutOrNull(FRAME_TIMEOUT) {
                    awaitVisualState(webView)
                    webView.invalidate()
                    awaitFrame()
                    awaitFrame()
                } ?: return null
                val piece = pieceByGPU(webView, viewWidth, viewHeight) ?: return null
                canvas.drawBitmap(piece, at[0].toFloat(), at[1].toFloat(), null)
                piece.recycle()
                x += viewWidth
            }
            y += viewHeight
        }
        return bitmap
    }

    /** What the web view shows, drawn through a renderer of its own into a buffer. */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun pieceByGPU(webView: WebView, width: Int, height: Int): Bitmap? = runCatching {
        val node = RenderNode("board").apply { setPosition(0, 0, width, height) }
        val recording = node.beginRecording(width, height)
        // The parent applies a view's scroll when it draws it; here that is this.
        recording.translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
        webView.draw(recording)
        node.endRecording()
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
        val renderer = HardwareRenderer()
        try {
            renderer.isOpaque = false
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            reader.acquireNextImage()?.use { image ->
                val buffer = image.hardwareBuffer ?: return@use null
                buffer.use { Bitmap.wrapHardwareBuffer(it, ColorSpace.get(ColorSpace.Named.SRGB))?.copy(Bitmap.Config.ARGB_8888, false) }
            }
        } finally {
            renderer.destroy()
            reader.close()
            node.discardDisplayList()
        }
    }.onFailure { Log.w(TAG, "no picture from the GPU", it) }.getOrNull()

    private suspend fun awaitVisualState(webView: WebView) = suspendCancellableCoroutine { continuation ->
        webView.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) {
                if (continuation.isActive) continuation.resume(Unit)
            }
        })
    }

    private suspend fun awaitFrame() = suspendCancellableCoroutine { continuation ->
        Choreographer.getInstance().postFrameCallback { if (continuation.isActive) continuation.resume(Unit) }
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
                version.pageJSON(pageID) ?: throw PenpotError.Server(404, null)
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
        // Only then does a page's viewport tag count ([FIXED_SCALE]).
        settings.useWideViewPort = true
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

        /** How long a piece may take to be ready and drawn before the software draw takes over. */
        const val FRAME_TIMEOUT = 3_000L

        /** The fewest device pixels that are a whole number of CSS pixels (2.625 → 21). */
        fun cssPixelStep(density: Float): Int =
            (1..160).firstOrNull { abs(it * density - Math.round(it * density)) < 1e-3 }?.let { Math.round(it * density) } ?: 1

        /**
         * In every document's head. A page wider than its web view is scaled up along with it
         * when the view grows, as it does from measuring a layout (1024 px) to drawing the board
         * (3200 px): the board came out three times as large, cut off. So the page's scale stays 1.
         */
        const val FIXED_SCALE = "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,minimum-scale=1,maximum-scale=1\">"

        /**
         * In the document's head, before its body: notes the address of every image that
         * fails to load. On the root element in the capture phase, since `error` doesn't bubble.
         * The page keeps 250 resource timings unless told otherwise ([CHECK_SCRIPT] reads them).
         */
        const val WATCH_SCRIPT = "performance.setResourceTimingBufferSize(100000);" +
            "window.__failed=[];document.documentElement.addEventListener('error',function(e){var t=e.target;" +
            "if(t&&t.localName==='image')__failed.push(t.href&&t.href.baseVal||'');" +
            "else if(t&&t.localName==='img')__failed.push(t.currentSrc||t.src||'')},true);"

        /**
         * The server's images the loaded page lacks, as a JSON array of their names: those that
         * failed for want of a whole answer (a broken connection, a 5xx). A 4xx means the server
         * has no such file, and Penpot draws the board without it too. Images from elsewhere
         * and fonts are left out: where they can't be reached, they mostly never can, and the
         * board would never be kept.
         */
        const val CHECK_SCRIPT = "(function(){var status={},origin=new URL(document.baseURI).origin;" +
            "performance.getEntriesByType('resource').forEach(function(e){status[e.name]=e.responseStatus||0});" +
            "var missing=[];(window.__failed||[]).forEach(function(href){var url;" +
            "try{url=new URL(href,document.baseURI)}catch(e){return}" +
            "if(url.origin!==origin)return;" +
            "var s=status[url.href]||0;if(s>=400&&s<500&&s!==408&&s!==429)return;" +
            "missing.push(url.pathname.split('/').pop()+(s?' ('+s+')':''))});" +
            "return missing})()"
    }
}
