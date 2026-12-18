package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.FontVariant
import io.github.girafic.viewerforpenpot.model.PenpotLink
import io.github.girafic.viewerforpenpot.model.PenpotLink.Destination
import io.github.girafic.viewerforpenpot.model.PenpotLink.Section
import io.github.girafic.viewerforpenpot.model.PenpotPage
import io.github.girafic.viewerforpenpot.model.SharedFile
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.net.fontVariants
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ported from the iOS app's `PenpotLinkTests` and `SharedFileTests`: Penpot's links in every
 * shape they come in (hash routes before 2.19 and in every comment email, query routes since,
 * Penpot 1's ids in the path), the ways they reach the app, and what a share link opens.
 */
class PenpotLinkTest {
    private fun link(url: String) = assertNotNull(PenpotLink.of(url), url)

    @Test
    fun commentEmail() {
        // `format-comment-url` in the backend: the hash route, still.
        val link = link("https://design.penpot.app/#/workspace?file-id=f1&page-id=p1&team-id=t1&comment-id=c1")
        assertEquals(Destination.Workspace, link.destination)
        assertEquals("https://design.penpot.app", link.server)
        assertEquals("t1", link.teamID)
        assertEquals("f1", link.fileID)
        assertEquals("p1", link.pageID)
        assertEquals("c1", link.commentID)
        assertEquals("design.penpot.app", link.serverLabel)
    }

    @Test
    fun queryRouteWithBoards() {
        // 2.19+, "Copy link" with two boards selected: one `board-id` each.
        val link = link("https://design.penpot.app/?screen=workspace&team-id=t1&file-id=f1&page-id=p1&board-id=b1&board-id=b2")
        assertEquals(Destination.Workspace, link.destination)
        assertEquals(listOf("b1", "b2"), link.boardIDs)
        assertEquals("https://design.penpot.app", link.server)
    }

    @Test
    fun penpotOnePaths() {
        val workspace = link("https://penpot.example.com/#/workspace/pr1/f1?page-id=p1")
        assertEquals("pr1", workspace.projectID)
        assertEquals("f1", workspace.fileID)
        assertEquals("p1", workspace.pageID)

        val view = link("https://penpot.example.com/#/view/f1/p1/3?token=x")
        assertEquals(Destination.Viewer(Section.Interactions), view.destination)
        assertEquals("f1", view.fileID)
        assertEquals("p1", view.pageID)
        assertEquals(3, view.index)

        val dashboard = link("https://penpot.example.com/#/dashboard/team/t1/projects/pr1")
        assertEquals(Destination.Dashboard, dashboard.destination)
        assertEquals("t1", dashboard.teamID)
        assertEquals("pr1", dashboard.projectID)
    }

    @Test
    fun viewMode() {
        val share = link("http://localhost:3450/#/view?file-id=f1&page-id=p1&section=inspect&index=2&share-id=s1")
        assertEquals(Destination.Viewer(Section.Inspect), share.destination)
        assertEquals(2, share.index)
        assertEquals("s1", share.shareID)
        assertEquals("http://localhost:3450", share.server)
        assertEquals("localhost:3450", share.serverLabel)

        val frame = link("https://design.penpot.app/?screen=viewer&file-id=f1&page-id=p1&section=comments&frame-id=b1")
        assertEquals(Destination.Viewer(Section.Comments), frame.destination)
        assertEquals("b1", frame.frameID)
    }

    @Test
    fun dashboard() {
        assertEquals("t1", link("https://design.penpot.app/#/dashboard/recent?team-id=t1").teamID)
        val files = link("https://design.penpot.app/?screen=dashboard-files&team-id=t1&project-id=pr1")
        assertEquals(Destination.Dashboard, files.destination)
        assertEquals("pr1", files.projectID)
        assertNull(files.fileID)
    }

    @Test
    fun serverUnderAPath() {
        assertEquals("https://example.com/penpot", link("https://example.com/penpot/#/workspace?file-id=f1").server)
    }

    @Test
    fun notPenpotLinks() {
        for (url in listOf(
            "https://design.penpot.app/", // no route
            "https://design.penpot.app/#/workspace?team-id=t1", // the editor, but no file
            "https://design.penpot.app/#/auth/login",
            "https://design.penpot.app/#?template=x",
            "https://example.com/page?id=1",
            "mailto:someone@example.com",
        )) {
            assertNull(PenpotLink.of(url), url)
        }
    }

    @Test
    fun appScheme() {
        val link = assertNotNull(PenpotLink.ofAppURL("viewerforpenpot://open?url=https%3A%2F%2Fdesign.penpot.app%2F%23%2Fworkspace%3Ffile-id%3Df1%26team-id%3Dt1"))
        assertEquals("f1", link.fileID)
        assertEquals("t1", link.teamID)
        assertNull(PenpotLink.ofAppURL("https://design.penpot.app/#/workspace?file-id=f1"))
    }

    /** What another app hands the app: the whole link, its own query and route intact (the view mode's `&`s, a hash route's `#`). */
    @Test
    fun appURLCarriesTheWholeLink() {
        for (url in listOf(
            "https://design.penpot.app/?screen=viewer&file-id=f1&page-id=p1&index=2&share-id=s1",
            "https://design.penpot.app/#/workspace?team-id=t1&file-id=f1&page-id=p1&board-id=b1&board-id=b2",
        )) {
            val link = link(url)
            assertTrue(link.appURL.startsWith("${PenpotLink.APP_SCHEME}://open?url="))
            assertEquals(link, PenpotLink.ofAppURL(link.appURL))
        }
    }

    @Test
    fun linkInText() {
        val text = "Have a look: https://design.penpot.app/#/workspace?file-id=f1&team-id=t1&page-id=p1 thanks!"
        assertEquals("p1", assertNotNull(PenpotLink.ofText(text)).pageID)
        // Punctuation after a link isn't part of it.
        assertEquals("p1", assertNotNull(PenpotLink.ofText("(https://design.penpot.app/#/workspace?file-id=f1&page-id=p1).")).pageID)
        assertEquals("f1", assertNotNull(PenpotLink.ofText("  design.penpot.app/#/workspace?file-id=f1\n")).fileID)
        assertNull(PenpotLink.ofText("no link here"))
    }

    // A share link's bundle.

    /**
     * A bundle as Penpot sends one for a share link of two of a file's pages: the server
     * leaves the third out; one page inline, one as a fragment pointer.
     */
    private val bundle = """
    {
      "permissions": {"type": "share-link", "canRead": true, "pages": ["p2", "p1"],
                      "isLogged": false, "whoComment": "team", "whoInspect": "team", "inTeam": false},
      "file": {
        "id": "file-1", "name": "Deck", "revn": 42, "projectId": "proj-1",
        "data": {
          "id": "file-1",
          "pages": ["p1", "p2"],
          "pagesIndex": {
            "p1": {"id": "p1", "name": "Intro", "background": "#101010",
                   "objects": {"00000000-0000-0000-0000-000000000000":
                                 {"id": "00000000-0000-0000-0000-000000000000", "type": "frame", "shapes": ["b1"]},
                               "b1": {"id": "b1", "name": "Cover", "type": "frame",
                                      "parentId": "00000000-0000-0000-0000-000000000000",
                                      "frameId": "00000000-0000-0000-0000-000000000000",
                                      "selrect": {"x": 0, "y": 0, "width": 1920, "height": 1080,
                                                  "x1": 0, "y1": 0, "x2": 1920, "y2": 1080}}}},
            "p2": ["fragment-9", {"created-at": "2026-11-03T06:00:24Z"}]
          }
        }
      },
      "project": {"id": "proj-1", "name": "Drafts", "teamId": "team-1"},
      "fonts": [{"id": "v1", "teamId": "team-1", "fontId": "font-1", "fontFamily": "Brand Sans",
                 "fontWeight": 400, "fontStyle": "normal", "woff1FileId": "media-1"}],
      "shareLinks": [], "libraries": [], "users": [], "profiles": []
    }
    """.trimIndent()

    private fun sharedFile() = SharedFile(bundle.toByteArray(), "share-1")

    private fun json(text: String) = PenpotJson.parseToJsonElement(text) as JsonObject

    @Test
    fun readsTheBundle() {
        val file = sharedFile()
        assertEquals("file-1", file.fileID)
        assertEquals("Deck", file.name)
        assertEquals(42, file.revision)
        // The file carries no team id in a bundle: it is the project's.
        assertEquals("team-1", file.teamID)
        assertEquals(listOf("Brand Sans"), file.fonts.map(FontVariant::fontFamily))
        assertEquals("media-1", file.fonts.first().woff1FileId)
        assertEquals(mapOf("p2" to "fragment-9"), file.pointerPages)
        // Only pages there is something of to show, until the pointer is fetched.
        assertEquals(listOf("p1" to "Intro"), file.pages)
    }

    /** The renderer reads a page's JSON as `get-page` sends it, the player decodes it. */
    @Test
    fun pageJSONIsThePage() {
        val data = assertNotNull(sharedFile().pageJSON("p1"))
        val page = PenpotPage.decode(PenpotJson.parseToJsonElement(data.toString(Charsets.UTF_8)))
        assertEquals("Intro", page.name)
        assertEquals("#101010", page.background)
        assertEquals(listOf("b1"), page.viewerFrameIDs())
        PenpotSVG.Page(data, "https://design.penpot.app")
    }

    /** A fetched pointer page takes its place in the file's order, with its name. */
    @Test
    fun resolvedPointerPageJoinsInOrder() {
        val file = sharedFile()
        file.resolve("p2", json("""{"id": "p2", "name": "Outro", "objects": {}}"""))
        assertEquals(listOf("Intro", "Outro"), file.pages.map { it.second })
        // Only the pointers the bundle had: no page sneaks in.
        file.resolve("p3", json("""{"id": "p3", "name": "Secret", "objects": {}}"""))
        assertEquals(listOf("p1", "p2"), file.pages.map { it.first })
    }

    @Test
    fun pointerObjectAndMissingPages() {
        val bundle = """
        {"file": {"id": "f", "name": "F", "teamId": "t",
                  "data": {"pages": ["a", "gone"],
                           "pagesIndex": {"a": {"type": "pointer", "id": "frag-a"}}}}}
        """
        val file = SharedFile(bundle.toByteArray(), "s")
        assertEquals("t", file.teamID)
        assertEquals(mapOf("a" to "frag-a"), file.pointerPages)
        assertTrue(file.pages.isEmpty())
        assertFailsWith<PenpotError> { SharedFile("""{"type": "not-found"}""".toByteArray(), "s") }
    }

    /** Pages and fonts come from the file, never from the server, which wants a session. */
    @Test
    fun clientServesTheSharedFile() = runBlocking {
        val client = PenpotClient("https://design.penpot.app".toHttpUrl(), OkHttpClient(), shared = sharedFile())
        assertEquals("Intro", client.page("file-1", "p1").name)
        assertEquals(listOf("v1"), client.fontVariants("team-1").map(FontVariant::id))
        val missing = assertFailsWith<PenpotError.Server> { client.pageJSON("file-1", "p3") }
        assertEquals(404, missing.status)
    }

    /** A recent file's launcher shortcut: the file's workspace link, through the app's URL scheme. */
    @Test
    fun fileLinkForAShortcut() {
        val link = assertNotNull(PenpotLink.file("http://localhost:3450/", "file-1", "team-1"))
        assertEquals("http://localhost:3450", link.server)
        assertEquals(PenpotLink.Destination.Workspace, link.destination)
        assertEquals("file-1", link.fileID)
        assertEquals("team-1", link.teamID)
        val opened = assertNotNull(PenpotLink.ofAppURL(link.appURL))
        assertEquals(link.fileID, opened.fileID)
        assertEquals(link.teamID, opened.teamID)
        assertEquals(link.server, opened.server)
        // Without a team the link still names the file.
        assertEquals("file-1", PenpotLink.file("https://design.penpot.app", "file-1", null)?.fileID)
    }
}
