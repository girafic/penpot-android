package io.github.girafic.viewerforpenpot.ui.viewer.prototype

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.model.PrototypeFlow
import io.github.girafic.viewerforpenpot.model.ShapeInteraction
import io.github.girafic.viewerforpenpot.prototype.PrototypeAction
import io.github.girafic.viewerforpenpot.prototype.PrototypeInteractionsMode
import io.github.girafic.viewerforpenpot.prototype.PrototypeModel
import io.github.girafic.viewerforpenpot.prototype.PrototypeTransition
import io.github.girafic.viewerforpenpot.prototype.PrototypeZoom
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.render.RenderKey
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.Rect
import io.github.girafic.viewerforpenpot.svg.Size
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/** The transition's easing as Compose's cubic bezier. */
internal val PrototypeTransition.easing: Easing
    get() = CubicBezierEasing(
        controlPoints.first.x.toFloat(), controlPoints.first.y.toFloat(),
        controlPoints.second.x.toFloat(), controlPoints.second.y.toFloat(),
    )

internal val PrototypeTransition.animates: Boolean
    get() = kind != PrototypeTransition.Kind.None && duration > 0

private val PrototypeTransition.millis: Int get() = (duration * 1000).toInt()

/** An open overlay (`viewer-overlays`). */
class OverlayState(
    val id: String,
    /** Where it opened, in the board's coordinates. */
    val frame: Rect,
    val bitmap: Bitmap,
    val closesOnTapOutside: Boolean,
    val dimsBackground: Boolean,
    /** How it opened; closing by a tap outside plays it backwards. */
    val transition: PrototypeTransition,
    /** Placed against a shape fixed when scrolling: it keeps its place on screen too (`fixed-source?`). */
    val isFixed: Boolean,
) {
    val image: ImageBitmap = bitmap.asImageBitmap()

    /** How far it is from where it rests (board units) and its opacity, while it moves. */
    val dx = Animatable(0f)
    val dy = Animatable(0f)
    val alpha = Animatable(1f)

    /** Its hotspots, in its own coordinates: what "Show interactions" marks. */
    var hotspots: List<Rect> = emptyList()

    /** The same overlay for the external display's stage, coming in with [transition]. */
    fun copy(transition: PrototypeTransition) =
        OverlayState(id, frame, bitmap, closesOnTapOutside, dimsBackground, transition, isFixed)
}

/**
 * One board on the stage (the iOS app's `BoardViewport`): its render, zoomed to Penpot's
 * fit, fill or 100 % (and by pinching), scrolling where it is larger than the screen. Shapes
 * fixed when scrolling are a layer of their own that keeps its place on screen; open
 * overlays sit above everything, in the board's coordinates. Positions are in pixels on
 * screen, the board's own units for what is on it.
 */
class ViewportState(val board: Board, val baseBitmap: Bitmap, val fixedBitmap: Bitmap?) {
    /**
     * Its hotspots, those that scroll with the board and those fixed when it scrolls
     * (unscrolled): what "Show interactions" marks.
     */
    var hotspots: Pair<List<Rect>, List<Rect>> = emptyList<Rect>() to emptyList()
    val base: ImageBitmap = baseBitmap.asImageBitmap()
    val fixed: ImageBitmap? = fixedBitmap?.asImageBitmap()
    val boardWidth = board.selrect.width.toFloat()
    val boardHeight = board.selrect.height.toFloat()

    var size by mutableStateOf(IntSize.Zero)
        private set

    /** Pixels per board unit. */
    var scale by mutableStateOf(1f)
        private set

    /** How far the content has scrolled, in pixels. */
    var scroll by mutableStateOf(Offset.Zero)
        private set
    private var minScale = 0.01f
    private var maxScale = 8f
    var mode = PrototypeZoom.Fit
        private set

    val overlays = mutableStateListOf<OverlayState>()

    /** Where it is during a transition, as fractions of the stage, and its opacity. */
    val shiftX = Animatable(0f)
    val shiftY = Animatable(0f)
    val alpha = Animatable(1f)

    /** Where a tap would have done something, briefly ("show on click"). */
    var flashRects by mutableStateOf<List<Rect>>(emptyList())
    val flashAlpha = Animatable(0f)

