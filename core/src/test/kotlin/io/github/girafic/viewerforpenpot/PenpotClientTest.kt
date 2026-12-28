package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.ServerMessage
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The transport: methods, params, status handling, the ETag path, mention retries. */
class PenpotClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: PenpotClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = PenpotClient(server.url("/"), OkHttpClient(), "penpot-android/test")
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun respond(status: Int = 200, body: String = "", headers: Map<String, String> = emptyMap()) {
        server.enqueue(MockResponse.Builder().code(status).body(body).apply {
            headers.forEach { (name, value) -> addHeader(name, value) }
        }.build())
    }

    // `get-*` commands are GETs with params in the query; anything else is a POST (or 405).
    @Test
    fun queriesAreGetsAndMutationsArePosts() = runTest {
        respond(body = """[{"id": "t1", "name": "Team"}]""")
        val teams = client.teams()
        assertEquals("Team", teams.single().name)
        val get = server.takeRequest()
        assertEquals("GET", get.method)
        assertEquals("/api/rpc/command/get-teams", get.url.encodedPath)
        assertEquals("penpot-android/test", get.headers["x-client"])

        respond(body = "")
        client.setThreadResolved("thread-1", true)
        val post = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("/api/rpc/command/update-comment-thread", post.url.encodedPath)
        assertEquals("""{"id":"thread-1","is-resolved":true}""", post.body?.utf8())
    }

    @Test
    fun paramsAreKebabCaseInTheQuery() = runTest {
        respond(body = "[]")
        client.projectFiles("project-1")
        assertEquals("project-1", server.takeRequest().url.queryParameter("project-id"))
    }

    // An HTML 403 is Cloudflare's challenge, never "logged out"; one with a JSON code is real.
    @Test
    fun forbiddenIsCloudflareUnlessTheBodyHasACode() = runTest {
        respond(403, "<html>Just a moment…</html>")
        assertIs<PenpotError.Forbidden>(assertFailsWith<PenpotError> { client.teams() })

        respond(403, """{"type": "restriction", "code": "registration-disabled"}""")
        val error = assertFailsWith<PenpotError.Server> { client.teams() }
        assertEquals("registration-disabled", error.serverErrorCode)

        respond(401)
        assertIs<PenpotError.Unauthorized>(assertFailsWith<PenpotError> { client.teams() })
    }

    @Test
    fun anUnchangedFileAnswers304() = runTest {
        respond(304)
        val result = client.fileOutline("file-1", ifNoneMatch = "\"etag-1\"")
        assertIs<PenpotClient.FileOutlineResult.NotModified>(result)
        assertEquals("\"etag-1\"", server.takeRequest().headers["If-None-Match"])
    }

    @Test
    fun aLoadedFileCarriesItsETag() = runTest {
        respond(body = """{"id": "file-1", "name": "Café", "revn": 4, "data": {"pages": [], "pagesIndex": {}}}""",
            headers = mapOf("ETag" to "\"etag-2\""))
        val result = assertIs<PenpotClient.FileOutlineResult.Loaded>(client.fileOutline("file-1"))
        assertEquals("\"etag-2\"", result.etag)
        assertEquals(4, result.outline.revision)
        assertEquals("Café", result.outline.name)
    }

    // A page the stream can't read (a pointer as an array) gets the file again, read whole.
    @Test
    fun aPointerPageIsReadWhole() = runTest {
        val root = "00000000-0000-0000-0000-000000000000"
        val file = """{"id": "file-1", "name": "F", "revn": 2, "data": {"pages": ["p1"], "pagesIndex": {"p1": ["fragment-1", {}]}}}"""
        respond(body = file, headers = mapOf("ETag" to "\"etag-1\""))
        respond(body = file, headers = mapOf("ETag" to "\"etag-1\""))
        respond(body = """{"data": {"id": "p1", "name": "Page", "objects": {"$root": {"type": "frame"},
            "b": {"type": "frame", "name": "B", "parentId": "$root", "frameId": "$root",
                  "selrect": {"x": 0, "y": 0, "width": 1, "height": 1}}}}}""")
        val result = assertIs<PenpotClient.FileOutlineResult.Loaded>(client.fileOutline("file-1", ifNoneMatch = "\"etag-0\""))
        assertEquals(listOf("B"), result.outline.pages.single().boards.map { it.name })
        assertEquals("\"etag-1\"", result.etag)
        assertEquals("\"etag-0\"", server.takeRequest().headers["If-None-Match"])
        assertNull(server.takeRequest().headers["If-None-Match"], "The second read asks for the file whatever its ETag.")
        assertEquals("/api/rpc/command/get-file-fragment", server.takeRequest().url.encodedPath)
    }

    // A server before 2.7 rejects `mentions`: the comment goes again without them.
    @Test
    fun mentionsAreDroppedOnceOnA400() = runTest {
        val id = "5f1c6c1e-3d1b-4a59-9a1e-2b1f8f0c8a11"
        respond(400, """{"type": "validation", "code": "params-validation"}""")
        respond(body = """{"id": "c1", "content": "hi"}""")
        val comment = client.createComment("thread-1", "hi @[Ann]($id)")
        assertEquals("c1", comment.id)
        assertTrue(server.takeRequest().body!!.utf8().contains("\"mentions\":[\"$id\"]"))
        assertTrue(!server.takeRequest().body!!.utf8().contains("mentions"))
    }

    @Test
    fun aNewThreadSendsItsPositionAndFrame() = runTest {
        respond(body = """{"id": "t1"}""")
        client.createCommentThread("f", "p", "fr", Point(1.5, 2.0), "hello")
        val body = server.takeRequest().body!!.utf8()
        assertTrue(body.contains(""""frame-id":"fr""""))
        assertTrue(body.contains(""""position":{"x":1.5,"y":2.0}"""))
    }

    @Test
    fun anEmptyBodyDecodesForMutationsThatSendNone() = runTest {
        respond(body = "")
        client.markThreadsRead(listOf("a", "b"))
        assertEquals("""{"threads":["a","b"]}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun oneTeamFailingLeavesTheOthersUnread() = runTest {
        server.close()
        server = MockWebServer().apply {
            dispatcher = object : mockwebserver3.Dispatcher() {
                override fun dispatch(request: mockwebserver3.RecordedRequest): MockResponse =
                    if (request.url.queryParameter("team-id") == "bad") {
                        MockResponse.Builder().code(500).build()
                    } else {
                        MockResponse.Builder().body(
                            """[{"id": "old", "modifiedAt": "2026-01-01T00:00:00Z"}, {"id": "new", "modifiedAt": "2026-06-01T00:00:00Z"}]""",
                        ).build()
                    }
            }
            start()
        }
        client = PenpotClient(server.url("/"), OkHttpClient())
        val teams = listOf(
            io.github.girafic.viewerforpenpot.model.Team("good", "Good"),
            io.github.girafic.viewerforpenpot.model.Team("bad", "Bad"),
        )
        assertEquals(listOf("new", "old"), client.unreadCommentThreads(teams).map { it.id })
        assertFailsWith<PenpotError.Server> { client.unreadCommentThreads(teams.drop(1)) }
    }

    @Test
    fun serverMessagesAreRead() {
        assertEquals(ServerMessage.WeakPassword(tooCommon = true),
            PenpotError.Server(400, """{"code": "weak-password", "details": ["errors.weak-password.in-dictionary"]}""").serverMessage)
        assertEquals(ServerMessage.AdminConsoleUnavailable,
            PenpotError.Server(503, """{"type": "nitrate-unavailable"}""").serverMessage)
        assertEquals(ServerMessage.AccountLocked(minutes = 3),
            PenpotError.Server(429, """{"code": "account-locked", "ttl": 121}""").serverMessage)
        // A failed login, as Penpot's login form words it.
        assertEquals(ServerMessage.WrongCredentials,
            PenpotError.Server(400, """{"type": "validation", "code": "wrong-credentials"}""").serverMessage)
        // An account that signs in with Google has no password: that is no wrong password.
        assertEquals(ServerMessage.AccountWithoutPassword,
            PenpotError.Server(400, """{"type": "validation", "code": "account-without-password"}""").serverMessage)
        assertEquals(ServerMessage.ProfileBlocked,
            PenpotError.Server(400, """{"type": "restriction", "code": "profile-blocked"}""").serverMessage)
        assertEquals(ServerMessage.ProfileBlocked,
            PenpotError.Server(400, """{"type": "restriction", "code": "admin-only-profile"}""").serverMessage)
        assertEquals(ServerMessage.Generic(500, "validation"),
            PenpotError.Server(500, """{"~:type": "~:validation"}""").serverMessage)
        assertEquals(ServerMessage.Generic(502, null), PenpotError.Server(502, "").serverMessage)
        // An unknown command on an older server: a type, but no code.
        assertTrue(PenpotError.Server(404, """{"type": "not-found"}""").isUnknownCommand)
        assertTrue(!PenpotError.Server(404, """{"type": "not-found", "code": "object-not-found"}""").isUnknownCommand)
        assertNull(PenpotError.Forbidden.serverErrorCode)
    }
}
