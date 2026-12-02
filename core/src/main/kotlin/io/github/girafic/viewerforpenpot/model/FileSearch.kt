package io.github.girafic.viewerforpenpot.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale

/**
 * What a file's search finds below its boards: the texts and layer names of every page,
 * by the root board they lie in. The outline holds the boards, pages and components
 * themselves ([FileOutline]).
 *
 * It is built from the same page data as the outline ([PenpotPage]): `get-file` when
 * the outline loads, `get-page` for a page an older cache has nothing of, a page that
 * changed live. A design system's runs to megabytes, so it is cached beside the outline,
 * not in it: the board grid opens from the outline, the search reads this only once
 * someone searches.
 */
@Serializable
data class FileSearchIndex(
    /** The file's `revn` it was built at. */
    val revision: Int?,
    /** Page id → what the page holds. */
    val pages: Map<String, List<Entry>>,
) {
    @Serializable
    data class Entry(
        val kind: Kind,
        val text: String,
        /** The root board it lies in; null for a shape on the canvas, outside every board. */
        val boardID: String?,
        /**
         * The first shape with this text in that board, for the board's Inspect mode to
         * select.
         */
        val shapeID: String,
        val icon: Icon? = null,
    ) {
        @Serializable
        enum class Kind(val raw: String) {
            /** A text's content. */
            @SerialName("text") TEXT("text"),

            /** A layer's name. */
            @SerialName("layer") LAYER("layer"),
        }

        /** What a layer row shows before the name. */
        @Serializable
        enum class Icon {
            @SerialName("board") BOARD,
            @SerialName("component") COMPONENT,
            @SerialName("image") IMAGE,
            @SerialName("text") TEXT;

            companion object {
                fun of(shape: Shape): Icon? = when {
                    shape.componentId != null -> COMPONENT
                    shape.type == "frame" -> BOARD
                    shape.type == "image" -> IMAGE
                    else -> null
                }
            }
        }
    }

    /** The root board a shape lies in, and whether it or a parent is hidden. */
    private class Place(val board: String?, val hidden: Boolean)

    companion object {
        /** The longest text kept: enough to show and to match, not a document's worth. */
        const val MAX_LENGTH = 160

        /**
         * Every text and every named layer of [page], once per root board: a board with forty
         * "Label" texts finds "Label" once. Root boards are left out (the outline has them),
         * and so is whatever Penpot hides, which no board shows either.
         */
        fun entries(page: PenpotPage): List<Entry> {
            val objects = page.objects
            val places = HashMap<String, Place>()

            fun place(start: String): Place {
                val path = mutableListOf<String>()
                var current = start
                var found = Place(board = null, hidden = false)
                while (true) {
                    val known = places[current]
                    if (known != null) {
                        found = known
                        break
                    }
                    if (current == Board.ROOT_FRAME_ID) break
                    val shape = objects[current] ?: break
                    path += current
                    val parent = shape.parentId
                    if (parent == null || parent == Board.ROOT_FRAME_ID || parent == current || path.size >= 500) {
                        // A root-level shape: a root board, or a shape on the canvas.
                        found = Place(board = if (shape.type == "frame") current else null, hidden = false)
                        break
                    }
                    current = parent
                }
                // From the root down: a hidden parent hides everything inside it.
                for (id in path.asReversed()) {
                    found = Place(found.board, found.hidden || objects[id]?.hidden == true)
                    places[id] = found
                }
                return places[start] ?: found
            }

            val seen = HashSet<String>()
            val entries = mutableListOf<Entry>()
            // Sorted, so the shape a duplicate keeps doesn't change from launch to launch.
            for (id in objects.keys.sorted()) {
                if (id == Board.ROOT_FRAME_ID) continue
                val shape = objects[id] ?: continue
                val place = place(id)
                if (place.hidden || place.board == id) continue

                fun add(kind: Entry.Kind, raw: String?, icon: Entry.Icon?) {
                    val text = clean(raw ?: "")
                    if (text.isEmpty() || !seen.add("${place.board ?: ""}|${kind.raw}|${text.lowercase()}")) return
                    entries += Entry(kind, text, place.board, id, icon)
                }

                if (shape.type == "text") {
                    val content = clean(shape.text ?: "")
                    add(Entry.Kind.TEXT, content, null)
                    // A text layer is named after its content until someone renames it.
                    val name = shape.name?.let(::clean)
                    if (!name.isNullOrEmpty() && !content.lowercase().startsWith(name.lowercase())) {
                        add(Entry.Kind.LAYER, name, Entry.Icon.TEXT)
                    }
                } else {
                    add(Entry.Kind.LAYER, shape.name, Entry.Icon.of(shape))
                }
            }
            return entries
        }

        /** One line, at most [MAX_LENGTH] characters. */
        fun clean(text: String): String {
            val line = words(text).joinToString(" ")
            val cut = prefixOfLonger(line, MAX_LENGTH) ?: return line
            return "$cut…"
        }

        /**
         * The first [count] characters (as people count them: an emoji with its modifiers is
         * one) of a text that has more; null for one that hasn't.
         */
        private fun prefixOfLonger(text: String, count: Int): String? {
            if (text.length <= count) return null
            val characters = BreakIterator.getCharacterInstance(Locale.ROOT)
            characters.setText(text)
            var end = 0
            repeat(count) {
                end = characters.next()
                if (end == BreakIterator.DONE) return null
            }
            return if (end < text.length) text.substring(0, end) else null
        }
    }
}

