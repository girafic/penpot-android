package io.github.girafic.viewerforpenpot.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.LocaleListCompat

/** How the app looks: following the system, or always light or dark. */
enum class Appearance(val raw: String) { System("system"), Light("light"), Dark("dark") }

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
    }
}
