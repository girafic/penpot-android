package io.github.girafic.viewerforpenpot.inspect

import io.github.girafic.viewerforpenpot.svg.JSON
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.Rect
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * The boards' layout grids and the page's ruler guides, which Penpot's workspace shows together
 * ("Show guides", `:display-guides`), ported from the iOS app's `LayoutGuides`. The grids follow
 * `common/geom/grid.cljc` and `viewport/frame_grid.cljs`, the guides `viewport/guides.cljs`; both
 * are drawn one screen pixel wide whatever the zoom, as Penpot draws them `1 / zoom` wide.
 */
object LayoutGuides {
    /** A ruler guide: a line across the page, or across one board (`frame-id`). */
    data class Guide(
        val axis: Axis,
        /** Canvas coordinates: Penpot moves a board's guides with it. */
        val position: Double,
        val frameID: String?,
        /** The guide's own color (Penpot ≥ 2.12), else Penpot's `new-danger`. */
        val color: String?,
    ) {
        enum class Axis { X, Y }
    }

    /** What one grid draws, in canvas coordinates. */
    sealed interface Mark {
        /** A column or row with a gutter beside it, filled. */
        data class Area(val rect: Rect) : Mark

        /** A line: a square grid's, or columns and rows that meet without a gutter. */
        data class Line(val from: Pt, val to: Pt) : Mark
    }

    data class Drawing(
        val marks: List<Mark>,
        val color: String,
        val opacity: Double,
        /** The board's rect cut by the boards around it that clip their content. */
        val clip: Rect,
    )

    data class GuideLine(val guide: Guide, val from: Pt, val to: Pt)

    /** `default-guide-color`, at `guide-opacity`. */
    const val GUIDE_COLOR = "#FF3277"
    const val GUIDE_OPACITY = 0.7

    // Guides

    /** The page's `guides` (older files kept them in `options`). */
    fun guides(page: JSON): List<Guide> {
        @Suppress("UNCHECKED_CAST")
        val map = page["guides"] as? JSON ?: (page["options"] as? JSON)?.get("guides") as? JSON ?: emptyMap()
        return map.values.mapNotNull { value ->
            @Suppress("UNCHECKED_CAST")
            val guide = value as? JSON ?: return@mapNotNull null
            val position = InspectBoard.number(guide["position"]) ?: return@mapNotNull null
            val frame = guide["frameId"] as? String
            Guide(
                if (guide["axis"] == "y") Guide.Axis.Y else Guide.Axis.X, position,
                frame?.takeIf { it != PenpotSVG.ROOT_ID }, guide["color"] as? String,
            )
        }.sortedWith(compareBy({ it.axis.ordinal }, { it.position }))
    }

    /**
     * The guides that cross board [boardID], each as the line drawn: within its own board (one
     * inside this one), or across this board for a guide of the whole page.
     */
    fun guideLines(guides: List<Guide>, boardID: String, objects: Map<String, JSON>): List<GuideLine> {
        val board = objects[boardID] ?: return emptyList()
        val boardRect = InspectBoard.selrect(board)
        val frames = subtree(boardID, objects).toSet()
        return guides.mapNotNull { guide ->
            val rect = if (guide.frameID != null) {
                if (guide.frameID !in frames) return@mapNotNull null
                InspectBoard.selrect(objects[guide.frameID] ?: return@mapNotNull null)
            } else {
                boardRect
            }
            when (guide.axis) {
                Guide.Axis.X -> if (guide.position < rect.minX || guide.position > rect.maxX) null
                else GuideLine(guide, Pt(guide.position, rect.minY), Pt(guide.position, rect.maxY))
                Guide.Axis.Y -> if (guide.position < rect.minY || guide.position > rect.maxY) null
                else GuideLine(guide, Pt(rect.minX, guide.position), Pt(rect.maxX, guide.position))
            }
        }
    }

    // Grids

