package io.github.girafic.viewerforpenpot.model

import io.github.girafic.viewerforpenpot.net.array
import io.github.girafic.viewerforpenpot.net.bool
import io.github.girafic.viewerforpenpot.net.double
import io.github.girafic.viewerforpenpot.net.int
import io.github.girafic.viewerforpenpot.net.obj
import io.github.girafic.viewerforpenpot.net.string
import io.github.girafic.viewerforpenpot.net.strings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// A file's data as the app reads it. Decoded by hand and defensively: one shape with an
// unexpected field must not sink a whole `get-file` (the iOS app's `try?` per field).

/** `get-file`: the pages, each with every shape. */
class PenpotFile(
    val id: String,
    val name: String,
    val projectId: String?,
    val revn: Int?,
    val data: FileData?,
) {
    /** The pages in document order with their root boards; pointers are skipped. */
    val pages: List<PenpotPageSummary>
        get() {
            val index = data?.pagesIndex ?: return emptyList()
            val order = data.pages ?: index.keys.toList()
            return order.mapNotNull { pageID ->
                when (val entry = index[pageID]) {
                    is PageEntry.Page -> PenpotPageSummary.of(pageID, entry.page)
                    is PageEntry.Digest -> entry.summary
                    else -> null
                }
            }
        }

    /** What the board grid needs of this file, small enough to cache. */
    val outline: FileOutline
        get() = FileOutline(revision = revn, pages = pages, name = name, projectID = projectId, assets = assets,
            assetsVersion = FileOutline.CURRENT_ASSETS_VERSION)

    /** page id → fragment id for every `pagesIndex` entry that arrived as a pointer. */
    val unresolvedPointerPages: Map<String, String>
        get() = data?.pagesIndex.orEmpty().mapNotNull { (pageID, entry) ->
            (entry as? PageEntry.Pointer)?.let { pageID to it.fragmentID }
        }.toMap()

    /** A copy with pointers replaced by their pages; pointers not in [resolved] stay. */
    fun resolvingPointerPages(resolved: Map<String, PenpotPage>): PenpotFile {
        val index = data?.pagesIndex
        if (index == null || resolved.isEmpty()) return this
        val newIndex = LinkedHashMap(index)
        resolved.forEach { (pageID, page) -> newIndex[pageID] = PageEntry.Page(page) }
        return PenpotFile(id, name, projectId, revn, data.copy(pagesIndex = newIndex))
    }

    /** Every root board, page by page, top to bottom. */
    val boards: List<Board> get() = pages.flatMap { it.boards }

    companion object {
        fun decode(json: JsonObject): PenpotFile = PenpotFile(
            id = json.string("id") ?: throw IllegalArgumentException("get-file without an id"),
            name = json.string("name") ?: "",
            projectId = json.string("projectId"),
            revn = json.int("revn"),
            data = json.obj("data")?.let(FileData::decode),
        )
    }
}

/**
 * A file's `data`. The library (components, colors, typographies, media, tokens) stays JSON
 * here and is read by `FileAssets`: a malformed part must not cost the boards.
 */
data class FileData(
    val pagesIndex: Map<String, PageEntry>?,
    val pages: List<String>?,
    val raw: JsonObject? = null,
) {
    companion object {
        fun decode(json: JsonObject) = FileData(
            pagesIndex = json.obj("pagesIndex")?.mapValues { (_, value) -> PageEntry.decode(value) },
            pages = json.strings("pages"),
            raw = json,
        )
    }
}

/**
 * A `data.pagesIndex` value: an inline page, or a pointer to a fragment `get-file-fragment`
 * resolves. Servers inline everything when the client sends no `features`, so pointers
 * shouldn't occur, but one must not sink the whole decode. Pointers arrive as
 * `[fragmentId, {meta}]` or, defensively, as `{"type": "pointer", "id": …}`.
 */
sealed interface PageEntry {
    data class Page(val page: PenpotPage) : PageEntry

