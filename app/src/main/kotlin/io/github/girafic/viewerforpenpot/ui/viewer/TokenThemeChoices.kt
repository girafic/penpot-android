package io.github.girafic.viewerforpenpot.ui.viewer

import androidx.compose.runtime.mutableStateMapOf
import io.github.girafic.viewerforpenpot.model.TokenLibrary

/**
 * Token themes picked in the app's token view, per file, while the app runs: only for looking
 * at what the tokens resolve to under another theme (dark mode, a density). The file keeps its
 * own active themes; nothing goes to the server. The Styles tab in Inspect resolves the applied
 * tokens under the same themes. The iOS app's `TokenThemeChoices`.
 */
object TokenThemeChoices {
    private val byFile = mutableStateMapOf<String, List<String>>()

    /** The themes picked for the file, null while it shows its own. */
    fun themes(fileID: String): List<String>? = byFile[fileID]

    fun set(themes: List<String>?, fileID: String) {
        if (themes == null) byFile.remove(fileID) else byFile[fileID] = themes
    }

    /** The file's tokens under the themes picked for it. */
    fun tokens(library: TokenLibrary?, fileID: String): TokenLibrary? {
        val themes = byFile[fileID] ?: return library
        return library?.activating(themes)
    }
}
