package io.github.girafic.viewerforpenpot

import android.content.Intent
import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.core.view.WindowCompat
import io.github.girafic.viewerforpenpot.model.PenpotLink
import io.github.girafic.viewerforpenpot.data.Appearance
import io.github.girafic.viewerforpenpot.ui.RootScreen
import io.github.girafic.viewerforpenpot.ui.components.ShortcutDispatcher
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
            // The status and navigation bars follow the app's appearance, not the system's.
            LaunchedEffect(dark) {
                WindowCompat.getInsetsController(window, window.decorView).run {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            PenpotTheme(dark = dark) { RootScreen() }
        }
        // The board renderer's web views live here, behind the app's (opaque) screens.
        val content = findViewById<android.view.ViewGroup>(android.R.id.content)
        val renderHost = android.widget.FrameLayout(this)
        content.addView(renderHost, 0, android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
        app.boardRenderer.attach(renderHost)
        // A link that launched the app; a recreated activity had it already.
        if (savedInstanceState == null) open(intent)
    }

    /** Keyboard shortcuts first, unless someone types in a text field. */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        ShortcutDispatcher.dispatch(event, isTyping = currentFocus?.onCheckIsTextEditor() == true) || super.dispatchKeyEvent(event)

    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data += ShortcutDispatcher.groups(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    /**
     * A Penpot link another app handed over: `viewerforpenpot://open?url=`, or shared text with
     * one in it ("Share → Viewer"), opened with the account it belongs to.
     */
    private fun open(intent: Intent?) {
        val link = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString?.let { PenpotLink.ofAppURL(it) ?: PenpotLink.of(it) }
            Intent.ACTION_SEND -> (intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getStringExtra(Intent.EXTRA_SUBJECT))
                ?.let(PenpotLink::ofText)
            else -> return
        }
        if (link == null) {
            Toast.makeText(this, R.string.this_isn_t_a_link_to_penpot, Toast.LENGTH_LONG).show()
            return
        }
        // A recent file's shortcut names the account it was opened with.
        ViewerApp.instance.appState.open(link, intent.getStringExtra(RecentFileShortcuts.EXTRA_ACCOUNT_ID))
    }
}