    /**
     * A page read as `get-file` streamed in ([FileStream]): what the outline, the search and
     * the library need of it. Its shapes are let go, so a design system's pages are never
     * all in memory at once.
     */
    data class Digest(
        val summary: PenpotPageSummary,
        val search: List<FileSearchIndex.Entry>,
        /** Each main copy of a component on the page: where it lies. */
        val mainInstances: Map<String, Selrect>,
    ) : PageEntry {
        companion object {
            fun of(id: String, page: PenpotPage) = Digest(
                summary = PenpotPageSummary.of(id, page),
                search = FileSearchIndex.entries(page),
                mainInstances = page.objects.mapNotNull { (shapeID, shape) ->
                    shape.selrect?.takeIf { shape.mainInstance == true }?.let { shapeID to it }
                }.toMap(),
            )
        }
    }

    data class Pointer(val fragmentID: String) : PageEntry
    data object Unrecognized : PageEntry

    companion object {
        fun decode(json: JsonElement): PageEntry {
            if (json is JsonArray) {
                val first = json.firstOrNull() as? JsonPrimitive
                if (first != null && first.isString) return Pointer(first.content)
            }
            if (json is JsonObject) {
                // An inline page requires `objects`, so a pointer object never matches here.
                PenpotPage.decodeOrNull(json)?.let { return Page(it) }
                val id = json.string("id")
                if (json.string("type") == "pointer" && id != null) return Pointer(id)
            }
            return Unrecognized
        }
    }
}

/**
 * `get-file-fragment`: modern servers carry the page under `data`, 2.0-era ones under
 * `content`. A fragment that is no page (a components map) is no failure.
 */
object FileFragment {
    fun page(json: JsonElement): PenpotPage? {
        val obj = json as? JsonObject ?: return null
        return obj.obj("data")?.let(PenpotPage::decodeOrNull) ?: obj.obj("content")?.let(PenpotPage::decodeOrNull)
    }
}

/** A prototype flow: a named entry point (`{id, name, starting-frame}`). */
data class PrototypeFlow(val id: String?, val name: String?, val startingFrame: String?) {
    companion object {
        /** The modern map keyed by uuid (page-level `flows`) or the legacy list (`options.flows`). */
        fun decodeAll(json: JsonElement?): List<PrototypeFlow> {
            val items = when (json) {
                is JsonObject -> json.values
                is JsonArray -> json
                else -> return emptyList()
            }
            return items.mapNotNull { item ->
                (item as? JsonObject)?.let { PrototypeFlow(it.string("id"), it.string("name"), it.string("startingFrame")) }
            }
        }
    }
}

