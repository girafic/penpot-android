package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.net.PenpotBinfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the iOS app's `ImportBinfileTests` (the multipart layout is OkHttp's). */
class ImportBinfileTest {
    /** 2.18+ detect the format and refuse a text `version`; the web sends none. */
    @Test
    fun zipArchiveSendsNoVersion() {
        assertEquals(listOf("name", "project-id"), PenpotBinfile.fields("Snow globe (demo)", "p-1", 3, true).map { it.first })
    }

    /** Servers up to 2.17 don't detect the format and default to 3: a legacy archive names its version, until the retry. */
    @Test
    fun legacyArchiveSendsVersionUntilRejected() {
        val first = PenpotBinfile.fields("Old", "p-1", 1, true)
        assertEquals(listOf("name", "project-id", "version"), first.map { it.first })
        assertEquals("1", first.last().second)
        assertEquals(listOf("name", "project-id"), PenpotBinfile.fields("Old", "p-1", 1, false).map { it.first })
    }

    /** The 400 a 2.19 devenv answered for `version=3`; other 400s are no reason to retry. */
    @Test
    fun recognizesRejectedVersionField() {
        assertTrue(PenpotBinfile.rejectsVersionField(
            """{"~:type":"~:validation","~:code":"~:params-validation","~:explain":"Errors:\n[{:path [0 :version], :in [:version], :schema [:enum 1 3], :value \"3\"}]"}""",
        ))
        assertFalse(PenpotBinfile.rejectsVersionField(
            """{"~:type":"~:validation","~:code":"~:params-validation","~:explain":"Errors:\n[{:path [0 :project-id], :in [:project-id]}]"}""",
        ))
        assertFalse(PenpotBinfile.rejectsVersionField("""{"~:type":"~:validation","~:code":"~:unsupported-version"}"""))
        assertFalse(PenpotBinfile.rejectsVersionField(null))
    }

    @Test
    fun binfileVersionSniffing() {
        assertEquals(3, PenpotBinfile.version(byteArrayOf(0x50, 0x4B, 0x03, 0x04, -1)))
        assertEquals(1, PenpotBinfile.version(byteArrayOf(0x01, 0x0B, 0x1A, 0x86.toByte(), 0x00)))
        assertNull(PenpotBinfile.version("not a penpot file".toByteArray()))
        assertNull(PenpotBinfile.version(byteArrayOf(0x50, 0x4B)))
        assertNull(PenpotBinfile.version(ByteArray(0)))
    }

    @Test
    fun streamOutcomeSuccess() {
        val (end, error) = PenpotBinfile.outcome(
            "event: progress\ndata: {\"~:section\": \"~:manifest\"}\n\nevent: progress\ndata: {\"~:section\": \"~:file\"}\n\n" +
                "event: end\ndata: [\"~u3f1c1e70-0000-0000-0000-000000000000\"]\n\n",
        )
        assertEquals("""["~u3f1c1e70-0000-0000-0000-000000000000"]""", end)
        assertNull(error)
    }

    @Test
    fun streamOutcomeError() {
        val (end, error) = PenpotBinfile.outcome(
            "event: progress\ndata: {\"~:section\": \"~:manifest\"}\n\n" +
                "event: error\ndata: {\"~:type\": \"~:validation\", \"~:code\": \"~:invalid-penpot-file\", \"~:hint\": \"invalid penpot file\"}\n\n",
        )
        assertNull(end)
        assertEquals("""{"~:type": "~:validation", "~:code": "~:invalid-penpot-file", "~:hint": "invalid penpot file"}""", error)
    }

    @Test
    fun streamOutcomeUnterminated() {
        assertEquals(null to null, PenpotBinfile.outcome("event: progress\ndata: {}\n\n"))
    }
}