    val contentWidth: Float get() = boardWidth * scale
    val contentHeight: Float get() = boardHeight * scale

    /** The margin around a board smaller than the screen, which centres it. */
    val inset: Offset
        get() = Offset(max(0f, (size.width - contentWidth) / 2), max(0f, (size.height - contentHeight) / 2))

    /** A point on the board (its units) on screen. */
    fun toScreen(x: Double, y: Double): Offset {
        val inset = inset
        return Offset(inset.x + x.toFloat() * scale - scroll.x, inset.y + y.toFloat() * scale - scroll.y)
    }

    /** A point on screen on the board, in its units. */
    fun toBoard(point: Offset): Pt {
        val inset = inset
        return Pt(((point.x - inset.x + scroll.x) / scale).toDouble(), ((point.y - inset.y + scroll.y) / scale).toDouble())
    }

    /** The screen, in the board's coordinates. */
    val visibleRect: Rect
        get() {
            val origin = toBoard(Offset.Zero)
            return Rect(origin.x, origin.y, (size.width / scale).toDouble(), (size.height / scale).toDouble())
        }

    /** How far the board has scrolled, in its own units: what fixed content moves by to stay. */
    val scrollOffset: Pt
        get() {
            val visible = visibleRect
            return Pt(max(0.0, visible.minX), max(0.0, visible.minY))
        }

    /** Whether the board is no wider than the screen: a sideways swipe pages then. */
    val fitsAcross: Boolean get() = contentWidth <= size.width + 1

    /** A new size (rotation, full screen) keeps the chosen zoom style, as Penpot refits. */
    fun resize(size: IntSize, mode: PrototypeZoom, density: Float) {
        if (size == this.size && mode == this.mode) return
        this.size = size
        apply(mode, density)
    }

    fun apply(mode: PrototypeZoom, density: Float) {
        this.mode = mode
        if (size.width <= 0 || size.height <= 0 || boardWidth <= 0 || boardHeight <= 0) return
        val target = targetScale(mode, density)
        val fit = PrototypeZoom.Fit.scale(boardSize, viewportSize).toFloat()
        minScale = min(fit, target)
        maxScale = max(target, 8 * density)
        scale = target
        scrollTo(0f)
    }

    /** Penpot's zoom styles; 100 % is one density-independent pixel per unit. */
    fun targetScale(mode: PrototypeZoom, density: Float): Float =
        if (mode == PrototypeZoom.Actual) density else mode.scale(boardSize, viewportSize).toFloat()

    private val boardSize get() = Size(boardWidth.toDouble(), boardHeight.toDouble())
    private val viewportSize get() = Size(size.width.toDouble(), size.height.toDouble())

    /** Scrolls to [y] (pixels), kept inside the board; across, a wider board stays centred. */
    fun scrollTo(y: Float) {
        scroll = clamp(Offset(max(0f, (contentWidth - size.width) / 2), y))
    }

    /** How far down the board has scrolled, 0 at the top, 1 at the bottom: the same on any screen. */
    val scrollFraction: Float
        get() {
            val range = contentHeight - size.height
            return if (range > 0) (scroll.y / range).coerceIn(0f, 1f) else 0f
        }

    fun scrollToFraction(fraction: Float) = scrollTo(max(0f, contentHeight - size.height) * fraction)

    fun scrollBy(delta: Offset) {
        scroll = clamp(scroll + delta)
    }

    /** Pinching: the board point under [focus] stays there. */
    fun zoomBy(factor: Float, focus: Offset) {
        val point = toBoard(focus)
        scale = (scale * factor).coerceIn(minScale, maxScale)
        val inset = inset
        scroll = clamp(Offset(inset.x + point.x.toFloat() * scale - focus.x, inset.y + point.y.toFloat() * scale - focus.y))
    }

    /** The keyboard's zoom, around the middle of the screen. */
    suspend fun animateZoomBy(factor: Float) {
        val start = scale
        val target = (start * factor).coerceIn(minScale, maxScale)
        val focus = Offset(size.width / 2f, size.height / 2f)
        Animatable(0f).animateTo(1f, tween(150)) { zoomBy((start + (target - start) * value) / scale, focus) }
    }