class PenpotPage(
    val id: String?,
    val name: String?,
    val objects: Map<String, Shape>,
    /** Prototype flows (page-level, Penpot ≥ 2.x). */
    val flows: List<PrototypeFlow>?,
    val options: PageOptions?,
    /** The canvas color (`#RRGGBB`), when the page sets one. */
    val background: String?,
) {
    /** Pre-2.x files kept flows and the canvas color under `options`. */
    data class PageOptions(val flows: List<PrototypeFlow>?, val background: String?)

    /**
     * The frames Penpot's view mode pages through, in its order (`get-viewer-frames`): every
     * frame of the page, nested ones too, without `hide-in-viewer`, the topmost layer first
     * and a frame before the frames inside it. A frame's position is the view route's
     * `index`, so the root board listed *last* in `shapes` comes first.
     */
    fun viewerFrameIDs(): List<String> {
        val frames = mutableListOf<String>()
        val visited = hashSetOf(Board.ROOT_FRAME_ID)
        fun visit(parent: Shape) {
            for (id in viewerOrder(parent)) {
                if (!visited.add(id)) continue
                val shape = objects[id] ?: continue
                if (shape.type == "frame" && shape.hideInViewer != true) frames += id
                visit(shape)
            }
        }
        objects[Board.ROOT_FRAME_ID]?.let(::visit)
        return frames
    }

    /**
     * Siblings as `is-shape-over-shape?` sorts them: the last of `shapes` first, except in a
     * flex or grid board, where a higher `layout-item-z-index` comes first and equal ones keep
     * `shapes` order. Unlike paint order, the viewer ignores a reversed flex direction.
     */
    fun viewerOrder(parent: Shape): List<String> {
        val ids = parent.shapes.orEmpty()
        if (parent.type != "frame" || (parent.layout != "flex" && parent.layout != "grid")) return ids.reversed()
        return ids.withIndex().sortedWith { lhs, rhs ->
            val lz = objects[lhs.value]?.layoutItemZIndex ?: 0.0
            val rz = objects[rhs.value]?.layoutItemZIndex ?: 0.0
            if (lz != rz) rz.compareTo(lz) else lhs.index.compareTo(rhs.index)
        }.map { it.value }
    }

    companion object {
        /** The canvas color of a page that sets none (`app.common.types.color/canvas`). */
        const val DEFAULT_BACKGROUND = "#E8E9EA"

        /** A page, or null when [json] has no `objects` map (then it is no page). */
        fun decodeOrNull(json: JsonObject): PenpotPage? {
            val objects = json.obj("objects") ?: return null
            return of(json, objects.mapNotNull { (key, value) -> (value as? JsonObject)?.let { key to Shape.decode(it) } }.toMap())
        }

        /** A page of its decoded [objects] and the rest of its JSON ([json]'s `objects` aren't read). */
        fun of(json: JsonObject, objects: Map<String, Shape>): PenpotPage {
            val options = json.obj("options")
            return PenpotPage(
                id = json.string("id"),
                name = json.string("name"),
                objects = objects,
                flows = json["flows"]?.let(PrototypeFlow::decodeAll),
                options = options?.let { PageOptions(it["flows"]?.let(PrototypeFlow::decodeAll), it.string("background")) },
                background = json.string("background"),
            )
        }

        fun decode(json: JsonElement): PenpotPage =
            (json as? JsonObject)?.let(::decodeOrNull) ?: throw IllegalArgumentException("Not a page")
    }
}

/**
 * A prototype interaction (`common/types/shape/interactions.cljc`) as the native player plays
 * it. Unknown values stay strings, so a newer Penpot can't break decoding.
 */
data class ShapeInteraction(
    /** `click`, `mouse-press`, `mouse-over`, `mouse-enter`, `mouse-leave`, `after-delay`. */
    val eventType: String? = "click",
    /** `navigate`, `open-overlay`, `toggle-overlay`, `close-overlay`, `prev-screen`, `open-url`. */
    val actionType: String?,
    /** The board to go to (navigate) or show (overlays). */
    val destination: String? = null,
    /** Milliseconds before an `after-delay` interaction runs. */
    val delay: Double? = null,
    val url: String? = null,
    /** Navigate keeps the scroll position. */
    val preserveScroll: Boolean? = null,
    val animation: PrototypeAnimation? = null,
    /** `manual`, `center` (default), `top-left`, `top-right`, `top-center`, `bottom-…`. */
    val overlayPosType: String? = null,
    /** A manual overlay's position. */
    val overlayPosition: Point? = null,
    /** The shape an overlay is placed against; none means the board. */
    val positionRelativeTo: String? = null,
    /** A tap outside closes the overlay. */
    val closeClickOutside: Boolean? = null,
    /** The screen dims behind the overlay. */
    val backgroundOverlay: Boolean? = null,
) {
    companion object {
        fun decode(json: JsonObject) = ShapeInteraction(
            eventType = json.string("eventType"),
            actionType = json.string("actionType"),
            destination = json.string("destination"),
            delay = json.double("delay"),
            url = json.string("url"),
            preserveScroll = json.bool("preserveScroll"),
            animation = json.obj("animation")?.let(PrototypeAnimation::decode),
            overlayPosType = json.string("overlayPosType"),
            overlayPosition = json.obj("overlayPosition")?.point(),
            positionRelativeTo = json.string("positionRelativeTo"),
            closeClickOutside = json.bool("closeClickOutside"),
            backgroundOverlay = json.bool("backgroundOverlay"),
        )
    }
}

