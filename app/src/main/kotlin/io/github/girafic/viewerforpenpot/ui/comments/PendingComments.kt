package io.github.girafic.viewerforpenpot.ui.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.CommentMention
import io.github.girafic.viewerforpenpot.model.PendingComment
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ChoiceDialog
import io.github.girafic.viewerforpenpot.ui.components.IconMenuButton
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Sends one waiting comment now, refused before or not. */
fun sendPendingNow(item: PendingComment) {
    val app = ViewerApp.instance
    val client = app.appState.client ?: return
    app.scope.launch { app.commentOutbox.send(client, item.accountID, only = item.id) }
}

/**
 * A comment waiting in [io.github.girafic.viewerforpenpot.data.CommentOutbox]: what was written,
 * that it waits (or why the server refused it), and a menu to send it at once or delete it.
 */
@Composable
fun PendingCommentRow(item: PendingComment, modifier: Modifier = Modifier) {
    val tint = if (item.failure == null) Penpot.colors.iconGray else Penpot.colors.dangerText
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PenpotIcon(AppIcon.NoConnection, null, size = 14.dp, tint = tint)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(if (item.failure == null) R.string.not_sent_yet else R.string.couldn_t_be_sent),
                style = workSans(TextRole.Caption, FontWeight.SemiBold), color = tint)
            Spacer(Modifier.weight(1f))
            IconMenuButton(AppIcon.More, stringResource(R.string.options)) { dismiss ->
                MenuItem(stringResource(R.string.send_now), AppIcon.Send, { dismiss(); sendPendingNow(item) })
                MenuItem(stringResource(R.string.delete), AppIcon.Delete,
                    { dismiss(); ViewerApp.instance.commentOutbox.remove(item.id) }, destructive = true)
            }
        }
        Text(CommentMention.displayText(item.content), style = workSans(TextRole.Subheadline), color = Penpot.colors.foreground)
        item.failure?.let { Text(it, style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText) }
    }
}

/** A new thread waiting to be sent, on its board: a pin like a thread's, grayed and dashed, with the no-connection glyph. */
@Composable
fun PendingPin(item: PendingComment, center: () -> Offset, onTap: () -> Unit) {
    val pinSize = with(LocalDensity.current) { 30.dp.toPx() }
    val latestTap by rememberUpdatedState(onTap)
    val label = stringResource(if (item.failure == null) R.string.not_sent_yet else R.string.couldn_t_be_sent)
    val fill = if (item.failure == null) Penpot.colors.iconGray else Penpot.colors.dangerText
    Box(
        Modifier
            .offset {
                val point = center()
                IntOffset((point.x - pinSize / 2).roundToInt(), (point.y - pinSize / 2).roundToInt())
            }
            .size(30.dp)
            .semantics { contentDescription = label }
            .pointerInput(item.id) { detectTapGestures { latestTap() } },
    ) {
        Box(
            Modifier.size(28.dp).align(Alignment.Center).shadow(2.dp, CircleShape)
                .background(fill, CircleShape)
                .drawBehind {
                    drawCircle(Color.White, radius = size.minDimension / 2 - 1.dp.toPx(),
                        style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))))
                },
            contentAlignment = Alignment.Center,
        ) {
            PenpotIcon(AppIcon.NoConnection, null, size = 14.dp, tint = Color.White)
        }
    }
}

/** A waiting pin tapped: what it says, sent at once or deleted. */
@Composable
fun PendingCommentDialog(item: PendingComment, onDismiss: () -> Unit) {
    ChoiceDialog(
        stringResource(if (item.failure == null) R.string.not_sent_yet else R.string.couldn_t_be_sent),
        listOfNotNull(CommentMention.displayText(item.content), item.failure).joinToString("\n\n"),
        listOf(
            stringResource(R.string.send_now) to { sendPendingNow(item) },
            stringResource(R.string.delete) to { ViewerApp.instance.commentOutbox.remove(item.id) },
        ),
        onDismiss,
    )
}