    /** Zooms to [target] (a zoom style chosen in the menu), animated. */
    suspend fun animateScale(target: Float, mode: PrototypeZoom, density: Float) {
        val start = scale
        val fit = PrototypeZoom.Fit.scale(boardSize, viewportSize).toFloat()
        minScale = min(fit, target)
        maxScale = max(target, 8 * density)
        this.mode = mode
        val focus = Offset(size.width / 2f, size.height / 2f)
        val progress = Animatable(0f)
        progress.animateTo(1f, tween(250)) {
            zoomBy((start + (target - start) * value) / scale, focus)
        }
    }

    private fun clamp(value: Offset) = Offset(
        value.x.coerceIn(0f, max(0f, contentWidth - size.width)),
        value.y.coerceIn(0f, max(0f, contentHeight - size.height)),
    )

    fun overlay(id: String): OverlayState? = overlays.firstOrNull { it.id == id }

    /** Where the overlay rests now, in the board's coordinates. */
    fun displayFrame(overlay: OverlayState): Rect {
        if (!overlay.isFixed) return overlay.frame
        val offset = scrollOffset
        return overlay.frame.offsetBy(offset.x, offset.y)
    }

    suspend fun present(overlay: OverlayState) {
        val transition = overlay.transition
        if (!transition.animates) {
            overlays += overlay
            return
        }
        val frame = displayFrame(overlay)
        val (start, alpha) = transition.overlayStart(frame, visibleRect)
        overlay.dx.snapTo((start.x - frame.x).toFloat())
        overlay.dy.snapTo((start.y - frame.y).toFloat())
        overlay.alpha.snapTo(alpha.toFloat())
        overlays += overlay
        val spec = tween<Float>(transition.millis, easing = transition.easing)
        coroutineScope {
            launch { overlay.dx.animateTo(0f, spec) }
            launch { overlay.dy.animateTo(0f, spec) }
            launch { overlay.alpha.animateTo(1f, spec) }
        }
    }

    suspend fun dismiss(id: String, transition: PrototypeTransition) {
        val overlay = overlay(id) ?: return
        if (transition.animates) {
            val frame = displayFrame(overlay)
            val (end, alpha) = transition.overlayEnd(frame, visibleRect)
            val spec = tween<Float>(transition.millis, easing = transition.easing)
            coroutineScope {
                launch { overlay.dx.animateTo((end.x - frame.x).toFloat(), spec) }
                launch { overlay.dy.animateTo((end.y - frame.y).toFloat(), spec) }
                launch { overlay.alpha.animateTo(alpha.toFloat(), spec) }
            }
        }
        overlays.remove(overlay)
    }

    /** Shows where a tap does something, briefly (Penpot's "show on click"). */
    suspend fun flash(rects: List<Rect>) {
        flashRects = rects
        if (rects.isEmpty()) return
        flashAlpha.snapTo(0f)
        flashAlpha.animateTo(1f, tween(150))
        delay(600)
        flashAlpha.animateTo(0f, tween(350))
    }
}

/**
 * The native prototype player's stage, after the iOS app's `PrototypeStageView`: one
 * viewport per board, swapped with Penpot's transitions ([PrototypeTransition]), Penpot's
 * overlays on top. What a tap runs comes from [PrototypeModel]; the boards are the app's own
 * renders, so a design system plays without Penpot's web app and its memory.
 *
 * [scope] must be a composition's: the transitions run on its frame clock.
 */
class PrototypeStage(private val scope: CoroutineScope, private val density: Float) {
    var model by mutableStateOf<PrototypeModel?>(null)
        private set
    private var context: RenderContext? = null

    /** The boards on screen, bottom first: two while a transition runs. */
    val layers = mutableStateListOf<ViewportState>()

    var current by mutableStateOf<ViewportState?>(null)
        private set

    /**
     * The flow playing, by its id: the one picked from the flow menu, or the one whose start the
     * player began at. Penpot's flow menu names it too.
     */
    var currentFlowID by mutableStateOf<String?>(null)
        private set

    /**
     * Penpot's "Interactions" menu: where a tap does something shows never, always, or
     * briefly when a tap hits nothing (the default, Penpot's "show on click").
     */
    var interactionsMode by mutableStateOf(PrototypeInteractionsMode.ShowOnClick)

    /** A board or an overlay is loading, or a transition runs: taps wait, as in Penpot. */
    var busy by mutableStateOf(false)
        private set

