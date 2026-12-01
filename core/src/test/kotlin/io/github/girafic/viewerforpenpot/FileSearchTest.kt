package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.FileOutline
import io.github.girafic.viewerforpenpot.model.FileSearchCorpus
import io.github.girafic.viewerforpenpot.model.FileSearchIndex
import io.github.girafic.viewerforpenpot.model.PenpotPage
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.model.SearchQuery
import io.github.girafic.viewerforpenpot.net.PenpotJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ported from the iOS app's `FileSearchTests`: texts and layer names from the page data, by
 * root board, and what a search finds in them, in the file's order.
 */
class FileSearchTest {
    private val root = "00000000-0000-0000-0000-000000000000"

    /**
     * A board "Login" holding a renamed title text, a button component copy with its
     * label, a hidden group with a text in it, and two "Label" texts; a text on the
     * canvas outside every board.
     */
    private val pageJSON = """
        {"id": "page-1", "name": "Screens", "objects": {
          "$root": {"id": "$root", "type": "frame", "parentId": "$root",
            "shapes": ["board-1", "loose-text"]},
          "board-1": {"id": "board-1", "name": "Login", "type": "frame", "parentId": "$root",
            "frameId": "$root", "shapes": ["title", "button", "hidden-group", "label-a", "label-b"],
            "selrect": {"x": 0, "y": 0, "width": 390, "height": 844}},
          "title": {"id": "title", "name": "Headline", "type": "text", "parentId": "board-1",
            "content": {"type": "root", "children": [{"type": "paragraph-set", "children": [
              {"type": "paragraph", "children": [{"text": "Welcome "}, {"text": "back"}]},
              {"type": "paragraph", "children": [{"text": "Sign in to continue"}]}]}]}},
          "button": {"id": "button", "name": "Button / Primary", "type": "frame",
            "parentId": "board-1", "componentId": "c-1"},
          "button-label": {"id": "button-label", "name": "Continue", "type": "text",
            "parentId": "button",
            "content": {"type": "root", "children": [{"type": "paragraph-set", "children": [
              {"type": "paragraph", "children": [{"text": "Continue"}]}]}]}},
          "hidden-group": {"id": "hidden-group", "name": "Old", "type": "group",
            "parentId": "board-1", "hidden": true},
          "hidden-text": {"id": "hidden-text", "name": "Secret", "type": "text",
            "parentId": "hidden-group",
            "content": {"type": "root", "children": [{"type": "paragraph-set", "children": [
              {"type": "paragraph", "children": [{"text": "Secret"}]}]}]}},
          "label-a": {"id": "label-a", "name": "Label", "type": "text", "parentId": "board-1",
            "content": {"type": "root", "children": [{"type": "paragraph-set", "children": [
              {"type": "paragraph", "children": [{"text": "Label"}]}]}]}},
          "label-b": {"id": "label-b", "name": "Label", "type": "text", "parentId": "board-1",
            "content": {"type": "root", "children": [{"type": "paragraph-set", "children": [
              {"type": "paragraph", "children": [{"text": "Label"}]}]}]}},
          "loose-text": {"id": "loose-text", "name": "Note", "type": "text", "parentId": "$root",
            "content": {"type": "root", "children": [{"type": "paragraph-set", "children": [
              {"type": "paragraph", "children": [{"text": "Écran à revoir"}]}]}]}},
          "path-1": {"id": "path-1", "name": "Path", "type": "path", "parentId": "button",
            "content": [{"command": "move-to", "params": {"x": 0, "y": 0}}]}}}
    """

    private fun page(): PenpotPage = PenpotPage.decode(PenpotJson.parseToJsonElement(pageJSON))

    @Test
    fun textContentReadsParagraphsOnLinesOfTheirOwn() {
        val objects = page().objects
        assertEquals("Welcome back\nSign in to continue", objects["title"]?.text)
        // A path's `content` is its geometry, not text.
        assertNull(objects["path-1"]?.text)
        assertNull(objects["board-1"]?.text)
    }

