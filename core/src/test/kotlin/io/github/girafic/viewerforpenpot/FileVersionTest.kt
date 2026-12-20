package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.FileVersion
import io.github.girafic.viewerforpenpot.model.VersionCompareLayout
import io.github.girafic.viewerforpenpot.model.VersionComparison
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.model.VersionComparison.Change
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the iOS app's `FileVersionTests`: a version and its boards against the file now. */
class FileVersionTest {
    private val root = "00000000-0000-0000-0000-000000000000"

    /** A page with boards "Home" (a rect in it), "Profile", "Checkout" and "Onboarding" as listed. */
    private fun page(homeColor: String, boards: List<String>): String {
        val all = mapOf(
            "home" to """
                "home": {"id": "home", "name": "Home", "type": "frame", "parentId": "$root",
                  "frameId": "$root", "shapes": ["hero"],
                  "selrect": {"x": 0, "y": 0, "width": 390, "height": 844}},
                "hero": {"id": "hero", "name": "Hero", "type": "rect", "parentId": "home", "frameId": "home",
                  "fills": [{"fillColor": "$homeColor", "fillOpacity": 1}],
                  "selrect": {"x": 24, "y": 80, "width": 342, "height": 240}}
            """,
            "profile" to """
                "profile": {"id": "profile", "name": "Profile", "type": "frame", "parentId": "$root",
                  "frameId": "$root", "shapes": [], "selrect": {"x": 460, "y": 0, "width": 390, "height": 844}}
            """,
            "checkout" to """
                "checkout": {"id": "checkout", "name": "Checkout", "type": "frame", "parentId": "$root",
                  "frameId": "$root", "shapes": [], "selrect": {"x": 920, "y": 0, "width": 390, "height": 844}}
            """,
            "onboarding" to """
                "onboarding": {"id": "onboarding", "name": "Onboarding", "type": "frame", "parentId": "$root",
                  "frameId": "$root", "shapes": [], "selrect": {"x": 1380, "y": 0, "width": 390, "height": 844}}
            """,
        )
        return """
            {"id": "page-1", "name": "Screens", "objects": {
              "$root": {"id": "$root", "type": "frame", "parentId": "$root", "shapes": [${boards.joinToString { "\"$it\"" }}]},
              ${boards.mapNotNull { all[it] }.joinToString(",")}
            }}
        """
    }

    private val snapshot get() = """
        {"id": "file-1", "name": "App", "revn": 3,
         "data": {"pages": ["page-1"], "pagesIndex": {"page-1": ${page("#FF6FE0", listOf("home", "profile", "checkout"))}}}}
    """.toByteArray()

    @Test
    fun readsTheVersionsPagesAndBoards() {
        val version = FileVersion.read("snap-1", snapshot)
        assertEquals("snap-1", version.id)
        assertEquals("file-1", version.fileID)
        assertEquals(listOf("Screens"), version.pages.map { it.name })
        assertEquals(setOf("Home", "Profile", "Checkout"), version.summary("page-1")?.boards?.map { it.name }?.toSet())
        assertNotNull(version.pageJSON("page-1"))
        assertEquals(3, version.fingerprints("page-1").size)
        assertNull(version.pageJSON("page-2"))
    }

    /**
     * The version is walked, not parsed: the pages in `pages`' order with their names (escapes
     * and all), pointers left out, each page's JSON exactly the page.
     */
    @Test
    fun findsThePagesWithoutParsingTheFile() {
        val tricky = """{"id": "p2", "name": "Caf\u00e9 \"Linde\" {draft}", "objects": {"a": {"name": "}]\\", "n": -1.5e3, "ok": true, "x": null, "shapes": []}}}"""
        val json = """
            {"name": "File", "revn": 9, "data": {"options": {"x": [1, {"y": "]"}]},
              "pagesIndex": {"p1": ${page("#FF6FE0", listOf("home"))},
                             "p2": $tricky,
                             "p3": ["fragment-1", {"id": "p3"}]},
              "pages": ["p2", "p1", "p3"]},
             "id": "file-9"}
        """.toByteArray()
        val version = FileVersion.read("snap-9", json)
        assertEquals("file-9", version.fileID)
        assertEquals(listOf(FileVersion.Page("p2", "Café \"Linde\" {draft}"), FileVersion.Page("p1", "Screens")), version.pages)
        assertEquals(PenpotJson.parseToJsonElement(tricky), PenpotJson.parseToJsonElement(version.pageJSON("p2")!!.toString(Charsets.UTF_8)))
        assertNull(version.pageJSON("p3"))
    }