    private var awaitedLoads by mutableIntStateOf(0)
    val isLoading: Boolean get() = awaitedLoads > 0

    /** The board to show couldn't be drawn. */
    var renderFailed by mutableStateOf(false)
        private set

    var size = IntSize.Zero
        private set

    var zoom = PrototypeZoom.Fit
        set(value) {
            if (field == value) return
            field = value
            current?.let { viewport ->
                scope.launch { viewport.animateScale(viewport.targetScale(value, density), value, density) }
            }
            layers.filter { it !== current }.forEach { it.apply(value, density) }
            mirror?.zoom = value
        }

    /** The keyboard's zoom of the board on screen. */
    fun zoomBy(factor: Float) {
        current?.let { scope.launch { it.animateZoomBy(factor) } }
    }

    /** Back to the zoom style, where it is the chosen one already but the board was zoomed since. */
    fun refit() {
        current?.let { scope.launch { it.animateScale(it.targetScale(zoom, density), zoom, density) } }
    }

    /** Penpot's comments mode: a tap places a comment instead of running the prototype; delays wait. */
    var isCommenting by mutableStateOf(false)

    /** The laser pointer, at a point on the board shown (its units). */
    var pointer by mutableStateOf<Pt?>(null)

    /** Right to left, the next board is a swipe to the right. */
    var isRightToLeft = false

    var onOpenURL: (String) -> Unit = {}

    /** A tap on the board in comments mode: the position on the page and the board. */
    var onPlaceComment: (Point, String) -> Unit = { _, _ -> }

    /** Boards to go back to (`prev-screen`), the last one on top. */
    private val history = ArrayList<String>()

    /** Renders kept for going back and forth, the most recently used last. */
    private val documents = LinkedHashMap<String, Bitmap>(16, 0.75f, true)
    private val loads = HashMap<String, Deferred<Bitmap?>>()

    /** `after-delay` interactions waiting, keyed by the board or overlay they belong to. */
    private val delayed = HashMap<String, MutableList<Job>>()

    /** Bumped by [play]: work of an earlier page or start is dropped. */
    private var generation = 0

    private val renderer get() = ViewerApp.instance.boardRenderer

    /** Starts playing [model] at [boardID], forgetting the way back. */
    fun play(model: PrototypeModel, context: RenderContext, boardID: String) {
        generation += 1
        cancelAllDelays()
        busy = false
        history.clear()
        if (this.context != context) documents.clear()
        this.model = model
        this.context = context
        currentFlowID = model.flows.firstOrNull { it.startingFrame == boardID }?.id
        show(boardID, PrototypeTransition.instant, preserveScroll = false, remember = false)
    }

    /**
     * Plays [flow] from its start, as Penpot's flow menu does, and names it on the menu. A start
     * hidden in the view mode gives way to its first board, as there.
     */
    fun start(flow: PrototypeFlow) {
        val model = model ?: return
        val context = context ?: return
        val start = model.viewerBoard(flow.startingFrame) ?: return
        play(model, context, start)
        currentFlowID = flow.id
    }

    /**
     * The page changed live: what is drawn at another revision now is drawn again, and the
     * board on screen shows again in place, its scroll kept. A board that is gone gives way to
     * the start.
     */
    fun update(model: PrototypeModel, context: RenderContext) {
        if (context != this.context) documents.clear()
        this.model = model
        this.context = context
        val id = current?.board?.id ?: return
        if (busy) return
        if (id in model.viewerBoards) {
            show(id, PrototypeTransition.instant, preserveScroll = true, remember = false)
        } else {
            model.startBoard(null)?.let { show(it, PrototypeTransition.instant, preserveScroll = false, remember = false) }
        }
    }

    /** The stage's size changed: every board refits in its zoom style. */
    fun resize(size: IntSize) {
        this.size = size
        layers.forEach { it.resize(size, zoom, density) }
    }

    // Navigation

    /**
     * The previous or next board of the viewer's list, as Penpot's buttons and arrow keys go:
     * at once (a swipe pushes), overlays closed, remembered for going back.
     */
    fun step(by: Int, transition: PrototypeTransition = PrototypeTransition.instant) {
        val model = model ?: return
        val index = model.viewerBoards.indexOf(current?.board?.id ?: return)
        if (index < 0) return
        val target = model.viewerBoards.getOrNull(index + by) ?: return
        show(target, transition, preserveScroll = false, remember = true)
    }

