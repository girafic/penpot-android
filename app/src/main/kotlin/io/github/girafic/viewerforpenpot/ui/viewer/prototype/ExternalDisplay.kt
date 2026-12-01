package io.github.girafic.viewerforpenpot.ui.viewer.prototype

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.girafic.viewerforpenpot.ui.theme.PenpotTheme
import kotlinx.coroutines.CoroutineScope

/**
 * The prototype alone on an external display (the iOS app's `ExternalDisplay`): a cable or a
 * cast screen gets a [Presentation] whose stage is the phone stage's [PrototypeStage.mirror].
 * It follows the phone's boards, transitions, overlays, scroll, zoom and laser pointer and
 * takes the renders the phone already has, so it never draws and keeps no model, no delays, no
 * buttons, no pins. Shown only while the player is open and [enabled]; otherwise Android
 * mirrors the phone there as usual.
 *
 * The emulator gets a second display with `adb shell settings put global
 * overlay_display_devices 1920x1080/320` (and `null` to remove it).
 *
 * Returns whether a display is connected, for the player's menu.
 */
@Composable
fun ExternalDisplayMirror(stage: PrototypeStage, enabled: Boolean): Boolean {
    val context = LocalContext.current
    val displays = remember { context.getSystemService(DisplayManager::class.java) }
    var display by remember { mutableStateOf(presentationDisplay(displays)) }
    DisposableEffect(displays) {
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                display = presentationDisplay(displays)
            }

            override fun onDisplayRemoved(displayId: Int) {
                display = presentationDisplay(displays)
            }

            override fun onDisplayChanged(displayId: Int) = Unit
        }
        displays?.registerDisplayListener(listener, null)
        onDispose { displays?.unregisterDisplayListener(listener) }
    }

    val scope = rememberCoroutineScope()
    val target = display?.takeIf { enabled }
    var mirror by remember { mutableStateOf<PrototypeStage?>(null) }
    DisposableEffect(target) {
        val activity = context.findActivity()
        if (target == null || activity == null) return@DisposableEffect onDispose {}
        val presentation = MirrorPresentation(activity, target, scope)
        try {
            presentation.show()
        } catch (failure: WindowManager.InvalidDisplayException) {
            Log.w("ExternalDisplay", "display gone: $failure")
            return@DisposableEffect onDispose {}
        }
        Log.i("ExternalDisplay", "showing on ${target.name}")
        mirror = presentation.stage
        stage.mirror = presentation.stage
        onDispose {
            stage.mirror = null
            mirror = null
            presentation.dismiss()
        }
    }
    // The scroll as a fraction of the range and the laser pointer's board point: the same spot
    // however the two screens are zoomed or scrolled.
    LaunchedEffect(mirror) {
        val following = mirror ?: return@LaunchedEffect
        snapshotFlow { stage.current?.scrollFraction }.collect { fraction -> fraction?.let(following::followScroll) }
    }
    LaunchedEffect(mirror) {
        val following = mirror ?: return@LaunchedEffect
        snapshotFlow { stage.pointer }.collect { following.pointer = it }
    }
    return display != null
}

/** The window on the external display: the mirror's stage on black, edge to edge. */
private class MirrorPresentation(
    private val activity: ComponentActivity,
    display: Display,
    scope: CoroutineScope,
) : Presentation(activity, display) {
    val stage = PrototypeStage(scope, context.resources.displayMetrics.density)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = ComposeView(context).apply {
            setContent {
                PenpotTheme(dark = true) {
                    PrototypeStageView(
                        stage, showsNavigation = false, isFullScreen = true, pins = emptyList(), hint = null,
                        onSelectThread = {}, onMoveThread = { _, _, _ -> }, onShowBoards = {}, onExitFullScreen = {},
                        modifier = Modifier.fillMaxSize().background(Color.Black), interactive = false,
                    )
                }
            }
        }
        // Compose finds its lifecycle and state owners in the view tree: the activity's.
        window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(activity)
            decor.setViewTreeViewModelStoreOwner(activity)
            decor.setViewTreeSavedStateRegistryOwner(activity)
        }
        setContentView(view)
    }
}

/** The first display meant for presentations, if one is connected. */
private fun presentationDisplay(manager: DisplayManager?): Display? =
    manager?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)?.firstOrNull()

private tailrec fun Context.findActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
