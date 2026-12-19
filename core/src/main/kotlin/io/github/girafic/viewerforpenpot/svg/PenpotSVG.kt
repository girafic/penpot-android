package io.github.girafic.viewerforpenpot.svg

import io.github.girafic.viewerforpenpot.model.FontVariant
import io.github.girafic.viewerforpenpot.net.PenpotError
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A Penpot page (`get-page` JSON) as static SVG documents, for the on-device renderer: a
 * port of the iOS app's `PenpotSVG`, which follows Penpot's classic SVG renderer
 * (`frontend/src/app/main/render.cljs` `page-svg` and `ui/shapes`): shape transforms,
 * fills and fill patterns, gradients, strokes with inner/outer alignment, shadows, layer and
 * background blur, masks, board clipping and imported SVG.
 *
 * One deliberate difference: text is laid out from its content tree as HTML in a
 * `foreignObject`, the way Penpot's editor shows it, instead of being placed from the
 * stored `positionData`, which can be stale.
 *
 * Not covered yet: stroke end markers (arrows), per-run text gradients (the first stop's
 * color is used), radial gradients on paths (drawn unrotated) and id remapping inside
 * imported SVG defs.
 */
object PenpotSVG {
    /** A complete HTML document (the SVG and the CSS that loads its fonts) and where it lies. */
    data class Drawing(
        val html: String,
        /** Canvas coordinates of the document's top-left corner; 1 CSS px is 1 canvas unit. */
        val origin: Pt,
        val size: Size,
        /** Each root board's rect in canvas coordinates. */
        val boards: Map<String, Rect>,
    )

    const val ROOT_ID = "00000000-0000-0000-0000-000000000000"

    /**
     * "Ag" in a typography's font, black on transparent, as Penpot's assets panel shows a
     * typography: its family, weight and style at the panel's size, not its own.
     */
    fun typographySample(
        fontID: String, family: String, variantID: String, weight: String, style: String,
        server: String, customFonts: List<FontVariant>,
    ): Drawing = Writer(emptyMap(), server, customFonts)
        .textSample("Ag", fontID, family, variantID, weight, style, 32.0, Size(64.0, 44.0))

    /** A library image (an SVG most of the time) at its own size, for the web view to draw. */
    fun mediaDrawing(url: String, width: Double?, height: Double?): Drawing {
        val w = max(width ?: 100.0, 1.0)
        val h = max(height ?: 100.0, 1.0)
        val html = "<!doctype html><html><head><meta charset=\"utf-8\"><style>html,body{margin:0;padding:0;background:transparent}" +
            "img{display:block;width:${num(w)}px;height:${num(h)}px}</style></head>" +
            "<body><img src=\"${escape(url)}\"></body></html>"
        return Drawing(html, Pt.zero, Size(w, h), emptyMap())
    }

    /**
     * Shapes straight on the canvas, outside any board, that lie close together: drawn in
     * one document, like a board, on the page canvas.
     */
    data class Island(
        /** [ISLAND_PREFIX] and the id of its lowest shape. */
        val id: String,
        /** Its shapes, in paint order. */
        val shapeIDs: List<String>,
        /** What they cover, strokes and effects included, in canvas coordinates. */
        val bounds: Rect,
        /** Its place in the page's paint order: the index of its topmost shape among the root shapes. */
        val layer: Int,
    )

    const val ISLAND_PREFIX = "island-"

    /** Canvas units between shapes that still form one island. */
    const val ISLAND_GAP = 48.0

    /**
     * Run in a loaded [Page.layoutProbe]: every shape's box relative to the board, as JSON.
     * The page is zoomed to the phone's pixels, and newer WebViews (seen with 159) report
     * boxes in those, older ones (145) in the page's own: a ruler of a known width tells which.
     */
    const val LAYOUT_SCRIPT = """
        (() => {
          const ruler = document.createElement('div');
          ruler.style.cssText = 'position:absolute;left:0;top:0;width:1000px;height:0';
          document.body.append(ruler);
          const k = 1000 / ruler.getBoundingClientRect().width;
          ruler.remove();
          return JSON.stringify(Object.fromEntries([...document.querySelectorAll('[data-id]')].map(e => {
            const r = e.getBoundingClientRect();
            return [e.dataset.id, [r.left + scrollX, r.top + scrollY, r.width, r.height].map(v => v * k)];
          })));
        })()
        """

    /**
     * A parsed page, from which boards are drawn one document each: a document per board
     * keeps the web view's layout small.
     */
    class Page(pageJSON: ByteArray, val server: String) {
        /** The page's shapes by id, for the Inspect mode too. */
        val objects: Map<String, JSON>

        /** Whether a shape has a background blur, which needs the backdrop tracked. */
        private val hasBackgroundBlur: Boolean

        /** The shapes outside any board, see [Island]. */
        val islands: List<Island>

        /** Each root shape's index in the page's paint order (0 is the bottom). */
        val layers: Map<String, Int>
        private val islandsByID: Map<String, Island>

        /** Team fonts the texts may use (`get-font-variants`), see [customFontIDs]. */
        var customFonts: List<FontVariant> = emptyList()

        /** A share link's id: Penpot ≥ 2.18 serves a file's images to a link's viewers by it. */
        var shareID: String? = null

        /** The page's ruler guides ([io.github.girafic.viewerforpenpot.inspect.LayoutGuides]). */
        val guides: List<io.github.girafic.viewerforpenpot.inspect.LayoutGuides.Guide>

        init {
            @Suppress("UNCHECKED_CAST")
            val page = parsePlainJson(pageJSON) as? JSON ?: throw PenpotError.InvalidResponse
            guides = io.github.girafic.viewerforpenpot.inspect.LayoutGuides.guides(page)
            @Suppress("UNCHECKED_CAST")
            objects = (page["objects"] as? Map<String, Any?>)?.mapNotNull { (id, shape) ->
                (shape as? JSON)?.let { id to it }
            }?.toMap() ?: throw PenpotError.InvalidResponse
            hasBackgroundBlur = objects.values.any { Writer.visibleBackgroundBlur(it) != null }
            val rootIDs = objects[ROOT_ID]?.strings("shapes").orEmpty()
            val layerMap = LinkedHashMap<String, Int>()
            rootIDs.forEachIndexed { index, id -> layerMap.putIfAbsent(id, index) }
            layers = layerMap
            islands = islands(rootIDs, objects)
            islandsByID = islands.associateBy { it.id }
        }

        private fun writer(documentBoard: String? = null, layout: Map<String, Rect> = emptyMap(), objects: Map<String, JSON> = this.objects) =
            Writer(objects, server, customFonts, shareID, documentBoard, hasBackgroundBlur, layout)

        /** The ids of custom team fonts (`custom-<uuid>`) the page's texts use. */
        val customFontIDs: Set<String>
            get() {
                val ids = mutableSetOf<String>()
                for (shape in objects.values) {
                    if (shape.string("type") != "text") continue
                    forEachLeaf(shape.obj("content")) { leaf ->
                        leaf.string("fontId")?.takeIf { it.startsWith("custom-") }?.let(ids::add)
                    }
                }
                return ids
            }

        /**
         * The root board [id] alone, its document exactly the board's rect. [layout] holds
         * shape rects measured by [layoutProbe] (canvas coordinates): the shapes are drawn
         * there instead of at their stored positions and sizes.
         */
        fun drawing(id: String, layout: Map<String, Rect> = emptyMap()): Drawing? {
            layer(id)?.let { (boardID, fixed) -> return drawing(boardID, fixed, layout) }
            islandsByID[id]?.let { island ->
                return writer(layout = layout).document(island.shapeIDs, island.bounds, emptyMap())
            }
            val shape = objects[id] ?: return null
            // A component's main copy that is no board (the Assets view): the shape alone,
            // with what its strokes and shadows cover.
            if (shape.string("type") != "frame") {
                val bounds = Writer.visualBounds(shape, objects)
                if (bounds.width <= 0 || bounds.height <= 0) return null
                return writer(layout = layout).document(listOf(id), bounds, emptyMap())
            }
            val rect = Writer.selrect(shape)
            if (rect.width <= 0 || rect.height <= 0) return null
            return writer(id, layout).document(listOf(id), rect, mapOf(id to rect))
        }

        /**
         * Penpot's Code tab SVG of the shape [id] (`markup_svg.cljs`, `render/object-svg`): the
         * shape alone, children included, in an `<svg>` of what it paints on. Unlike the
         * renders, texts are SVG `<text>` from their stored `positionData`, as Penpot's
         * classic renderer exports them (HTML only where Penpot never measured the text), and
         * nothing is laid out again. Null for a hidden shape or one without a size.
         */
        fun markup(id: String): String? {
            val shape = objects[id] ?: return null
            if (shape.flag("hidden") || !Writer.isValid(shape)) return null
            val bounds = Writer.markupBounds(shape, objects)
            if (bounds.width <= 0 || bounds.height <= 0) return null
            return Writer(objects, server, customFonts, shareID, codeMarkup = true).svgElement(id, bounds)
        }

        /**
         * The fonts the texts of [ids] and their subtrees use, as CSS: `@font-face` rules for
         * Penpot's own and the team's fonts, and the URLs of Google fonts' stylesheets
         * (`/internal/gfonts/css`), which the caller fetches (Penpot's `fetch-font-css`).
         */
        fun fonts(ids: List<String>): Pair<String, List<String>> {
            val writer = Writer(objects, server, customFonts, shareID)
            val seen = mutableSetOf<String>()
            fun walk(id: String) {
                if (!seen.add(id)) return
                val shape = objects[id] ?: return
                if (shape.string("type") == "text") writer.registerFonts(shape)
                shape.strings("shapes").forEach(::walk)
            }
            ids.forEach(::walk)
            return writer.fontCSS()
        }

        /**
         * The shapes of a board fixed when scrolling, as the prototype model finds them: a
         * frame's direct child with `fixedScroll`, the outermost ones.
         */
        fun fixedScrollIDs(board: String): List<String> {
            val result = mutableListOf<String>()
            val stack = objects[board]?.strings("shapes").orEmpty().toMutableList()
            val visited = mutableSetOf(board)
            while (stack.isNotEmpty()) {
                val next = stack.removeAt(stack.size - 1)
                if (!visited.add(next)) continue
                val shape = objects[next] ?: continue
                if (shape.flag("hidden")) continue
                val parent = shape.string("parentId")
                if (shape.flag("fixedScroll") && parent != null && parent == shape.string("frameId") &&
                    shape.string("frameId") != ROOT_ID
                ) {
                    result += next
                } else {
                    stack += shape.strings("shapes")
                }
            }
            return result.sorted()
        }

        private fun drawing(board: String, fixed: Boolean, layout: Map<String, Rect>): Drawing? {
            val shape = objects[board]?.takeIf { it.string("type") == "frame" } ?: return null
            val rect = Writer.selrect(shape)
            if (rect.width <= 0 || rect.height <= 0) return null
            val fixedIDs = fixedScrollIDs(board)
            if (fixed) return writer(board, layout).document(fixedIDs, rect, emptyMap())
            // A fixed shape is a frame's direct child: dropping it from that frame's children
            // leaves the board without it.
            val trimmed = objects.toMutableMap()
            val dropped = fixedIDs.toSet()
            for (fixedID in fixedIDs) {
                val parentID = objects[fixedID]?.string("parentId") ?: continue
                val parent = trimmed[parentID] ?: continue
                trimmed[parentID] = parent + ("shapes" to parent.strings("shapes").filterNot { it in dropped })
            }
            return writer(board, layout, trimmed).document(listOf(board), rect, mapOf(board to rect))
        }

