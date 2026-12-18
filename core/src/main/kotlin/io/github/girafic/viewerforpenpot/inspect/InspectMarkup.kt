package io.github.girafic.viewerforpenpot.inspect

import io.github.girafic.viewerforpenpot.svg.JSON
import io.github.girafic.viewerforpenpot.svg.Pt
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.Base64

/**
 * The markup of Penpot's Code tab (`ui/inspect/code.cljs`) for a shape of an [InspectBoard]:
 * HTML (`util/code_gen/markup_html.cljs`) or SVG (`markup_svg.cljs`), and the page "Copy all
 * code" copies. Ported from the iOS app's `InspectMarkup`.
 *
 * The HTML is Penpot's as `js-beautify` leaves it, checked against Penpot's frontend: a
 * comment and a `div` per shape (an `img` for images, closed by a stray `</img>` as in
 * Penpot), classes from [InspectCSS.selector], a layout's children in reverse order, a rotated
 * layout child in a wrapper, a text's content tree with the classes its runs get in the CSS
 * (`index-content`), list paragraphs in a `ul`. Shapes Penpot draws as SVG hold their SVG. A
 * text's `data-x`/`data-y` are relative to the board for the shape picked and absolute below
 * it, as Penpot translates only the picked shape (`translate-to-frame`).
 *
 * The SVG comes from the app's renderer ([io.github.girafic.viewerforpenpot.svg.PenpotSVG.Page.markup]),
 * which follows Penpot's classic renderer, texts as SVG text like its export; attribute order,
 * ids and details aren't Penpot's. It is laid out like Penpot's: an element per line, two
 * spaces per level, a text's content on its element's line; empty `defs` are left out.
 */
object InspectMarkup {
    enum class Kind { Html, Svg }

    /** The HTML of the shape [id] and everything inside it. */
    fun html(id: String, board: InspectBoard, server: String?): String {
        val shape = board.shape(id) ?: return ""
        val lines = mutableListOf<String>()
        // Penpot translates the picked shape to the board (`gsh/translate-to-frame`).
        HtmlWriter(board, server).write(shape, 0, Pt(board.rect.minX, board.rect.minY), lines)
        return lines.joinToString("\n")
    }

    /** The SVG of the shape [id] alone, formatted. */
    fun svg(id: String, board: InspectBoard): String {
        val svg = board.page.markup(id) ?: return ""
        val lines = mutableListOf<String>()
        Formatter.lines(Formatter.parse(svg), 0, lines)
        return lines.joinToString("\n")
    }

    /** Penpot's `page-template`: what "Copy all code" copies. */
    fun page(style: String, markup: String): String =
        "<!DOCTYPE html>\n<html>\n  <head>\n    <style>\n    $style\n    </style>\n  </head>\n" +
            "  <body>\n  $markup\n  </body>\n</html>"

    /**
     * At most [maxCharacters] of [code] in whole lines, each line cut at [maxLineLength]: what
     * a phone shows without stalling. An ellipsis marks what was left out.
     */
    fun preview(code: String, maxCharacters: Int = 24_000, maxLineLength: Int = 600): String {
        val lines = code.split("\n")
        if (code.length <= maxCharacters && lines.none { it.length > maxLineLength }) return code
        val out = mutableListOf<String>()
        var total = 0
        for (line in lines) {
            val shown = if (line.length > maxLineLength) line.take(maxLineLength) + "…" else line
            if (total + shown.length > maxCharacters && out.isNotEmpty()) {
                out += "…"
                break
            }
            out += shown
            total += shown.length + 1
        }
        return out.joinToString("\n")
    }