    @Test
    fun aBrokenVersionIsAnInvalidResponse() {
        for (json in listOf("", "[1]", """{"id": "f", "data": {"pagesIndex": {"p1": {"name": "x""", """{"data": {}}""")) {
            assertFailsWith<PenpotError.InvalidResponse>(json) { FileVersion.read("s", json.toByteArray()) }
        }
    }

    /** Home's rect changed color, Profile stayed, Checkout went, Onboarding came. */
    @Test
    fun comparesTheVersionWithThePageNow() {
        val version = FileVersion.read("snap-1", snapshot)
        val now = page("#7B2DE3", listOf("home", "profile", "onboarding")).toByteArray()
        val comparison = VersionComparison.of(version, "page-1", now)
        assertEquals(Change.Changed, comparison.changes["home"])
        assertEquals(Change.Unchanged, comparison.changes["profile"])
        assertEquals(Change.Deleted, comparison.changes["checkout"])
        assertEquals(listOf("Onboarding"), comparison.added.map { it.name })
        assertEquals("Home", comparison.current["home"]?.name)
    }

    @Test
    fun theSamePageIsUnchanged() {
        val version = FileVersion.read("snap-1", snapshot)
        val same = page("#FF6FE0", listOf("home", "profile", "checkout")).toByteArray()
        val comparison = VersionComparison.of(version, "page-1", same)
        assertEquals(setOf(Change.Unchanged), comparison.changes.values.toSet())
        assertTrue(comparison.added.isEmpty())
    }

    /** A page deleted since: every board of it is deleted. */
    @Test
    fun aPageGoneSinceDeletesItsBoards() {
        val version = FileVersion.read("snap-1", snapshot)
        val comparison = VersionComparison.of(version, "page-1", null)
        assertEquals(setOf(Change.Deleted), comparison.changes.values.toSet())
        assertTrue(comparison.added.isEmpty())
    }

    // Where the compared boards go.

    private fun layout(boardsWidth: Float, boardsHeight: Float, viewWidth: Float, viewHeight: Float) =
        VersionCompareLayout.of(boardsWidth, boardsHeight, viewWidth, viewHeight, isWide = viewWidth >= 600)

    /** A phone's screen: the boards take its width, a tall one scrolls. */
    @Test
    fun comparedBoardsTakeAPhonesWidth() {
        val layout = layout(402f, 874f, 393f, 600f)
        assertEquals(16f, layout.left)
        assertEquals(16f, layout.top)
        assertEquals(361f, layout.width)
        assertEquals(300f, layout.handleY)
    }

    /** A tablet in landscape: a phone's board shows whole and in the middle. */
    @Test
    fun aPhonesBoardShowsWholeOnAWideScreen() {
        val layout = layout(402f, 874f, 1280f, 600f)
        assertEquals(568f, layout.height, 0.01f)
        assertEquals(640f, layout.left + layout.width / 2, 0.01f)
        assertEquals(300f, layout.handleY, 0.01f)
    }

    /** A long page scrolls there, at a phone's width; a wide board sits in the middle. */
    @Test
    fun longAndWideBoardsOnAWideScreen() {
        val long = layout(1080f, 6510f, 1280f, 600f)
        assertEquals(360f, long.width)
        assertEquals(16f, long.top)
        val wide = layout(1920f, 600f, 1280f, 600f)
        assertEquals(1248f, wide.width)
        assertEquals(300f, wide.top + wide.height / 2, 0.01f)
    }

    /** A phone in landscape is too low to show a phone's board whole: it scrolls. */
    @Test
    fun aPhonesBoardScrollsOnAPhoneInLandscape() {
        val layout = layout(402f, 874f, 800f, 220f)
        assertEquals(360f, layout.width)
        assertEquals(110f, layout.handleY)
    }
}
