package io.github.girafic.viewerforpenpot.ui.components

import android.content.Context
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.KeyPress
import io.github.girafic.viewerforpenpot.model.PenpotShortcut

/**
 * What keyboard shortcuts do while this is on screen (the iOS app's `penpotShortcuts`), with
 * Penpot's "Change theme" on every such screen. Sheets and menus are windows of their own and
 * keep their keys.
 */
@Composable
fun KeyboardShortcuts(actions: Map<PenpotShortcut, () -> Unit>, isActive: Boolean = true) {
    val current by rememberUpdatedState(actions)
    val active by rememberUpdatedState(isActive)
    DisposableEffect(Unit) {
        val handler = ShortcutDispatcher.Handler({ current }, { active })
        ShortcutDispatcher.add(handler)
        onDispose { ShortcutDispatcher.remove(handler) }
    }
}

/**
 * Takes the activity's keys to the screen on top. Before the screens themselves see them: the
 * arrows, Space and Enter would move Compose's focus.
 */
object ShortcutDispatcher {
    class Handler(val actions: () -> Map<PenpotShortcut, () -> Unit>, val isActive: () -> Boolean)

    private val handlers = mutableListOf<Handler>()
    /** When "G" was pressed, waiting for the second key. */
    private var prefixPressed: Long? = null
    /** Keys whose press was taken: their release is too. */
    private val taken = HashSet<Int>()

    fun add(handler: Handler) { handlers += handler }
    fun remove(handler: Handler) { handlers -= handler }

    /** The last screen to come that is active, with "Change theme" beside its own. */
    private fun actions(): Map<PenpotShortcut, () -> Unit>? =
        handlers.lastOrNull { it.isActive() }?.actions?.invoke()?.plus(PenpotShortcut.Theme to ::changeTheme)

    private fun changeTheme() {
        val settings = ViewerApp.instance.settings
        settings.appearance = settings.appearance.next
    }

    /** [isTyping]: a text field has the keyboard, so only shortcuts with Ctrl count. */
    fun dispatch(event: KeyEvent, isTyping: Boolean): Boolean {
        if (event.action == KeyEvent.ACTION_UP) return taken.remove(event.keyCode)
        if (event.action != KeyEvent.ACTION_DOWN || KeyEvent.isModifierKey(event.keyCode)) return false
        val press = press(event) ?: return false
        if (isTyping && !press.ctrl) return false
        val actions = actions() ?: return false
        val afterG = prefixPressed?.let { event.eventTime - it < PenpotShortcut.PREFIX_TIMEOUT } ?: false
        prefixPressed = null
        val shortcut = PenpotShortcut.match(press, afterG, actions.keys)
        when {
            shortcut != null -> actions.getValue(shortcut)()
            PenpotShortcut.isPrefix(press) && actions.keys.any { it.keys.any(PenpotShortcut.Keys::afterG) } ->
                prefixPressed = event.eventTime
            else -> return false
        }
        taken += event.keyCode
        return true
    }

    private fun press(event: KeyEvent): KeyPress? {
        val key = NAMED[event.keyCode] ?: text(event.getUnicodeChar(0)) ?: return null
        val typed = text(event.getUnicodeChar(event.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_META_MASK).inv()))
        return KeyPress(key.lowercase(), typed, event.isCtrlPressed, event.isShiftPressed, event.isAltPressed)
    }

    private fun text(code: Int): String? =
        if (code <= 0 || code and KeyCharacterMap.COMBINING_ACCENT != 0) null else String(Character.toChars(code)).trim().ifEmpty { null }

    private val NAMED = mapOf(
        KeyEvent.KEYCODE_DPAD_LEFT to "left", KeyEvent.KEYCODE_DPAD_RIGHT to "right",
        KeyEvent.KEYCODE_DPAD_UP to "up", KeyEvent.KEYCODE_DPAD_DOWN to "down",
        KeyEvent.KEYCODE_PAGE_UP to "pageup", KeyEvent.KEYCODE_PAGE_DOWN to "pagedown",
        KeyEvent.KEYCODE_SPACE to "space", KeyEvent.KEYCODE_ENTER to "enter", KeyEvent.KEYCODE_NUMPAD_ENTER to "enter",
        KeyEvent.KEYCODE_ESCAPE to "esc", KeyEvent.KEYCODE_NUMPAD_ADD to "+", KeyEvent.KEYCODE_NUMPAD_SUBTRACT to "-",
    )

    /**
     * The screen's shortcuts for Android's own list (Meta and "/"), as iPadOS lists them while
     * Command is held. It can't show two keys.
     */
    fun groups(context: Context): List<KeyboardShortcutGroup> {
        val infos = actions().orEmpty().keys.sorted().mapNotNull { shortcut ->
            val keys = shortcut.keys.first().takeUnless { it.afterG } ?: return@mapNotNull null
            val modifiers = (if (keys.ctrl) KeyEvent.META_CTRL_ON else 0) or (if (keys.shift) KeyEvent.META_SHIFT_ON else 0) or
                (if (keys.alt) KeyEvent.META_ALT_ON else 0)
            val label = context.getString(shortcut.title)
            val code = NAMED.entries.firstOrNull { it.value == keys.key && keys.key.length > 1 }?.key
            if (code != null) KeyboardShortcutInfo(label, code, modifiers) else KeyboardShortcutInfo(label, keys.key.first(), modifiers)
        }
        return if (infos.isEmpty()) emptyList() else listOf(KeyboardShortcutGroup(context.getString(R.string.keyboard_shortcuts), infos))
    }
}

/** A shortcut's name, Penpot's own where it has one. */
val PenpotShortcut.title: Int
    @StringRes get() = when (this) {
        PenpotShortcut.Search -> R.string.search
        PenpotShortcut.Drafts -> R.string.go_to_drafts
        PenpotShortcut.Libraries -> R.string.go_to_shared_libraries
        PenpotShortcut.Theme -> R.string.change_theme
        PenpotShortcut.ZoomIn -> R.string.zoom_in
        PenpotShortcut.ZoomOut -> R.string.zoom_out
        PenpotShortcut.ResetZoom -> R.string.reset_zoom
        PenpotShortcut.FitAll -> R.string.zoom_to_fit_all
        PenpotShortcut.ZoomStyle -> R.string.toggle_zoom_style
        PenpotShortcut.FullScreen -> R.string.toggle_fullscreen
        PenpotShortcut.PreviousBoard -> R.string.previous_board
        PenpotShortcut.NextBoard -> R.string.next_board
        PenpotShortcut.Play -> R.string.play_prototype
        PenpotShortcut.Inspect -> R.string.inspect
        PenpotShortcut.Comments -> R.string.comments
        PenpotShortcut.Guides -> R.string.show_hide_guides
        PenpotShortcut.Print -> R.string.print
        PenpotShortcut.Cancel -> R.string.cancel
    }
