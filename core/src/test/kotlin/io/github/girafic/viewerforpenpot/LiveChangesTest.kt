package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.net.LivePage
import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.net.PenpotNotifications
import io.github.girafic.viewerforpenpot.net.jsonOf
import io.github.girafic.viewerforpenpot.svg.JSON
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import io.github.girafic.viewerforpenpot.model.PenpotPage
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the iOS app's `LiveAndInspectTests` (the websocket and the changed boards). */
class LiveChangesTest {
    private val root = PenpotSVG.ROOT_ID

    @Test
    fun socketURLFollowsTheServerScheme() {
        assertEquals("wss://design.penpot.app/ws/notifications?session-id=s1",
            PenpotNotifications.socketURL("https://design.penpot.app".toHttpUrl(), "s1"))
        assertEquals("ws://localhost:3450/ws/notifications?session-id=s1",
            PenpotNotifications.socketURL("http://localhost:3450/".toHttpUrl(), "s1"))
    }

    @Test
    fun subscribeMessageIsVerboseTransit() {
        val text = PenpotNotifications.encode(keywords = mapOf("type" to "subscribe-file"), uuids = mapOf("file-id" to "f1"))
        assertEquals(PenpotJson.parseToJsonElement("""{"~:type": "~:subscribe-file", "~:file-id": "~uf1"}"""), PenpotJson.parseToJsonElement(text))
    }

    /** A `file-change` as the server writes it (`json-verbose`): tagged shapes, uuid keys, escaped strings. */
    @Test
    fun fileChangeNamesPagesAndShapes() {
        val message = """
            {"~:type":"~:file-change","~:file-id":"~uf1","~:session-id":"~us2","~:revn":42,
             "~:changes":[
               {"~:type":"~:mod-obj","~:page-id":"~up1","~:id":"~ushape","~:operations":[]},
               {"~:type":"~:add-obj","~:page-id":"~up1","~:id":"~unew","~:parent-id":"~uboard",
                "~:frame-id":"~uboard","~:obj":{"~#shape":{"~:name":"~~tilde","~:type":"~:rect"}}},
               {"~:type":"~:mov-objects","~:page-id":"~up2","~:parent-id":"~ugroup","~:shapes":["~ua","~ub"]}
             ]}
        """
        val change = assertIs<PenpotNotifications.Event.FileChange>(PenpotNotifications.event(message, "f1"))
        assertEquals(42, change.revn)
        assertEquals(setOf("p1", "p2"), change.pageIDs)
        assertEquals(setOf("shape", "new", "board", "group", "a", "b"), change.objectIDs)
        assertFalse(change.pagesChanged)
    }

    @Test
    fun pageChangesAskForTheWholeFile() {
        val message = """{"~:type":"~:file-change","~:file-id":"~uf1","~:revn":3,"~:changes":[{"~:type":"~:add-page","~:id":"~up9","~:name":"New"}]}"""
        val change = assertIs<PenpotNotifications.Event.FileChange>(PenpotNotifications.event(message, "f1"))
        assertTrue(change.pagesChanged)
        assertEquals(setOf("p9"), change.pageIDs)
    }

    @Test
    fun presenceAndOtherFiles() {
        val join = """{"~:type":"~:join-file","~:file-id":"~uf1","~:session-id":"~us2","~:profile-id":"~uu2"}"""
        assertEquals(PenpotNotifications.Event.Present("s2", "u2"), PenpotNotifications.event(join, "f1"))
        val leave = """{"~:type":"~:disconnect","~:profile-id":"~uu2","~:session-id":"~us2"}"""
        assertEquals(PenpotNotifications.Event.Left("s2"), PenpotNotifications.event(leave, "f1"))
        assertNull(PenpotNotifications.event(join, "other"))
        assertNull(PenpotNotifications.event("""{"~:type":"~:pointer-update","~:file-id":"~uf1"}""", "f1"))
        // A pointer as Penpot's workspace sends it (`send-pointer-update`), the server adding who.
        val pointer = """{"~:type":"~:pointer-update","~:file-id":"~uf1","~:page-id":"~up1","~:position":{"~:x":120.5,"~:y":-8},""" +
            """"~:zoom":1,"~:zoom-inverse":1,"~:vbox":{"~:x":0,"~:y":0},"~:session-id":"~us2","~:profile-id":"~uu2"}"""
        assertEquals(PenpotNotifications.Event.Pointer("s2", "u2", "p1", 120.5, -8.0), PenpotNotifications.event(pointer, "f1"))
    }

    /** A `file-change` as a Penpot devenv (2.19) sent it after a fill was changed. */
    @Test
    fun fileChangeFromPenpot() {
        val message = """{"~:type":"~:file-change","~:profile-id":"~u6ef122f5-06d2-8182-8009-02a93e9cab41","~:file-id":"~u6ef122f5-06d2-8182-8009-02a955d542da","~:session-id":"~u58e8e0d6-c157-4cb4-8807-1c486f11f768","~:revn":20,"~:vern":0,"~:changes":[{"~:type":"~:mod-obj","~:page-id":"~u43a47cf1-669c-80f7-8004-18ac29b8f1f4","~:id":"~u43a47cf1-669c-80f7-8004-18ac2dc275aa","~:operations":[{"~:type":"~:set","~:attr":"~:fills","~:val":[{"~:fill-color":"#ff3366","~:fill-opacity":1}]}]}],"~:topic":"~u6ef122f5-06d2-8182-8009-02a955d542da"}"""
        val change = assertIs<PenpotNotifications.Event.FileChange>(PenpotNotifications.event(message, "6ef122f5-06d2-8182-8009-02a955d542da"))
        assertEquals(20, change.revn)
        assertEquals(setOf("43a47cf1-669c-80f7-8004-18ac29b8f1f4"), change.pageIDs)
        assertEquals(setOf("43a47cf1-669c-80f7-8004-18ac2dc275aa"), change.objectIDs)
        assertFalse(change.pagesChanged)
        assertEquals("6ef122f5-06d2-8182-8009-02a93e9cab41", change.profileID)
    }