    /**
     * The player's "Play automatically": the next board of the viewer's list, after the last
     * one the first again, cross-faded. Not remembered for going back: a stand runs for hours.
     */
    fun advance() {
        val model = model ?: return
        val first = model.viewerBoards.firstOrNull() ?: return
        val index = model.viewerBoards.indexOf(current?.board?.id)
        val next = if (index >= 0) model.viewerBoards.getOrNull(index + 1) ?: first else first
        if (next == current?.board?.id) return
        show(next, PrototypeTransition.slideshow, preserveScroll = false, remember = false)
    }

    /** A sideways swipe: the boards push each other along. */
    fun swipe(towardsLeft: Boolean) {
        if (busy) return
        val transition = PrototypeTransition(
            PrototypeTransition.Kind.Push, Pt(if (towardsLeft) -1.0 else 1.0, 0.0), 0.3,
            PrototypeTransition.controlPoints("ease-out"), false,
        )
        step(if (towardsLeft != isRightToLeft) 1 else -1, transition)
    }

    /** A board picked from the page's boards: as the pagination goes. */
    fun go(boardID: String) {
        if (boardID == current?.board?.id) return
        show(boardID, PrototypeTransition.instant, preserveScroll = false, remember = true)
    }

    fun goToFirstBoard() {
        val first = model?.viewerBoards?.firstOrNull() ?: return
        go(first)
    }

    // Taps

    /**
     * A tap at [point], in the viewport's board coordinates. Open overlays come first, the
     * top one first: a tap inside runs the overlay's own shapes; outside, one that closes on a
     * tap outside closes, and one with a background takes the tap
     * (`viewer-overlay-background`); otherwise the tap goes on down to the board.
     */
    fun tap(point: Pt, viewport: ViewportState) {
        val model = model ?: return
        if (viewport !== current || busy) return
        val board = viewport.board
        if (isCommenting) {
            if (Rect(0.0, 0.0, board.selrect.width, board.selrect.height).contains(point)) {
                onPlaceComment(Point(point.x + board.selrect.x, point.y + board.selrect.y), board.id)
            }
            return
        }
        for (overlay in viewport.overlays.reversed()) {
            val frame = viewport.displayFrame(overlay)
            if (frame.contains(point)) {
                val hit = model.tap(Pt(point.x - frame.minX, point.y - frame.minY), overlay.id)
                if (hit != null) {
                    run(hit, overlay, viewport)
                } else {
                    if (interactionsMode == PrototypeInteractionsMode.ShowOnClick) {
                        scope.launch { viewport.flash(model.hotspots(overlay.id).map { it.offsetBy(frame.minX, frame.minY) }) }
                    }
                }
                return
            }
            if (overlay.closesOnTapOutside) {
                close(overlay.id, overlay.transition.inverted, viewport)
                return
            }
            if (overlay.dimsBackground) return
        }
        val scroll = viewport.scrollOffset
        val hit = model.tap(point, board.id, scroll)
        if (hit != null) {
            run(hit, null, viewport)
        } else if (interactionsMode == PrototypeInteractionsMode.ShowOnClick) {
            scope.launch { viewport.flash(model.hotspots(board.id, scroll)) }
        }
    }