/** How an interaction animates: Penpot's `dissolve`, `slide` and `push`. */
data class PrototypeAnimation(
    val animationType: String?,
    /** Milliseconds. */
    val duration: Double?,
    /** A CSS easing name: `linear`, `ease`, `ease-in`, `ease-out`, `ease-in-out`. */
    val easing: String?,
    /** `right`, `left`, `up`, `down`: where the moving board heads. */
    val direction: String?,
    /** `in` or `out`, for slides: whether the new board slides in or the old one out. */
    val way: String?,
    /** For slides: the other board moves 20 % along and fades. */
    val offsetEffect: Boolean?,
) {
    companion object {
        fun decode(json: JsonObject) = PrototypeAnimation(
            json.string("animationType"), json.double("duration"), json.string("easing"),
            json.string("direction"), json.string("way"), json.bool("offsetEffect"),
        )
    }
}

/** The part of a shape the app's models read; the renderer reads the raw JSON. */
data class Shape(
    val id: String? = null,
    val name: String? = null,
    val type: String? = null,
    val frameId: String? = null,
    val parentId: String? = null,
    val selrect: Selrect? = null,
    /** Child ids, bottom layer first. */
    val shapes: List<String>? = null,
    /** Left out of the viewer's frame list. */
    val hideInViewer: Boolean? = null,
    val interactions: List<ShapeInteraction>? = null,
    /** `flex` or `grid`: the viewer orders the children by [layoutItemZIndex]. */
    val layout: String? = null,
    val layoutItemZIndex: Double? = null,
    /** Hidden in the layers panel: not drawn, no hotspot either. */
    val hidden: Boolean? = null,
    /** "Fix when scrolling": stays in place while its board scrolls. */
    val fixedScroll: Boolean? = null,
    /** A board without a fill lets taps through to what lies under it in the viewer. */
    val hasFills: Boolean = false,
    /** The board the file's thumbnail is made from. */
    val useForThumbnail: Boolean? = null,
    /** The main copy of a component. */
    val mainInstance: Boolean? = null,
    /** Set on the head of every instance of a component. */
    val componentId: String? = null,
    /** A board holding a component's variants. */
    val isVariantContainer: Boolean? = null,
    /** A text shape's text, paragraphs on lines of their own; null for other shapes. */
    val text: String? = null,
) {
    companion object {
        fun decode(json: JsonObject): Shape {
            val type = json.string("type")
            return Shape(
                id = json.string("id"),
                name = json.string("name"),
                type = type,
                frameId = json.string("frameId"),
                parentId = json.string("parentId"),
                selrect = json.obj("selrect")?.selrect(),
                shapes = json.strings("shapes"),
                hideInViewer = json.bool("hideInViewer"),
                interactions = json.array("interactions")?.mapNotNull { (it as? JsonObject)?.let(ShapeInteraction::decode) },
                layout = json.string("layout"),
                layoutItemZIndex = json.double("layoutItemZIndex"),
                hidden = json.bool("hidden"),
                fixedScroll = json.bool("fixedScroll"),
                hasFills = json.array("fills")?.isNotEmpty() == true,
                useForThumbnail = json.bool("useForThumbnail"),
                mainInstance = json.bool("mainInstance"),
                componentId = json.string("componentId"),
                isVariantContainer = json.bool("isVariantContainer"),
                text = if (type == "text") json.obj("content")?.let(::textOf) else null,
            )
        }

        /**
         * A text's content tree (`root` → `paragraph-set` → `paragraph` → leaves): paragraphs
         * end a line, a paragraph's leaves run on.
         */
        private fun textOf(node: JsonObject): String? {
            val children = node.array("children") ?: return node.string("text")
            val nodes = children.mapNotNull { it as? JsonObject }
            val parts = nodes.mapNotNull(::textOf).filter { it.isNotEmpty() }
            val breaks = nodes.any { it.string("type") in setOf("paragraph", "paragraph-set", "root") }
            return parts.joinToString(if (breaks) "\n" else "").ifEmpty { null }
        }
    }
}

internal fun JsonObject.point(): Point? {
    val x = double("x") ?: return null
    val y = double("y") ?: return null
    return Point(x, y)
}

internal fun JsonObject.selrect(): Selrect? {
    val x = double("x") ?: return null
    val y = double("y") ?: return null
    val width = double("width") ?: return null
    val height = double("height") ?: return null
    return Selrect(x, y, width, height)
}
