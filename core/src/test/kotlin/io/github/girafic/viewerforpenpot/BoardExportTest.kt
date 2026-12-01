package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.net.BoardExportFormat
import io.github.girafic.viewerforpenpot.net.PenpotExport
import io.github.girafic.viewerforpenpot.net.PenpotJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Ported from the iOS app's `BoardExportTests` (the exporter's job bodies and answers). */
class BoardExportTest {
    private val base = "https://design.penpot.app".toHttpUrl()

    private fun body(text: String) = PenpotJson.parseToJsonElement(text).jsonObject
    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.content

    @Test
    fun exportTransitBodyRoundTrips() {
        val body = body(PenpotExport.transitBody(
            "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE",
            listOf(PenpotExport.Item("11111111-2222-3333-4444-555555555555", "99999999-8888-7777-6666-555555555555", "Board 1")),
            "7d3a8f10-0000-0000-0000-000000000000", BoardExportFormat.Png, 2.0, "@2x", "Board 1",
        ))
        assertEquals(true, body["~:wait"]?.jsonPrimitive?.boolean)
        assertEquals("~:export-shapes", body.string("~:cmd"))
        assertEquals("~u7d3a8f10-0000-0000-0000-000000000000", body.string("~:profile-id"))
        val exports = body["~:exports"]!!.jsonArray
        assertEquals(1, exports.size)
        val entry = exports[0].jsonObject
        // Lowercased under the ~u tag whatever the input's case.
        assertEquals("~uaaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee", entry.string("~:file-id"))
        assertEquals("~u11111111-2222-3333-4444-555555555555", entry.string("~:page-id"))
        assertEquals("~u99999999-8888-7777-6666-555555555555", entry.string("~:object-id"))
        assertEquals("~:png", entry.string("~:type"))
        assertEquals(2.0, entry["~:scale"]?.jsonPrimitive?.double)
        assertEquals("@2x", entry.string("~:suffix"))
        assertEquals("Board 1", entry.string("~:name"))
    }

    @Test
    fun severalBoardsAsImages() {
        val items = listOf(PenpotExport.Item("p1", "b1", "Cover"), PenpotExport.Item("p2", "b2", "~Agenda"))
        val body = body(PenpotExport.transitBody("f", items, "u", BoardExportFormat.Png, 2.0, "@2x", "Deck"))
        assertEquals("~:export-shapes", body.string("~:cmd"))
        assertEquals("Deck", body.string("~:name"))
        val exports = body["~:exports"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("~ub1", "~ub2"), exports.map { it.string("~:object-id") })
        assertEquals(listOf("~up1", "~up2"), exports.map { it.string("~:page-id") })
        assertEquals("~~Agenda", exports[1].string("~:name"))
        assertEquals("~:png", exports[1].string("~:type"))
        assertEquals(2.0, exports[1]["~:scale"]?.jsonPrimitive?.double)
        assertEquals("@2x", exports[1].string("~:suffix"))
    }

    /** Several boards as a PDF: Penpot's "Export boards as PDF" (`export-frames`), one document. */
    @Test
    fun severalBoardsAsOnePDF() {
        val items = listOf(PenpotExport.Item("p1", "b1", "Cover"), PenpotExport.Item("p1", "b2", "Agenda"))
        val body = body(PenpotExport.transitBody("f", items, "u", BoardExportFormat.Pdf, 1.0, "", "Deck"))
        assertEquals("~:export-frames", body.string("~:cmd"))
        assertEquals(true, body["~:wait"]?.jsonPrimitive?.boolean)
        // Without it current exporters reject the job.
        assertEquals(false, body["~:is-wasm"]?.jsonPrimitive?.boolean)
        assertEquals(setOf("~:file-id", "~:page-id", "~:object-id", "~:name"), body["~:exports"]!!.jsonArray[0].jsonObject.keys)
        // One board alone stays a plain export of that board.
        val single = body(PenpotExport.transitBody("f", items.take(1), "u", BoardExportFormat.Pdf, 1.0, "", "Deck"))
        assertEquals("~:export-shapes", single.string("~:cmd"))
    }

