package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.Favorite
import io.github.girafic.viewerforpenpot.model.FavoritesStore
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.model.PenpotLink
import io.github.girafic.viewerforpenpot.model.Selrect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The files and boards kept at hand (the iOS app's `FavoritesTests`). */
class FavoritesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun file(id: String, name: String) = FileListItem(id, name, "p", "t")
    private fun board(id: String, name: String, x: Double = 0.0) = Board(id, "page", name, Selrect(x, 0.0, 390.0, 844.0))

    @Test
    fun addRemoveNewestFirst() {
        val store = FavoritesStore(folder.root)
        store.toggle("a", file("f1", "Plants"), now = "1")
        store.toggle("a", file("f1", "Plants"), board("b1", "Home"), now = "2")
        assertEquals(listOf("f1/b1", "f1"), store.list("a").map { it.id })
        assertTrue(store.contains("a", "f1"))
        assertTrue(store.contains("a", "f1", "b1"))
        assertFalse("each account has its own", store.contains("other", "f1"))
        store.toggle("a", file("f1", "Plants"), now = "3")
        assertEquals(listOf("f1/b1"), store.list("a").map { it.id })
    }

    /** Kept on the device: a new start reads them again. */
    @Test
    fun keptAcrossLaunches() {
        FavoritesStore(folder.root).toggle("a", file("f1", "Plants"), board("b1", "Home"), now = "1")
        val again = FavoritesStore(folder.root).list("a")
        assertEquals("Home", again.first().board?.name)
        assertEquals("Plants", again.first().file.name)
    }

    /** The file opened takes its favorites' names and boards as they are now. */
    @Test
    fun refreshTakesNewNames() {
        val store = FavoritesStore(folder.root)
        store.toggle("a", file("f1", "Plants"), board("b1", "Home"), now = "1")
        assertTrue(store.refresh("a", "f1", "Plants app", listOf(board("b1", "Start", x = 40.0))))
        val item = FavoritesStore(folder.root).list("a").first()
        assertEquals("Plants app", item.file.name)
        assertEquals("Start", item.board?.name)
        assertEquals(40.0, item.board!!.selrect.x, 0.0)
        assertFalse("nothing new", store.refresh("a", "f1", "Plants app", listOf(board("b1", "Start", x = 40.0))))
    }

    /** Logging out deletes them. */
    @Test
    fun forget() {
        val store = FavoritesStore(folder.root)
        store.toggle("a", file("f1", "Plants"), now = "1")
        store.forget("a")
        assertTrue(FavoritesStore(folder.root).list("a").isEmpty())
    }

    /** A board opens in its file through a link to it. */
    @Test
    fun boardLink() {
        val link = PenpotLink.of(Favorite.boardLink("https://design.penpot.app/", file("f1", "Plants"), board("b1", "Home")))!!
        assertEquals("f1", link.fileID)
        assertEquals("page", link.pageID)
        assertEquals(listOf("b1"), link.boardIDs)
        assertEquals("t", link.teamID)
    }
}
