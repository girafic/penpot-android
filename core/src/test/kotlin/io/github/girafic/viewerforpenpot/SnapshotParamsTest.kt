package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.net.deleteFileSnapshot
import io.github.girafic.viewerforpenpot.net.rejectsFileIDField
import io.github.girafic.viewerforpenpot.net.updateFileSnapshot
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ported from the iOS app's `SnapshotParamsTests`: Penpot 2.20 requires the snapshot's
 * `file-id` with `update-file-snapshot` and `delete-file-snapshot`; older servers ignore it
 * (their schemas for both are open). The app sends it, and once more without it should a
 * server refuse the field.
 */
class SnapshotParamsTest {
    private val bodies = mutableListOf<JsonObject>()
    private var refusesFileID = false

    private fun client(): PenpotClient {
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val buffer = Buffer().also { chain.request().body?.writeTo(it) }
            val body = PenpotJson.parseToJsonElement(buffer.readUtf8()) as JsonObject
            bodies += body
            val refused = refusesFileID && "file-id" in body
            val answer = if (refused) {
                """{"type":"validation","code":"params-validation","explain":"{:file-id [\"disallowed key\"]}"}"""
            } else {
                "null"
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (refused) 400 else 200).message(if (refused) "Bad Request" else "OK")
                .body(answer.toResponseBody()).build()
        }).build()
        return PenpotClient.of("https://penpot.test", http)
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.content

    @Test
    fun a220ServerGetsTheFileID() = runBlocking {
        client().updateFileSnapshot("file-1", "snap-1", "Pinned")
        assertEquals(1, bodies.size)
        assertEquals("file-1", bodies[0].text("file-id"))
        assertEquals("snap-1", bodies[0].text("id"))
        assertEquals("Pinned", bodies[0].text("label"))
    }

    @Test
    fun aRefusingServerGetsTheCallAgainWithoutIt() = runBlocking {
        refusesFileID = true
        client().deleteFileSnapshot("file-1", "snap-1")
        assertEquals(2, bodies.size)
        assertEquals("file-1", bodies[0].text("file-id"))
        assertNull(bodies[1].text("file-id"))
        assertEquals("snap-1", bodies[1].text("id"))
    }

    @Test
    fun onlyARefusedFileIDIsRetried() {
        assertTrue(rejectsFileIDField("""{"code":"params-validation","explain":"{:file-id [\"disallowed key\"]}"}"""))
        assertFalse(rejectsFileIDField("""{"code":"params-validation","explain":"{:label [\"should be a string\"]}"}"""))
        assertFalse(rejectsFileIDField("""{"code":"system-snapshots-cant-be-deleted"}"""))
        assertFalse(rejectsFileIDField(null))
    }
}
