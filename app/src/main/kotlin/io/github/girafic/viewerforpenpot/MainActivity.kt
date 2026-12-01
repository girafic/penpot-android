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
        // The board renderer's web views live here, behind the app's (opaque) screens.
        val content = findViewById<android.view.ViewGroup>(android.R.id.content)
        val renderHost = android.widget.FrameLayout(this)
        content.addView(renderHost, 0, android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
        app.boardRenderer.attach(renderHost)
    }
}
