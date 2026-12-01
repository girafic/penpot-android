package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.FontFileMetadata
import io.github.girafic.viewerforpenpot.net.PenpotFonts
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the iOS app's `FontMetadataTests`, plus the `name`/`OS/2` reading that stands in for CoreText. */
class FontMetadataTest {
    @Test
    fun sniffMimeType() {
        assertEquals("font/ttf", FontFileMetadata.sniffMimeType(byteArrayOf(0, 1, 0, 0, -1)))
        assertEquals("font/ttf", FontFileMetadata.sniffMimeType("true".toByteArray()))
        assertEquals("font/otf", FontFileMetadata.sniffMimeType("OTTO".toByteArray()))
        assertEquals("font/woff", FontFileMetadata.sniffMimeType("wOFF".toByteArray()))
        assertEquals("font/woff2", FontFileMetadata.sniffMimeType("wOF2".toByteArray()))
        assertNull(FontFileMetadata.sniffMimeType(byteArrayOf(0x50, 0x4B, 3, 4)), "a zip")
        assertNull(FontFileMetadata.sniffMimeType("garbage".toByteArray()))
        assertNull(FontFileMetadata.sniffMimeType(byteArrayOf(0, 1)))
    }

    @Test
    fun weightFromName() {
        assertEquals(200, FontFileMetadata.weight("Inter-ExtraLight"))
        assertEquals(100, FontFileMetadata.weight("Inter-Thin"))
        assertEquals(600, FontFileMetadata.weight("SemiBold"))
        assertEquals(600, FontFileMetadata.weight("DemiBold"))
        assertEquals(800, FontFileMetadata.weight("UltraBold"))
        assertEquals(400, FontFileMetadata.weight("Book"))
        assertEquals(900, FontFileMetadata.weight("Heavy"))
        assertEquals(700, FontFileMetadata.weight("BoldItalic"))
        assertEquals(300, FontFileMetadata.weight("Light"))
        assertNull(FontFileMetadata.weight("Display"))
    }

    @Test
    fun italicFromName() {
        assertTrue(FontFileMetadata.isItalic("Inter-BoldItalic"))
        assertTrue(FontFileMetadata.isItalic("Oblique"))
        assertFalse(FontFileMetadata.isItalic("Inter-Bold"))
    }

    @Test
    fun strippedFamilyName() {
        assertEquals("Inter", FontFileMetadata.strippedFamilyName("Inter-ExtraLight"))
        assertEquals("Work Sans", FontFileMetadata.strippedFamilyName("Work_Sans_Bold_Italic"))
        assertEquals("OpenSans", FontFileMetadata.strippedFamilyName("OpenSans"))
    }

    @Test
    fun sanitizedFamily() {
        assertEquals("Inter", FontFileMetadata.sanitizedFamily("Inter"))
        assertEquals("Ærøskøbing 2.0", FontFileMetadata.sanitizedFamily("Ærøskøbing 2.0"))
        assertEquals("BadName", FontFileMetadata.sanitizedFamily("Bad@Name#!"))
        assertEquals("spaced", FontFileMetadata.sanitizedFamily("  spaced  "))
        assertEquals(250, FontFileMetadata.sanitizedFamily("a".repeat(300)).length)
    }

    @Test
    fun woff2FallsBackToTheFileName() {
        val data = "wOF2".toByteArray() + ByteArray(64)
        val metadata = assertNotNull(FontFileMetadata.parse(data, "Inter-SemiBoldItalic.woff2"))
        assertEquals(FontFileMetadata("Inter", 600, "italic", "font/woff2"), metadata)
    }

    @Test
    fun parseRejectsNonFont() {
        assertNull(FontFileMetadata.parse("not a font".toByteArray(), "x.ttf"))
    }

    /** A TrueType file's own names beat its file name; `OS/2` gives what the style name doesn't. */
    @Test
    fun trueTypeTablesGiveFamilyWeightAndStyle() {
        val named = trueType(names = mapOf(1 to "Acme Sans", 2 to "Bold Italic", 16 to "Acme"), weightClass = 700, selection = 0)
        assertEquals(FontFileMetadata("Acme", 700, "italic", "font/ttf"), FontFileMetadata.parse(named, "whatever.ttf"))
        val numeric = trueType(names = mapOf(1 to "Acme Sans", 2 to "Display"), weightClass = 600, selection = 1)
        assertEquals(FontFileMetadata("Acme Sans", 600, "italic", "font/ttf"), FontFileMetadata.parse(numeric, "x.ttf"))
    }

    @Test
    fun chunkCount() {
        assertEquals(1, PenpotFonts.chunkCount(1))
        assertEquals(1, PenpotFonts.chunkCount(5 * 1024 * 1024))
        assertEquals(1, PenpotFonts.chunkCount(10 * 1024 * 1024))
        assertEquals(2, PenpotFonts.chunkCount(10 * 1024 * 1024 + 1))
        assertEquals(3, PenpotFonts.chunkCount(25 * 1024 * 1024))
    }

    /** A chunk sent again that had arrived: Penpot ≥ 2.18 refuses it, which means it is stored. */
    @Test
    fun duplicateChunkCountsAsStored() {
        assertTrue(PenpotFonts.isDuplicateChunk("""{"type": "validation", "code": "duplicate-chunk-index", "hint": "chunk already uploaded"}"""))
        assertTrue(PenpotFonts.isDuplicateChunk("""{"type": "validation", "code": "chunk-already-exists", "sessionId": "s", "index": 0}"""))
        assertFalse(PenpotFonts.isDuplicateChunk("""{"type": "validation", "code": "chunk-too-large"}"""))
        assertFalse(PenpotFonts.isDuplicateChunk("<html>bad gateway</html>"))
        assertFalse(PenpotFonts.isDuplicateChunk(null))
    }

    /** A minimal sfnt: a `name` table (Windows, English, UTF-16) and an `OS/2` table. */
    private fun trueType(names: Map<Int, String>, weightClass: Int, selection: Int): ByteArray {
        val strings = names.mapValues { it.value.toByteArray(Charsets.UTF_16BE) }
        val name = ByteArrayOutputStream().also { out ->
            DataOutputStream(out).run {
                writeShort(0)
                writeShort(names.size)
                writeShort(6 + names.size * 12)
                var offset = 0
                for ((id, bytes) in strings) {
                    writeShort(3); writeShort(1); writeShort(0x409); writeShort(id); writeShort(bytes.size); writeShort(offset)
                    offset += bytes.size
                }
                for (bytes in strings.values) write(bytes)
            }
        }.toByteArray()
        val os2 = ByteArray(78).also {
            it[4] = (weightClass shr 8).toByte(); it[5] = weightClass.toByte()
            it[62] = (selection shr 8).toByte(); it[63] = selection.toByte()
        }
        val header = 12 + 2 * 16
        return ByteArrayOutputStream().also { out ->
            DataOutputStream(out).run {
                writeInt(0x00010000); writeShort(2); writeShort(0); writeShort(0); writeShort(0)
                writeBytes("OS/2"); writeInt(0); writeInt(header); writeInt(os2.size)
                writeBytes("name"); writeInt(0); writeInt(header + os2.size); writeInt(name.size)
                write(os2)
                write(name)
            }
        }.toByteArray()
    }
}