        /**
         * Whether the board's stored geometry may be stale: a text in it was never laid out by
         * Penpot's editor (no `positionData`, e.g. in an imported file), so its size can be far
         * off, and so can the flex layouts around it.
         */
        fun needsLayout(id: String): Boolean {
            val boardID = layer(id)?.first ?: id
            val stack = (islandsByID[boardID]?.shapeIDs ?: listOf(boardID)).toMutableList()
            while (stack.isNotEmpty()) {
                val shape = objects[stack.removeAt(stack.size - 1)] ?: continue
                if (shape.flag("hidden")) continue
                if (shape.string("type") == "text" && shape.objects("positionData").isEmpty()) return true
                stack += shape.strings("shapes")
            }
            return false
        }

        /**
         * The board's layout as HTML for the web view to measure ([LAYOUT_SCRIPT]): flex
         * boards as CSS flexboxes, texts with their fonts, the rest at its stored offset.
         */
        fun layoutProbe(id: String): String? {
            val root = layoutRoot(id) ?: return null
            return Writer(objects, server, customFonts, shareID).layoutProbe(root)
        }

        /** The board, or for an island a group holding its shapes. */
        private fun layoutRoot(id: String): JSON? {
            val boardID = layer(id)?.first ?: id
            islandsByID[boardID]?.let { island ->
                val box = island.bounds
                return mapOf(
                    "id" to boardID, "type" to "group", "shapes" to island.shapeIDs,
                    "selrect" to mapOf("x" to box.minX, "y" to box.minY, "width" to box.width, "height" to box.height),
                )
            }
            return objects[boardID]?.takeIf { it.string("type") == "frame" }
        }

        /** The rects [LAYOUT_SCRIPT] measured in a [layoutProbe], in canvas coordinates. */
        fun layout(measured: String, id: String): Map<String, Rect> {
            val root = layoutRoot(id) ?: return emptyMap()
            val json = runCatching { Json.parseToJsonElement(measured) as? JsonObject }.getOrNull() ?: return emptyMap()
            val origin = Writer.selrect(root).origin
            return json.mapNotNull { (key, value) ->
                val numbers = (value as? JsonArray)?.mapNotNull { it.jsonPrimitive.doubleOrNull } ?: return@mapNotNull null
                if (numbers.size != 4) null else key to Rect(origin.x + numbers[0], origin.y + numbers[1], numbers[2], numbers[3])
            }.toMap()
        }

        /** The whole page, with some room around its outermost shapes. */
        fun drawing(): Drawing {
            val rootChildren = objects[ROOT_ID]?.strings("shapes").orEmpty()
            var bounds = Rect.NULL
            val boards = LinkedHashMap<String, Rect>()
            for (id in rootChildren) {
                val shape = objects[id] ?: continue
                if (shape.flag("hidden")) continue
                bounds = bounds.union(Writer.pointsBox(shape) ?: Writer.selrect(shape))
                if (shape.string("type") == "frame") boards[id] = Writer.selrect(shape)
            }
            if (bounds.isNull) bounds = Rect(0.0, 0.0, 1.0, 1.0)
            return writer().document(rootChildren, bounds.insetBy(-32.0, -32.0).integral, boards)
        }

        companion object {
            /**
             * The prototype player's layers of a board: `scroll-<id>` is the board without its
             * shapes fixed when scrolling, `fixed-<id>` those shapes alone (transparent around
             * them, on the board's rect).
             */
            const val SCROLL_LAYER_PREFIX = "scroll-"
            const val FIXED_LAYER_PREFIX = "fixed-"

            /** (board, fixed) for a layer id, null for any other id. */
            fun layer(id: String): Pair<String, Boolean>? = when {
                id.startsWith(SCROLL_LAYER_PREFIX) -> id.removePrefix(SCROLL_LAYER_PREFIX) to false
                id.startsWith(FIXED_LAYER_PREFIX) -> id.removePrefix(FIXED_LAYER_PREFIX) to true
                else -> null
            }
        }
    }

    /**
     * The root shapes that aren't boards, grouped into islands: shapes whose bounds come
     * within [ISLAND_GAP] of each other share one, unless a board they overlap lies between
     * them in paint order. So an island is either under or over every board it overlaps.
     */
    internal fun islands(rootIDs: List<String>, objects: Map<String, JSON>): List<Island> {
        data class Board(val index: Int, val rect: Rect)
        data class Loose(val id: String, val index: Int, val box: Rect)
        val boards = mutableListOf<Board>()
        val loose = mutableListOf<Loose>()
        rootIDs.forEachIndexed { index, id ->
            val shape = objects[id] ?: return@forEachIndexed
            if (shape.flag("hidden") || !Writer.isValid(shape)) return@forEachIndexed
            if (shape.string("type") == "frame") {
                boards += Board(index, Writer.selrect(shape))
            } else {
                val box = Writer.visualBounds(shape, objects)
                if (box.width > 0 || box.height > 0) loose += Loose(id, index, box)
            }
        }
        if (loose.isEmpty()) return emptyList()

        val parent = IntArray(loose.size) { it }
        fun find(start: Int): Int {
            var i = start
            while (parent[i] != i) {
                parent[i] = parent[parent[i]]
                i = parent[i]
            }
            return i
        }
        // Sweep along x: only shapes whose spans come within the gap can join.
        val byX = loose.indices.sortedBy { loose[it].box.minX }
        for ((position, i) in byX.withIndex()) {
            val a = loose[i].box.insetBy(-ISLAND_GAP / 2, -ISLAND_GAP / 2)
            for (j in byX.drop(position + 1)) {
                if (loose[j].box.minX - ISLAND_GAP / 2 > a.maxX) break
                val b = loose[j].box.insetBy(-ISLAND_GAP / 2, -ISLAND_GAP / 2)
                if (!a.intersects(b)) continue
                val low = min(loose[i].index, loose[j].index)
                val high = max(loose[i].index, loose[j].index)
                val separated = boards.any { board ->
                    board.index in (low + 1) until high &&
                        (board.rect.intersects(loose[i].box) || board.rect.intersects(loose[j].box))
                }
                if (!separated) parent[find(i)] = find(j)
            }
        }
        val members = LinkedHashMap<Int, MutableList<Int>>()
        for (i in loose.indices) members.getOrPut(find(i)) { mutableListOf() } += i
        return members.values.map { group ->
            val sorted = group.sortedBy { loose[it].index }
            val bounds = sorted.fold(Rect.NULL) { box, i -> box.union(loose[i].box) }.integral
            Island(ISLAND_PREFIX + loose[sorted[0]].id, sorted.map { loose[it].id }, bounds, loose[sorted.last()].index)
        }.sortedBy { it.layer }
    }

    internal fun forEachLeaf(node: JSON?, body: (JSON) -> Unit) {
        node ?: return
        val children = node.array("children")
        if (children == null) {
            if (node["text"] != null) body(node)
            return
        }
        @Suppress("UNCHECKED_CAST")
        for (child in children) (child as? JSON)?.let { forEachLeaf(it, body) }
    }
}