    /**
     * Runs what a tap (or a delay) hit, all of the shape's interactions as Penpot does.
     * [overlay] is the open overlay the shape is in, if any: overlays it opens are placed
     * from there (`frame-offset`).
     */
    private fun run(hit: PrototypeModel.Hit, overlay: OverlayState?, viewport: ViewportState) {
        val model = model ?: return
        for (interaction in hit.interactions) {
            when (val action = PrototypeAction.of(interaction)) {
                is PrototypeAction.Navigate -> {
                    // A board hidden in the view mode is never shown: Penpot goes to its first
                    // board instead, and only closes the overlays when that is the one on screen.
                    val target = model.viewerBoard(action.to) ?: continue
                    when {
                        target == action.to ->
                            show(target, PrototypeTransition.of(action.animation), action.preserveScroll, remember = true)
                        target == viewport.board.id ->
                            show(target, PrototypeTransition.instant, preserveScroll = true, remember = false)
                        else -> show(target, PrototypeTransition.instant, preserveScroll = false, remember = true)
                    }
                }
                PrototypeAction.Back -> {
                    // Penpot goes back in the browser's history, without an animation.
                    if (busy) continue
                    val previous = history.removeLastOrNull() ?: continue
                    show(previous, PrototypeTransition.instant, preserveScroll = false, remember = false)
                }
                is PrototypeAction.OpenURL -> onOpenURL(action.url)
                is PrototypeAction.OpenOverlay -> open(action.board, interaction, hit.shapeID, overlay, viewport)
                is PrototypeAction.ToggleOverlay ->
                    if (viewport.overlay(action.board) != null) {
                        close(action.board, PrototypeTransition.of(interaction.animation).inverted, viewport)
                    } else {
                        open(action.board, interaction, hit.shapeID, overlay, viewport)
                    }
                PrototypeAction.CloseOverlay ->
                    model.closeTarget(interaction, hit.shapeID, viewport.overlays.map { it.id })?.let {
                        close(it, PrototypeTransition.of(interaction.animation), viewport)
                    }
                PrototypeAction.None -> Unit
            }
        }
    }

    // Boards

    private fun show(boardID: String, transition: PrototypeTransition, preserveScroll: Boolean, remember: Boolean) {
        if (busy) return
        val model = model ?: return
        val board = model.board(boardID) ?: return
        busy = true
        val generation = generation
        scope.launch {
            val (base, fixed) = documents(board, model, awaited = true)
            if (generation != this@PrototypeStage.generation) return@launch
            if (base == null) {
                busy = false
                renderFailed = true
                return@launch
            }
            renderFailed = false
            val old = current
            val viewport = ViewportState(board, base, fixed)
            viewport.hotspots = model.hotspotLayers(board.id)
            viewport.resize(size, zoom, density)
            if (preserveScroll && old != null) viewport.scrollTo(old.scroll.y)
            if (old != null) cancelDelays(old)
            if (remember && old != null) history += old.board.id
            current = viewport
            pointer = null
            mirror?.follow(MirrorEvent.Show(board, base, fixed, transition, viewport.scrollFraction))
            animate(old, viewport, transition)
            if (old != null) layers.remove(old)
            if (generation != this@PrototypeStage.generation) return@launch
            busy = false
            appeared(boardID, null, viewport, generation)
        }
    }

    /** A board's render, or with shapes fixed when scrolling its two layers. */
    private suspend fun documents(board: Board, model: PrototypeModel, awaited: Boolean): Pair<Bitmap?, Bitmap?> {
        if (model.fixedShapes(board.id).isNotEmpty()) {
            val base = document(layer(board, PenpotSVG.Page.SCROLL_LAYER_PREFIX), awaited)
            val fixed = document(layer(board, PenpotSVG.Page.FIXED_LAYER_PREFIX), awaited)
            if (base != null) return base to fixed
        }
        return document(board, awaited) to null
    }

    /** The board, or an overlay, appeared: its delays start and where it leads is drawn. */
    private fun appeared(boardID: String, overlay: OverlayState?, viewport: ViewportState, generation: Int) {
        val model = model ?: return
        val key = overlay?.let { "${viewport.board.id}/${it.id}" } ?: viewport.board.id
        for ((shapeID, interaction) in model.delayedInteractions(boardID)) {
            val delay = max(0.0, interaction.delay ?: 0.0).toLong()
            delayed.getOrPut(key) { mutableListOf() } += scope.launch {
                delay(delay)
                if (generation != this@PrototypeStage.generation || current !== viewport || busy || isCommenting) return@launch
                // An overlay's delay only runs while it is open.
                val open = overlay?.let { viewport.overlay(it.id) }
                if (overlay != null && open == null) return@launch
                run(PrototypeModel.Hit(shapeID, listOf(interaction)), open, viewport)
            }
        }
        // The boards a page turn or a swipe goes to, and (drawn first: the renderer takes the
        // newest request first) where a tap can lead, so the transition starts at once.
        if (overlay == null) {
            val index = model.viewerBoards.indexOf(boardID)
            if (index >= 0) {
                for (neighbour in listOfNotNull(model.viewerBoards.getOrNull(index - 1), model.viewerBoards.getOrNull(index + 1))) {
                    val board = model.board(neighbour) ?: continue
                    scope.launch { documents(board, model, awaited = false) }
                }
            }
        }
        for (destination in model.destinations(boardID).take(6)) {
            val board = model.board(destination) ?: continue
            scope.launch { documents(board, model, awaited = false) }
        }
    }

