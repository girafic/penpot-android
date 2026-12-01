package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.offline.OfflineStore
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ported from the iOS app's `OfflineStoreTests`: what is kept per revision, what a save
 * leaves behind, and where the client takes a page from.
 */
class OfflineStoreTest {
    private lateinit var root: File
    private lateinit var store: OfflineStore
    private val server = "https://penpot.test"
    private val file = FileListItem(id = "file-1", name = "Café", projectId = "project-1", teamId = "team-1")

    @BeforeTest
    fun setUp() {
        root = Files.createTempDirectory("OfflineStoreTest").toFile()
        store = OfflineStore(root)
    }

    @AfterTest
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun render(id: String, revision: Int, kind: String = "detail", text: String = "") {
        val source = File.createTempFile("render", ".png").apply { writeText(text) }
        store.storeRender(source, server, file.id, id, revision, VERSION, kind)
        source.delete()
    }

    private fun kept(id: String, revision: Int, kind: String = "detail", anyRevision: Boolean = false) =
        store.render(server, file.id, id, revision, VERSION, kind, anyRevision)?.readText()

    @Test
    fun manifestRoundTripsAndIsListed() {
        val manifest = OfflineStore.Manifest(file, server, listOf("a"), revision = 12)
        store.write(manifest)
        assertEquals(manifest, store.manifest(server, file.id))
        assertEquals(listOf(manifest), store.manifests())
        assertTrue(store.contains(server, file.id))
        store.remove(server, file.id)
        assertNull(store.manifest(server, file.id))
        assertFalse(store.contains(server, file.id))
    }

    @Test
    fun aRenderIsFoundAtItsRevisionAndOfflineAtTheNewestKept() {
        render("board-1", 3, text = "r3")
        render("board-1", 5, text = "r5")
        render("board-1", 5, kind = "preview", text = "preview")
        assertEquals("r3", kept("board-1", 3))
        assertEquals("preview", kept("board-1", 5, kind = "preview"))
        // Online, another revision is drawn anew, never passed off as the kept one.
        assertNull(kept("board-1", 7))
        // Offline, an older picture beats none, of the same kind.
        assertEquals("r5", kept("board-1", 7, anyRevision = true))
        assertEquals("preview", kept("board-1", 7, kind = "preview", anyRevision = true))
        assertNull(kept("board-2", 7, anyRevision = true))
    }

    @Test
    fun pagesAreKeptPerRevision() {
        store.store("old".toByteArray(), server, file.id, "page-1", 3)
        store.store("new".toByteArray(), server, file.id, "page-1", 4)
        assertEquals("old", store.page(server, file.id, "page-1", 3)?.decodeToString())
        assertEquals("new", store.page(server, file.id, "page-1", null)?.decodeToString())
        assertNull(store.page(server, file.id, "page-1", 9))
    }

    @Test
    fun aFinishedSaveKeepsOnlyItsRevisionAndPages() {
        store.store(ByteArray(0), server, file.id, "page-1", 3)
        store.store(ByteArray(0), server, file.id, "page-1", 4)
        store.store(ByteArray(0), server, file.id, "page-gone", 4)
        render("board-1", 3)
        render("board-1", 4)
        render("island-abc", 4, kind = "preview")
        // Drawn by an older app: the renderer has changed since.
        val renders = File(root, "penpot.test_file-1/renders")
        File(renders, "fixed-board-1_4_v0_prototype.png").writeText("")
        store.keepOnly(4, setOf("page-1"), VERSION, server, file.id)
        assertEquals(listOf("page-1_4.json"), File(root, "penpot.test_file-1/pages").list()?.toList())
        assertEquals(setOf("board-1_4_v${VERSION}_detail.png", "island-abc_4_v${VERSION}_preview.png"), renders.list()?.toSet())
    }

    @Test
    fun fileNamesSplitIntoIdRevisionAndVersion() {
        val parts = OfflineStore.parts("fixed-0a1b-2c_17_v6_prototype.png")
        assertEquals("fixed-0a1b-2c", parts.id)
        assertEquals(17, parts.revision)
        assertEquals(6, parts.version)
        assertEquals(4, OfflineStore.parts("page-1_4.json").revision)
        assertNull(OfflineStore.parts("page-1_4.json").version)
    }

    @Test
    fun connectivityErrors() {
        assertTrue(OfflineStore.isConnectivityError(ConnectException("refused")))
        assertTrue(OfflineStore.isConnectivityError(java.net.UnknownHostException("penpot.test")))
        assertTrue(OfflineStore.isConnectivityError(java.net.SocketTimeoutException()))
        assertFalse(OfflineStore.isConnectivityError(java.net.SocketTimeoutException(), countingTimeouts = false))
        assertFalse(OfflineStore.isConnectivityError(PenpotError.Server(500, null)))
    }

    // The client.

    private var requests = 0
    private var failure: IOException? = null
    private var body = ""

    private fun client(online: Boolean = true): PenpotClient {
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            requests += 1
            failure?.let { throw it }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }).build()
        return PenpotClient.of(server, http, offline = store, isOnline = { online })
    }

    private fun json(client: PenpotClient, revision: Int?) = runBlocking { client.pageJSON(file.id, "page-1", revision).decodeToString() }

    @Test
    fun aPageKeptAtTheShownRevisionNeedsNoRequest() {
        store.store("kept".toByteArray(), server, file.id, "page-1", 4)
        assertEquals("kept", json(client(), 4))
        assertEquals(0, requests)
    }

    @Test
    fun aPageOfAnotherRevisionComesFromTheServer() {
        store.store("kept".toByteArray(), server, file.id, "page-1", 4)
        body = "fresh"
        assertEquals("fresh", json(client(), 5))
        assertEquals(1, requests)
    }

    @Test
    fun withoutANetworkTheKeptPageAnswersAtOnce() {
        store.store("kept".toByteArray(), server, file.id, "page-1", 4)
        assertEquals("kept", json(client(online = false), 5))
        assertEquals(0, requests)
    }

    @Test
    fun withoutAConnectionTheKeptPageAnswers() {
        store.store("kept".toByteArray(), server, file.id, "page-1", 4)
        failure = ConnectException("refused")
        assertEquals("kept", json(client(), 5))
    }

    @Test
    fun withoutAConnectionAFileNotKeptFails() {
        failure = ConnectException("refused")
        assertFailsWith<ConnectException> { json(client(), 5) }
    }

    @Test
    fun aServerErrorIsNotAnsweredFromTheCopy() {
        store.store("kept".toByteArray(), server, file.id, "page-1", 4)
        failure = IOException("stream was reset: PROTOCOL_ERROR")
        assertFailsWith<IOException> { json(client(), 5) }
    }

    private companion object {
        const val VERSION = 3
    }
}