    /** React's `escapeTextForBrowser`, which Penpot's markup goes through. */
    fun escape(text: String): String {
        val out = StringBuilder(text.length)
        for (character in text) {
            when (character) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                '\'' -> out.append("&#x27;")
                else -> out.append(character)
            }
        }
        return out.toString()
    }

    private val resourcePattern =
        Regex("""url\(\s*['"]?(https?://[^'")\s]+)['"]?\s*\)|(?:src|href)="(https?://[^"]+)"""")

    /**
     * [code] with the images and fonts it links to (`url(…)`, `src`, `href`) inside as data
     * URIs, as Penpot's "Copy all code" embeds them (`http/fetch-data-uri`). [fetch] loads one
     * (content type and bytes) with the session; one it can't load keeps its URL.
     */
    suspend fun embeddingResources(code: String, fetch: suspend (String) -> Pair<String, ByteArray>?): String {
        val urls = resourcePattern.findAll(code)
            .flatMap { match -> listOfNotNull(match.groups[1]?.value, match.groups[2]?.value) }
            .toSet()
        val dataURIs = coroutineScope {
            urls.map { written ->
                async {
                    // An attribute's URL is escaped markup.
                    val loaded = runCatching { fetch(written.replace("&amp;", "&")) }.getOrNull()
                    loaded?.takeIf { it.second.size <= 20_000_000 }?.let { (type, bytes) ->
                        written to "data:$type;base64,${Base64.getEncoder().encodeToString(bytes)}"
                    }
                }
            }.awaitAll().filterNotNull()
        }
        var out = code
        // Longer URLs first: one may begin with another.
        for ((url, dataURI) in dataURIs.sortedByDescending { it.first.length }) out = out.replace(url, dataURI)
        return out
    }

    // MARK: - Formatting

    /**
     * Lays out markup as Penpot's code view shows it after `js-beautify`: an element per line,
     * two spaces per level, an element holding only text or inline elements on one line.
     */
    object Formatter {
        sealed interface Node {
            /** [open] is the whole opening tag. */
            class Element(val name: String, val open: String, val children: List<Node>) : Node
            class Empty(val tag: String) : Node
            class Text(val text: String) : Node
            class Comment(val text: String) : Node
        }

        /** Elements that stay inside their parent's line. */
        private val inline = setOf(
            "span", "tspan", "a", "b", "i", "em", "strong", "br", "sub", "sup", "small", "code", "textPath",
        )

        private class Open(val name: String, val open: String) {
            val children = mutableListOf<Node>()
        }

        /** A tree of well-formed markup (what the app's writers produce). */
        fun parse(markup: String): List<Node> {
            val stack = mutableListOf(Open("", ""))
            var index = 0
            fun append(node: Node) {
                stack.last().children += node
            }
            while (index < markup.length) {
                if (markup[index] != '<') {
                    val end = markup.indexOf('<', index).let { if (it < 0) markup.length else it }
                    append(Node.Text(markup.substring(index, end)))
                    index = end
                    continue
                }
                if (markup.startsWith("<!--", index)) {
                    val close = markup.indexOf("-->", index + 4)
                    val end = if (close < 0) markup.length else close + 3
                    append(Node.Comment(markup.substring(index, end)))
                    index = end
                    continue
                }
                // The tag ends at the first `>` outside quotes.
                var end = index + 1
                var quote: Char? = null
                while (end < markup.length) {
                    val character = markup[end]
                    if (quote != null) {
                        if (character == quote) quote = null
                    } else if (character == '"' || character == '\'') {
                        quote = character
                    } else if (character == '>') {
                        break
                    }
                    end++
                }
                end = minOf(end + 1, markup.length)
                val tag = markup.substring(index, end)
                index = end
                when {
                    tag.startsWith("</") -> {
                        val name = tag.drop(2).dropLast(1).trim()
                        // Close up to the matching element; a stray closing tag is dropped.
                        if (stack.drop(1).none { it.name == name }) continue
                        while (stack.size > 1) {
                            val element = stack.removeAt(stack.size - 1)
                            append(Node.Element(element.name, element.open, element.children))
                            if (element.name == name) break
                        }
                    }
                    tag.endsWith("/>") || tag.startsWith("<!") || tag.startsWith("<?") -> append(Node.Empty(tag))
                    else -> stack += Open(tagName(tag), tag)
                }
            }
            while (stack.size > 1) {
                val element = stack.removeAt(stack.size - 1)
                append(Node.Element(element.name, element.open, element.children))
            }
            return stack[0].children
        }

        fun lines(nodes: List<Node>, level: Int, into: MutableList<String>) {
            val pad = "  ".repeat(level)
            for (node in nodes) {
                when (node) {
                    is Node.Comment -> into += pad + node.text
                    is Node.Empty -> into += pad + node.tag
                    is Node.Text -> node.text.trim().takeIf { it.isNotEmpty() }?.let { into += pad + it }
                    is Node.Element -> {
                        // Penpot's SVG view drops `<defs></defs>`.
                        if (node.name == "defs" && node.children.all(::isBlank)) continue
                        if (node.children.all(::isInline)) {
                            into += pad + node.open + node.children.joinToString("") { inlineMarkup(it) } + "</${node.name}>"
                        } else {
                            into += pad + node.open
                            lines(node.children, level + 1, into)
                            into += "$pad</${node.name}>"
                        }
                    }
                }
            }
        }

        private fun isBlank(node: Node): Boolean = node is Node.Text && node.text.isBlank()

        private fun isInline(node: Node): Boolean = when (node) {
            is Node.Text -> true
            is Node.Comment -> false
            is Node.Empty -> tagName(node.tag) in inline
            is Node.Element -> node.name in inline && node.children.all(::isInline)
        }

        private fun tagName(tag: String): String = tag.drop(1).takeWhile { !it.isWhitespace() && it != '>' && it != '/' }

        private fun inlineMarkup(node: Node): String = when (node) {
            is Node.Text -> node.text
            is Node.Comment -> node.text
            is Node.Empty -> node.tag
            is Node.Element -> node.open + node.children.joinToString("") { inlineMarkup(it) } + "</${node.name}>"
        }
    }
}