    private fun cancelDelays(viewport: ViewportState) {
        val id = viewport.board.id
        for (key in delayed.keys.filter { it == id || it.startsWith("$id/") }) {
            delayed.remove(key)?.forEach { it.cancel() }
        }
    }

    private fun cancelAllDelays() {
        delayed.values.flatten().forEach { it.cancel() }
        delayed.clear()
    }

    /** The board's render, from memory or drawn (shared by every caller). */
    private suspend fun document(board: Board, awaited: Boolean): Bitmap? {
        documents[board.id]?.let { return it }
        val context = context ?: return null
        if (awaited) awaitedLoads += 1
        try {
            val task = loads.getOrPut(board.id) {
                scope.async { renderer.image(board, context, RenderKey.Kind.Prototype) }
            }
            val bitmap = task.await()
            loads.remove(board.id)
            if (bitmap != null && this.context == context) {
                documents[board.id] = bitmap
                trimDocuments()
            }
            return bitmap
        } finally {
            if (awaited) awaitedLoads -= 1
        }
    }

    /** At most a few renders stay in memory (the disk cache has the rest); never those on screen. */
    private fun trimDocuments() {
        if (documents.size <= MAX_DOCUMENTS) return
        val shown = layers.flatMap { viewport -> listOf(viewport.board.id) + viewport.overlays.map { it.id } }.toSet()
        val iterator = documents.keys.iterator()
        while (documents.size > MAX_DOCUMENTS && iterator.hasNext()) {
            val id = iterator.next()
            if ((PenpotSVG.Page.layer(id)?.first ?: id) !in shown) iterator.remove()
        }
    }

    // Overlays

    private fun open(
        destination: String,
        interaction: ShapeInteraction,
        shapeID: String,
        source: OverlayState?,
        viewport: ViewportState,
    ) {
        val model = model ?: return
        if (busy || viewport.overlay(destination) != null) return
        val board = model.board(destination) ?: return
        val frame = model.overlayFrame(
            interaction, shapeID, viewport.board.id,
            source?.frame?.origin ?: Pt.zero, viewport.overlays.isNotEmpty(),
        ) ?: return
        busy = true
        val generation = generation
        scope.launch {
            val bitmap = document(board, awaited = true)
            if (generation != this@PrototypeStage.generation || current !== viewport) return@launch
            if (bitmap == null) {
                busy = false
                return@launch
            }
            val overlay = OverlayState(
                destination, frame, bitmap,
                closesOnTapOutside = interaction.closeClickOutside ?: false,
                dimsBackground = interaction.backgroundOverlay ?: false,
                transition = PrototypeTransition.of(interaction.animation),
                isFixed = model.isFixedSource(interaction, shapeID) || (source?.isFixed ?: false),
            )
            overlay.hotspots = model.hotspots(destination)
            mirror?.follow(MirrorEvent.Open(overlay))
            viewport.present(overlay)
            if (generation != this@PrototypeStage.generation) return@launch
            busy = false
            appeared(destination, overlay, viewport, generation)
        }
    }

    private fun close(id: String, transition: PrototypeTransition, viewport: ViewportState) {
        if (busy || viewport.overlay(id) == null) return
        busy = true
        delayed.remove("${viewport.board.id}/$id")?.forEach { it.cancel() }
        mirror?.follow(MirrorEvent.Close(id, transition))
        scope.launch {
            viewport.dismiss(id, transition)
            busy = false
        }
    }

    // The external display

    /**
     * What the presenting stage hands its mirror on the external display (the iOS app's
     * `MirrorEvent`): each board with its transition, overlays opening and closing. The mirror
     * takes the renders the presenting stage has, so it never draws and keeps no model.
     */
    sealed interface MirrorEvent {
        /** A board coming in with [transition], scrolled to [scroll] (0 the top, 1 the bottom). */
        class Show(val board: Board, val base: Bitmap, val fixed: Bitmap?, val transition: PrototypeTransition, val scroll: Float) : MirrorEvent
        class Open(val overlay: OverlayState, val transition: PrototypeTransition = overlay.transition) : MirrorEvent
        class Close(val id: String, val transition: PrototypeTransition) : MirrorEvent
    }

