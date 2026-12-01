package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.FileStats
import io.github.girafic.viewerforpenpot.model.PenpotFile
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.model.ProfilesResponse
import io.github.girafic.viewerforpenpot.model.Selrect
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.PenpotJson
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the iOS app's `PenpotDecodingTests`. */
class PenpotDecodingTest {
    private val root = "00000000-0000-0000-0000-000000000000"

    private fun file(json: String) = PenpotFile.decode(PenpotJson.parseToJsonElement(json) as JsonObject)

    // A real `get-file-stats` response (Penpot devenv, the "UI mockup example" template).
    @Test
    fun fileStatsDecodesAndSortsLayerTypes() {
        val json = """
        {"pageCount":3,"updatedAt":"2026-10-09T16:36:23.261887Z",
         "shapeCounts":{"total":1941,"byType":{"rect":339,"text":145,"group":470,"frame":265,
                                               "path":693,"circle":23,"bool":6,"image":0}},
         "fileId":"f40feac7-a962-8164-8008-c3a5901949c3","deletedComponentCount":0,"revn":19,
         "referencedByCount":0,"typographyCount":4,"componentCount":201,"colorCount":7,
         "libraryCount":0}
        """
        val stats = PenpotJson.decodeFromString(FileStats.serializer(), json)
        assertEquals(3, stats.pageCount)
        assertEquals(1941, stats.shapeCounts?.total)
        assertEquals(201, stats.componentCount)
        assertEquals(19, stats.revn)
        // Most frequent first; zero counts dropped.
        assertEquals(listOf("path", "group", "rect", "frame", "text", "circle", "bool"), stats.layerTypes.map { it.first })
        assertEquals(693, stats.layerTypes.first().second)
    }

    @Test
    fun fileStatsToleratesMissingKeys() {
        val stats = PenpotJson.decodeFromString(FileStats.serializer(), """{"pageCount": 1}""")
        assertEquals(1, stats.pageCount)
        assertTrue(stats.layerTypes.isEmpty())
    }

    // Penpot's JSON API returns camelCase keys (fileId, isResolved), not kebab-case.
    @Test
    fun commentThreadDecodesCamelKeys() {
        val json = """
        {"id": "t1", "fileId": "f1", "pageId": "p1", "frameId": "fr1",
         "position": {"x": 10.5, "y": 20.0}, "content": "hello", "isResolved": false,
         "countComments": 2, "countUnreadComments": 1, "ownerId": "o1", "seqn": 3,
         "createdAt": "2024-01-01T00:00:00.000Z"}
        """
        val thread = PenpotJson.decodeFromString(CommentThread.serializer(), json)
        assertEquals("f1", thread.fileId)
        assertEquals("fr1", thread.frameId)
        assertEquals(Point(10.5, 20.0), thread.position)
        assertEquals(false, thread.isResolved)
        assertEquals(1, thread.countUnreadComments)
    }

    // `get-unread-comment-threads` joins the file and the owner onto each thread.
    @Test
    fun unreadCommentThreadDecodesJoinedFileAndOwner() {
        val json = """
        {"pageName": "Design", "teamId": "team-1", "ownerFullname": "Test User", "fileId": "file-1",
         "participants": ["p1"], "content": "Test", "countUnreadComments": 2, "ownerPhotoId": "photo-1",
         "countComments": 3, "modifiedAt": "2026-06-26T11:46:32.296501Z", "pageId": "page-1",
         "id": "thread-1", "fileName": "Plants-app", "seqn": 1, "isResolved": false, "ownerId": "owner-1",
         "position": {"x": 1525.75, "y": 170.19}, "frameId": "frame-1", "projectId": "project-1",
         "createdAt": "2026-06-26T11:46:32.296501Z", "ownerEmail": "owner@example.com"}
        """
        val thread = PenpotJson.decodeFromString(CommentThread.serializer(), json)
        assertEquals("Plants-app", thread.fileName)
        assertEquals("team-1", thread.teamId)
        assertEquals("Test User", thread.ownerFullname)
        assertEquals(listOf("p1"), thread.participants)
        assertEquals(2, thread.unreadCount)
    }

    @Test
    fun oddParticipantsDoNotSinkTheThread() {
        val thread = PenpotJson.decodeFromString(
            CommentThread.serializer(), """{"id": "t1", "participants": {"weird": true}, "mentions": [1, 2]}""",
        )
        assertNull(thread.participants)
        assertNull(thread.mentions)
        assertEquals(0, thread.unreadCount)
    }