    /** The grids shown on board [boardID] and the boards inside it (every board with a grid on display, not rotated ones). */
    fun grids(boardID: String, objects: Map<String, JSON>): List<Drawing> {
        val drawings = mutableListOf<Drawing>()
        for (id in subtree(boardID, objects)) {
            val frame = objects[id] ?: continue
            if (frame["type"] != "frame" || isRotated(frame)) continue
            val rect = InspectBoard.selrect(frame)
            val clip = clipArea(id, rect, objects)
            for (grid in (frame["grids"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()) {
                @Suppress("UNCHECKED_CAST")
                val item = grid as JSON
                if (item["display"] != true) continue
                drawing(item, rect, clip)?.let(drawings::add)
            }
        }
        return drawings
    }

    fun drawing(grid: JSON, frame: Rect, clip: Rect): Drawing? {
        @Suppress("UNCHECKED_CAST")
        val params = grid["params"] as? JSON ?: emptyMap()
        @Suppress("UNCHECKED_CAST")
        val colorObject = params["color"] as? JSON ?: emptyMap()
        // Old files: `{:color {:value "#…" :opacity …}}`.
        val color = colorObject["color"] as? String ?: colorObject["value"] as? String ?: "#DE4762"
        val opacity = InspectBoard.number(colorObject["opacity"]) ?: 0.1
        val marks = when (grid["type"]) {
            "square" -> {
                val size = InspectBoard.number(params["size"])?.takeIf { it > 0 } ?: return null
                squareLines(frame, size)
            }
            "column" -> layoutMarks(frame, params, column = true)
            "row" -> layoutMarks(frame, params, column = false)
            else -> return null
        }
        if (marks.isEmpty()) return null
        return Drawing(marks, color, opacity, clip)
    }

    /** `square-grid*`: a pattern of cells from the board's corner, each its top and left edge. */
    fun squareLines(frame: Rect, size: Double): List<Mark> {
        // A grid finer than this is a gray wash at any zoom the board detail allows.
        if (frame.width / size > 2000 || frame.height / size > 2000) return emptyList()
        val marks = mutableListOf<Mark>()
        var x = frame.minX
        while (x < frame.maxX) {
            marks.add(Mark.Line(Pt(x, frame.minY), Pt(x, frame.maxY)))
            x += size
        }
        var y = frame.minY
        while (y < frame.maxY) {
            marks.add(Mark.Line(Pt(frame.minX, y), Pt(frame.maxX, y)))
            y += size
        }
        return marks
    }

    /** `layout-grid*`: filled columns or rows where there is a gutter between them, else the lines between them. */
    fun layoutMarks(frame: Rect, params: JSON, column: Boolean): List<Mark> {
        val start = if (column) frame.minX else frame.minY
        val total = if (column) frame.width else frame.height
        val grid = generic(start, total, params) ?: return emptyList()
        if (grid.count <= 0 || grid.count > 2000) return emptyList()
        val gutter = abs(grid.gutter) > 1e-4
        val marks = mutableListOf<Mark>()
        for (index in 0 until grid.count) {
            val position = grid.position(index)
            val area = if (column) Rect(position, frame.minY, grid.itemLength, frame.height)
            else Rect(frame.minX, position, frame.width, grid.itemLength)
            when {
                gutter -> marks.add(Mark.Area(area))
                column -> {
                    if (index == 0) marks.add(Mark.Line(Pt(area.minX, area.minY), Pt(area.minX, area.maxY)))
                    marks.add(Mark.Line(Pt(area.maxX, area.minY), Pt(area.maxX, area.maxY)))
                }
                else -> {
                    if (index == 0) marks.add(Mark.Line(Pt(area.minX, area.minY), Pt(area.maxX, area.minY)))
                    marks.add(Mark.Line(Pt(area.minX, area.maxY), Pt(area.maxX, area.maxY)))
                }
            }
        }
        return marks
    }

    data class Generic(val count: Int, val itemLength: Double, val gutter: Double, val offset: Double, val start: Double) {
        fun position(index: Int): Double = offset + start + (itemLength + gutter) * index
    }

    /** `calculate-generic-grid`. */
    fun generic(start: Double, total: Double, params: JSON): Generic? {
        val margin = InspectBoard.number(params["margin"]) ?: 0.0
        var gutter = InspectBoard.number(params["gutter"]) ?: 0.0
        val given = InspectBoard.number(params["itemLength"])
        val size = InspectBoard.number(params["size"]) ?: run {
            // `calculate-size`, with `calculate-default-item-length`'s twelve items.
            val length = given ?: ((total - (margin + (margin - gutter)) - gutter * 12) / 12)
            floor((total - (margin + (margin - gutter))) / (length + gutter))
        }
        if (!size.isFinite() || size < 1) return null
        val parts = total / size
        val itemLength = given ?: (parts - gutter + gutter / size - (margin * 2) / size)
        val type = params["type"] as? String ?: "stretch"
        val offset = when (type) {
            "right" -> total - itemLength * size - gutter * (size - 1) - margin
            "center" -> (total - itemLength * size - gutter * (size - 1)) / 2
            else -> margin
        }
        if (type == "stretch") {
            val stretched = (total - itemLength * size - margin * 2) / (size - 1)
            gutter = if (stretched.isFinite()) max(0.0, max(gutter, stretched)) else max(0.0, gutter)
        }
        if (!itemLength.isFinite()) return null
        return Generic(size.toInt(), itemLength, gutter, offset, start)
    }

    // Helpers

    /** [boardID] and every board inside it, the board first. */
    private fun subtree(boardID: String, objects: Map<String, JSON>): List<String> {
        val ids = mutableListOf<String>()
        fun walk(id: String) {
            val shape = objects[id] ?: return
            if (shape["hidden"] == true) return
            if (shape["type"] == "frame") ids.add(id)
            (shape["shapes"] as? List<*>).orEmpty().filterIsInstance<String>().forEach(::walk)
        }
        walk(boardID)
        return ids
    }

    /** `frame-clip-area`: the board's rect cut by every board around it that clips its content (the page's root doesn't). */
    private fun clipArea(id: String, rect: Rect, objects: Map<String, JSON>): Rect {
        var clip = rect
        var current = objects[id]?.get("parentId") as? String
        val seen = mutableSetOf<String>()
        while (current != null && current != PenpotSVG.ROOT_ID && seen.add(current)) {
            val parent = objects[current] ?: break
            if (parent["type"] == "frame" && parent["showContent"] != true) clip = clip.intersection(InspectBoard.selrect(parent))
            current = parent["parentId"] as? String
        }
        return clip
    }

    /** `rotated-frame?`. */
    private fun isRotated(frame: JSON): Boolean = abs((InspectBoard.number(frame["rotation"]) ?: 0.0) % 360) > 1e-4
}
