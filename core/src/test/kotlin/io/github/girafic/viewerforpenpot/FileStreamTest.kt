package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.FileStream
import io.github.girafic.viewerforpenpot.model.PageEntry
import io.github.girafic.viewerforpenpot.model.PenpotFile
import io.github.girafic.viewerforpenpot.model.PenpotPage
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.model.Selrect
import io.github.girafic.viewerforpenpot.model.assets
import io.github.girafic.viewerforpenpot.model.searchIndex
import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.svg.parsePlainJson
import io.github.girafic.viewerforpenpot.svg.toPlain
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * `get-file` read as it streams in ([FileStream]) must give what reading it whole gives: the
 * pages in order with their boards, the library with its main copies placed, the search.
 */
class FileStreamTest {
    private val root = "00000000-0000-0000-0000-000000000000"

    private val fileJSON = """
        {"id": "f1", "name": "Lib", "revn": 3, "projectId": "pr1", "teamId": "t1",
         "features": ["components/v2"], "thumbnails": {"x": {"nested": [1, 2, {"deep": true}]}},
         "data": {
          "pages": ["p2", "p1"],
          "pagesIndex": {
            "p1": {"id": "p1", "name": "Main", "background": "#101010", "objects": {
              "$root": {"id": "$root", "type": "frame", "shapes": ["b1", "loose"]},
              "b1": {"id": "b1", "type": "frame", "name": "Board", "parentId": "$root", "frameId": "$root",
                     "selrect": {"x": 0, "y": 0, "width": 400, "height": 300}, "shapes": ["c1", "t1"],
                     "fills": [{"fillColor": "#ffffff", "fillOpacity": 1}]},
              "c1": {"id": "c1", "type": "frame", "name": "Button", "parentId": "b1", "frameId": "b1",
                     "selrect": {"x": 10, "y": 20, "width": 120, "height": 40}, "mainInstance": true, "componentId": "k1"},
              "t1": {"id": "t1", "type": "text", "name": "Title", "parentId": "b1", "frameId": "b1",
                     "selrect": {"x": 0, "y": 0, "width": 50, "height": 10},
                     "content": {"type": "root", "children": [{"type": "paragraph-set", "children": [
                       {"type": "paragraph", "children": [{"text": "Hello streamed world"}]}]}]}},
              "loose": {"id": "loose", "type": "rect", "name": "Loose", "parentId": "$root", "frameId": "$root",
                        "selrect": {"x": 500, "y": 0, "width": 5, "height": 5}},
              "odd": 42}},
            "p2": {"id": "p2", "name": "Second", "options": {"background": "#202020", "flows": []}, "objects": {
              "$root": {"id": "$root", "type": "frame", "shapes": ["b2", "b3"]},
              "b2": {"id": "b2", "type": "frame", "name": "Two", "parentId": "$root", "frameId": "$root",
                     "selrect": {"x": 0, "y": 0, "width": 10, "height": 10}},
              "b3": {"id": "b3", "type": "frame", "name": "Three", "parentId": "$root", "frameId": "$root",
                     "selrect": {"x": 0, "y": 20, "width": 10, "height": 10}, "hidden": null}}},
            "p3": {"type": "pointer", "id": "fragment-3"}},
          "components": {
            "k1": {"id": "k1", "name": "Button", "path": "Buttons", "mainInstanceId": "c1", "mainInstancePage": "p1"},
            "k2": {"id": "k2", "name": "Gone", "deleted": true}},
          "colors": {"co1": {"id": "co1", "name": "Primary", "color": "#00c38b", "opacity": 1}},
          "typographies": null,
          "options": {"componentsV2": true}
        }}
    """

    private fun whole() = PenpotFile.decode(PenpotJson.parseToJsonElement(fileJSON) as JsonObject)

    private fun streamed() = FileStream.decode(fileJSON.byteInputStream())

    @Test
    fun theOutlineIsTheSameAsReadWhole() {
        val streamed = streamed()
        assertEquals(whole().outline, streamed.outline)
        assertEquals(listOf("Second", "Main"), streamed.pages.map { it.name }, "data.pages order")
        assertEquals(listOf("b2", "b3", "b1"), streamed.boards.map { it.id })
        assertEquals("#101010", streamed.pages[1].background)
        assertEquals("#202020", streamed.pages[0].background, "Old files keep it under options.")
        assertEquals(1, streamed.pages[1].canvasObjectCount)
        assertEquals("pr1", streamed.outline.projectID)
        assertEquals(3, streamed.outline.revision)
    }

