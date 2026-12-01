package io.github.girafic.viewerforpenpot

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import io.github.girafic.viewerforpenpot.data.Appearance
import io.github.girafic.viewerforpenpot.ui.RootScreen
import io.github.girafic.viewerforpenpot.ui.theme.PenpotTheme

/**
 * The app's one activity. AppCompat for the per-app language on Android before 13; the
 * screens are Compose.
 */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = ViewerApp.instance
        setContent {
            val dark = when (app.settings.appearance) {
                Appearance.System -> isSystemInDarkTheme()
                Appearance.Light -> false
                Appearance.Dark -> true
            }
            PenpotTheme(dark = dark) { RootScreen() }
        }
    }
}
