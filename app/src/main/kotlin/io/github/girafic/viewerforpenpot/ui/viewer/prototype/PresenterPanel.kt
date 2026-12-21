package io.github.girafic.viewerforpenpot.ui.viewer.prototype

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.CommentMention
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import io.github.girafic.viewerforpenpot.ui.viewer.BoardImage
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Keynote's presenter display for the player (the iOS app's `PresenterPanel`; Penpot's view
 * mode has none): while the prototype shows on an external display, the phone keeps its stage
 * to drive it and adds the time of day, the time since the presentation began, the board that
 * comes next and the board's comments as notes. Beside the stage on a wide screen, under it on
 * a phone.
 */
@Composable
fun PresenterPanel(
    /** The viewer's boards in order, and the one on screen. */
    boards: List<Board>,
    currentID: String?,
    /** The threads on the board on screen; null where there are no comments (a share link). */
    threads: List<CommentThread>?,
    context: RenderContext?,
    thumbnails: Map<String, String>,
    isSidebar: Boolean,
    /** When the presentation began; the player keeps it, so it outlasts the panel moving. */
    start: Long,
    onResetTimer: () -> Unit,
    onNext: () -> Unit,
    onSelectThread: (CommentThread) -> Unit,
    modifier: Modifier = Modifier,
) {
    val next = boards.indexOfFirst { it.id == currentID }.takeIf { it >= 0 }?.let { boards.getOrNull(it + 1) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000 - System.currentTimeMillis() % 1_000)
            now = System.currentTimeMillis()
        }
    }
    val locale = LocalConfiguration.current.locales[0]
    val clock: @Composable () -> Unit = {
        Column(horizontalAlignment = if (isSidebar) Alignment.Start else Alignment.End) {
            Text(LocalTime.now().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)),
                style = workSans(TextRole.Title2, FontWeight.SemiBold), color = Penpot.colors.foreground)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(DateUtils.formatElapsedTime(((now - start) / 1_000).coerceAtLeast(0)),
                    style = workSans(TextRole.Subheadline), color = Penpot.colors.foregroundSecondary)
                PenpotIconButton(AppIcon.Restore, stringResource(R.string.reset_timer), onResetTimer,
                    tint = Penpot.colors.foregroundSecondary, iconSize = 14.dp)
            }
        }
    }
    val nextBoard: @Composable (Int) -> Unit = { side ->
        if (next != null) {
            val label: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.next_board), style = workSans(TextRole.Caption, FontWeight.SemiBold), color = Penpot.colors.iconGray)
                    Text(next.name, style = workSans(TextRole.Subheadline), color = Penpot.colors.foreground, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            val image: @Composable () -> Unit = {
                BoardImage(next, thumbnails[next.id], context,
                    Modifier.background(Penpot.colors.page, RoundedCornerShape(8.dp)).padding(4.dp).size(side.dp))
            }
            if (isSidebar) {
                Column(Modifier.clickable(onClick = onNext), verticalArrangement = Arrangement.spacedBy(6.dp)) { image(); label() }
            } else {
                Row(Modifier.clickable(onClick = onNext), horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically) { image(); label() }
            }
        } else {
            Text(stringResource(R.string.last_board), style = workSans(TextRole.Caption, FontWeight.SemiBold), color = Penpot.colors.iconGray)
        }
    }
    val notes: @Composable (List<CommentThread>) -> Unit = { list ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.comments), style = workSans(TextRole.Caption, FontWeight.SemiBold), color = Penpot.colors.iconGray)
            if (list.isEmpty()) {
                Text(stringResource(R.string.no_comments_on_this_board), style = workSans(TextRole.Footnote),
                    color = Penpot.colors.foregroundSecondary)
            }
            for (thread in list) {
                Row(Modifier.fillMaxWidth().clickable { onSelectThread(thread) }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    thread.seqn?.let { Text("$it", style = workSans(TextRole.Caption, FontWeight.SemiBold), color = Penpot.colors.accent) }
                    Text(CommentMention.displayText(thread.content.orEmpty()), style = workSans(TextRole.Footnote),
                        color = Penpot.colors.foreground.copy(alpha = if (thread.isResolved == true) 0.5f else 1f),
                        maxLines = if (isSidebar) 6 else 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    if (isSidebar) {
        Column(
            modifier.background(Penpot.colors.surface).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            clock()
            nextBoard(120)
            threads?.let { notes(it) }
        }
    } else {
        Column(
            modifier.fillMaxWidth().background(Penpot.colors.surface)
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                nextBoard(64)
                Spacer(Modifier.weight(1f))
                clock()
            }
            threads?.let { list ->
                Column(Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState())) { notes(list) }
            }
        }
    }
}
