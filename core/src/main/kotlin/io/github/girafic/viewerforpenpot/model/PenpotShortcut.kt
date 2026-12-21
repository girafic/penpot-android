package io.github.girafic.viewerforpenpot.model

/**
 * A key pressed on a keyboard: [key] is what it types alone ("0", "f", "left"), [typed] what
 * it types with the modifiers held (Shift and 0 on a German keyboard: "=").
 */
data class KeyPress(val key: String, val typed: String? = null, val ctrl: Boolean = false, val shift: Boolean = false, val alt: Boolean = false)

/**
 * The keyboard shortcuts (the iOS app's `PenpotShortcut`), Penpot's own where it has them
 * (`data/viewer/shortcuts.cljs`, `data/dashboard/shortcuts.cljs`,
 * `data/workspace/shortcuts.cljs`), with Ctrl for the Mac's Command as Penpot itself does.
 */
enum class PenpotShortcut(vararg val keys: Keys) {
    // Dashboard
    Search(Keys("f", ctrl = true)),
    Drafts(Keys("d", afterG = true)),
    Libraries(Keys("l", afterG = true)),
    Theme(Keys("m", alt = true)),

    // Boards: the detail, the page canvas, the player
    ZoomIn(Keys("+"), Keys("="), Keys("+", ctrl = true), Keys("=", ctrl = true)),
    ZoomOut(Keys("-"), Keys("-", ctrl = true)),
    ResetZoom(Keys("0", shift = true), Keys("0", ctrl = true)),
    FitAll(Keys("1", shift = true)),
    ZoomStyle(Keys("f")),
    FullScreen(Keys("f", shift = true)),
    PreviousBoard(Keys("left"), Keys("up"), Keys("pageup"), Keys("space", shift = true), Keys("enter", shift = true)),
    NextBoard(Keys("right"), Keys("down"), Keys("pagedown"), Keys("space"), Keys("enter")),
    Play(Keys("v", afterG = true)),
    Inspect(Keys("i", afterG = true)),
    Comments(Keys("c", afterG = true)),
    Guides(Keys("'", ctrl = true)),
    Print(Keys("p", ctrl = true)),
    Cancel(Keys("esc"));

    /** Keys to press; [afterG] marks Penpot's two-key shortcuts: "G", then this one. */
    data class Keys(
        val key: String,
        val ctrl: Boolean = false,
        val shift: Boolean = false,
        val alt: Boolean = false,
        val afterG: Boolean = false,
    ) {
        /** The keys as Penpot writes them outside a Mac: "G I", "Shift+F", "Ctrl+F". */
        val label: String
            get() = (if (afterG) "G " else "") + (if (ctrl) "Ctrl+" else "") + (if (alt) "Alt+" else "") + (if (shift) "Shift+" else "") +
                when (key) {
                    "left" -> "←"
                    "right" -> "→"
                    "esc" -> "Esc"
                    else -> key.uppercase()
                }
    }

    companion object {
        /** Penpot's zoom step. */
        const val ZOOM_STEP = 1.3f

        /** How long "G" waits for the second key (Penpot's Mousetrap). */
        const val PREFIX_TIMEOUT = 1_000L

        val dashboard = listOf(Search, Drafts, Libraries, Theme)
        val boards = entries - dashboard.toSet()

        /** "G" alone: the next key may be the second of two. */
        fun isPrefix(press: KeyPress) = press.key == "g" && !press.ctrl && !press.shift && !press.alt

        /**
         * The shortcut of [press], among those the screen has ([offered]). The keys themselves
         * count first, then what they type: Shift and 0 is "Reset zoom" on a German keyboard
         * too, where it types the "=" that zooms in.
         */
        fun match(press: KeyPress, afterG: Boolean, offered: Set<PenpotShortcut>): PenpotShortcut? {
            fun find(test: (Keys) -> Boolean) = offered.firstOrNull { shortcut -> shortcut.keys.any(test) }
            if (afterG && !press.ctrl && !press.alt) find { it.afterG && it.key == press.key }?.let { return it }
            return find { !it.afterG && it.key == press.key && it.ctrl == press.ctrl && it.shift == press.shift && it.alt == press.alt }
                ?: press.typed?.let { typed -> find { !it.afterG && it.key == typed && it.ctrl == press.ctrl && !it.shift && !it.alt && !it.key.first().isLetterOrDigit() } }
        }
    }
}

/** A board's name for the file it is dragged out as: a slash ("Icon / Home") would be a folder. */
fun boardFileName(name: String): String =
    name.split('/', '\\', ':').map(String::trim).filter(String::isNotEmpty).joinToString(" - ").ifEmpty { "Penpot" }