/** What the search finds below the boards of every page that came resolved. */
val PenpotFile.searchIndex: FileSearchIndex
    get() {
        val pages = data?.pagesIndex.orEmpty().mapNotNull { (id, entry) ->
            when (entry) {
                is PageEntry.Page -> id to FileSearchIndex.entries(entry.page)
                is PageEntry.Digest -> id to entry.search
                else -> null
            }
        }
        return FileSearchIndex(revn, pages.toMap())
    }

/**
 * What a search is for: every word of it must be in what it finds, whatever the case
 * and the accents ("ecran" finds "Écran").
 */
class SearchQuery(text: String) {
    val terms: List<String> = words(fold(text))

    val isEmpty: Boolean get() = terms.isEmpty()

    /** Whether [folded] (a [fold]ed text) holds every term. */
    fun matchesFolded(folded: String): Boolean = terms.isNotEmpty() && terms.all { folded.contains(it) }

    fun matches(text: String): Boolean = matchesFolded(fold(text))

    /** Where the first term is in [text] (its indices), for a snippet that shows it. */
    fun firstMatch(text: String): IntRange? {
        val term = terms.firstOrNull() ?: return null
        // The folded text, and for each of its characters where it came from in `text`.
        val folded = StringBuilder()
        val origins = ArrayList<Int>()
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val part = foldCodePoint(codePoint)
            repeat(part.length) { origins += index }
            folded.append(part)
            index += Character.charCount(codePoint)
        }
        val start = folded.indexOf(term)
        if (start < 0) return null
        val last = origins[start + term.length - 1]
        var end = last + Character.charCount(text.codePointAt(last))
        // The marks on the last letter belong to the match.
        while (end < text.length && foldCodePoint(text.codePointAt(end)).isEmpty()) {
            end += Character.charCount(text.codePointAt(end))
        }
        return origins[start] until end
    }

    override fun equals(other: Any?): Boolean = other is SearchQuery && other.terms == terms

    override fun hashCode(): Int = terms.hashCode()

    companion object {
        /** Without case, accents (diacritics) and the difference between full- and half-width forms. */
        fun fold(text: String): String {
            val folded = StringBuilder(text.length)
            var index = 0
            while (index < text.length) {
                val codePoint = text.codePointAt(index)
                folded.append(foldCodePoint(codePoint))
                index += Character.charCount(codePoint)
            }
            return folded.toString()
        }

        private val marks = Regex("\\p{Mn}+")

        /** One character folded on its own, so a match maps back onto the text. */
        private fun foldCodePoint(codePoint: Int): String {
            if (codePoint < 0x80) return Character.toLowerCase(codePoint).toChar().toString()
            var text = String(Character.toChars(codePoint))
            // Width: the full- and half-width forms as their usual characters.
            if (codePoint in 0xFF00..0xFFEF) text = Normalizer.normalize(text, Normalizer.Form.NFKC)
            // Diacritics: the letter without its marks.
            text = Normalizer.normalize(
                Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, ""),
                Normalizer.Form.NFC,
            )
            // Case, folded: "Σ", "σ" and "ς" are one.
            val folded = StringBuilder(text.length)
            var index = 0
            while (index < text.length) {
                val point = text.codePointAt(index)
                folded.appendCodePoint(Character.toLowerCase(Character.toUpperCase(point)))
                index += Character.charCount(point)
            }
            return folded.toString()
        }
    }
}

