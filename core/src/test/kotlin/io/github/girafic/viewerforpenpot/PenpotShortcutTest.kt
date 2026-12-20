package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.KeyPress
import io.github.girafic.viewerforpenpot.model.PenpotShortcut
import io.github.girafic.viewerforpenpot.model.boardFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The keyboard shortcuts and what a dragged board is called (the iOS app's `KeyboardAndDragTests`). */
class PenpotShortcutTest {
    private val all = PenpotShortcut.entries.toSet()
    private fun match(press: KeyPress, afterG: Boolean = false, offered: Set<PenpotShortcut> = all) = PenpotShortcut.match(press, afterG, offered)

    /** The same keys twice would run whichever comes first. */
    @Test
    fun noKeysTwice() {
        val keys = PenpotShortcut.entries.flatMap { it.keys.toList() }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue("G waits for a second key", keys.none { it.key == "g" })
    }

    @Test
    fun labels() {
        assertEquals("G I", PenpotShortcut.Inspect.keys[0].label)
        assertEquals("Shift+F", PenpotShortcut.FullScreen.keys[0].label)
        assertEquals("Ctrl+F", PenpotShortcut.Search.keys[0].label)
        assertEquals("Alt+M", PenpotShortcut.Theme.keys[0].label)
        assertEquals("→", PenpotShortcut.NextBoard.keys[0].label)
    }

    @Test
    fun modifiersTellThemApart() {
        assertEquals(PenpotShortcut.ZoomStyle, match(KeyPress("f", "f")))
        assertEquals(PenpotShortcut.FullScreen, match(KeyPress("f", "F", shift = true)))
        assertEquals(PenpotShortcut.Search, match(KeyPress("f", "f", ctrl = true)))
        assertNull(match(KeyPress("f", "f", ctrl = true), offered = setOf(PenpotShortcut.ZoomStyle)))
    }

    /** Penpot's "G I": I alone does nothing. */
    @Test
    fun twoKeys() {
        assertTrue(PenpotShortcut.isPrefix(KeyPress("g", "g")))
        assertNull(match(KeyPress("i", "i")))
        assertEquals(PenpotShortcut.Inspect, match(KeyPress("i", "i"), afterG = true))
        // A key that is no second one still does its own.
        assertEquals(PenpotShortcut.ZoomIn, match(KeyPress("+", "+"), afterG = true))
    }

    /** "+" and "=" lie elsewhere on a US and a German keyboard; ⇧0 types "=" on the latter. */
    @Test
    fun keyboardLayouts() {
        assertEquals(PenpotShortcut.ZoomIn, match(KeyPress("=", "+", shift = true)))
        assertEquals(PenpotShortcut.ZoomIn, match(KeyPress("+", "+")))
        assertEquals(PenpotShortcut.ResetZoom, match(KeyPress("0", "=", shift = true)))
        assertEquals(PenpotShortcut.Guides, match(KeyPress("#", "'", ctrl = true, shift = true)))
        assertEquals(PenpotShortcut.FitAll, match(KeyPress("1", "!", shift = true)))
    }

    @Test
    fun fileNames() {
        assertEquals("Flat white", boardFileName("Flat white"))
        assertEquals("Icon - Home", boardFileName("Icon / Home"))
        assertEquals("Button - Style=Primary", boardFileName("Button/Style=Primary"))
        assertEquals("Penpot", boardFileName(" / "))
    }
}