    /** The external display's stage, following this one; set, it gets what is on screen now. */
    var mirror: PrototypeStage? = null
        set(value) {
            field = value
            syncMirror()
        }

    private val mirrorQueue = ArrayDeque<MirrorEvent>()
    private var isFollowing = false

    /** Hands the mirror what is on screen now, at once: it came in mid-presentation. */
    private fun syncMirror() {
        val mirror = mirror ?: return
        mirror.zoom = zoom
        val current = current ?: return
        if (busy) return
        mirror.follow(MirrorEvent.Show(current.board, current.baseBitmap, current.fixedBitmap, PrototypeTransition.instant, current.scrollFraction))
        for (overlay in current.overlays) mirror.follow(MirrorEvent.Open(overlay, PrototypeTransition.instant))
    }

    /**
     * Shows what the presenting stage showed, one change after another. A new board replaces
     * whatever was still waiting: those changes belonged to boards it leaves.
     */
    fun follow(event: MirrorEvent) {
        if (event is MirrorEvent.Show) mirrorQueue.clear()
        mirrorQueue.addLast(event)
        drainMirrorQueue()
    }

    /** The presenting stage's board scrolled. */
    fun followScroll(fraction: Float) {
        if (!isFollowing) current?.scrollToFraction(fraction)
    }

    private fun drainMirrorQueue() {
        if (isFollowing) return
        val event = mirrorQueue.removeFirstOrNull() ?: return
        isFollowing = true
        scope.launch {
            try {
                apply(event)
            } finally {
                isFollowing = false
                drainMirrorQueue()
            }
        }
    }

    private suspend fun apply(event: MirrorEvent) {
        when (event) {
            is MirrorEvent.Show -> {
                val old = current
                val viewport = ViewportState(event.board, event.base, event.fixed)
                viewport.resize(size, zoom, density)
                viewport.scrollToFraction(event.scroll)
                current = viewport
                animate(old, viewport, event.transition)
                if (old != null) layers.remove(old)
            }
            is MirrorEvent.Open -> current?.let { viewport ->
                if (viewport.overlay(event.overlay.id) == null) viewport.present(event.overlay.copy(event.transition))
            }
            is MirrorEvent.Close -> current?.dismiss(event.id, event.transition)
        }
    }

    // Transitions

    private suspend fun animate(old: ViewportState?, new: ViewportState, transition: PrototypeTransition) {
        if (old == null || !transition.animates || old !in layers) {
            layers += new
            return
        }
        val motion = transition.motion
        new.shiftX.snapTo(motion.newFrom.x.toFloat())
        new.shiftY.snapTo(motion.newFrom.y.toFloat())
        new.alpha.snapTo(motion.newAlphaFrom.toFloat())
        if (motion.oldOnTop) layers.add(layers.indexOf(old), new) else layers += new
        val millis = transition.millis
        val easing = transition.easing
        coroutineScope {
            if (transition.kind == PrototypeTransition.Kind.Dissolve) {
                // Penpot's three keyframes: the new board is fully there halfway through, and
                // only then (a third to two thirds in) does the old one fade, so the
                // background never shows between them.
                launch { new.alpha.animateTo(1f, tween(millis / 2, easing = easing)) }
                launch { old.alpha.animateTo(0f, tween(millis / 3, delayMillis = millis / 3, easing = easing)) }
            } else {
                val spec = tween<Float>(millis, easing = easing)
                launch { new.shiftX.animateTo(0f, spec) }
                launch { new.shiftY.animateTo(0f, spec) }
                launch { new.alpha.animateTo(1f, spec) }
                launch { old.shiftX.animateTo(motion.oldTo.x.toFloat(), spec) }
                launch { old.shiftY.animateTo(motion.oldTo.y.toFloat(), spec) }
                launch { old.alpha.animateTo(motion.oldAlphaTo.toFloat(), spec) }
            }
        }
    }

    private companion object {
        const val MAX_DOCUMENTS = 8

        fun layer(board: Board, prefix: String) = board.copy(id = prefix + board.id)
    }
}
