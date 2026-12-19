package io.github.girafic.viewerforpenpot.ui.comments

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.CommentFilterMode
import io.github.girafic.viewerforpenpot.model.CommentMention
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.PendingComment
import io.github.girafic.viewerforpenpot.model.PendingComments
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.offline.OfflineStore
import io.github.girafic.viewerforpenpot.ui.components.MessageDialog
import io.github.girafic.viewerforpenpot.model.Profile
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.IconMenuButton
import io.github.girafic.viewerforpenpot.ui.components.MenuDivider
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotLabel
import io.github.girafic.viewerforpenpot.ui.components.PenpotSheet
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

/** A text action in a bar (Post, Save): the accent, the tertiary gray while it can't be used. */
@Composable
fun BarActionText(text: String, enabled: Boolean) {
    Text(text, color = if (enabled) Penpot.colors.accent else Penpot.colors.tertiaryText,
        style = workSans(TextRole.Subheadline, FontWeight.SemiBold))
}

/** A map-style pin on a board: the accent, gray once resolved, a red dot for unread replies. */
@Composable
fun CommentPin(thread: CommentThread, modifier: Modifier = Modifier) {
    val resolved = thread.isResolved == true
    Box(modifier.size(30.dp)) {
        Box(
            Modifier.size(28.dp).align(Alignment.Center).shadow(2.dp, CircleShape)
                .background(if (resolved) Color.Gray else Penpot.colors.accent, CircleShape)
                .border(2.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            PenpotIcon(if (resolved) AppIcon.Tick else AppIcon.Comments, null, size = 14.dp,
                tint = if (resolved) Color.White else Penpot.colors.onAccent)
        }
        if (thread.unreadCount > 0) {
            Box(Modifier.size(9.dp).align(Alignment.TopEnd).background(Color.Red, CircleShape).border(1.dp, Color.White, CircleShape))
        }
    }
}

/**
 * A pin that moves: a tap opens its thread, touch and hold picks it up to drag it (a pan
 * that merely starts on a pin doesn't move it). [center] is where its thread sits on screen;
 * [onDrop] gets where it was let go.
 */
@Composable
fun MovableCommentPin(thread: CommentThread, center: () -> Offset, onTap: () -> Unit, onDrop: (Offset) -> Unit) {
    var drag by remember { mutableStateOf<Offset?>(null) }
    val haptics = LocalHapticFeedback.current
    val pinSize = with(LocalDensity.current) { 30.dp.toPx() }
    val latestTap by rememberUpdatedState(onTap)
    val latestDrop by rememberUpdatedState(onDrop)
    CommentPin(
        thread,
        Modifier
            .offset {
                val point = center() + (drag ?: Offset.Zero)
                IntOffset((point.x - pinSize / 2).roundToInt(), (point.y - pinSize / 2).roundToInt())
            }
            .graphicsLayer {
                val lifted = if (drag != null) 1.3f else 1f
                scaleX = lifted
                scaleY = lifted
            }
            .pointerInput(thread.id) { detectTapGestures { latestTap() } }
            .pointerInput(thread.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        drag = Offset.Zero
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        drag = (drag ?: Offset.Zero) + amount
                    },
                    onDragEnd = {
                        val point = center() + (drag ?: Offset.Zero)
                        drag = null
                        latestDrop(point)
                    },
                    onDragCancel = { drag = null },
                )
            },
    )
}

/** The comment filter menu: the mode and showing resolved threads, kept in the settings. */
@Composable
fun CommentFilterMenu() {
    val settings = ViewerApp.instance.settings
    val filters = settings.commentFilters
    IconMenuButton(if (filters.isNarrowing) AppIcon.FilterActive else AppIcon.Filter, stringResource(R.string.filter_comments)) { dismiss ->
        for ((mode, label) in listOf(
            CommentFilterMode.All to R.string.all_comments,
            CommentFilterMode.Yours to R.string.only_yours,
            CommentFilterMode.Mentions to R.string.mentions,
        )) {
            MenuItem(stringResource(label), null, { dismiss(); settings.commentFilters = filters.copy(mode = mode) }, checked = filters.mode == mode)
        }
        MenuDivider()
        MenuItem(stringResource(R.string.show_resolved_comments), null,
            { dismiss(); settings.commentFilters = filters.copy(showResolved = !filters.showResolved) }, checked = filters.showResolved)
    }
}

/**
 * The file's threads, filtered, this board's first, then the others (the iOS app's
 * `CommentThreadListSheet`). A pick goes to its board and opens it.
 */
@Composable
fun CommentThreadListSheet(
    threads: List<CommentThread>,
    profiles: Map<String, Profile>,
    belongsToBoard: (CommentThread) -> Boolean,
    onPick: (CommentThread) -> Unit,
    onDismiss: () -> Unit,
    /** Grouped by page (the canvas, the player) rather than by board. */
    byPage: Boolean = false,
    /** The file's comments waiting in the outbox, listed first. */
    fileID: String? = null,
) {
    PenpotSheet(stringResource(R.string.comments_in_this_file), onDismiss, actions = { CommentFilterMenu() }) { padding ->
        CommentThreadList(threads, profiles, belongsToBoard, onPick, Modifier.padding(padding), byPage, fileID)
    }
}

