package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.FileVersion
import io.github.girafic.viewerforpenpot.model.VersionComparison
import io.github.girafic.viewerforpenpot.model.VersionComparison.Change
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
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
        assertEquals(setOf("Home", "Profile", "Checkout"), version.pages[0].boards.map { it.name }.toSet())
        assertNotNull(version.pageJSON["page-1"])
        assertEquals(3, version.fingerprints["page-1"]?.size)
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
}
