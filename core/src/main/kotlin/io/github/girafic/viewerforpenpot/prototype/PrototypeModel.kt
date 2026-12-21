package io.github.girafic.viewerforpenpot.prototype

import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.PenpotPage
import io.github.girafic.viewerforpenpot.model.PrototypeAnimation
import io.github.girafic.viewerforpenpot.model.PrototypeFlow
import io.github.girafic.viewerforpenpot.model.Shape
import io.github.girafic.viewerforpenpot.model.ShapeInteraction
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.Rect
import io.github.girafic.viewerforpenpot.svg.Size
import java.net.URI
import kotlin.math.max
import kotlin.math.min

/**
 * A page's prototype as the native player plays it (the iOS app's `PrototypeModel`): what a
 * tap on a board runs, what runs on its own after a delay, where overlays open, what stays
 * put while a board scrolls, and where the flows start. It follows Penpot's viewer
 * (`ui/viewer/shapes.cljs`, `data/viewer.cljs`, `types/shape/interactions.cljc`):
 * - A click or mouse-press runs on the front-most shape under the pointer that has one,
 *   or its first ancestor that does (the DOM event stops there). Groups paint nothing of
 *   their own; a board only where it has a fill.
 * - Hover events have no touch equivalent.
 * - `after-delay` interactions run that long after their board appears.
 * - Shapes fixed when scrolling sit in a layer above the board that doesn't scroll, so they
 *   take taps first, where they show.
 *
 * Geometry is the stored `selrect` in page coordinates; the player works in a board's own
 * coordinates, its top-left corner at the origin.
 */