/**
 * The same list as a sidebar beside the board on a wide screen, as Penpot's view mode shows
 * it with "Show comments list" (`viewer/comments.cljs`, `comments-sidebar*`): its title, the
 * filter and a way to close it above the threads.
 */
@Composable
fun CommentListSidebar(
    threads: List<CommentThread>,
    profiles: Map<String, Profile>,
    belongsToBoard: (CommentThread) -> Boolean,
    onPick: (CommentThread) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    byPage: Boolean = false,
    fileID: String? = null,
) {
    Column(modifier.background(Penpot.colors.page)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 2.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.comments), Modifier.weight(1f), style = workSans(TextRole.Headline), maxLines = 1)
            CommentFilterMenu()
            PenpotIconButton(AppIcon.Close, stringResource(R.string.close), onClose)
        }
        CommentThreadList(threads, profiles, belongsToBoard, onPick, Modifier.weight(1f), byPage, fileID)
    }
}

/** The threads of the sheet and the sidebar, the waiting comments first. */
@Composable
private fun CommentThreadList(
    threads: List<CommentThread>,
    profiles: Map<String, Profile>,
    belongsToBoard: (CommentThread) -> Boolean,
    onPick: (CommentThread) -> Unit,
    modifier: Modifier,
    byPage: Boolean,
    fileID: String?,
) {
    val settings = ViewerApp.instance.settings
    val shown = settings.commentFilters.apply(threads, ViewerApp.instance.appState.profile?.id)
        .sortedByDescending { it.seqn ?: 0 }
    val here = shown.filter(belongsToBoard)
    val elsewhere = shown.filterNot(belongsToBoard)
    val pending = fileID?.let {
        PendingComments.ofFile(ViewerApp.instance.commentOutbox.items, ViewerApp.instance.appState.accountID, it)
    }.orEmpty()
    if (shown.isEmpty() && pending.isEmpty()) {
        EmptyStateView(stringResource(R.string.no_comments_match_the_filters), AppIcon.Comments, modifier)
    } else {
        LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (pending.isNotEmpty()) {
                item(key = "pending") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PenpotLabel(stringResource(R.string.not_sent_yet))
                        PenpotCard {
                            pending.forEachIndexed { index, item ->
                                if (index > 0) PenpotCardDivider()
                                PendingCommentRow(item, Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                            }
                        }
                    }
                }
            }
            val titles = if (byPage) R.string.this_page to R.string.other_pages else R.string.this_board to R.string.other_boards
            for ((title, group) in listOf(titles.first to here, titles.second to elsewhere)) {
                if (group.isEmpty()) continue
                item(key = title) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PenpotLabel(stringResource(title))
                        PenpotCard {
                            group.forEachIndexed { index, thread ->
                                if (index > 0) PenpotCardDivider()
                                CommentThreadRow(thread, Modifier.clickable { onPick(thread) }.padding(horizontal = 14.dp, vertical = 8.dp),
                                    fallbackProfile = profiles[thread.ownerId.orEmpty()])
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A new thread at a tapped position: its first comment, with @mentions. */
@Composable
fun NewCommentSheet(
    fileID: String,
    pageID: String,
    frameID: String,
    position: Point,
    teamID: String?,
    onDismiss: () -> Unit,
    /** The comment waits for a connection ([io.github.girafic.viewerforpenpot.data.CommentOutbox]); [onCreated] when null. */
    onQueued: (() -> Unit)? = null,
    onCreated: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var mentions by remember { mutableStateOf<List<CommentMention.Pick>>(emptyList()) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var queued by remember { mutableStateOf(false) }
    val serialized = CommentMention.serialize(text.trim(), mentions)
    val app = ViewerApp.instance
    fun queue() {
        val accountID = app.appState.accountID ?: return
        app.commentOutbox.add(accountID, fileID, serialized, thread = PendingComment.NewThread(pageID, frameID, position))
        queued = true
    }
    if (queued) {
        MessageDialog(stringResource(R.string.no_connection),
            stringResource(R.string.your_comment_will_be_posted_as_soon_as_you_re_online), onDismiss = {
                queued = false
                (onQueued ?: onCreated)()
                onDismiss()
            })
    }
    PenpotSheet(
        stringResource(R.string.new_comment), onDismiss, dismissible = !sending,
        actions = {
            TextButton(
                onClick = {
                    if (!app.network.isOnline) {
                        queue()
                    } else {
                        sending = true
                        error = null
                        scope.launch {
                            try {
                                app.appState.client?.createCommentThread(fileID, pageID, frameID, position, serialized)
                                onCreated()
                                onDismiss()
                            } catch (failure: Exception) {
                                if (OfflineStore.isConnectivityError(failure)) queue() else error = context.errorMessage(failure)
                            }
                            sending = false
                        }
                    }
                },
                enabled = text.isNotBlank() && !sending && serialized.length <= CommentMention.MAX_CONTENT_LENGTH,
            ) { BarActionText(stringResource(R.string.post), enabled = text.isNotBlank() && !sending) }
        },
    ) { padding ->
        Column(Modifier.padding(padding).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PenpotLabel(stringResource(R.string.comment))
            MentionComposer(text, { text = it }, mentions, { mentions = it }, teamID, stringResource(R.string.write_a_comment), minLines = 3)
            error?.let { Text(it, style = workSans(TextRole.Callout), color = Penpot.colors.dangerText) }
        }
    }
}
