package io.github.girafic.viewerforpenpot.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.LocaleListCompat

/** How the app looks: following the system, or always light or dark. */
enum class Appearance(val raw: String) { System("system"), Light("light"), Dark("dark") }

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
    }
}