    @Test
    fun theLibraryIsTheSameAsReadWhole() {
        val assets = assertNotNull(streamed().assets)
        assertEquals(whole().assets, assets)
        val button = assets.components.single()
        assertEquals(Selrect(10.0, 20.0, 120.0, 40.0), button.mainInstanceRect, "The main copy is placed from its page.")
        assertEquals(listOf("Primary"), assets.colors.map { it.name })
    }

    @Test
    fun theSearchIsTheSameAsReadWhole() {
        val index = streamed().searchIndex
        assertEquals(whole().searchIndex, index)
        assertTrue(index.pages.getValue("p1").any { it.text.contains("Hello streamed world") })
    }

    @Test
    fun pagesAreKeptAsDigestsAndPointersAsPointers() {
        val pages = assertNotNull(streamed().data?.pagesIndex)
        assertIs<PageEntry.Digest>(pages["p1"])
        assertEquals(mapOf("p3" to "fragment-3"), streamed().unresolvedPointerPages)
    }

    // A pointer as an array can't be read in the stream: the client then reads the file whole.
    @Test
    fun aPointerArrayFailsTheStream() {
        val json = """{"id": "f1", "data": {"pages": ["p1"], "pagesIndex": {"p1": ["fragment-1", {"meta": true}]}}}"""
        assertFailsWith<IllegalArgumentException> { FileStream.decode(json.byteInputStream()) }
    }

    // `get-page` and a page kept offline: the same page as read whole, flows and options included.
    @Test
    fun aSinglePageIsTheSameAsReadWhole() {
        val json = """{"id": "p", "name": "Flows", "flows": {"f1": {"id": "f1", "name": "Start", "startingFrame": "b"}},
            "options": {"background": "#303030"}, "objects": {
              "$root": {"id": "$root", "type": "frame", "shapes": ["b"]},
              "b": {"id": "b", "type": "frame", "name": "B", "parentId": "$root", "frameId": "$root",
                    "selrect": {"x": 0, "y": 0, "width": 10, "height": 10},
                    "interactions": [{"eventType": "click", "actionType": "navigate", "destination": "b"}]}}}"""
        val streamed = FileStream.page(json.toByteArray())
        val whole = PenpotPage.decode(PenpotJson.parseToJsonElement(json))
        assertEquals(whole.objects, streamed.objects)
        assertEquals(whole.flows, streamed.flows)
        assertEquals(whole.options, streamed.options)
        assertEquals(PenpotPageSummary.of("p", whole), PenpotPageSummary.of("p", streamed))
        assertFailsWith<IllegalArgumentException> { FileStream.page("""{"id": "x"}""".toByteArray()) }
    }

    // The renderer's plain values: the same whether the shapes stream or not.
    @Test
    fun plainPageValuesAreTheSameStreamed() {
        val json = """{"id": "p", "objects": {"a": {"type": "rect", "x": 1, "fills": [{"fillColor": "#fff", "fillOpacity": 0.5}],
            "hidden": false, "content": null}}, "options": {"n": [1, "2", true]}}"""
        val tree = PenpotJson.parseToJsonElement(json).toPlain()
        assertEquals(tree, parsePlainJson(json.toByteArray()))
        assertEquals(listOf(1.0, "a"), parsePlainJson("""[1, "a"]""".toByteArray()), "An array at the top is read whole.")
    }

    // A design system's page: thousands of shapes go through one at a time.
    @Test
    fun aLargePageStreams() {
        val shapes = (0 until 20_000).joinToString(",") { i ->
            """"s$i": {"id": "s$i", "type": "rect", "name": "Shape $i", "parentId": "b", "frameId": "b",
                       "selrect": {"x": $i, "y": 0, "width": 1, "height": 1},
                       "content": [{"command": "move-to", "params": {"x": 0, "y": 0}}]}"""
        }
        val json = """
            {"id": "f", "name": "Big", "revn": 1, "data": {"pages": ["p"], "pagesIndex": {"p": {"id": "p", "name": "P", "objects": {
              "$root": {"id": "$root", "type": "frame", "shapes": ["b"]},
              "b": {"id": "b", "type": "frame", "name": "B", "parentId": "$root", "frameId": "$root",
                    "selrect": {"x": 0, "y": 0, "width": 20000, "height": 10}},
              $shapes}}}}}
        """
        val file = FileStream.decode(json.byteInputStream())
        assertEquals(listOf("b"), file.boards.map { it.id })
        val whole = PenpotFile.decode(PenpotJson.parseToJsonElement(json) as JsonObject)
        assertEquals(whole.searchIndex, file.searchIndex)
        assertTrue(file.searchIndex.pages.getValue("p").size > 1000)
    }
}