// MARK: - HTML (`generate-html`)

private class HtmlWriter(val board: InspectBoard, val server: String?) {
    private val objects: Map<String, JSON> get() = board.objects

    /**
     * The shape as Penpot's `generate-html` writes it at [level]; [offset] is subtracted from a
     * text's position (the picked shape only).
     */
    fun write(shape: JSON, level: Int, offset: Pt?, lines: MutableList<String>) {
        if (shape["selrect"] == null) return
        val indent = "  ".repeat(level)
        val type = shape["type"] as? String ?: ""
        val name = shape["name"] as? String ?: ""
        val selector = InspectCSS.selector(shape)
        lines += "$indent<!-- $type: $name -->"
        val wrapped = InspectCSS.hasWrapper(shape, objects)
        val inner = if (wrapped) level + 1 else level
        if (wrapped) lines += "$indent<div class=\"$selector-wrapper\">"
        val pad = "  ".repeat(inner)
        val children = (shape["shapes"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        when {
            InspectCSS.isSVGMarkup(shape, objects) -> {
                lines += "$pad<div class=\"shape $type $selector\">"
                (shape["id"] as? String)?.let(board.page::markup)?.let { svg ->
                    InspectMarkup.Formatter.lines(InspectMarkup.Formatter.parse(svg), inner + 1, lines)
                }
                lines += "$pad</div>"
            }
            type == "text" -> {
                lines += "$pad<div class=\"shape text $selector\">"
                text(shape, inner + 1, offset, lines)
                lines += "$pad</div>"
            }
            type == "image" -> {
                @Suppress("UNCHECKED_CAST")
                val media = (shape["metadata"] ?: shape["fillImage"]) as? JSON
                val url = mediaURL(media?.get("id") as? String ?: "")
                lines += "$pad<img src=\"${InspectMarkup.escape(url)}\" class=\"shape image $selector\">"
                lines += "$pad</img>"
            }
            children.isEmpty() -> {
                lines += "$pad<div class=\"shape $type $selector\">"
                lines += "$pad</div>"
            }
            else -> {
                lines += "$pad<div class=\"$type $selector\">"
                // A layout lays its children out in the reverse of their paint order.
                val ordered = if (InspectCSS.isAnyLayout(shape)) children.asReversed() else children
                for (child in ordered) objects[child]?.let { write(it, inner + 1, null, lines) }
                lines += "$pad</div>"
            }
        }
        if (wrapped) lines += "$indent</div>"
    }

    /** `cfg/resolve-file-media`. */
    private fun mediaURL(id: String): String =
        server?.trimEnd('/')?.let { "$it/assets/by-file-media-id/$id" } ?: "assets/by-file-media-id/$id"

    // Text (`html_text.cljs` with `is-code`, styles removed)

    private fun text(shape: JSON, level: Int, offset: Pt?, lines: MutableList<String>) {
        val pad = "  ".repeat(level)
        var attributes = "class=\"text-node-html\" id=\"html-text-node-${InspectMarkup.escape(shape["id"] as? String ?: "")}\""
        (shape["x"] as? Number)?.toDouble()?.let { attributes += " data-x=\"${InspectCSS.js(it - (offset?.x ?: 0.0))}\"" }
        (shape["y"] as? Number)?.toDouble()?.let { attributes += " data-y=\"${InspectCSS.js(it - (offset?.y ?: 0.0))}\"" }
        @Suppress("UNCHECKED_CAST")
        val content = shape["content"] as? JSON
        if (content == null || (content["type"] !is String && content["text"] !is String)) {
            lines += "$pad<div $attributes></div>"
            return
        }
        lines += "$pad<div $attributes>"
        node(content, null, 0, false, level + 1, lines)
        lines += "$pad</div>"
    }

    /** `render-node*`: a block node on its lines, a paragraph and its runs on one line. */
    private fun node(node: JSON, path: String?, index: Int, isListItem: Boolean, level: Int, lines: MutableList<String>) {
        val pad = "  ".repeat(level)
        val type = node["type"] as? String
        val id = (path?.let { "$it-" } ?: "") + (type ?: "text") + "-$index"
        if (node["text"] is String) {
            lines += pad + span(node, id)
            return
        }
        @Suppress("UNCHECKED_CAST")
        val children = (node["children"] as? List<*>)?.mapNotNull { it as? JSON }.orEmpty()
        when (type) {
            "root" -> {
                lines += "$pad<div class=\"root rich-text $id\" xmlns=\"http://www.w3.org/1999/xhtml\">"
                this.children(children, id, "root", level + 1, lines)
                lines += "$pad</div>"
            }
            "paragraph-set" -> {
                lines += "$pad<div class=\"paragraph-set $id\">"
                this.children(children, id, "paragraph-set", level + 1, lines)
                lines += "$pad</div>"
            }
            "paragraph" -> {
                val dir = InspectMarkup.escape(node["textDirection"] as? String ?: "auto")
                val runs = children.mapIndexed { offset, child ->
                    if (child["text"] is String) span(child, "$id-${child["type"] as? String ?: "text"}-$offset") else ""
                }.joinToString("")
                lines += if (isListItem) {
                    "$pad<li dir=\"$dir\" class=\"$id\">$runs</li>"
                } else {
                    "$pad<p class=\"paragraph $id\" dir=\"$dir\">$runs</p>"
                }
            }
        }
    }

    /** `render-children`: in a paragraph set, runs of list paragraphs go in a `ul`. */
    private fun children(children: List<JSON>, path: String, type: String, level: Int, lines: MutableList<String>) {
        if (type != "paragraph-set") {
            children.forEachIndexed { index, child -> node(child, path, index, false, level, lines) }
            return
        }
        val pad = "  ".repeat(level)
        var index = 0
        while (index < children.size) {
            val isList = isListParagraph(children[index])
            var end = index
            while (end < children.size && isListParagraph(children[end]) == isList) end++
            if (isList) {
                lines += "$pad<ul>"
                for (item in index until end) node(children[item], path, item, true, level + 1, lines)
                lines += "$pad</ul>"
            } else {
                for (item in index until end) node(children[item], path, item, false, level, lines)
            }
            index = end
        }
    }

    /** `txt/list-paragraph?`. */
    private fun isListParagraph(node: JSON): Boolean = node["listStyleType"] == "disc"

    /** `render-text*`: an empty run keeps a no-break space. */
    private fun span(leaf: JSON, id: String): String {
        val text = leaf["text"] as? String ?: ""
        return "<span class=\"text-node $id\">${if (text.isEmpty()) " " else InspectMarkup.escape(text)}</span>"
    }
}