    @Test
    fun downloadAddressUsesTheAppsServer() {
        val local = "http://localhost:3450".toHttpUrl()
        assertEquals("http://localhost:3450/assets/by-id/abc",
            PenpotExport.reachable("https://localhost:3449/assets/by-id/abc".toHttpUrl(), local).toString())
        val same = "https://design.penpot.app/assets/by-id/abc".toHttpUrl()
        assertEquals(same, PenpotExport.reachable(same, base))
    }

    @Test
    fun transitStringEscaping() {
        assertEquals("~~tilde", PenpotExport.transitString("~tilde"))
        assertEquals("~^caret", PenpotExport.transitString("^caret"))
        assertEquals("plain ~ inside", PenpotExport.transitString("plain ~ inside"))
        assertEquals("", PenpotExport.transitString(""))
    }

    @Test
    fun resourceParsesTheContractResponse() {
        val resource = assertNotNull(PenpotExport.resource("""
            {"~:id": "~u0198f2a0-0000-0000-0000-000000000000", "~:name": "Board 1", "~:filename": "Board 1@2x.png",
             "~:mtype": "image/png", "~:uri": "https://design.penpot.app/assets/by-id/0198f2a0-1111-0000-0000-000000000000"}
        """, base))
        assertEquals("Board 1@2x.png", resource.filename)
        assertEquals("image/png", resource.mtype)
        assertEquals("https://design.penpot.app/assets/by-id/0198f2a0-1111-0000-0000-000000000000", resource.uri.toString())
    }

    @Test
    fun resourceWithoutURI() {
        assertNull(assertNotNull(PenpotExport.resource("""{"~:id": "~uabc", "~:filename": "x.png", "~:mtype": "image/png"}""", base)).uri)
    }

    @Test
    fun resourceResolvesRelativeURI() {
        val resource = assertNotNull(PenpotExport.resource("""{"~:filename": "x.svg", "~:uri": "/assets/by-id/123"}""", base))
        assertEquals("https://design.penpot.app/assets/by-id/123", resource.uri.toString())
    }

    @Test
    fun resourceParsesCompactTransitForm() {
        val resource = assertNotNull(PenpotExport.resource("""
            ["^ ", "~:id", "~u0198f2a0-0000-0000-0000-000000000000", "~:name", "Board 1", "~:filename", "Board 1.png",
             "~:mtype", "image/png", "~:uri", "~rhttps://design.penpot.app/assets/by-id/123"]
        """, base))
        assertEquals("Board 1.png", resource.filename)
        assertEquals("https://design.penpot.app/assets/by-id/123", resource.uri.toString())
    }

    @Test
    fun resourceUntagsURIAndToleratesMissingFilename() {
        val resource = assertNotNull(PenpotExport.resource("""{"~:uri": "~rhttps://design.penpot.app/assets/by-id/9", "~:mtype": "image/png"}""", base))
        assertNull(resource.filename)
        assertEquals("https://design.penpot.app/assets/by-id/9", resource.uri.toString())
    }

    @Test
    fun resourceUnwrapsCustomTaggedURI() {
        val verbose = assertNotNull(PenpotExport.resource("""
            {"~:id": "~uabc", "~:filename": "metaball_cover_penpot.png", "~:mtype": "image/png",
             "~:uri": {"~#uri": "https://design.penpot.app/assets/by-id/42"}}
        """, base))
        assertEquals("metaball_cover_penpot.png", verbose.filename)
        assertEquals("https://design.penpot.app/assets/by-id/42", verbose.uri.toString())
        val compact = assertNotNull(PenpotExport.resource("""["^ ", "~:filename", "x.png", "~:uri", ["~#uri", "https://design.penpot.app/assets/by-id/7"]]""", base))
        assertEquals("https://design.penpot.app/assets/by-id/7", compact.uri.toString())
    }

    @Test
    fun resourceRejectsGarbage() {
        assertNull(PenpotExport.resource("<html></html>", base))
        assertNull(PenpotExport.resource("[1,2]", base))
        assertNull(PenpotExport.resource("""{"~:id": "~ux"}""", base))
        assertNull(PenpotExport.resource("""["^ ", "~:id", "~ux"]""", base))
    }
}
