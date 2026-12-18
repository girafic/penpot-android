package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.ComponentAnnotations
import io.github.girafic.viewerforpenpot.model.FileAssets
import io.github.girafic.viewerforpenpot.model.FileOutline
import io.github.girafic.viewerforpenpot.model.LibraryComponent
import io.github.girafic.viewerforpenpot.net.BoardExportFormat
import io.github.girafic.viewerforpenpot.net.PenpotExport
import io.github.girafic.viewerforpenpot.net.PenpotExport.ShapeExport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the iOS app's `InspectExportTests` (Inspect's exports and annotations). */
class InspectExportTest {
    private val fileID = "6b1c3d1e-0000-4000-8000-000000000001"
    private val pageID = "6b1c3d1e-0000-4000-8000-000000000002"
    private val shapeID = "6b1c3d1e-0000-4000-8000-000000000003"

    /** A shape's own exports; formats the exporter doesn't know drop out. */
    @Test
    fun shapeExportsAreReadFromTheShape() {
        val shape = mapOf("exports" to listOf(
            mapOf("type" to "png", "scale" to 2, "suffix" to "@2x"),
            mapOf("type" to "svg", "scale" to 1, "suffix" to ""),
            mapOf("type" to "gif", "scale" to 1, "suffix" to ""),
        ))
        assertEquals(
            listOf(ShapeExport(BoardExportFormat.Png, 2.0, "@2x"), ShapeExport(BoardExportFormat.Svg, 1.0, "")),
            ShapeExport.of(shape),
        )
        assertEquals(emptyList(), ShapeExport.of(emptyMap()))
        assertEquals(ShapeExport(BoardExportFormat.Png, 1.0, ""), ShapeExport.DEFAULT)
    }

    @Test
    fun scaleOptions() {
        assertEquals(listOf(0.5, 0.75, 1.0, 1.5, 2.0, 3.0, 4.0, 6.0), ShapeExport(BoardExportFormat.Png, 2.0, "").scaleOptions)
        assertEquals(listOf(0.5, 0.75, 1.0, 1.5, 2.0, 3.0, 4.0, 5.0, 6.0), ShapeExport(BoardExportFormat.Png, 5.0, "").scaleOptions)
    }

    private fun entries(exports: List<ShapeExport>): List<JsonObject> {
        val body = Json.parseToJsonElement(
            PenpotExport.shapeExportBody(fileID, pageID, shapeID, "Nav", exports, fileID),
        ).jsonObject
        assertEquals("~:export-shapes", body["~:cmd"]?.jsonPrimitive?.content)
        assertNull(body["~:name"], "the exporter names the file after the entries")
        return body.getValue("~:exports").jsonArray.map { it.jsonObject }
    }

    /** One export: its suffix goes into the name too, as Penpot's own request does. */
    @Test
    fun oneExportCarriesItsSuffixInTheName() {
        val list = entries(listOf(ShapeExport(BoardExportFormat.Png, 2.0, "@2x")))
        assertEquals(1, list.size)
        assertEquals("Nav@2x", list[0]["~:name"]?.jsonPrimitive?.content)
        assertEquals("@2x", list[0]["~:suffix"]?.jsonPrimitive?.content)
        assertEquals("~:png", list[0]["~:type"]?.jsonPrimitive?.content)
        assertEquals("2.0", list[0]["~:scale"]?.jsonPrimitive?.content)
        assertEquals("~u$shapeID", list[0]["~:object-id"]?.jsonPrimitive?.content)
    }

    /** Several: each with its own format, scale and suffix, all named after the shape. */
    @Test
    fun severalExportsKeepTheirOwnSettings() {
        val list = entries(listOf(ShapeExport(BoardExportFormat.Png, 2.0, "@2x"), ShapeExport(BoardExportFormat.Svg, 1.0, "")))
        assertEquals(listOf("Nav", "Nav"), list.map { it["~:name"]?.jsonPrimitive?.content })
        assertEquals(listOf("~:png", "~:svg"), list.map { it["~:type"]?.jsonPrimitive?.content })
        assertEquals(listOf("@2x", ""), list.map { it["~:suffix"]?.jsonPrimitive?.content })
    }

    /** A component's annotation, trimmed; empty ones count as none; other files' through the lookup. */
    @Test
    fun annotationsOfComponents() = runBlocking {
        val own = FileAssets(components = listOf(
            LibraryComponent("c1", "Card", annotation = "  Tap opens the plant.\n"),
            LibraryComponent("c2", "Button", annotation = "   "),
            LibraryComponent("c3", "Icon"),
        ))
        val library = FileAssets(components = listOf(LibraryComponent("l1", "Badge", annotation = "From the library.")))
        val annotations = ComponentAnnotations("file") { if (it == "file") own else if (it == "lib") library else null }
        assertEquals("Tap opens the plant.", annotations.annotation(mapOf("componentId" to "c1")))
        assertNull(annotations.annotation(mapOf("componentId" to "c2")))
        assertNull(annotations.annotation(mapOf("componentId" to "c3")))
        assertEquals("From the library.", annotations.annotation(mapOf("componentId" to "l1", "componentFile" to "lib")))
        assertNull(annotations.annotation(mapOf("componentId" to "l1", "componentFile" to "unknown")))
    }

    /** An outline cached before annotations were kept is loaded anew once. */
    @Test
    fun outlinesWithoutAnnotationsAreLoadedAnew() {
        val old = FileOutline(revision = 1, pages = emptyList(), name = "File", assets = FileAssets())
        assertFalse(old.isCurrent)
        assertTrue(old.copy(assetsVersion = FileOutline.CURRENT_ASSETS_VERSION).isCurrent)
        assertFalse(old.copy(assetsVersion = FileOutline.CURRENT_ASSETS_VERSION, assets = null).isCurrent)
    }
}