    private fun changedBoard(id: String, name: String) =
        io.github.girafic.viewerforpenpot.model.Board(id, "p1", name, io.github.girafic.viewerforpenpot.model.Selrect(0.0, 0.0, 390.0, 844.0))

    /**
     * One person's changes to one page within five minutes are one entry, which moves up;
     * another person, another page or a later change is a new one.
     */
    @Test
    fun changesMergeByPersonPageAndTime() {
        val record = io.github.girafic.viewerforpenpot.model.LiveChanges::record
        val boards = io.github.girafic.viewerforpenpot.model.LiveChange.Kind.Boards
        val restored = io.github.girafic.viewerforpenpot.model.LiveChange.Kind.Restored
        val window = io.github.girafic.viewerforpenpot.model.LiveChanges.WINDOW
        val start = 1_000_000_000L
        var changes = record(emptyList(), boards, setOf("u1"), "p1", "Screens", listOf(changedBoard("a", "Home")), start)
        changes = record(changes, boards, setOf("u2"), "p1", "Screens", listOf(changedBoard("b", "Cart")), start + 10_000)
        changes = record(changes, boards, setOf("u1"), "p1", "Screens",
            listOf(changedBoard("b", "Cart"), changedBoard("a", "Home 2")), start + 60_000)
        assertEquals(2, changes.size)
        assertEquals(listOf("u1"), changes[0].profileIDs)
        assertEquals(listOf("Home 2", "Cart"), changes[0].boards.map { it.name })
        assertEquals(start + 60_000, changes[0].at)
        assertEquals(listOf("u2"), changes[1].profileIDs)

        changes = record(changes, boards, setOf("u1"), "p1", "Screens", listOf(changedBoard("c", "Detail")), start + 60_000 + window)
        changes = record(changes, boards, setOf("u1"), "p2", "Other", emptyList(), start + 61_000 + window)
        changes = record(changes, restored, emptySet(), null, null, emptyList(), start + 62_000 + window)
        changes = record(changes, restored, emptySet(), null, null, emptyList(), start + 63_000 + window)
        assertEquals(listOf(restored, restored, boards, boards, boards, boards), changes.map { it.kind })
        assertEquals("Other", changes[2].pageName)
        assertEquals(listOf("Detail"), changes[3].boards.map { it.name })
    }

    /** A change names shapes; their root boards are the changed ones. A shape that is gone names no board. */
    @Test
    fun changedShapesNameTheirBoards() {
        val objects = linkedMapOf<String, Any?>(
            root to mapOf("id" to root, "type" to "frame", "parentId" to root, "shapes" to listOf("a", "b")),
            "a" to mapOf("id" to "a", "type" to "frame", "name" to "A", "parentId" to root, "frameId" to root, "shapes" to listOf("g"),
                "selrect" to mapOf("x" to 0, "y" to 0, "width" to 10, "height" to 10)),
            "g" to mapOf("id" to "g", "type" to "group", "parentId" to "a", "frameId" to "a", "shapes" to listOf("r")),
            "r" to mapOf("id" to "r", "type" to "rect", "parentId" to "g", "frameId" to "a"),
            "b" to mapOf("id" to "b", "type" to "frame", "name" to "B", "parentId" to root, "frameId" to root, "shapes" to emptyList<String>(),
                "selrect" to mapOf("x" to 20, "y" to 0, "width" to 10, "height" to 10)),
        )
        val json = jsonOf(mapOf("id" to "p", "name" to "Page", "objects" to objects))
        val summary = PenpotPageSummary.of("p", PenpotPage.decode(json))
        @Suppress("UNCHECKED_CAST")
        val plain = PenpotSVG.Page(json.toString().toByteArray(), "https://penpot.test").objects
        val state = LivePage.read(summary, plain, "p", setOf("r", "p"))
        assertEquals(setOf("a"), state.touched)
        assertFalse(state.lostShapes)
        assertEquals(setOf("a", "b"), state.fingerprints.keys)
        assertTrue(LivePage.read(summary, plain, "p", setOf("gone")).lostShapes)
    }

    @Test
    fun fingerprintsChangeOnlyWithTheirBoard() {
        val objects = mutableMapOf<String, JSON>(
            "a" to mapOf("id" to "a", "type" to "frame", "shapes" to listOf("a1")),
            "a1" to mapOf("id" to "a1", "type" to "rect", "fills" to listOf(mapOf("fillColor" to "#ff0000"))),
            "b" to mapOf("id" to "b", "type" to "frame", "shapes" to emptyList<String>()),
        )
        val before = LivePage.fingerprints(listOf("a", "b"), objects)
        objects["a1"] = mapOf("id" to "a1", "type" to "rect", "fills" to listOf(mapOf("fillColor" to "#00ff00")))
        val after = LivePage.fingerprints(listOf("a", "b"), objects)
        assertNotEquals(before["a"], after["a"])
        assertEquals(before["b"], after["b"])
    }
}