    @Test
    fun entriesByRootBoard() {
        val entries = FileSearchIndex.entries(page())
        fun find(text: String, kind: FileSearchIndex.Entry.Kind) = entries.firstOrNull { it.text == text && it.kind == kind }
        val text = FileSearchIndex.Entry.Kind.TEXT
        val layer = FileSearchIndex.Entry.Kind.LAYER
        // Paragraphs on one line; the renamed text layer is found by its name too.
        assertEquals("board-1", find("Welcome back Sign in to continue", text)?.boardID)
        assertEquals(FileSearchIndex.Entry.Icon.TEXT, find("Headline", layer)?.icon)
        // A text layer named after its content only once.
        assertNull(find("Continue", layer))
        assertEquals("button-label", find("Continue", text)?.shapeID)
        assertEquals(FileSearchIndex.Entry.Icon.COMPONENT, find("Button / Primary", layer)?.icon)
        // Forty "Label"s in a board are one.
        assertEquals(1, entries.count { it.text == "Label" })
        assertEquals("label-a", find("Label", text)?.shapeID)
        // What Penpot hides, nothing shows.
        assertNull(entries.firstOrNull { it.text == "Secret" || it.text == "Old" })
        // Root boards are in the outline already.
        assertNull(find("Login", layer))
        // A text outside every board.
        val loose = assertNotNull(find("Écran à revoir", text))
        assertNull(loose.boardID)
    }

    @Test
    fun queryIgnoresCaseAndAccentsAndWantsEveryWord() {
        assertTrue(SearchQuery("ecran").matches("Écran à revoir"))
        assertTrue(SearchQuery("  SIGN  continue ").matches("Welcome back Sign in to continue"))
        assertFalse(SearchQuery("sign out").matches("Welcome back Sign in to continue"))
        assertFalse(SearchQuery("   ").matches("anything"))
        assertTrue(SearchQuery("   ").isEmpty)
    }

    @Test
    fun searchFindsPagesBoardsComponentsTextsAndLayersInOrder() {
        val page = page()
        val summary = PenpotPageSummary.of("page-1", page)
        val corpus = FileSearchCorpus(pages = listOf(summary), entries = mapOf("page-1" to FileSearchIndex.entries(page)))
        assertEquals(setOf("page-1"), corpus.coveredPages)

        val login = corpus.search(SearchQuery("log"), pages = listOf(summary), components = emptyList())
        assertEquals(listOf("board-1"), login.boards.map { it.id })
        assertTrue(login.texts.isEmpty())

        val screens = corpus.search(SearchQuery("screen"), pages = listOf(summary), components = emptyList())
        assertEquals(listOf("page-1"), screens.pages.map { it.id })

        // The board's texts first, then what lies outside every board.
        val texts = corpus.search(SearchQuery("e"), pages = listOf(summary), components = emptyList())
        assertEquals("loose-text", texts.texts.lastOrNull()?.entry?.shapeID)
        assertEquals("board-1", texts.texts.firstOrNull()?.entry?.boardID)

        val button = corpus.search(SearchQuery("primary"), pages = listOf(summary), components = emptyList())
        assertEquals(listOf("button"), button.layers.map { it.entry.shapeID })
        assertTrue(corpus.search(SearchQuery("nothing here"), pages = listOf(summary), components = emptyList()).isEmpty)
    }

    /**
     * The index goes beside the outline in the cache, never inside it: the grid opens
     * from the outline, which stays small. (The cache itself lives in the app module.)
     */
    @Test
    fun indexIsCachedApartFromTheOutline() {
        val page = page()
        val index = FileSearchIndex(revision = 3, pages = mapOf("page-1" to FileSearchIndex.entries(page)))
        val outline = FileOutline(revision = 3, pages = listOf(PenpotPageSummary.of("page-1", page)))

        val encoded = PenpotJson.encodeToString(FileOutline.serializer(), outline)
        assertFalse(encoded.contains("Welcome"))

        val cached = PenpotJson.decodeFromString(
            FileSearchIndex.serializer(),
            PenpotJson.encodeToString(FileSearchIndex.serializer(), index),
        )
        assertEquals(3, cached.revision)
        assertEquals(index.pages["page-1"], cached.pages["page-1"])
    }

    @Test
    fun longTextsAreCutToOneLine() {
        val long = "word ".repeat(100) + "\n\nend"
        val cleaned = FileSearchIndex.clean(long)
        assertFalse(cleaned.contains("\n"))
        assertEquals(FileSearchIndex.MAX_LENGTH + 1, cleaned.length)
        assertTrue(cleaned.endsWith("…"))
    }
}
