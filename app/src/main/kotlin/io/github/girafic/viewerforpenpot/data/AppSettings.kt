package io.github.girafic.viewerforpenpot.data

import io.github.girafic.viewerforpenpot.prototype.PrototypeInteractionsMode
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.LocaleListCompat

/** How the app looks: following the system, or always light or dark. */
enum class Appearance(val raw: String) {
    System("system"), Light("light"), Dark("dark");

    /** The next one for Penpot's "Change theme" shortcut (`toggle-theme`). */
    val next: Appearance
        get() = when (this) {
            Dark -> Light
            Light -> System
            System -> Dark
        }
}

/** How file listings show: cards in a grid, or rows. */
enum class FilesLayout(val raw: String) { Grid("grid"), List("list") }

/** The app's own preferences on this device, observable by Compose. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private var appearanceState by mutableStateOf(
        Appearance.entries.firstOrNull { it.raw == prefs.getString(KEY_APPEARANCE, null) } ?: Appearance.System,
    )

    var appearance: Appearance
        get() = appearanceState
        set(value) {
            appearanceState = value
            prefs.edit().putString(KEY_APPEARANCE, value.raw).apply()
        }

    private var filesLayoutState by mutableStateOf(
        FilesLayout.entries.firstOrNull { it.raw == prefs.getString(KEY_FILES_LAYOUT, null) } ?: FilesLayout.Grid,
    )

    var filesLayout: FilesLayout
        get() = filesLayoutState
        set(value) {
            filesLayoutState = value
            prefs.edit().putString(KEY_FILES_LAYOUT, value.raw).apply()
        }

    private var commentFiltersState by mutableStateOf(
        io.github.girafic.viewerforpenpot.model.CommentFilters(
            io.github.girafic.viewerforpenpot.model.CommentFilterMode.entries.firstOrNull { it.name == prefs.getString(KEY_COMMENT_MODE, null) }
                ?: io.github.girafic.viewerforpenpot.model.CommentFilterMode.All,
            prefs.getBoolean(KEY_SHOW_RESOLVED, false),
        ),
    )

    /** Which comment threads show, kept across boards and launches. */
    var commentFilters: io.github.girafic.viewerforpenpot.model.CommentFilters
        get() = commentFiltersState
        set(value) {
            commentFiltersState = value
            prefs.edit().putString(KEY_COMMENT_MODE, value.mode.name).putBoolean(KEY_SHOW_RESOLVED, value.showResolved).apply()
        }

    private var showsGuidesState by mutableStateOf(prefs.getBoolean(KEY_SHOWS_GUIDES, false))

    /** Penpot's "Show guides" in the board detail: the boards' layout grids and the page's guides. */
    var showsGuides: Boolean
        get() = showsGuidesState
        set(value) {
            showsGuidesState = value
            prefs.edit().putBoolean(KEY_SHOWS_GUIDES, value).apply()
        }

    /** Penpot's "Show comments list": the threads in a sidebar beside the board, the page canvas or the player (in comments mode), on wide screens. */
    private var showsCommentsListState by mutableStateOf(prefs.getBoolean(KEY_SHOWS_COMMENTS_LIST, false))
    var showsCommentsList: Boolean
        get() = showsCommentsListState
        set(value) {
            showsCommentsListState = value
            prefs.edit().putBoolean(KEY_SHOWS_COMMENTS_LIST, value).apply()
        }

    private var prototypeNavigationState by mutableStateOf(prefs.getBoolean(KEY_PROTOTYPE_NAVIGATION, true))

    /**
     * Whether the prototype player shows Penpot's pagination (previous, next, first board,
     * the counter). Penpot hides it in full screen until the pointer comes near; touch has
     * no pointer, so the player's menu switches it, everywhere.
     */
    var prototypeNavigation: Boolean
        get() = prototypeNavigationState
        set(value) {
            prototypeNavigationState = value
            prefs.edit().putBoolean(KEY_PROTOTYPE_NAVIGATION, value).apply()
        }

    private var prototypeOnExternalDisplayState by mutableStateOf(prefs.getBoolean(KEY_PROTOTYPE_EXTERNAL_DISPLAY, true))

    /**
     * Whether an external display (a cable, a cast screen) shows the prototype alone while the
     * player is open. Off, Android mirrors the phone there as usual.
     */
    var prototypeOnExternalDisplay: Boolean
        get() = prototypeOnExternalDisplayState
        set(value) {
            prototypeOnExternalDisplayState = value
            prefs.edit().putBoolean(KEY_PROTOTYPE_EXTERNAL_DISPLAY, value).apply()
        }

    private var prototypePresenterViewState by mutableStateOf(prefs.getBoolean(KEY_PROTOTYPE_PRESENTER_VIEW, true))

    /**
     * While the prototype shows on an external display, the phone adds the time, the next board
     * and the board's comments (`PresenterPanel`). On by default.
     */
    var prototypePresenterView: Boolean
        get() = prototypePresenterViewState
        set(value) {
            prototypePresenterViewState = value
            prefs.edit().putBoolean(KEY_PROTOTYPE_PRESENTER_VIEW, value).apply()
        }

    private var prototypeInteractionsState by mutableStateOf(
        PrototypeInteractionsMode.of(prefs.getString(KEY_PROTOTYPE_INTERACTIONS, null)),
    )

    /** Where the prototype player shows what a tap does (Penpot's "Interactions" menu). */
    var prototypeInteractions: PrototypeInteractionsMode
        get() = prototypeInteractionsState
        set(value) {
            prototypeInteractionsState = value
            prefs.edit().putString(KEY_PROTOTYPE_INTERACTIONS, value.key).apply()
        }

    private var webGLRenderingState by mutableStateOf(prefs.getBoolean(KEY_WEBGL_RENDERING, false))

    /**
     * Whether the live canvas uses Penpot's WebGL renderer (`wasm=true`, Beta). Off by
     * default: it can outgrow the memory a phone's web view may use, and then the canvas
     * falls back to the classic renderer for that visit.
     */
    var webGLRendering: Boolean
        get() = webGLRenderingState
        set(value) {
            webGLRenderingState = value
            prefs.edit().putBoolean(KEY_WEBGL_RENDERING, value).apply()
        }

    /**
     * The account language last saved in Profile (Penpot's code, empty for auto-detect):
     * Penpot never returns it, so the app remembers what it sent.
     */
    var accountLanguage: String?
        get() = prefs.getString(KEY_ACCOUNT_LANGUAGE, null)
        set(value) {
            prefs.edit().putString(KEY_ACCOUNT_LANGUAGE, value).apply()
        }

    /**
     * How often Inspect's measuring hint showed: it stops after three, or once someone
     * measured (`BoardDetailScreen`).
     */
    var measureHints: Int
        get() = prefs.getInt(KEY_MEASURE_HINTS, 0)
        set(value) {
            prefs.edit().putInt(KEY_MEASURE_HINTS, value).apply()
        }

    /**
     * The app's language as a BCP 47 tag, or null for the system's. Android keeps it per app
     * (the system settings show it too); AppCompat stores it on versions before 13.
     */
    val appLanguage: String?
        get() = AppCompatDelegate.getApplicationLocales().takeIf { !it.isEmpty }?.get(0)?.toLanguageTag()

    fun setAppLanguage(tag: String?) {
        AppCompatDelegate.setApplicationLocales(
            if (tag == null) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag),
        )
    }

    private companion object {
        const val KEY_APPEARANCE = "appearance"
        const val KEY_FILES_LAYOUT = "filesLayout"
        const val KEY_ACCOUNT_LANGUAGE = "accountLanguage"
        const val KEY_COMMENT_MODE = "commentFilterMode"
        const val KEY_SHOW_RESOLVED = "showResolvedComments"
        const val KEY_PROTOTYPE_NAVIGATION = "prototypeNavigation"
        const val KEY_WEBGL_RENDERING = "webGLRendering"
        const val KEY_PROTOTYPE_EXTERNAL_DISPLAY = "prototypeOnExternalDisplay"
        const val KEY_PROTOTYPE_PRESENTER_VIEW = "prototypePresenterView"
        const val KEY_PROTOTYPE_INTERACTIONS = "prototypeInteractions"
        const val KEY_MEASURE_HINTS = "inspectMeasureHints"
        const val KEY_SHOWS_GUIDES = "boardShowsGuides"
        const val KEY_SHOWS_COMMENTS_LIST = "showsCommentsList"
    }
}