/** A file's search, over the outline and the index: what it finds, in the file's order. */
data class FileSearchResults(
    val pages: List<PenpotPageSummary> = emptyList(),
    val boards: List<Board> = emptyList(),
    val components: List<LibraryComponent> = emptyList(),
    val texts: List<Hit> = emptyList(),
    val layers: List<Hit> = emptyList(),
) {
    val isEmpty: Boolean
        get() = pages.isEmpty() && boards.isEmpty() && components.isEmpty() && texts.isEmpty() && layers.isEmpty()

    /** An entry of the index, on its page. */
    data class Hit(val pageID: String, val entry: FileSearchIndex.Entry) {
        val id: String get() = "$pageID/${entry.boardID ?: ""}/${entry.kind.raw}/${entry.shapeID}"
    }
}

/**
 * The index, ready to search again on every keystroke: each entry folded once, in the
 * order its results list: page by page, the boards as the grid shows them (what lies
 * outside every board after them), then alphabetically.
 */
class FileSearchCorpus(pages: List<PenpotPageSummary>, entries: Map<String, List<FileSearchIndex.Entry>>) {
    private class Item(val hit: FileSearchResults.Hit, val folded: String)

    private val items: List<Item>

    /** The pages the index has (and so searches), of those in the outline. */
    val coveredPages: Set<String>

    init {
        val items = mutableListOf<Item>()
        for (page in pages) {
            val pageEntries = entries[page.id] ?: continue
            val order = HashMap<String, Int>()
            page.boards.forEachIndexed { index, board -> order[board.id] = index }
            val sorted = pageEntries.map { it to SearchQuery.fold(it.text) }.sortedWith { lhs, rhs ->
                val left = lhs.first.boardID?.let(order::get) ?: Int.MAX_VALUE
                val right = rhs.first.boardID?.let(order::get) ?: Int.MAX_VALUE
                when {
                    left != right -> left.compareTo(right)
                    lhs.second != rhs.second -> lhs.second.compareTo(rhs.second)
                    else -> lhs.first.shapeID.compareTo(rhs.first.shapeID)
                }
            }
            sorted.mapTo(items) { (entry, folded) -> Item(FileSearchResults.Hit(page.id, entry), folded) }
        }
        this.items = items
        coveredPages = pages.map { it.id }.filter { it in entries }.toSet()
    }

    fun search(query: SearchQuery, pages: List<PenpotPageSummary>, components: List<LibraryComponent>): FileSearchResults {
        if (query.isEmpty) return FileSearchResults()
        val texts = mutableListOf<FileSearchResults.Hit>()
        val layers = mutableListOf<FileSearchResults.Hit>()
        for (item in items) {
            if (!query.matchesFolded(item.folded)) continue
            when (item.hit.entry.kind) {
                FileSearchIndex.Entry.Kind.TEXT -> texts += item.hit
                FileSearchIndex.Entry.Kind.LAYER -> layers += item.hit
            }
        }
        return FileSearchResults(
            pages = pages.filter { query.matches(it.name) },
            boards = pages.flatMap { it.boards }.filter { query.matches(it.name) },
            components = components
                .filter {
                    it.deleted != true && it.mainInstance != null &&
                        query.matches(listOfNotNull(it.path, it.name).joinToString(" "))
                }
                .sortedWith(compareBy({ it.path ?: "" }, { it.name })),
            texts = texts,
            layers = layers,
        )
    }
}

/** White space as [Char.isWhitespace] has it (line breaks included). */
private val whitespace = Regex("[\\p{javaWhitespace}\\p{Z}]+")

/** The words of [text]: its runs of anything but white space. */
private fun words(text: String): List<String> = text.split(whitespace).filter { it.isNotEmpty() }