    // Object thumbnails are keyed "<file-id>/<page-id>/<frame-id>/frame"; re-keyed by frame id.
    @Test
    fun frameThumbnailsRekeysCompositeKeys() {
        val fid = "40b5cf7c-e089-81bd-8005-45ce0de05bc7"
        val pid = "40b5cf7c-e089-81bd-8005-45ce0de05bc8"
        val frame = "17dd8fce-c39e-804b-8005-c2bc12896b5d"
        val mapped = PenpotClient.frameThumbnails(
            mapOf("$fid/$pid/$frame/frame" to "media-1", "legacy-bare-frame-id" to "media-2"),
        )
        assertEquals("media-1", mapped[frame])
        assertEquals("media-2", mapped["legacy-bare-frame-id"])
    }

    @Test
    fun fileBoardExtraction() {
        val f = file(
            """
            {"id": "file1", "name": "Design", "revn": 7, "data": {"pages": ["page1"], "pagesIndex": {
              "page1": {"id": "page1", "name": "Page 1", "objects": {
                "$root": {"type": "frame", "name": "Root", "parentId": null},
                "board1": {"type": "frame", "name": "Board 1", "parentId": "$root", "frameId": "$root",
                           "selrect": {"x": 0, "y": 0, "width": 100, "height": 200}},
                "rect1": {"type": "rect", "name": "Rect", "parentId": "board1",
                          "selrect": {"x": 1, "y": 1, "width": 2, "height": 2}}}}}}}
            """,
        )
        assertEquals(listOf("board1"), f.boards.map { it.id })
        assertEquals("page1", f.boards.first().pageID)
        assertEquals(Selrect(0.0, 0.0, 100.0, 200.0), f.boards.first().selrect)
        assertEquals(7, f.outline.revision)
    }

    @Test
    fun filePagesPreserveOrderAndBoards() {
        val f = file(
            """
            {"id": "file1", "name": "Design", "revn": 1, "data": {"pages": ["pageB", "pageA"], "pagesIndex": {
              "pageA": {"id": "pageA", "name": "Alpha", "objects": {
                "$root": {"type": "frame", "name": "Root", "parentId": null},
                "a1": {"type": "frame", "name": "A1", "parentId": "$root", "frameId": "$root",
                       "selrect": {"x": 0, "y": 0, "width": 10, "height": 10}}}},
              "pageB": {"id": "pageB", "name": "Beta", "objects": {
                "$root": {"type": "frame", "name": "Root", "parentId": null},
                "b1": {"type": "frame", "name": "B1", "parentId": "$root", "frameId": "$root",
                       "selrect": {"x": 0, "y": 0, "width": 10, "height": 10}},
                "b2": {"type": "frame", "name": "B2", "parentId": "$root", "frameId": "$root",
                       "selrect": {"x": 0, "y": 20, "width": 10, "height": 10}}}}}}}
            """,
        )
        // Pages follow data.pages (pageB before pageA), not map order.
        assertEquals(listOf("Beta", "Alpha"), f.pages.map { it.name })
        assertEquals(2, f.pages.first().boards.size)
        assertEquals(3, f.boards.size)
    }

    // A page whose only content is drawn on the canvas must report it, so the file isn't
    // presented as empty; the self-parented root frame doesn't count itself.
    @Test
    fun looseCanvasShapesCountedWhenNoBoards() {
        val f = file(
            """
            {"id": "file1", "name": "Design", "revn": 1, "data": {"pages": ["page1"], "pagesIndex": {
              "page1": {"id": "page1", "name": "Page 1", "objects": {
                "$root": {"type": "frame", "name": "Root", "parentId": "$root", "frameId": "$root"},
                "rect1": {"type": "rect", "name": "Rect", "parentId": "$root", "frameId": "$root",
                          "selrect": {"x": 0, "y": 0, "width": 5, "height": 5}}}}}}}
            """,
        )
        assertEquals(0, f.boards.size)
        assertEquals(1, f.pages.first().canvasObjectCount)
        assertTrue(f.pages.first().hasContent)
    }

    @Test
    fun pointerPagesAreListedAndAnOddEntryIsSkipped() {
        val f = file(
            """
            {"id": "file1", "name": "Design", "data": {"pages": ["p1", "p2", "p3"], "pagesIndex": {
              "p1": ["fragment-1", {"meta": true}],
              "p2": {"type": "pointer", "id": "fragment-2"},
              "p3": 42}}}
            """,
        )
        assertEquals(mapOf("p1" to "fragment-1", "p2" to "fragment-2"), f.unresolvedPointerPages)
        assertTrue(f.pages.isEmpty())
    }

    @Test
    fun profilesForCommentsDecodeAsMapOrList() {
        val map = ProfilesResponse.byID(PenpotJson.parseToJsonElement("""{"a": {"fullname": "Ann"}, "b": {"id": "b", "email": "b@x"}}"""))
        assertEquals("Ann", map["a"]?.fullname)
        assertEquals("b@x", map["b"]?.email)
        val list = ProfilesResponse.byID(PenpotJson.parseToJsonElement("""[{"id": "c", "fullname": "Cy"}, {"fullname": "no id"}]"""))
        assertEquals(listOf("c"), list.keys.toList())
    }
}