class PrototypeModel(val pageID: String, val page: PenpotPage) {
    /** The page's flows by name, as Penpot's flow menu lists them. */
    val flows: List<PrototypeFlow> = (page.flows ?: page.options?.flows.orEmpty())
        .filter { flow -> flow.startingFrame?.let { page.objects[it] != null } == true }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name.orEmpty() })

    /** The boards the viewer's previous / next step through, nested frames too. */
    val viewerBoards: List<String> = page.viewerFrameIDs().filter { isBoard(page.objects[it]) }

    /** The page's root boards, to tell comments on nested frames from their neighbours'. */
    val rootBoardIDs: Set<String> = page.objects[Board.ROOT_FRAME_ID]?.shapes.orEmpty()
        .filter { page.objects[it]?.type == "frame" }.toSet()

    /** What a tap hit: the shape whose interactions run (an overlay is placed against it). */
    data class Hit(val shapeID: String, val interactions: List<ShapeInteraction>)

    private val objects get() = page.objects

    /** A board (a root or a nested frame) as the renderer draws it. */
    fun board(id: String): Board? {
        val shape = objects[id] ?: return null
        if (!isBoard(shape)) return null
        return Board(id, pageID, shape.name ?: "", shape.selrect!!)
    }

    /**
     * Where playing starts, as Penpot's view mode picks it: [preferred] (the board played from)
     * when the view mode shows it, else its first board; without one, the first flow's start
     * (`go-to-frame-auto`). Null when the view mode shows no board at all: Penpot then shows
     * "No boards found on the page.", whatever was asked for.
     */
    fun startBoard(preferred: String?): String? =
        if (preferred != null) viewerBoard(preferred) else viewerBoard(flows.firstOrNull()?.startingFrame)

    /**
     * The board going to [id] shows, as Penpot's viewer does (`go-to-frame`): [id] when the
     * view mode shows it, else its first board, also for a link to a board hidden in the view
     * mode. Overlays are the exception: they open hidden boards too.
     */
    fun viewerBoard(id: String?): String? =
        if (id != null && id in viewerBoards) id else viewerBoards.firstOrNull()

    // Taps

    /**
     * What a tap at [point] on the board runs, or null (the player then flashes the hotspots,
     * as Penpot's "show on click" does). [scroll] is how far the board has scrolled: fixed
     * shapes sit that much further.
     */
    fun tap(point: Pt, boardID: String, scroll: Pt = Pt.zero): Hit? {
        val board = board(boardID) ?: return null
        if (!Rect(0.0, 0.0, board.selrect.width, board.selrect.height).contains(point)) return null
        val fixed = fixedSubtree(boardID)
        val fixedPoint = Pt(point.x - scroll.x, point.y - scroll.y)
        val order = frontToBack(boardID)
        val hit = order.firstOrNull { it in fixed && rect(it, board)?.contains(fixedPoint) == true }
            ?: order.firstOrNull { it !in fixed && rect(it, board)?.contains(point) == true }
        var cursor = hit ?: boardID
        while (true) {
            val interactions = tapInteractions(objects[cursor])
            if (interactions.isNotEmpty()) return Hit(cursor, interactions)
            val parent = objects[cursor]?.parentId
            if (cursor == boardID || parent == null || parent == Board.ROOT_FRAME_ID) return null
            cursor = parent
        }
    }

    /** The areas a tap runs something on, in the board's coordinates; fixed ones moved by [scroll]. */
    fun hotspots(boardID: String, scroll: Pt = Pt.zero): List<Rect> {
        val board = board(boardID) ?: return emptyList()
        val fixed = fixedSubtree(boardID)
        return (listOf(boardID) + subtree(boardID))
            .filter { tapInteractions(objects[it]).isNotEmpty() }
            .mapNotNull { id -> rect(id, board)?.let { if (id in fixed) it.offsetBy(scroll.x, scroll.y) else it } }
    }

    /**
     * [hotspots] split into the shapes that scroll with the board and those fixed when it
     * scrolls (unscrolled): what "Show interactions" keeps on screen.
     */
    fun hotspotLayers(boardID: String): Pair<List<Rect>, List<Rect>> {
        val board = board(boardID) ?: return emptyList<Rect>() to emptyList()
        val fixed = fixedSubtree(boardID)
        val scrolling = mutableListOf<Rect>()
        val pinned = mutableListOf<Rect>()
        for (id in listOf(boardID) + subtree(boardID)) {
            if (tapInteractions(objects[id]).isEmpty()) continue
            val rect = rect(id, board) ?: continue
            if (id in fixed) pinned += rect else scrolling += rect
        }
        return scrolling to pinned
    }

    /** The `after-delay` interactions of the board and its shapes. */
    fun delayedInteractions(boardID: String): List<Pair<String, ShapeInteraction>> =
        (listOf(boardID) + subtree(boardID)).flatMap { id ->
            objects[id]?.interactions.orEmpty().filter { it.eventType == "after-delay" }.map { id to it }
        }

    /** The boards this board's interactions lead to (navigations and overlays), to render ahead. */
    fun destinations(boardID: String): List<String> {
        val seen = mutableSetOf<String>()
        return (listOf(boardID) + subtree(boardID))
            .flatMap { objects[it]?.interactions.orEmpty() }
            .mapNotNull { if (it.actionType in setOf("navigate", "open-overlay", "toggle-overlay")) it.destination else null }
            .filter { board(it) != null && seen.add(it) }
    }

    // Fixed when scrolling

    /**
     * The board's shapes fixed when scrolling, the outermost: Penpot's `fixed-scroll?` takes a
     * shape with `fixedScroll` that is a frame's direct child, not the page root's.
     */
    fun fixedShapes(boardID: String): List<String> {
        val result = mutableListOf<String>()
        val stack = objects[boardID]?.shapes.orEmpty().toMutableList()
        val visited = mutableSetOf(boardID)
        while (stack.isNotEmpty()) {
            val id = stack.removeAt(stack.size - 1)
            if (!visited.add(id)) continue
            val shape = objects[id] ?: continue
            if (shape.hidden == true) continue
            if (isFixedScroll(shape)) result += id else stack += shape.shapes.orEmpty()
        }
        return result.sorted()
    }

    private fun fixedSubtree(boardID: String): Set<String> {
        val roots = fixedShapes(boardID)
        return (roots + roots.flatMap(::subtree)).toSet()
    }

    // Overlays

    /**
     * Where an overlay opens, in the coordinates of the board being played ([baseBoard]):
     * Penpot's `calc-overlay-position`. [frameOffset] is the position of the overlay the
     * tapped shape is in, if any.
     */
    fun overlayFrame(
        interaction: ShapeInteraction, shapeID: String, baseBoard: String,
        frameOffset: Pt = Pt.zero, overlaysOpen: Boolean = false,
    ): Rect? {
        val destination = interaction.destination?.let { objects[it]?.selrect } ?: return null
        val base = objects[baseBoard] ?: return null
        val baseRect = base.selrect ?: return null
        val manual = interaction.overlayPosType == "manual"
        val shape = objects[shapeID]
        // Penpot ignores that the source is a board unless the position is manual.
        val shapeIsFrame = shape?.type == "frame" && (manual || shape.frameId == null)
        val relativeID: String? = if (manual) (if (shapeIsFrame) shape?.frameId else shapeID) else interaction.positionRelativeTo
        val relative = relativeID?.let { objects[it] } ?: base
        val relativeIsFrame = if (relativeID == shapeID) shapeIsFrame else relative.type == "frame"
        val relativeRect = relative.selrect ?: return null

        // The frame the relative shape is measured from (`find-relative-to-base-frame`).
        var reference = base
        if (relativeIsFrame) {
            reference = relative
        } else if (overlaysOpen && relativeID != null) {
            var cursor = objects[relativeID]?.parentId
            while (cursor != null && cursor != Board.ROOT_FRAME_ID) {
                val parent = objects[cursor] ?: break
                if (parent.type == "frame") {
                    reference = parent
                    break
                }
                cursor = parent.parentId
            }
        }
        val referenceOrigin = reference.selrect?.let { Pt(it.x, it.y) } ?: Pt(baseRect.x, baseRect.y)
        val adjusted = Pt(relativeRect.x - referenceOrigin.x, relativeRect.y - referenceOrigin.y)

        // A manual position from inside a nested board counts from that board.
        var offset = frameOffset
        val shapeFrame = if (shapeIsFrame) shape else shape?.frameId?.let { objects[it] }
        val frameRect = shapeFrame?.selrect
        if (manual && shapeFrame != null && frameRect != null && shapeFrame.id != Board.ROOT_FRAME_ID &&
            shapeFrame.parentId != Board.ROOT_FRAME_ID && shapeFrame.id != baseBoard
        ) {
            offset = Pt(offset.x + frameRect.x - baseRect.x, offset.y + frameRect.y - baseRect.y)
        }

        val automatic = interaction.positionRelativeTo == null && !manual
        val origin = if (automatic) Pt.zero else Pt(offset.x + adjusted.x, offset.y + adjusted.y)
        val size = Size(relativeRect.width, relativeRect.height)
        val overlay = Size(destination.width, destination.height)
        val point = when (interaction.overlayPosType ?: "center") {
            "manual" -> {
                val given = interaction.overlayPosition?.let { Pt(it.x, it.y) } ?: Pt.zero
                val position = if (relativeIsFrame) given else Pt(given.x - adjusted.x, given.y - adjusted.y)
                Pt(origin.x + position.x, origin.y + position.y)
            }
            "top-left" -> origin
            "top-right" -> Pt(origin.x + size.width - overlay.width, origin.y)
            "top-center" -> Pt(origin.x + (size.width - overlay.width) / 2, origin.y)
            "bottom-left" -> Pt(origin.x, origin.y + size.height - overlay.height)
            "bottom-right" -> Pt(origin.x + size.width - overlay.width, origin.y + size.height - overlay.height)
            "bottom-center" -> Pt(origin.x + (size.width - overlay.width) / 2, origin.y + size.height - overlay.height)
            else -> Pt(origin.x + (size.width - overlay.width) / 2, origin.y + (size.height - overlay.height) / 2)
        }
        return Rect(point.x, point.y, overlay.width, overlay.height)
    }

    /**
     * The overlay a `close-overlay` closes: its destination, else the open overlay the tapped
     * shape is in, else the shape's frame.
     */
    fun closeTarget(interaction: ShapeInteraction, shapeID: String, open: List<String>): String? {
        interaction.destination?.let { return it }
        var cursor: String? = shapeID
        while (cursor != null && cursor != Board.ROOT_FRAME_ID) {
            if (cursor in open) return cursor
            cursor = objects[cursor]?.parentId
        }
        return objects[shapeID]?.frameId
    }

    /** Whether the overlay stays put while the board scrolls: placed against a fixed shape. */
    fun isFixedSource(interaction: ShapeInteraction, shapeID: String): Boolean {
        val shape = objects[shapeID]
        val relativeID = if (interaction.overlayPosType == "manual") {
            if (shape?.type == "frame") shape.frameId else shapeID
        } else interaction.positionRelativeTo
        val id = relativeID ?: return false
        val relative = objects[id] ?: return false
        // The shape, what it holds, and what holds it, up to (not including) its root board.
        val ids = (listOf(id) + subtree(id)).toMutableList()
        var cursor = relative.parentId
        while (cursor != null && cursor != Board.ROOT_FRAME_ID) {
            val parent = objects[cursor] ?: break
            if (parent.type == "frame" && parent.parentId == Board.ROOT_FRAME_ID) break
            ids += cursor
            cursor = parent.parentId
        }
        return ids.any { objects[it]?.let(::isFixedScroll) == true }
    }

    // Geometry

    private fun rect(id: String, board: Board): Rect? {
        val r = objects[id]?.selrect ?: return null
        return Rect(r.x - board.selrect.x, r.y - board.selrect.y, r.width, r.height)
    }

    /** The board's visible shapes that paint something a tap lands on, front-most first. */
    fun frontToBack(boardID: String): List<String> {
        val board = objects[boardID] ?: return emptyList()
        val order = mutableListOf<String>()
        val visited = mutableSetOf(boardID)
        fun visit(parent: Shape) {
            for (id in page.viewerOrder(parent)) {
                if (!visited.add(id)) continue
                val shape = objects[id] ?: continue
                if (shape.hidden == true) continue
                visit(shape)
                if (paintsHitArea(shape)) order += id
            }
        }
        visit(board)
        return order
    }

    /** The shape's visible descendants, in no particular order. */
    private fun subtree(id: String): List<String> {
        val result = mutableListOf<String>()
        val stack = objects[id]?.shapes.orEmpty().toMutableList()
        val visited = mutableSetOf(id)
        while (stack.isNotEmpty()) {
            val next = stack.removeAt(stack.size - 1)
            if (!visited.add(next)) continue
            val shape = objects[next] ?: continue
            if (shape.hidden == true) continue
            result += next
            stack += shape.shapes.orEmpty()
        }
        return result
    }

    companion object {
        /** A frame with an area: what the renderer can draw as a board. */
        private fun isBoard(shape: Shape?): Boolean {
            val rect = shape?.selrect ?: return false
            return shape.type == "frame" && rect.width > 0 && rect.height > 0
        }

        /** Click and mouse-press, Penpot's default event being click. */
        fun tapInteractions(shape: Shape?): List<ShapeInteraction> =
            shape?.interactions.orEmpty().filter { (it.eventType ?: "click") in setOf("click", "mouse-press") }

        fun isFixedScroll(shape: Shape): Boolean =
            shape.fixedScroll == true && shape.parentId != null && shape.parentId == shape.frameId &&
                shape.frameId != Board.ROOT_FRAME_ID

        /** Groups draw nothing of their own; a board without a fill lets the pointer through. */
        private fun paintsHitArea(shape: Shape): Boolean = when (shape.type) {
            "group" -> false
            "frame" -> shape.hasFills
            else -> true
        }
    }
}