/** Writes shapes as SVG markup, one writer per document. */
internal class Writer(
    objects: Map<String, JSON>,
    val server: String,
    val customFonts: List<FontVariant>,
    /** A share link's id, which the file's images need for its viewers. */
    val shareID: String? = null,
    /** The board whose rect is the whole document, if any. */
    val documentBoard: String? = null,
    private val tracksBackdrop: Boolean = false,
    layout: Map<String, Rect> = emptyMap(),
    /** Markup for Penpot's Code tab, not a render: texts with `positionData` as SVG text. */
    private val codeMarkup: Boolean = false,
) {
    val objects: Map<String, JSON>

    /** How far each measured shape moved from its stored position. */
    private val moves: Map<String, Pt>

    /** Everything written so far under the shape being written: what a background blur shows. */
    private var backdrop = StringBuilder()
    private var counter = 0

    /** Font faces the texts use, as `@font-face` rules (local and team fonts). */
    private val fontFaces = sortedSetOf<String>()

    /** Google fonts by family, with the variant ids used. */
    private val googleFonts = sortedMapOf<String, MutableSet<String>>()

    /** The nearest imported-SVG root, which scopes `<style>` elements inside it. */
    private val svgRootStack = mutableListOf<String>()

    /** The move of the shape being written, which its children's moves are relative to. */
    private var currentMove = Pt.zero

    /** Shapes to lay out again in a layout probe: unmeasured texts and what holds them. */
    private var stale = mutableSetOf<String>()

    init {
        val adjusted = objects.toMutableMap()
        val movesByID = HashMap<String, Pt>()
        for ((id, measured) in layout) {
            val shape = adjusted[id] ?: continue
            val stored = layoutRect(shape)
            movesByID[id] = Pt(
                roundAway((measured.minX - stored.minX) * 100) / 100,
                roundAway((measured.minY - stored.minY) * 100) / 100,
            )
            // A text takes its measured size, a board the size its layout gives it; the shape
            // stays at its stored origin, the move translates it.
            val type = shape.string("type")
            if ((type != "text" && type != "frame") || id == documentBoard || transform(shape) != null) continue
            if (abs(measured.width - stored.width) <= 0.01 && abs(measured.height - stored.height) <= 0.01) continue
            adjusted[id] = shape + ("selrect" to mapOf(
                "x" to stored.minX, "y" to stored.minY, "width" to measured.width, "height" to measured.height,
            ))
        }
        this.objects = adjusted
        moves = movesByID
    }

    private fun nextRID(): String {
        counter += 1
        return "r$counter"
    }

    private val base: String get() = server.trimEnd('/')

    /** A file's image (`/assets/by-file-media-id/`), with the share link's id where needed. */
    private fun mediaURL(id: String): String = "$base/assets/by-file-media-id/$id" + (shareID?.let { "?share-id=$it" } ?: "")

    // MARK: Document

    /** The shapes [ids] as one document showing [bounds] (canvas units). */
    fun document(ids: List<String>, bounds: Rect, boards: Map<String, Rect>): PenpotSVG.Drawing {
        val body = renderChildren(ids)
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" " +
            "width=\"${num(bounds.width)}\" height=\"${num(bounds.height)}\" " +
            "viewBox=\"${num(bounds.minX)} ${num(bounds.minY)} ${num(bounds.width)} ${num(bounds.height)}\" " +
            "fill=\"none\">$body</svg>"
        val html = "<!doctype html><html><head>${head()}</head><body>$svg</body></html>"
        return PenpotSVG.Drawing(html, bounds.origin, bounds.size, boards)
    }

    /** The shape [id] alone as Penpot's `object-svg` writes it: an `<svg>` showing [bounds]. */
    fun svgElement(id: String, bounds: Rect): String =
        "<svg id=\"screenshot-${escape(id)}\" viewBox=\"${num(bounds.minX)} ${num(bounds.minY)} ${num(bounds.width)} ${num(bounds.height)}\" " +
            "width=\"${num(bounds.width)}\" height=\"${num(bounds.height)}\" version=\"1.1\" " +
            "xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" fill=\"none\">" +
            render(id) + "</svg>"

    /** Registers the fonts a text's runs use ([registerFont]). */
    fun registerFonts(shape: JSON) {
        for (set in shape.obj("content")?.objects("children").orEmpty()) {
            for (paragraph in set.objects("children")) {
                for (leaf in paragraph.objects("children")) {
                    // A run without its own font takes its paragraph's, as [span].
                    fun value(key: String): String? =
                        leaf.string(key) ?: leaf.number(key)?.let(::num) ?: paragraph.string(key) ?: paragraph.number(key)?.let(::num)
                    registerFont(
                        value("fontId") ?: "sourcesanspro", value("fontFamily") ?: "sourcesanspro",
                        value("fontVariantId") ?: "regular", value("fontWeight") ?: "400", value("fontStyle") ?: "normal",
                    )
                }
            }
        }
    }

    /** The fonts registered so far: `@font-face` rules, one per line, and the Google fonts' stylesheet URLs. */
    fun fontCSS(): Pair<String, List<String>> {
        val urls = googleFonts.map { (family, variants) ->
            val familyParam = family.replace(" ", "+")
            val query = percentEncodeQuery("$familyParam:${variants.sorted().joinToString(",")}")
            "$base/internal/gfonts/css?family=$query&display=block"
        }
        return fontFaces.joinToString("\n") to urls
    }

    /** [text] alone in one font, centred in [box]: a typography's sample. */
    fun textSample(
        text: String, fontID: String, family: String, variantID: String, weight: String,
        style: String, size: Double, box: Size,
    ): PenpotSVG.Drawing {
        registerFont(fontID, family, variantID, weight, style)
        val clean = family.replace("'", "")
        val div = "<div style=\"width:${num(box.width)}px;height:${num(box.height)}px;display:flex;" +
            "align-items:center;justify-content:center;white-space:nowrap;color:#000;line-height:1;" +
            "font-family:'${escape(clean)}',sourcesanspro,sans-serif;font-weight:${escape(weight)};" +
            "font-style:${escape(style)};font-size:${num(size)}px\">${escape(text)}</div>"
        val html = "<!doctype html><html><head>${head()}</head><body>$div</body></html>"
        return PenpotSVG.Drawing(html, Pt.zero, box, emptyMap())
    }

    /** The document head: base styles and the fonts the texts written so far use. */
    private fun head(): String {
        val head = StringBuilder("<meta charset=\"utf-8\"><style>html,body{margin:0;padding:0;background:transparent}")
        head.append("svg{display:block;overflow:visible}")
        head.append(".text-node{background-clip:text;-webkit-background-clip:text}")
        fontFaces.forEach(head::append)
        head.append("</style>")
        for ((family, variants) in googleFonts) {
            val familyParam = family.replace(" ", "+")
            val query = percentEncodeQuery("$familyParam:${variants.sorted().joinToString(",")}")
            head.append("<link rel=\"stylesheet\" href=\"$base/internal/gfonts/css?family=$query&amp;display=block\">")
        }
        return head.toString()
    }

    // MARK: Dispatch

    private fun render(id: String, stripEffects: Boolean = false): String {
        val shape = objects[id] ?: return ""
        if (shape.flag("hidden") || !isValid(shape)) return ""
        // A shape the layout moved is translated as a whole, children included; theirs are
        // relative to it.
        val parentMove = currentMove
        val move = moves[id] ?: parentMove
        currentMove = move
        try {
            val glass = if (stripEffects) "" else backgroundBlur(shape)
            val markup = when (shape.string("type")) {
                "frame" -> glass + frame(shape, stripEffects)
                "group" -> glass + group(shape, stripEffects)
                "text" -> text(shape, stripEffects)
                "svg-raw" -> svgRaw(shape)
                "rect", "circle", "path", "bool", "image" -> glass + basic(shape, stripEffects)
                else -> ""
            }
            val dx = move.x - parentMove.x
            val dy = move.y - parentMove.y
            if (markup.isEmpty() || (abs(dx) < 0.01 && abs(dy) < 0.01)) return markup
            return "<g transform=\"translate(${num(dx)},${num(dy)})\">$markup</g>"
        } finally {
            currentMove = parentMove
        }
    }

    /**
     * [ids] in paint order, each written over the backdrop so far plus [base] (the parent's
     * own fills) and the siblings before it.
     */
    private fun renderChildren(ids: List<String>, base: String = ""): String {
        if (!tracksBackdrop) return ids.joinToString("") { render(it) }
        val saved = backdrop.toString()
        try {
            backdrop.append(base)
            val out = StringBuilder()
            for (id in ids) {
                val markup = render(id)
                out.append(markup)
                backdrop.append(markup)
            }
            return out.toString()
        } finally {
            backdrop = StringBuilder(saved)
        }
    }

    /** Children in paint order: `shapes[0]` first. Flex and grid boards sort by z-index. */
    private fun children(shape: JSON): List<String> {
        val ids = shape.strings("shapes")
        val layout = shape.string("layout")
        if (shape.string("type") != "frame" || (layout != "flex" && layout != "grid")) return ids
        val reversed = shape.string("layoutFlexDir") in setOf("row-reverse", "column-reverse")
        return ids.withIndex().sortedWith { lhs, rhs ->
            val lz = objects[lhs.value]?.number("layoutItemZIndex") ?: 0.0
            val rz = objects[rhs.value]?.number("layoutItemZIndex") ?: 0.0
            when {
                lz != rz -> lz.compareTo(rz)
                reversed -> lhs.index.compareTo(rhs.index)
                else -> rhs.index.compareTo(lhs.index)
            }
        }.map { it.value }
    }

    // MARK: Geometry

    /** The shape's geometry element with [attributes]; [withTransform] false inside a transformed g. */
    private fun geometry(shape: JSON, attributes: String, withTransform: Boolean = true): String {
        val rect = selrect(shape)
        val transform = if (withTransform) transformAttribute(shape) else ""
        return when (shape.string("type")) {
            "path", "bool" -> "<path d=\"${escape(shape.string("content") ?: "")}\"$attributes/>"
            "circle" -> "<ellipse cx=\"${num(rect.midX)}\" cy=\"${num(rect.midY)}\" rx=\"${num(rect.width / 2)}\" ry=\"${num(rect.height / 2)}\"$transform$attributes/>"
            else -> {
                val radii = listOf("r1", "r2", "r3", "r4").map { shape.number(it) ?: 0.0 }
                if (radii.all { it == radii[0] }) {
                    val r = fixRadius(radii[0], rect)
                    val corner = if (r > 0) " rx=\"${num(r)}\" ry=\"${num(r)}\"" else ""
                    "<rect x=\"${num(rect.minX)}\" y=\"${num(rect.minY)}\" width=\"${num(rect.width)}\" height=\"${num(rect.height)}\"$corner$transform$attributes/>"
                } else {
                    "<path d=\"${cornerPath(rect, radii)}\"$transform$attributes/>"
                }
            }
        }
    }

    // MARK: Basic shapes

    private fun basic(shape: JSON, stripEffects: Boolean): String {
        val id = shape.string("id") ?: return ""
        val rid = nextRID()
        val type = shape.string("type") ?: ""
        val rect = selrect(shape)
        val fill = fillPaint(shape, rid, rect, if (type == "path" || type == "bool") transform(shape) else null)
        val filters = if (stripEffects) Filters() else filters(shape, rid)
        val svgAttributes = svgAttributes(shape)

        val out = StringBuilder("<g id=\"shape-$id\"${wrapperStyle(shape)}><defs>${fill.defs}${filters.defs}</defs>")
        var fills = geometry(shape, svgAttributes + fill.styleAttribute)
        val image = shape.obj("metadata")
        val imageID = image?.string("id")
        if (type == "image" && imageID != null) {
            fills += "<image href=\"${mediaURL(imageID)}\" x=\"${num(rect.minX)}\" y=\"${num(rect.minY)}\" width=\"${num(rect.width)}\" height=\"${num(rect.height)}\" preserveAspectRatio=\"none\"${transformAttribute(shape)}/>"
        }
        val strokes = { filter: String? ->
            strokes(shape, rid, filter) { attributes, withTransform -> geometry(shape, attributes, withTransform) }
        }
        // Like Penpot, the effects go on the fills; on the strokes only when there are none.
        val hasFills = shape.objects("fills").isNotEmpty()
        val all = filters.all
        when {
            all != null -> {
                out.append("<g class=\"fills\" filter=\"url(#$all)\">$fills</g>")
                out.append(strokes(filters.blur))
            }
            hasFills -> {
                out.append(shadowed("<g class=\"fills\">$fills</g>", filters))
                out.append(strokes(null))
            }
            else -> {
                out.append("<g class=\"fills\">$fills</g>")
                out.append(shadowed(strokes(null), filters))
            }
        }
        return out.append("</g>").toString()
    }

    // MARK: Fills

    private data class Paint(val style: String = "", val defs: String = "") {
        val styleAttribute: String get() = if (style.isEmpty()) "" else " style=\"$style\""
    }

    private fun fillPaint(shape: JSON, rid: String, box: Rect, patternTransform: String?): Paint {
        val fills = shape.objects("fills")
        val type = shape.string("type") ?: ""
        val svgAttrs = shape.obj("svgAttrs")
        if (fills.isEmpty()) {
            if (type == "svg-raw" || (type == "group" && svgAttrs != null)) return Paint("fill:#000000")
            val fill = svgAttrs?.obj("style")?.string("fill") ?: svgAttrs?.string("fill")
            return if (fill != null) Paint("fill:$fill") else Paint()
        }
        val isURLFill = fills.size > 1 || fills.any { it.obj("fillColorGradient") != null || it.obj("fillImage") != null }
        if (!isURLFill) {
            val fill = fills[0]
            val color = fill.string("fillColor") ?: svgAttrs?.string("fill") ?: "#000000"
            return Paint("fill:$color;fill-opacity:${num(fill.number("fillOpacity") ?: 1.0)}")
        }
        val defs = StringBuilder()
        val layers = StringBuilder()
        for ((index, fill) in fills.withIndex().reversed()) {
            val opacity = fill.number("fillOpacity") ?: 1.0
            val image = fill.obj("fillImage")
            val imageID = image?.string("id")
            val gradient = fill.obj("fillColorGradient")
            when {
                image != null && imageID != null -> {
                    val keep = image.flag("keepAspectRatio")
                    layers.append("<image href=\"${mediaURL(imageID)}\" x=\"0\" y=\"0\" width=\"${num(box.width)}\" height=\"${num(box.height)}\" opacity=\"${num(opacity)}\" preserveAspectRatio=\"${if (keep) "xMidYMid slice" else "none"}\"/>")
                }
                gradient != null -> {
                    val gradientID = "fill-color-gradient-$rid-$index"
                    defs.append(gradient(gradient, gradientID))
                    layers.append("<rect width=\"${num(box.width)}\" height=\"${num(box.height)}\" style=\"fill:url(#$gradientID);fill-opacity:${num(opacity)}\"/>")
                }
                else -> layers.append("<rect width=\"${num(box.width)}\" height=\"${num(box.height)}\" style=\"fill:${fill.string("fillColor") ?: "none"};fill-opacity:${num(opacity)}\"/>")
            }
        }
        val patternID = "fill-0-$rid"
        val transform = patternTransform?.let { " patternTransform=\"$it\"" } ?: ""
        defs.append("<pattern id=\"$patternID\" patternUnits=\"userSpaceOnUse\" x=\"${num(box.minX)}\" y=\"${num(box.minY)}\" width=\"${num(box.width)}\" height=\"${num(box.height)}\"$transform><g>$layers</g></pattern>")
        return Paint("fill:url(#$patternID)", defs.toString())
    }

    // MARK: Strokes

    /**
     * Penpot's strokes over the fills: center, inner (clipped to the shape, double width) or
     * outer (masked outside the shape, double width), the last array entry drawn first.
     */
    private fun strokes(shape: JSON, rid: String, filter: String?, element: (String, Boolean) -> String): String {
        val strokes = shape.objects("strokes")
        val id = shape.string("id")
        if (strokes.isEmpty() || id == null) return ""
        val type = shape.string("type") ?: ""
        val closed = type != "path" || !hasOpenSubpath(shape.string("content") ?: "")
        val out = StringBuilder()
        for ((index, stroke) in strokes.withIndex().reversed()) {
            if (stroke.flag("hidden")) continue
            val style = stroke.string("strokeStyle")
            if (style == "none") continue
            val width = stroke.number("strokeWidth") ?: 1.0
            var defs = ""
            var paint = stroke.string("strokeColor") ?: "#000000"
            stroke.obj("strokeColorGradient")?.let { gradient ->
                val gradientID = "stroke-color-gradient-$rid-$index"
                defs += gradient(gradient, gradientID)
                paint = "url(#$gradientID)"
            }
            var css = "fill:none;stroke:$paint;stroke-opacity:${num(stroke.number("strokeOpacity") ?: 1.0)};"
            when (style) {
                "mixed" -> css += "stroke-dasharray:${num(width + 5)},${num(width + 5)},${num(width + 1)},${num(width + 5)};"
                "dotted" -> css += "stroke-dasharray:0,${num(width + 5)};stroke-linecap:round;"
                "dashed" -> css += "stroke-dasharray:${num(stroke.number("strokeDash") ?: (width + 10))},${num(stroke.number("strokeGap") ?: (width + 10))};"
            }
            val cap = stroke.string("strokeCapStart")
            if (style != "dotted" && cap != null && cap == stroke.string("strokeCapEnd") && (cap == "round" || cap == "square")) {
                css += "stroke-linecap:$cap;"
            }
            val alignment = if (width > 0 && style != null && closed) stroke.string("strokeAlignment") ?: "center" else "center"
            val elementID = "stroke-shape-$rid-$index"
            when (alignment) {
                "inner" -> {
                    val clipID = "inner-stroke-$rid-$index"
                    val transform = if (type == "path" || type == "bool") "" else transformAttribute(shape)
                    out.append("<g class=\"inner-stroke-shape\"$transform><defs>$defs<clipPath id=\"$clipID\"><use href=\"#$elementID\"/></clipPath>")
                    out.append(element(" id=\"$elementID\" style=\"${css}stroke-width:${num(width * 2)}\"", false))
                    out.append("</defs><use href=\"#$elementID\" clip-path=\"url(#$clipID)\"/></g>")
                }
                "outer" -> {
                    val maskID = "outer-stroke-$rid-$index"
                    val margin = (if (type == "path") width else 0.0) + width * kotlin.math.sqrt(2.0)
                    val box = (pointsBox(shape) ?: selrect(shape)).insetBy(-margin, -margin)
                    out.append("<g class=\"outer-stroke-shape\"><defs>$defs<mask id=\"$maskID\" maskUnits=\"userSpaceOnUse\" x=\"${num(box.minX)}\" y=\"${num(box.minY)}\" width=\"${num(box.width)}\" height=\"${num(box.height)}\">")
                    out.append("<use href=\"#$elementID\" style=\"fill:none;stroke:white;stroke-width:${num(width * 2)}\"/><use href=\"#$elementID\" style=\"fill:black;stroke:none\"/></mask>")
                    out.append(element(" id=\"$elementID\"", true))
                    out.append("</defs><use href=\"#$elementID\" mask=\"url(#$maskID)\" style=\"${css}stroke-width:${num(width * 2)}\"/></g>")
                }
                else -> {
                    out.append("<g class=\"stroke-shape\"><defs>$defs</defs>")
                    out.append(element(" style=\"${css}stroke-width:${num(width)}\"", true)).append("</g>")
                }
            }
        }
        if (out.isEmpty()) return ""
        val filterAttribute = filter?.let { " filter=\"url(#$it)\"" } ?: ""
        return "<g id=\"strokes-$id\" class=\"strokes\"${svgAttributes(shape)}$filterAttribute>$out</g>"
    }

    // MARK: Background blur

    /**
     * Penpot's background blur (a WebGL-renderer feature): what lies under the shape,
     * blurred and cut to its outline, drawn before the shape and outside its opacity. CSS
     * `backdrop-filter` never reaches a PDF, so the backdrop is a blurred copy of what was
     * written before. Text is left out: Penpot blurs only behind its glyphs.
     */
    private fun backgroundBlur(shape: JSON): String {
        if (!tracksBackdrop || backdrop.isEmpty() || shape.string("type") == "text") return ""
        val value = visibleBackgroundBlur(shape) ?: return ""
        val rid = nextRID()
        // render-wasm's `radius_to_sigma` (Skia's radius → standard deviation).
        val sigma = 0.57735 * value + 0.5
        val rect = selrect(shape)
        val outline = if (shape.string("type") == "group") {
            "<rect x=\"${num(rect.minX)}\" y=\"${num(rect.minY)}\" width=\"${num(rect.width)}\" height=\"${num(rect.height)}\"/>"
        } else {
            geometry(shape, "")
        }
        // Only the area around the shape is blurred.
        val region = (pointsBox(shape) ?: rect).insetBy(-3 * sigma, -3 * sigma)
        return "<g class=\"background-blur\"><defs><clipPath id=\"background-blur-clip-$rid\">$outline</clipPath>" +
            "<filter id=\"background-blur-$rid\" filterUnits=\"userSpaceOnUse\" x=\"${num(region.minX)}\" y=\"${num(region.minY)}\" width=\"${num(region.width)}\" height=\"${num(region.height)}\" color-interpolation-filters=\"sRGB\">" +
            "<feGaussianBlur stdDeviation=\"${num(sigma)}\"/></filter></defs>" +
            "<g clip-path=\"url(#background-blur-clip-$rid)\"><g filter=\"url(#background-blur-$rid)\">$backdrop</g></g></g>"
    }

    // MARK: Filters

    /**
     * A shape's effects as SVG filters. A PDF draws a filtered element as a bitmap, so
     * shadows are drawn from copies of the shape ([shadowed]) and the shape stays vector,
     * text included. A shape with a layer blur keeps one filter.
     */
    private class Filters {
        var defs = ""

        /** Shadows and blur together; only made when there is a blur. */
        var all: String? = null
        var blur: String? = null

        /** The drop shadows alone, drawn under the shape. */
        var drops: String? = null

        /** The inner shadows alone, drawn over it. */
        var inners: String? = null

        /** Hard shadows (no blur) as vector paths, under and over the shape ([hardShadow]). */
        var hardDrops = ""
        var hardInners = ""
    }

    private fun filters(shape: JSON, rid: String, withDrops: Boolean = true): Filters {
        val shadows = shape.objects("shadow").filter { !it.flag("hidden") && (withDrops || it.string("style") == "inner-shadow") }
        val blur = shape.obj("blur")?.takeUnless { it.flag("hidden") || (it.number("value") ?: 0.0) <= 0 }
        if (shadows.isEmpty() && blur == null) return Filters()
        // Without blur, a shadow of a filled rect, board or ellipse is exact as a path: no
        // bitmap at all (Carbon's table rules, hundreds of 1 px inner shadows per board).
        val vector = blur == null && alphaIsOutline(shape)
        val isHard = { shadow: JSON -> vector && (shadow.number("blur") ?: 0.0) <= 0 }
        val drops = shadows.filter { it.string("style") != "inner-shadow" && !isHard(it) }
        val inners = shadows.filter { it.string("style") == "inner-shadow" && !isHard(it) }
        val result = Filters()
        for ((index, shadow) in shadows.withIndex().reversed()) {
            if (!isHard(shadow)) continue
            if (shadow.string("style") == "inner-shadow") {
                result.hardInners += hardShadow(shadow, shape, true, "inner-shadow-$rid-$index")
            } else {
                result.hardDrops += hardShadow(shadow, shape, false, "")
            }
        }
        fun make(id: String, drops: List<JSON>, inners: List<JSON>, includesShape: Boolean, blur: JSON?): String? {
            val graph = filterGraph(drops, inners, includesShape, blur) ?: return null
            result.defs += "<filter id=\"$id\"${filterRegion(shape, drops, blur)} color-interpolation-filters=\"sRGB\">$graph</filter>"
            return id
        }
        if (blur != null) {
            result.all = make("filter-$rid", drops, inners, true, blur)
            result.blur = make("filter-blur-$rid", emptyList(), emptyList(), true, blur)
        }
        result.drops = make("filter-drops-$rid", drops, emptyList(), false, null)
        result.inners = make("filter-inners-$rid", emptyList(), inners, false, null)
        return result
    }

    /**
     * [content] with its shadows: [source] (the content unless given) under it through the
     * drop-shadow filter and over it through the inner-shadow filter.
     */
    private fun shadowed(content: String, filters: Filters, source: String? = null): String {
        val src = source ?: content
        val out = StringBuilder()
        filters.drops?.let { out.append("<g filter=\"url(#$it)\">$src</g>") }
        out.append(filters.hardDrops).append(content).append(filters.hardInners)
        filters.inners?.let { out.append("<g filter=\"url(#$it)\">$src</g>") }
        return out.toString()
    }

    /**
     * Whether the alpha Penpot's shadow filters read, made hard, is exactly the outline: an
     * untransformed rect, board or ellipse with a fill. A board's content must stay inside
     * it unless it clips; a board without a fill counts when filled children cover it.
     */
    private fun alphaIsOutline(shape: JSON): Boolean {
        val type = shape.string("type") ?: ""
        if (type !in setOf("rect", "frame", "circle") || transform(shape) != null) return false
        val filled = shape.objects("fills").any { it.obj("fillImage") == null && (it.number("fillOpacity") ?: 1.0) > 0 }
        if (type != "frame") return filled
        val rect = selrect(shape)
        val children = shape.strings("shapes").mapNotNull { objects[it] }.filter { !it.flag("hidden") && isValid(it) }
        if (shape["showContent"] == true) {
            val room = rect.insetBy(-1.5, -1.5)
            if (!children.all { room.contains(visualBounds(it, objects)) }) return false
        }
        if (filled) return true
        if (children.size > 32) return false
        val parts = children.filter { it.string("type") != "circle" && alphaIsOutline(it) }.map(::selrect)
        return covers(rect, parts)
    }

    /**
     * A shadow without blur as a path: a drop shadow is the outline moved and grown by the
     * spread; an inner shadow is the outline minus that, cut to the outline.
     */
    private fun hardShadow(shadow: JSON, shape: JSON, inner: Boolean, id: String): String {
        val rect = selrect(shape)
        val dx = shadow.number("offsetX") ?: 0.0
        val dy = shadow.number("offsetY") ?: 0.0
        val spread = shadow.number("spread") ?: 0.0
        val grow = if (inner) -max(spread, 0.0) else spread
        val moved = outlinePath(shape, rect.offsetBy(dx, dy).insetBy(-grow, -grow), grow)
        val color = shadow.obj("color")
        val paint = " fill=\"${escape(color?.string("color") ?: "#000000")}\" fill-opacity=\"${num(color?.number("opacity") ?: 1.0)}\""
        if (!inner) return "<path d=\"$moved\"$paint/>"
        val outer = rect.insetBy(-abs(dx) - abs(spread) - 1, -abs(dy) - abs(spread) - 1)
        val frame = "M${num(outer.minX)},${num(outer.minY)} H${num(outer.maxX)} V${num(outer.maxY)} H${num(outer.minX)} Z "
        return "<defs><clipPath id=\"$id\">${geometry(shape, "")}</clipPath></defs>" +
            "<g clip-path=\"url(#$id)\"><path fill-rule=\"evenodd\" d=\"$frame$moved\"$paint/></g>"
    }

    // MARK: Groups and masks

    private fun group(shape: JSON, stripEffects: Boolean): String {
        val id = shape.string("id") ?: return ""
        val rid = nextRID()
        val filters = if (stripEffects) Filters() else filters(shape, rid)
        val ids = children(shape).toMutableList()
        val out = "<g id=\"shape-$id\"${wrapperStyle(shape)}><defs>${filters.defs}${svgDefs(shape)}</defs>"
        val body = StringBuilder()
        val maskID = ids.firstOrNull()
        val mask = maskID?.let { objects[it] }
        if (shape.flag("maskedGroup") && mask != null && masksLikeAClip(mask)) {
            ids.removeAt(0)
            val svgAttrs = mask.obj("svgAttrs")
            val evenOdd = (svgAttrs?.string("fillRule") ?: svgAttrs?.string("fill-rule")) == "evenodd"
            body.append("<g clip-path=\"url(#$rid-mask)\"><defs><clipPath id=\"$rid-mask\">")
            body.append(geometry(mask, if (evenOdd) " clip-rule=\"evenodd\"" else ""))
            body.append("</clipPath></defs>${renderChildren(ids)}</g>")
        } else if (shape.flag("maskedGroup") && mask != null) {
            ids.removeAt(0)
            val box = pointsBox(mask) ?: selrect(mask)
            val points = mask.objects("points").mapNotNull { point ->
                val x = point.number("x")
                val y = point.number("y")
                if (x == null || y == null) null else "${num(x)},${num(y)}"
            }.joinToString(" ")
            val isTextMask = mask.string("type") == "text"
            body.append("<g clip-path=\"url(#$rid-clip)\"><g mask=\"url(#$rid-mask)\"><defs>")
            body.append("<filter id=\"$rid-mask-filter\"><feFlood flood-color=\"white\" result=\"FloodResult\"/><feComposite in=\"FloodResult\" in2=\"SourceGraphic\" operator=\"in\" result=\"comp\"/></filter>")
            body.append("<clipPath id=\"$rid-clip\"><polyline points=\"$points\"/></clipPath>")
            body.append("<mask id=\"$rid-mask\" maskUnits=\"userSpaceOnUse\" x=\"${num(box.minX)}\" y=\"${num(box.minY)}\" width=\"${num(box.width)}\" height=\"${num(box.height)}\">")
            body.append("<g${if (isTextMask) "" else " filter=\"url(#$rid-mask-filter)\""}>${render(maskID, stripEffects = true)}</g></mask></defs>")
            body.append(renderChildren(ids))
            body.append("</g></g>")
        } else {
            body.append(renderChildren(ids))
        }
        val all = filters.all
        if (all != null) return "$out<g filter=\"url(#$all)\">$body</g></g>"
        return out + shadowed(body.toString(), filters) + "</g>"
    }

    // MARK: Frames

    private fun frame(shape: JSON, stripEffects: Boolean): String {
        val id = shape.string("id") ?: return ""
        val rid = nextRID()
        val rect = selrect(shape)
        val fill = fillPaint(shape, rid, rect, null)
        val clips = shape["showContent"] != true
        val clipID = "frame-clip-$rid"
        // An opaque fill covers all the board holds, so its outline alone casts the shadows.
        val isOpaque = clips && shape.objects("fills").any { it.string("fillColor") != null && (it.number("fillOpacity") ?: 1.0) >= 1 }
        val shadowSource = if (isOpaque) geometry(shape, " style=\"fill:#000000\"") else null
        // The board a document shows ends at its edges, where its drop shadows begin.
        val filters = if (stripEffects) Filters() else filters(shape, rid, withDrops = !(id == documentBoard && isOpaque))

        val out = StringBuilder("<g id=\"shape-$id\"${wrapperStyle(shape, withOpacity = false)}><defs>${svgDefs(shape)}")
        if (clips) out.append("<clipPath id=\"$clipID\">${geometry(shape, "")}</clipPath>")
        out.append(fill.defs).append("</defs>")
        val opacityValue = shape.number("opacity")
        val opacity = if (opacityValue != null && opacityValue < 1) " opacity=\"${num(opacityValue)}\"" else ""
        out.append("<g class=\"frame-container-wrapper\"$opacity>")
        out.append("<g class=\"frame-container-blur\"${filters.blur?.let { " filter=\"url(#$it)\"" } ?: ""}><defs>${filters.defs}</defs>")
        val fills = "<g class=\"fills\">${geometry(shape, fill.styleAttribute)}</g>"
        val body = "<g${if (clips) " clip-path=\"url(#$clipID)\"" else ""} fill=\"none\">" + fills +
            "<g class=\"frame-children\">${renderChildren(children(shape), fills)}</g></g>"
        out.append("<g class=\"frame-container-shadows\">${shadowed(body, filters, shadowSource)}</g>")
        out.append(strokes(shape, rid, null) { attributes, withTransform -> geometry(shape, attributes, withTransform) })
        return out.append("</g></g></g>").toString()
    }

    // MARK: Text

    /**
     * Text from its content tree as HTML in a `foreignObject`, like Penpot's editor
     * (`fo_text.cljs`, `text/styles.cljs`), so the web view lays it out with the real fonts.
     */
    private fun text(shape: JSON, stripEffects: Boolean): String {
        if (codeMarkup && shape.objects("positionData").isNotEmpty()) return svgText(shape, stripEffects)
        val id = shape.string("id") ?: return ""
        val content = shape.obj("content") ?: return ""
        val rid = nextRID()
        val rect = selrect(shape)
        val filters = if (stripEffects) Filters() else filters(shape, rid)
        val growType = shape.string("growType")
        val html = "<div xmlns=\"http://www.w3.org/1999/xhtml\" style=\"width:${num(rect.width)}px;height:${num(rect.height)}px;display:flex;white-space:break-spaces;align-items:${verticalAlign(content)}\">" +
            paragraphs(content, growType) + "</div>"
        val filterAttribute = filters.all?.let { " filter=\"url(#$it)\"" } ?: ""
        val foreign = "<foreignObject x=\"${num(rect.minX)}\" y=\"${num(rect.minY)}\" width=\"${num(rect.width)}\" height=\"${num(rect.height)}\" style=\"overflow:visible\">$html</foreignObject>"
        return "<g id=\"shape-$id\"${wrapperStyle(shape)}><defs>${filters.defs}</defs>" +
            "<g class=\"text-container\"${transformAttribute(shape)}$filterAttribute>" +
            (if (filters.all == null) shadowed(foreign, filters) else foreign) +
            "</g></g>"
    }

    /**
     * A text as Penpot's classic renderer exports it (`svg_text.cljs`): a `<text>` per entry
     * of its stored `positionData`, stretched to the measured width, each with its fills.
     */
    private fun svgText(shape: JSON, stripEffects: Boolean): String {
        val id = shape.string("id") ?: return ""
        val rid = nextRID()
        val rect = selrect(shape)
        val filters = if (stripEffects) Filters() else filters(shape, rid)
        val defs = StringBuilder()
        val texts = StringBuilder()
        shape.objects("positionData").forEachIndexed { index, data ->
            val paint = fillPaint(mapOf("type" to "text", "fills" to (data["fills"] ?: emptyList<Any>())), "$rid-$index", rect, null)
            defs.append(paint.defs)
            fun value(key: String): String? = data.string(key) ?: data.number(key)?.let(::num)
            val width = data.number("width") ?: 0.0
            val x = (data.number("x") ?: 0.0) + if (data.string("direction") == "rtl") width else 0.0
            val style = StringBuilder()
            for ((property, key) in listOf(
                "font-family" to "fontFamily", "font-size" to "fontSize", "font-weight" to "fontWeight",
                "text-transform" to "textTransform", "text-decoration" to "textDecoration",
                "letter-spacing" to "letterSpacing", "font-style" to "fontStyle", "direction" to "direction",
            )) value(key)?.let { style.append("$property:${escape(it)};") }
            style.append("white-space:pre;").append(paint.style)
            texts.append(
                "<text x=\"${num(x)}\" y=\"${num(data.number("y") ?: 0.0)}\" dominant-baseline=\"ideographic\" " +
                    "textLength=\"${num(width)}\" lengthAdjust=\"spacingAndGlyphs\" style=\"$style\">" +
                    escape(data.string("text") ?: "") + "</text>",
            )
        }
        val filterAttribute = filters.all?.let { " filter=\"url(#$it)\"" } ?: ""
        val body = "<defs>$defs</defs>$texts"
        return "<g id=\"shape-$id\"${wrapperStyle(shape)}><defs>${filters.defs}</defs>" +
            "<g class=\"text-container\"${transformAttribute(shape)}$filterAttribute>" +
            (if (filters.all == null) shadowed(body, filters) else body) +
            "</g></g>"
    }

    /** The content tree's paragraph sets as HTML, registering the fonts they use. */
    private fun paragraphs(content: JSON, growType: String?): String {
        val html = StringBuilder()
        // An empty list item takes the bullet paint of the item before it.
        var lastBulletColor: String? = null
        for (set in content.objects("children")) {
            val minWidth = if (growType == "auto-width") "" else "min-width:100%;"
            html.append("<div style=\"display:inline-flex;flex-direction:column;justify-content:inherit;${minWidth}margin-right:1px;vertical-align:top\">")
            for (paragraph in set.objects("children")) {
                val lineHeight = paragraph.string("lineHeight") ?: paragraph.number("lineHeight")?.let(::num) ?: "1.2"
                val textAlign = paragraph.string("textAlign") ?: "start"
                val direction = paragraph.string("textDirection") ?: "auto"
                html.append("<p dir=\"${escape(direction)}\" style=\"font-size:0;line-height:${escape(lineHeight)};margin:0;text-align:${escape(textAlign)}\">")
                if (paragraph.string("listStyleType") == "disc") {
                    bullet(paragraph, lastBulletColor)?.let { (bulletHtml, color) ->
                        html.append(bulletHtml)
                        lastBulletColor = color
                    }
                }
                for (leaf in paragraph.objects("children")) html.append(span(leaf, paragraph, growType))
                html.append("</p>")
            }
            html.append("</div>")
        }
        return html.toString()
    }

    /**
     * A list paragraph's bullet, as Penpot's WebGL renderer draws it (`list_marker`,
     * render-wasm): a disc of 0.16 font sizes (at least 1.5), its centre 0.32 font sizes above
     * the first baseline, 0.33 font sizes before the text (after it right to left), in the
     * paint of the first run. An inline block first on the line, raised from the baseline, its
     * negative start margin taking back its own advance, so the text doesn't move (the iOS
     * writer can't position it: WebKit misplaces positioned elements in a `foreignObject`).
     */
    private fun bullet(paragraph: JSON, previousColor: String?): Pair<String, String>? {
        val leaf = paragraph.objects("children").firstOrNull()
        val fontSize = leaf?.number("fontSize") ?: paragraph.number("fontSize") ?: 14.0
        val color = leaf?.let { runColor(it, paragraph) } ?: previousColor ?: return null
        val radius = max(fontSize * LIST_MARKER_RADIUS_FACTOR, LIST_MARKER_MIN_RADIUS)
        val gap = fontSize * LIST_MARKER_GAP_FACTOR
        val html = "<span style=\"display:inline-block;width:${num(2 * radius)}px;height:${num(2 * radius)}px;" +
            "margin-inline-start:${num(-(2 * radius + gap))}px;margin-inline-end:${num(gap)}px;" +
            "vertical-align:${num(fontSize * LIST_MARKER_CENTER_FACTOR - radius)}px;border-radius:50%;background:$color\"></span>"
        return html to color
    }

    /** A run's color as [span] paints it; null for none. */
    private fun runColor(leaf: JSON, paragraph: JSON): String? {
        val fill = leaf.objects("fills").ifEmpty { paragraph.objects("fills") }.firstOrNull()
        if (fill != null) {
            fill.string("fillColor")?.let { return rgba(it, fill.number("fillOpacity") ?: 1.0) }
            val stop = fill.obj("fillColorGradient")?.objects("stops")?.firstOrNull() ?: return null
            return stop.string("color")?.let { rgba(it, stop.number("opacity") ?: 1.0) }
        }
        return leaf.string("fillColor")?.let { rgba(it, leaf.number("fillOpacity") ?: 1.0) }
    }

    private fun span(leaf: JSON, paragraph: JSON, growType: String?): String {
        fun value(key: String): String? =
            leaf.string(key) ?: leaf.number(key)?.let(::num) ?: paragraph.string(key) ?: paragraph.number(key)?.let(::num)
        val family = value("fontFamily") ?: "sourcesanspro"
        val weight = value("fontWeight") ?: "400"
        val style = value("fontStyle") ?: "normal"
        registerFont(value("fontId") ?: "sourcesanspro", family, value("fontVariantId") ?: "regular", weight, style)
        var css = "font-family:&quot;${escape(family)}&quot;;font-weight:${escape(weight)};font-style:${escape(style)};"
        css += "font-size:${px(value("fontSize") ?: "14")};"
        value("letterSpacing")?.let { css += "letter-spacing:${px(it)};" }
        value("textDecoration")?.let { css += "text-decoration:${escape(it)};" }
        value("textTransform")?.let { css += "text-transform:${escape(it)};" }
        val fills = leaf.objects("fills").ifEmpty { paragraph.objects("fills") }
        val fill = fills.firstOrNull()
        if (fill != null) {
            val color = fill.string("fillColor")
            val stop = fill.obj("fillColorGradient")?.objects("stops")?.firstOrNull()
            if (color != null) {
                css += "color:${rgba(color, fill.number("fillOpacity") ?: 1.0)};"
            } else if (stop?.string("color") != null) {
                css += "color:${rgba(stop.string("color")!!, stop.number("opacity") ?: 1.0)};"
            }
        } else if (leaf.string("fillColor") != null) {
            css += "color:${rgba(leaf.string("fillColor")!!, leaf.number("fillOpacity") ?: 1.0)};"
        } else {
            css += "color:transparent;"
        }
        css += "white-space:${if (growType == "auto-width") "pre" else "break-spaces"};"
        css += "overflow-wrap:initial;line-break:auto;text-rendering:geometricPrecision"
        val text = leaf.string("text") ?: ""
        return "<span class=\"text-node\" style=\"$css\">${if (text.isEmpty()) " " else escape(text)}</span>"
    }

    /** Records the `@font-face` (or Google fonts link) a text run needs (`fonts.cljs`). */
    private fun registerFont(fontID: String, family: String, variantID: String, weight: String, style: String) {
        when {
            fontID.startsWith("gfont-") -> googleFonts.getOrPut(family) { mutableSetOf() } += variantID
            fontID.startsWith("custom-") -> {
                val variant = customFonts.firstOrNull {
                    it.fontId == fontID && (it.fontWeight ?: 400).toString() == weight && (it.fontStyle ?: "normal") == style
                } ?: customFonts.firstOrNull { it.fontId == fontID } ?: return
                val file = variant.woff1FileId ?: variant.woff2FileId ?: variant.ttfFileId ?: variant.otfFileId ?: return
                fontFaces += fontFace(variant.fontFamily, weight, style, "$base/assets/by-id/$file", null)
            }
            fontID == "sourcesanspro" -> {
                val suffixes = mapOf(
                    "200" to "extralight", "200italic" to "extralightitalic", "300" to "light",
                    "300italic" to "lightitalic", "600" to "semibold", "600italic" to "semibolditalic",
                )
                val suffix = suffixes[variantID] ?: variantID
                fontFaces += fontFace(family, weight, style, "$base/fonts/sourcesanspro-$suffix.woff", "woff")
            }
        }
    }

    // MARK: Layout

    /**
     * The board as nested HTML boxes for the web view to lay out, after Penpot's flex layout
     * (`common/geom/shapes/flex_layout`) and its CSS export: children in reverse `shapes`
     * order, `fix` sizes in pixels, `auto` (hug) from the content, `fill` growing. Only what
     * Penpot's editor would lay out again is laid out (unmeasured texts and the flex boards
     * around them); everything else keeps its stored size and offset.
     */
    fun layoutProbe(board: JSON): String {
        stale = mutableSetOf()
        markStale(board)
        val body = probe(board, null, selrect(board))
        return "<!doctype html><html><head>${head()}<style>[data-id]{box-sizing:border-box}</style></head><body>$body</body></html>"
    }

    private fun markStale(shape: JSON): Boolean {
        val id = shape.string("id") ?: return false
        if (shape.flag("hidden")) return false
        var isStale = shape.string("type") == "text" && shape.objects("positionData").isEmpty()
        for (child in shape.strings("shapes").mapNotNull { objects[it] }) isStale = markStale(child) || isStale
        if (isStale) stale += id
        return isStale
    }

    private fun probe(shape: JSON, parent: JSON?, parentRect: Rect): String {
        val id = shape.string("id") ?: return ""
        if (shape.flag("hidden") || !isValid(shape)) return ""
        val type = shape.string("type") ?: ""
        val rect = layoutRect(shape)
        val isStale = id in stale
        val flexParent = if ((parent?.string("id") ?: "") in stale && parent?.string("layout") == "flex") parent else null
        val inFlow = flexParent != null && !shape.flag("layoutItemAbsolute")
        val parentRow = (flexParent?.string("layoutFlexDir") ?: "row").startsWith("row")
        val content = if (type == "text") shape.obj("content") else null
        val growType = if (content == null || !isStale) null else shape.string("growType")
        val isFlex = isStale && type == "frame" && shape.string("layout") == "flex"
        // The board itself keeps its size: its document is that rect.
        val hSizing = if (parent == null) "fix" else shape.string("layoutItemHSizing") ?: "fix"
        val vSizing = if (parent == null) "fix" else shape.string("layoutItemVSizing") ?: "fix"

        val css = StringBuilder()
        if (inFlow && flexParent != null) {
            css.append("position:relative;flex-shrink:0;")
            shape.obj("layoutItemMargin")?.let { css.append("margin:${px4(it, "m")};") }
            when (shape.string("layoutItemAlignSelf")) {
                "start" -> css.append("align-self:flex-start;")
                "center" -> css.append("align-self:center;")
                "end" -> css.append("align-self:flex-end;")
                else -> if ((if (parentRow) vSizing else hSizing) == "fill") {
                    css.append("align-self:stretch;")
                } else if (flexParent.string("layoutAlignItems") == "stretch") {
                    css.append("align-self:flex-start;")
                }
            }
        } else {
            css.append("position:absolute;left:${num(rect.minX - parentRect.minX)}px;top:${num(rect.minY - parentRect.minY)}px;")
        }
        fun size(horizontal: Boolean): String {
            val dimension = if (horizontal) "width" else "height"
            val length = if (horizontal) rect.width else rect.height
            val sizing = if (horizontal) hSizing else vSizing
            if (inFlow && sizing == "fill") return if (horizontal == parentRow) "flex:1 1 0;min-$dimension:0;" else ""
            if (growType != null) {
                if (horizontal) return if (growType == "auto-width") "width:max-content;" else "width:${num(length)}px;"
                return if (growType == "fixed") "height:${num(length)}px;" else ""
            }
            return if (isFlex && sizing == "auto") "" else "$dimension:${num(length)}px;"
        }
        css.append(size(true)).append(size(false))
        for ((key, property) in listOf("layoutItemMinW" to "min-width", "layoutItemMaxW" to "max-width",
            "layoutItemMinH" to "min-height", "layoutItemMaxH" to "max-height")) {
            shape.number(key)?.let { css.append("$property:${num(it)}px;") }
        }

        var inner = ""
        if (content != null && isStale) {
            css.append("display:flex;white-space:break-spaces;align-items:${verticalAlign(content)};")
            inner = paragraphs(content, growType)
        } else if (type == "frame" || type == "group") {
            var ids = shape.strings("shapes")
            if (isFlex) {
                css.append(flexContainerCSS(shape))
                ids = ids.reversed()
            }
            inner = ids.mapNotNull { objects[it] }.joinToString("") { probe(it, shape, rect) }
        }
        return "<div data-id=\"${escape(id)}\" style=\"$css\">$inner</div>"
    }

    // MARK: Imported SVG

    private fun svgRaw(shape: JSON): String {
        val id = shape.string("id") ?: return ""
        shape.string("content")?.let { return escape(it) }
        val content = shape.obj("content") ?: return ""
        val tag = content.string("tag") ?: return ""
        val attrs = shape.obj("svgAttrs") ?: content.obj("attrs") ?: emptyMap()

        if (tag == "style") {
            val css = content.strings("content").joinToString("\n")
            val scope = svgRootStack.lastOrNull()?.let { "#shape-$it" } ?: ""
            return "<style>${if (scope.isEmpty()) css else "$scope{ $css }"}</style>"
        }
        if (tag !in svgTags) return ""
        val rid = nextRID()
        val fill = fillPaint(shape, rid, selrect(shape), null)

        val element: String
        if (tag == "svg") {
            svgRootStack += id
            val rect = selrect(shape)
            val attributes = attributeString(attrs, setOf("x", "y", "width", "height", "transform", "id", "style"))
            val inner = children(shape).joinToString("") { render(it) }
            svgRootStack.removeAt(svgRootStack.size - 1)
            element = "<g class=\"svg-raw\"${transformAttribute(shape)}><svg x=\"${num(rect.minX)}\" y=\"${num(rect.minY)}\" width=\"${num(rect.width)}\" height=\"${num(rect.height)}\" preserveAspectRatio=\"none\"$attributes${fill.styleAttribute}>$inner</svg></g>"
        } else {
            var attributes = attributeString(attrs, setOf("id", "transform", "style"))
            val transform = attrs.string("transform")
            if (tag in graphicTags && !transform.isNullOrEmpty()) attributes += " transform=\"${escape(transform)}\""
            val style = styleString(attrs.obj("style"), fill.style)
            val inner = children(shape).joinToString("") { render(it) }
            element = "<$tag$attributes${if (style.isEmpty()) "" else " style=\"$style\""}>$inner</$tag>"
        }
        val defs = if (fill.defs.isEmpty()) "" else "<defs>${fill.defs}</defs>"
        if (tag == "svg" || shape["svgAttrs"] != null) return "<g id=\"shape-$id\"${wrapperStyle(shape)}>$defs$element</g>"
        return defs + element
    }

    /** Imported SVG definitions (gradients, clip paths, patterns) kept on groups and boards. */
    private fun svgDefs(shape: JSON): String {
        val defs = shape.obj("svgDefs") ?: return ""
        return defs.entries.sortedBy { it.key }.mapNotNull { (id, node) ->
            @Suppress("UNCHECKED_CAST")
            (node as? JSON)?.let { defNode(it, id) }
        }.joinToString("")
    }

    companion object {
        /** Swift's `rounded()`: half away from zero. */
        private fun roundAway(value: Double): Double = kotlin.math.sign(value) * kotlin.math.floor(abs(value) + 0.5)

        fun isValid(shape: JSON): Boolean {
            val rect = selrect(shape)
            return rect.minX.isFinite() && rect.minY.isFinite() && rect.width.isFinite() && rect.height.isFinite()
        }

        fun selrect(shape: JSON): Rect {
            val sel = shape.obj("selrect")
            val x = sel?.number("x")
            val y = sel?.number("y")
            val w = sel?.number("width")
            val h = sel?.number("height")
            if (x != null && y != null && w != null && h != null) return Rect(x, y, w, h)
            return Rect(shape.number("x") ?: 0.0, shape.number("y") ?: 0.0, shape.number("width") ?: 0.0, shape.number("height") ?: 0.0)
        }

        fun pointsBox(shape: JSON): Rect? {
            val points = shape.objects("points").mapNotNull { point ->
                val x = point.number("x")
                val y = point.number("y")
                if (x == null || y == null) null else Pt(x, y)
            }
            if (points.isEmpty()) return null
            val xs = points.map { it.x }
            val ys = points.map { it.y }
            return Rect(xs.min(), ys.min(), xs.max() - xs.min(), ys.max() - ys.min())
        }

        /**
         * What the shape paints on: its outline's box (a group's spans its children) grown by
         * its outer strokes, drop shadows and layer blur.
         */
        fun visualBounds(shape: JSON, objects: Map<String, JSON>): Rect {
            var box = pointsBox(shape) ?: selrect(shape)
            if (shape.string("type") == "group") {
                for (child in shape.strings("shapes").mapNotNull { objects[it] }) {
                    if (!child.flag("hidden") && isValid(child)) box = box.union(visualBounds(child, objects))
                }
            }
            var margin = 1.0
            for (stroke in shape.objects("strokes")) {
                val width = stroke.number("strokeWidth") ?: 1.0
                margin = when (stroke.string("strokeAlignment")) {
                    "inner" -> margin
                    "outer" -> max(margin, width + 1)
                    else -> max(margin, width / 2 + 1)
                }
            }
            for (shadow in shape.objects("shadow")) {
                if (shadow.flag("hidden") || shadow.string("style") == "inner-shadow") continue
                val offset = max(abs(shadow.number("offsetX") ?: 0.0), abs(shadow.number("offsetY") ?: 0.0))
                margin = max(margin, offset + 2 * (shadow.number("blur") ?: 0.0) + (shadow.number("spread") ?: 0.0))
            }
            shape.obj("blur")?.let { blur -> if (!blur.flag("hidden")) margin = max(margin, 3 * (blur.number("value") ?: 0.0)) }
            if (shape.string("type") == "text") margin = max(margin, bulletReach(shape))
            return box.insetBy(-margin, -margin)
        }

        /**
         * What `object-svg` shows of a shape (`gsb/get-object-bounds`): what it paints on, and
         * for a board that doesn't clip, its children too.
         */
        fun markupBounds(shape: JSON, objects: Map<String, JSON>): Rect {
            var box = visualBounds(shape, objects)
            if (shape.string("type") == "frame" && shape["showContent"] == true) {
                for (child in shape.strings("shapes").mapNotNull { objects[it] }) {
                    if (!child.flag("hidden") && isValid(child)) box = box.union(markupBounds(child, objects))
                }
            }
            return box
        }

        const val LIST_MARKER_RADIUS_FACTOR = 0.16
        const val LIST_MARKER_MIN_RADIUS = 1.5
        const val LIST_MARKER_GAP_FACTOR = 0.33
        const val LIST_MARKER_CENTER_FACTOR = 0.32

        /** How far a text's bullets hang outside its box ([bullet]). */
        fun bulletReach(shape: JSON): Double {
            var reach = 0.0
            for (set in shape.obj("content")?.objects("children").orEmpty()) {
                for (paragraph in set.objects("children")) {
                    if (paragraph.string("listStyleType") != "disc") continue
                    val size = paragraph.objects("children").firstOrNull()?.number("fontSize") ?: paragraph.number("fontSize") ?: 14.0
                    reach = max(reach, 2 * max(size * LIST_MARKER_RADIUS_FACTOR, LIST_MARKER_MIN_RADIUS) + size * LIST_MARKER_GAP_FACTOR)
                }
            }
            return reach
        }

        /** The box a layout places: the selrect, or for a transformed shape its outline's box. */
        fun layoutRect(shape: JSON): Rect = if (transform(shape) == null) selrect(shape) else pointsBox(shape) ?: selrect(shape)

        /** `T(center) · transform · T(-center)` as an SVG `matrix(…)`, or null for none. */
        fun transform(shape: JSON): String? {
            val t = shape.obj("transform") ?: return null
            val a = t.number("a") ?: return null
            val b = t.number("b") ?: return null
            val c = t.number("c") ?: return null
            val d = t.number("d") ?: return null
            val e = t.number("e") ?: 0.0
            val f = t.number("f") ?: 0.0
            if (a == 1.0 && b == 0.0 && c == 0.0 && d == 1.0 && e == 0.0 && f == 0.0) return null
            val rect = selrect(shape)
            val cx = rect.midX
            val cy = rect.midY
            val tx = cx - a * cx - c * cy + e
            val ty = cy - b * cx - d * cy + f
            return "matrix(${num(a)},${num(b)},${num(c)},${num(d)},${num(tx)},${num(ty)})"
        }

        private fun transformAttribute(shape: JSON): String = transform(shape)?.let { " transform=\"$it\"" } ?: ""

        private fun fixRadius(r: Double, rect: Rect): Double {
            if (r <= 0.001) return 0.0
            return r * minOf(1.0, rect.width / (2 * r), rect.height / (2 * r))
        }

        private fun cornerPath(rect: Rect, radii: List<Double>): String {
            val w = rect.width
            val h = rect.height
            val sums = listOf(radii[0] + radii[1], radii[1] + radii[2], radii[2] + radii[3], radii[3] + radii[0])
            val limits = listOf(w / max(sums[0], 0.0001), h / max(sums[1], 0.0001), w / max(sums[2], 0.0001), h / max(sums[3], 0.0001))
            val factor = min(1.0, limits.min())
            val (r1, r2, r3, r4) = radii.map { it * factor }
            return "M${num(rect.minX + r1)},${num(rect.minY)} h${num(w - r1 - r2)} " +
                "a${num(r2)},${num(r2)} 0 0 1 ${num(r2)},${num(r2)} v${num(h - r2 - r3)} " +
                "a${num(r3)},${num(r3)} 0 0 1 ${num(-r3)},${num(r3)} h${num(-(w - r3 - r4))} " +
                "a${num(r4)},${num(r4)} 0 0 1 ${num(-r4)},${num(-r4)} v${num(-(h - r4 - r1))} " +
                "a${num(r1)},${num(r1)} 0 0 1 ${num(r1)},${num(-r1)} z"
        }

        private fun wrapperStyle(shape: JSON, withOpacity: Boolean = true): String {
            var style = ""
            val opacity = shape.number("opacity")
            if (withOpacity && opacity != null && opacity < 1) style += "opacity:${num(opacity)};"
            val blend = shape.string("blendMode")
            if (blend != null && blend != "normal") style += "mix-blend-mode:$blend;"
            return if (style.isEmpty()) "" else " style=\"$style\""
        }

        /** A Penpot gradient (`type`, `startX`…`endY` in 0…1 of the box, `width`, `stops`). */
        private fun gradient(gradient: JSON, id: String): String {
            val stops = gradient.objects("stops")
            val sx = gradient.number("startX") ?: 0.0
            val sy = gradient.number("startY") ?: 0.0
            val ex = gradient.number("endX") ?: 1.0
            val ey = gradient.number("endY") ?: 1.0
            fun stopElements(stops: List<JSON>) = stops.joinToString("") { stop ->
                "<stop offset=\"${num(stop.number("offset") ?: 0.0)}\" stop-color=\"${stop.string("color") ?: "#000000"}\" stop-opacity=\"${num(stop.number("opacity") ?: 1.0)}\"/>"
            }
            if (gradient.string("type") == "radial") {
                val dx = ex - sx
                val dy = ey - sy
                val radius = kotlin.math.sqrt(dx * dx + dy * dy)
                val angle = kotlin.math.atan2(dy, dx) * 180 / Math.PI + 90
                val width = gradient.number("width") ?: 1.0
                val transform = "translate(${num(sx)},${num(sy)}) rotate(${num(angle)}) scale(${num(width)},1) translate(${num(-sx)},${num(-sy)})"
                return "<radialGradient id=\"$id\" cx=\"${num(sx)}\" cy=\"${num(sy)}\" r=\"${num(radius)}\" gradientTransform=\"$transform\">${stopElements(stops)}</radialGradient>"
            }
            val sorted = stops.sortedBy { it.number("offset") ?: 0.0 }
            return "<linearGradient id=\"$id\" x1=\"${num(sx)}\" y1=\"${num(sy)}\" x2=\"${num(ex)}\" y2=\"${num(ey)}\">${stopElements(sorted)}</linearGradient>"
        }

        /** Whether any subpath of [d] is left open (no `z`/`Z` before the next `M`). */
        private fun hasOpenSubpath(d: String): Boolean {
            var started = false
            var closed = true
            for (character in d) {
                when (character) {
                    'M', 'm' -> {
                        if (started && !closed) return true
                        started = true
                        closed = false
                    }
                    'Z', 'z' -> closed = true
                }
            }
            return started && !closed
        }

        fun visibleBackgroundBlur(shape: JSON): Double? {
            val blur = shape.obj("backgroundBlur") ?: return null
            if (blur.flag("hidden")) return null
            val value = blur.number("value") ?: return null
            return if (value > 0) value else null
        }

        /** Whether the union of [parts] covers [rect] (edges closer than 0.01 count as touching). */
        private fun covers(rect: Rect, parts: List<Rect>): Boolean {
            val clipped = parts.map { it.intersection(rect) }.filter { !it.isNull && it.width > 0 && it.height > 0 }
            if (clipped.isEmpty()) return false
            val xs = (listOf(rect.minX, rect.maxX) + clipped.flatMap { listOf(it.minX, it.maxX) }).toSortedSet().toList()
            val ys = (listOf(rect.minY, rect.maxY) + clipped.flatMap { listOf(it.minY, it.maxY) }).toSortedSet().toList()
            for ((x0, x1) in xs.zipWithNext()) {
                if (x1 - x0 < 0.01) continue
                for ((y0, y1) in ys.zipWithNext()) {
                    if (y1 - y0 < 0.01) continue
                    val center = Pt((x0 + x1) / 2, (y0 + y1) / 2)
                    if (clipped.none { it.contains(center) }) return false
                }
            }
            return true
        }

        /** The outline of a rect, board or ellipse placed at [rect], its corner radii grown by [grow]. */
        private fun outlinePath(shape: JSON, rect: Rect, grow: Double): String {
            if (shape.string("type") == "circle") {
                val rx = rect.width / 2
                val ry = rect.height / 2
                return "M${num(rect.minX)},${num(rect.midY)} a${num(rx)},${num(ry)} 0 1 0 ${num(rect.width)},0 " +
                    "a${num(rx)},${num(ry)} 0 1 0 ${num(-rect.width)},0 Z"
            }
            val radii = listOf("r1", "r2", "r3", "r4").map { key ->
                val r = shape.number(key) ?: 0.0
                if (r > 0) max(0.0, r + grow) else 0.0
            }
            return cornerPath(rect, radii)
        }

        /**
         * Penpot's filter graph (`filters.cljs`): drop shadows, the shape over them, inner
         * shadows, blur. Without [includesShape] it yields the shadows alone.
         */
        private fun filterGraph(drops: List<JSON>, inners: List<JSON>, includesShape: Boolean, blur: JSON?): String? {
            if (drops.isEmpty() && inners.isEmpty() && blur == null) return null
            val graph = StringBuilder("<feFlood flood-opacity=\"0\" result=\"BackgroundImageFix\"/>")
            var previous = "BackgroundImageFix"
            fun colorMatrix(shadow: JSON): String {
                val color = shadow.obj("color")
                val hex = (color?.string("color") ?: "#000000").trim('#')
                val value = hex.take(6).toIntOrNull(16) ?: 0
                val r = (value shr 16 and 0xff) / 255.0
                val g = (value shr 8 and 0xff) / 255.0
                val b = (value and 0xff) / 255.0
                val a = color?.number("opacity") ?: 1.0
                return "<feColorMatrix type=\"matrix\" values=\"0 0 0 0 ${num(r)} 0 0 0 0 ${num(g)} 0 0 0 0 ${num(b)} 0 0 0 ${num(a)} 0\"/>"
            }
            for ((index, shadow) in drops.reversed().withIndex()) {
                val id = "drop-$index"
                val spread = shadow.number("spread") ?: 0.0
                graph.append("<feColorMatrix in=\"SourceAlpha\" type=\"matrix\" values=\"0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 127 0\"/>")
                if (spread > 0) {
                    graph.append("<feMorphology radius=\"${num(spread)}\" operator=\"dilate\" in=\"SourceAlpha\"/>")
                } else if (spread < 0) {
                    graph.append("<feMorphology radius=\"${num(-spread)}\" operator=\"erode\" in=\"SourceAlpha\"/>")
                }
                graph.append("<feOffset dx=\"${num(shadow.number("offsetX") ?: 0.0)}\" dy=\"${num(shadow.number("offsetY") ?: 0.0)}\"/>")
                graph.append("<feGaussianBlur stdDeviation=\"${num((shadow.number("blur") ?: 0.0) / 2)}\"/>")
                graph.append(colorMatrix(shadow))
                graph.append("<feBlend mode=\"normal\" in2=\"$previous\" result=\"$id\"/>")
                previous = id
            }
            if (includesShape) {
                graph.append("<feBlend mode=\"normal\" in=\"SourceGraphic\" in2=\"$previous\" result=\"shape\"/>")
                previous = "shape"
            }
            for ((index, shadow) in inners.reversed().withIndex()) {
                val id = "inner-$index"
                val spread = shadow.number("spread") ?: 0.0
                graph.append("<feColorMatrix in=\"SourceAlpha\" type=\"matrix\" values=\"0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 127 0\" result=\"hardAlpha\"/>")
                if (spread > 0) graph.append("<feMorphology radius=\"${num(spread)}\" operator=\"erode\" in=\"SourceAlpha\"/>")
                graph.append("<feOffset dx=\"${num(shadow.number("offsetX") ?: 0.0)}\" dy=\"${num(shadow.number("offsetY") ?: 0.0)}\"/>")
                graph.append("<feGaussianBlur stdDeviation=\"${num((shadow.number("blur") ?: 0.0) / 2)}\"/>")
                graph.append("<feComposite in2=\"hardAlpha\" operator=\"arithmetic\" k2=\"-1\" k3=\"1\"/>")
                graph.append(colorMatrix(shadow))
                graph.append("<feBlend mode=\"normal\" in2=\"$previous\" result=\"$id\"/>")
                previous = id
            }
            if (blur != null) graph.append("<feGaussianBlur stdDeviation=\"${num(blur.number("value") ?: 0.0)}\" result=\"blur\"/>")
            return graph.toString()
        }

        private fun filterRegion(shape: JSON, shadows: List<JSON>, blur: JSON?): String {
            val sel = selrect(shape)
            var box = sel
            var padX = 0.0
            var padY = 0.0
            for (shadow in shadows) {
                if (shadow.string("style") == "inner-shadow") continue
                val ox = shadow.number("offsetX") ?: 0.0
                val oy = shadow.number("offsetY") ?: 0.0
                val spread = shadow.number("spread") ?: 0.0
                val radius = shadow.number("blur") ?: 0.0
                box = box.union(Rect(
                    min(sel.minX, sel.minX + ox - spread - radius - 5), min(sel.minY, sel.minY + oy - spread - radius - 5),
                    sel.width + abs(ox) + 2 * spread + 2 * radius + 10, sel.height + abs(oy) + 2 * spread + 2 * radius + 10,
                ))
                padX = max(padX, abs(ox) + 2 * spread + 2 * radius + 10)
                padY = max(padY, abs(oy) + 2 * spread + 2 * radius + 10)
            }
            val strokeMargin = shape.objects("strokes").maxOfOrNull { stroke ->
                val width = stroke.number("strokeWidth") ?: 1.0
                when (stroke.string("strokeAlignment")) {
                    "outer" -> width
                    "inner" -> 0.0
                    else -> width / 2
                }
            } ?: 0.0
            padX = kotlin.math.ceil(padX + strokeMargin)
            padY = kotlin.math.ceil(padY + strokeMargin)
            blur?.number("value")?.let { box = box.insetBy(-2 * it, -2 * it) }
            val region = Rect(box.minX - padX, box.minY - padY, box.width + 2 * padX, box.height + 2 * padY)
            if (sel.width < 0.01 || sel.height < 0.01) {
                return " filterUnits=\"userSpaceOnUse\" x=\"${num(region.minX)}\" y=\"${num(region.minY)}\" width=\"${num(region.width)}\" height=\"${num(region.height)}\""
            }
            return " filterUnits=\"objectBoundingBox\" x=\"${num((region.minX - sel.minX) / sel.width)}\" y=\"${num((region.minY - sel.minY) / sel.height)}\" width=\"${num(region.width / sel.width)}\" height=\"${num(region.height / sel.height)}\""
        }

        /**
         * A mask that is one plain shape filled opaquely cuts exactly along its outline: as a
         * clip path it stays vector; a `<mask>` turns into a bitmap with stepped edges.
         */
        private fun masksLikeAClip(mask: JSON): Boolean {
            if ((mask.string("type") ?: "") !in setOf("rect", "circle", "path", "bool")) return false
            if (mask.flag("hidden") || (mask.number("opacity") ?: 1.0) < 1) return false
            val strokesStayInside = mask.objects("strokes").all { stroke ->
                stroke.string("strokeAlignment") == "inner" || (stroke.number("strokeWidth") ?: 1.0) <= 0 ||
                    (stroke.number("strokeOpacity") ?: 1.0) <= 0
            }
            return strokesStayInside && mask.objects("fills").any { it.string("fillColor") != null && (it.number("fillOpacity") ?: 1.0) >= 1 }
        }

        private fun verticalAlign(content: JSON): String = when (content.string("verticalAlign")) {
            "center" -> "center"
            "bottom" -> "flex-end"
            else -> "flex-start"
        }

        private fun px(value: String): String = if (value.toDoubleOrNull() != null) "${value}px" else escape(value)

        private fun fontFace(family: String, weight: String, style: String, url: String, format: String?): String {
            val formatPart = format?.let { " format('$it')" } ?: ""
            return "@font-face{font-family:'${family.replace("'", "")}';font-style:$style;font-weight:$weight;font-display:block;src:url($url)$formatPart;}"
        }

        private fun flexContainerCSS(shape: JSON): String {
            val direction = shape.string("layoutFlexDir") ?: "row"
            val gap = shape.obj("layoutGap")
            val css = StringBuilder("display:flex;flex-direction:${if (direction in setOf("row-reverse", "column", "column-reverse")) direction else "row"};")
            css.append("flex-wrap:${if (shape.string("layoutWrapType") == "wrap") "wrap" else "nowrap"};")
            css.append("row-gap:${num(gap?.number("rowGap") ?: 0.0)}px;column-gap:${num(gap?.number("columnGap") ?: 0.0)}px;")
            shape.obj("layoutPadding")?.let { css.append("padding:${px4(it, "p")};") }
            css.append("justify-content:${flexValue(shape.string("layoutJustifyContent"))};")
            css.append("align-items:${flexValue(shape.string("layoutAlignItems"))};")
            css.append("align-content:${flexValue(shape.string("layoutAlignContent"))};")
            return css.toString()
        }

        /** Penpot's `start`/`end`/`center`/`space-*`/`stretch` as a CSS flex value. */
        private fun flexValue(value: String?): String = when (value) {
            "end" -> "flex-end"
            "center", "space-between", "space-around", "space-evenly", "stretch" -> value
            else -> "flex-start"
        }

        /** `{p1…p4}` or `{m1…m4}` (top, right, bottom, left) as a CSS shorthand. */
        private fun px4(box: JSON, prefix: String): String = (1..4).joinToString(" ") { "${num(box.number("$prefix$it") ?: 0.0)}px" }

        /** `svgAttrs` (or imported `attrs`) as SVG attributes, camelCase undone. */
        private fun attributeString(attrs: JSON, skipping: Set<String>): String {
            val out = StringBuilder()
            for ((key, value) in attrs.entries.sortedBy { it.key }) {
                if (key in skipping || value is Map<*, *> || value is List<*> || value == null) continue
                out.append(" ${svgName(key)}=\"${escape(describe(value))}\"")
            }
            return out.toString()
        }

        private fun styleString(style: JSON?, extra: String): String {
            val parts = mutableListOf<String>()
            for ((key, value) in (style ?: emptyMap()).entries.sortedBy { it.key }) {
                if ((key == "fill" || key == "fillOpacity") && extra.isNotEmpty()) continue
                parts += "${svgName(key)}:${escape(describe(value))}"
            }
            if (extra.isNotEmpty()) parts += extra
            return parts.joinToString(";")
        }

        /**
         * The shape's own `svgAttrs` as attributes on its fill element and strokes group,
         * without those the writer sets itself. A clip path, mask or filter of an imported SVG
         * is left out, as Penpot's WebGL renderer does: their definitions are in the imported
         * file's coordinates, which this writer doesn't map.
         */
        private fun svgAttributes(shape: JSON): String {
            val attrs = shape.obj("svgAttrs") ?: return ""
            return attributeString(attrs, setOf("id", "transform", "style", "fill", "fillOpacity", "stroke",
                "strokeWidth", "x", "y", "width", "height", "clipPath", "mask", "filter"))
        }

        private fun defNode(node: JSON, id: String?): String? {
            val text = node["content"] as? String
            if (text != null && node["tag"] == null) return escape(text)
            val tag = node.string("tag") ?: return null
            if (tag !in svgTags) return null
            val attrs = (node.obj("attrs") ?: emptyMap()).toMutableMap()
            if (id != null) attrs["id"] = id
            val attributes = attributeString(attrs, setOf("style"))
            val style = styleString(attrs.obj("style"), "")
            val children = node.array("content").orEmpty().mapNotNull { child ->
                when (child) {
                    is String -> escape(child)
                    is Map<*, *> -> @Suppress("UNCHECKED_CAST") defNode(child as JSON, null)
                    else -> null
                }
            }.joinToString("")
            return "<$tag$attributes${if (style.isEmpty()) "" else " style=\"$style\""}>$children</$tag>"
        }
    }
}
