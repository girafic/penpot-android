package io.github.girafic.viewerforpenpot.ui.comments

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.model.Profile
import io.github.girafic.viewerforpenpot.net.PenpotError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A file's comment threads for a screen that shows them as pins (board detail, page canvas,
 * prototype player): loaded with the commenters' profiles, moved optimistically.
 */
class FileComments(private val fileID: String, private val teamID: String?, private val scope: CoroutineScope) {
    private val appState get() = ViewerApp.instance.appState

    var threads by mutableStateOf<List<CommentThread>>(emptyList())
        private set
    var profiles by mutableStateOf<Map<String, Profile>>(emptyMap())
        private set

    /** A pin that couldn't be moved. */
    var moveError by mutableStateOf<Throwable?>(null)

    /** The reload in flight: a pin's move cancels it, so its older list can't put the pin back. */
    private var loadJob: Job? = null

    suspend fun load() {
        val client = appState.client ?: return
        // "Only yours" and "Mentions" need the profile id.
        teamID?.let { appState.resolveProfileIfNeeded(it) }
        try {
            val fetched = client.commentThreads(fileID)
            if (profiles.isEmpty()) profiles = runCatching { client.commentProfiles(fileID) }.getOrDefault(emptyMap())
            threads = fetched
        } catch (failure: PenpotError.Unauthorized) {
            appState.logout()
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
        }
    }

    fun reload() {
        loadJob?.cancel()
        loadJob = scope.launch { load() }
    }

    /** Puts the pin where it was dropped at once, then saves it with its board; on failure only it goes back. */
    fun move(thread: CommentThread, position: Point, frameID: String) {
        val client = appState.client ?: return
        loadJob?.cancel()
        val previous = threads.firstOrNull { it.id == thread.id }?.position
        threads = threads.map { if (it.id == thread.id) it.copy(position = position, frameId = frameID) else it }
        scope.launch {
            try {
                client.updateThreadPosition(thread.id, frameID, position)
                reload()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                threads = threads.map { if (it.id == thread.id) it.copy(position = previous, frameId = thread.frameId) else it }
                if (failure is PenpotError.Unauthorized) appState.logout() else moveError = failure
            }
        }
    }
}

/**
 * The file's threads, fetched again every 20 seconds while the screen is up (Penpot sends no
 * comment events), except while [paused] (a thread or a new comment is open).
 */
@Composable
fun rememberFileComments(fileID: String, teamID: String?, paused: Boolean): FileComments {
    val scope = rememberCoroutineScope()
    val comments = remember(fileID) { FileComments(fileID, teamID, scope) }
    val isPaused by rememberUpdatedState(paused)
    LaunchedEffect(comments) {
        while (true) {
            if (!isPaused) comments.load()
            delay(20_000)
        }
    }
    // Waiting comments went out: they are threads now.
    val sent = ViewerApp.instance.commentOutbox.sentRevision
    LaunchedEffect(sent) { if (sent > 0) comments.reload() }
    return comments
}