/** What an interaction does, as the player plays it. */
sealed interface PrototypeAction {
    data class Navigate(val to: String, val animation: PrototypeAnimation?, val preserveScroll: Boolean) : PrototypeAction
    data object Back : PrototypeAction
    data class OpenURL(val url: String) : PrototypeAction
    data class OpenOverlay(val board: String) : PrototypeAction
    data class ToggleOverlay(val board: String) : PrototypeAction

    /** Which overlay closes depends on where the tap was ([PrototypeModel.closeTarget]). */
    data object CloseOverlay : PrototypeAction
    data object None : PrototypeAction

    companion object {
        fun of(interaction: ShapeInteraction): PrototypeAction {
            val destination = interaction.destination
            return when (interaction.actionType) {
                "navigate" -> destination?.let { Navigate(it, interaction.animation, interaction.preserveScroll ?: false) } ?: None
                "prev-screen" -> Back
                "open-url" -> url(interaction.url)?.let(::OpenURL) ?: None
                "open-overlay" -> destination?.let(::OpenOverlay) ?: None
                "toggle-overlay" -> destination?.let(::ToggleOverlay) ?: None
                "close-overlay" -> CloseOverlay
                else -> None
            }
        }

        /**
         * Penpot opens the URL as typed; a browser resolves one without a scheme against the
         * viewer's own address, never meaning anything useful, so it gets `https://`.
         */
        fun url(string: String?): String? {
            val trimmed = string?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val scheme = runCatching { URI(trimmed).scheme }.getOrNull()
            if (!scheme.isNullOrEmpty() && ("://" in trimmed || scheme == "mailto" || scheme == "tel")) return trimmed
            return "https://$trimmed"
        }
    }
}

/**
 * A transition between two boards, after Penpot's `animate-go-to-frame`. Distances are
 * fractions of the stage, the moving board's travel being the whole stage.
 */
data class PrototypeTransition(
    val kind: Kind,
    /** Where the moving board heads: (1, 0) is right, (0, -1) up. */
    val direction: Pt,
    /** Seconds. */
    val duration: Double,
    /** The easing's CSS cubic-bezier control points. */
    val controlPoints: Pair<Pt, Pt>,
    val offsetEffect: Boolean,
) {
    enum class Kind { None, Dissolve, SlideIn, SlideOut, Push }

    /** The same animation the other way (`ctsi/invert-direction`): how an overlay toggled off leaves. */
    val inverted: PrototypeTransition get() = copy(direction = Pt(-direction.x, -direction.y))

    /** Start and end offsets (fractions of the stage) and opacities of both boards. */
    data class Motion(
        val newFrom: Pt = Pt.zero, val newTo: Pt = Pt.zero,
        val oldFrom: Pt = Pt.zero, val oldTo: Pt = Pt.zero,
        val newAlphaFrom: Double = 1.0, val oldAlphaTo: Double = 1.0,
        /** The old board stays above the new one while it moves out. */
        val oldOnTop: Boolean = false,
    )

    val motion: Motion
        get() {
            val d = direction
            return when (kind) {
                Kind.None -> Motion()
                Kind.Dissolve -> Motion(newAlphaFrom = 0.0, oldAlphaTo = 0.0)
                Kind.Push -> Motion(newFrom = Pt(-d.x, -d.y), oldTo = d)
                Kind.SlideIn -> if (offsetEffect) {
                    Motion(newFrom = Pt(-d.x, -d.y), oldTo = Pt(d.x * 0.2, d.y * 0.2), oldAlphaTo = 0.0)
                } else Motion(newFrom = Pt(-d.x, -d.y))
                Kind.SlideOut -> if (offsetEffect) {
                    Motion(oldOnTop = true, oldTo = d, newFrom = Pt(-d.x * 0.2, -d.y * 0.2), newAlphaFrom = 0.0)
                } else Motion(oldOnTop = true, oldTo = d)
            }
        }

    /**
     * Where an overlay opening with this animation starts (`animate-open-overlay`): it fades
     * in where it opens, or slides in from the edge of the screen behind its direction.
     * [visible] is the screen in the board's coordinates.
     */
    fun overlayStart(frame: Rect, visible: Rect): Pair<Pt, Double> = when (kind) {
        Kind.None -> frame.origin to 1.0
        Kind.Dissolve -> frame.origin to 0.0
        else -> when {
            direction.x > 0 -> Pt(visible.minX - frame.width, frame.minY) to 1.0
            direction.x < 0 -> Pt(visible.maxX, frame.minY) to 1.0
            direction.y < 0 -> Pt(frame.minX, visible.maxY) to 1.0
            else -> Pt(frame.minX, visible.minY - frame.height) to 1.0
        }
    }

    /** Where a closing overlay ends: it fades out, or slides off the screen in its direction. */
    fun overlayEnd(frame: Rect, visible: Rect): Pair<Pt, Double> = when (kind) {
        Kind.None -> frame.origin to 1.0
        Kind.Dissolve -> frame.origin to 0.0
        else -> when {
            direction.x > 0 -> Pt(visible.maxX, frame.minY) to 1.0
            direction.x < 0 -> Pt(visible.minX - frame.width, frame.minY) to 1.0
            direction.y < 0 -> Pt(frame.minX, visible.minY - frame.height) to 1.0
            else -> Pt(frame.minX, visible.maxY) to 1.0
        }
    }

    companion object {
        val instant = PrototypeTransition(Kind.None, Pt.zero, 0.0, Pt.zero to Pt(1.0, 1.0), false)

        /** The player's "Play automatically": half a second's dissolve, CSS `ease`. */
        val slideshow = PrototypeTransition(Kind.Dissolve, Pt.zero, 0.5, Pt(0.25, 0.1) to Pt(0.25, 1.0), false)

        fun of(animation: PrototypeAnimation?): PrototypeTransition {
            val type = animation?.animationType ?: return instant
            val kind = when (type) {
                "slide" -> if (animation.way == "out") Kind.SlideOut else Kind.SlideIn
                "push" -> Kind.Push
                // Penpot's own types are these three; anything newer at least fades.
                else -> Kind.Dissolve
            }
            return PrototypeTransition(kind, vector(animation.direction), max(0.0, animation.duration ?: 300.0) / 1000,
                controlPoints(animation.easing), animation.offsetEffect ?: false)
        }

        fun vector(direction: String?): Pt = when (direction) {
            "left" -> Pt(-1.0, 0.0)
            "up" -> Pt(0.0, -1.0)
            "down" -> Pt(0.0, 1.0)
            else -> Pt(1.0, 0.0)
        }

        /** The CSS easing keywords as cubic-bezier control points. */
        fun controlPoints(easing: String?): Pair<Pt, Pt> = when (easing) {
            "linear" -> Pt(0.0, 0.0) to Pt(1.0, 1.0)
            "ease-in" -> Pt(0.42, 0.0) to Pt(1.0, 1.0)
            "ease-out" -> Pt(0.0, 0.0) to Pt(0.58, 1.0)
            "ease-in-out" -> Pt(0.42, 0.0) to Pt(0.58, 1.0)
            else -> Pt(0.25, 0.1) to Pt(0.25, 1.0) // CSS `ease`
        }
    }
}

/** How a board fits the screen, as Penpot's viewer zoom menu offers it. */
enum class PrototypeZoom {
    /** The whole board on screen (`zoom-to-fit`). */
    Fit,

    /** The board covering the screen, scrolling where it is longer (`zoom-to-fill`). */
    Fill,

    /** One design pixel to one point. */
    Actual;

    fun scale(board: Size, viewport: Size): Double {
        if (board.width <= 0 || board.height <= 0 || viewport.width <= 0 || viewport.height <= 0) return 1.0
        val w = viewport.width / board.width
        val h = viewport.height / board.height
        return when (this) {
            Fit -> min(w, h)
            Fill -> max(w, h)
            Actual -> 1.0
        }
    }
}

/**
 * Penpot's "Interactions" menu (`interactions-menu*`, `valid-interaction-modes`): where a tap
 * does something shows never, always, or briefly after a tap (the default).
 */
enum class PrototypeInteractionsMode(val key: String) {
    Hide("hide"), Show("show"), ShowOnClick("show-on-click");

    companion object {
        fun of(key: String?): PrototypeInteractionsMode = entries.firstOrNull { it.key == key } ?: ShowOnClick
    }
}
