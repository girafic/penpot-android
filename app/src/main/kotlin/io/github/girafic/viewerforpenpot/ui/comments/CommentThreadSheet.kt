package io.github.girafic.viewerforpenpot.ui.comments

import io.github.girafic.viewerforpenpot.offline.OfflineStore
import io.github.girafic.viewerforpenpot.model.PendingComments
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Comment
import io.github.girafic.viewerforpenpot.model.CommentMention
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.Profile
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ConfirmDialog
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotSheet
import io.github.girafic.viewerforpenpot.ui.components.IconMenuButton
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.relativeDate
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.launch

/**
 * A comment thread: its comments, a reply with @mentions, resolve or reopen, editing and
 * deleting one's own comments, deleting one's own thread (the iOS app's
 * `CommentThreadSheet`). Reading it marks it read.
 */
@Composable
fun CommentThreadSheet(
    fileID: String,
    thread: CommentThread,
    onDismiss: () -> Unit,
    profiles: Map<String, Profile> = emptyMap(),
    teamID: String? = thread.teamId,
    onChange: () -> Unit = {},
) {
    val appState = ViewerApp.instance.appState
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var comments by remember { mutableStateOf<List<Comment>>(emptyList()) }
    var people by remember { mutableStateOf(profiles) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<Throwable?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reply by remember { mutableStateOf("") }
    var replyMentions by remember { mutableStateOf<List<CommentMention.Pick>>(emptyList()) }
    var sending by remember { mutableStateOf(false) }
    var resolved by remember { mutableStateOf(thread.isResolved == true) }
    var editing by remember { mutableStateOf<Comment?>(null) }
    var deleting by remember { mutableStateOf<Comment?>(null) }
    var deletingThread by remember { mutableStateOf(false) }
    val client = appState.client
    val myID = appState.profile?.id

    suspend fun load() {
        client ?: return
        loading = true
        loadError = null
        try {
            comments = client.comments(thread.id)
            if (people.isEmpty()) people = runCatching { client.commentProfiles(fileID) }.getOrDefault(emptyMap())
            runCatching { client.markThreadRead(thread.id) }
        } catch (failure: Exception) {
            loadError = failure
        }
        loading = false
    }
    LaunchedEffect(thread.id) { load() }
    // Waiting replies went out: they are the thread's comments now.
    val sent = ViewerApp.instance.commentOutbox.sentRevision
    LaunchedEffect(sent) { if (sent > 0) load() }

    fun authorName(comment: Comment): String =
        people[comment.ownerId.orEmpty()]?.displayName
            ?: thread.ownerFullname?.takeIf { comment.ownerId != null && comment.ownerId == thread.ownerId }
            ?: context.getString(R.string.unknown)

    val serialized = CommentMention.serialize(reply.trim(), replyMentions)

    PenpotSheet(
        title = stringResource(R.string.comments),
        onDismiss = onDismiss,
        actions = {
            IconMenuButton(AppIcon.More, stringResource(R.string.thread_actions)) { dismiss ->
                MenuItem(stringResource(if (resolved) R.string.reopen else R.string.resolve), if (resolved) AppIcon.Restore else AppIcon.Tick, {
                    dismiss()
                    scope.launch {
                        try {
                            client?.setThreadResolved(thread.id, !resolved)
                            resolved = !resolved
                            onChange()
                        } catch (failure: Exception) {
                            error = context.errorMessage(failure)
                        }
                    }
                })
                if (thread.ownerId != null && thread.ownerId == myID) {
                    MenuItem(stringResource(R.string.delete_thread), AppIcon.Delete, { dismiss(); deletingThread = true }, destructive = true)
                }
            }
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().background(Penpot.colors.page).navigationBarsPadding().imePadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MentionComposer(reply, { reply = it }, replyMentions, { replyMentions = it }, teamID,
                    stringResource(R.string.reply), Modifier.weight(1f), suggestionsAbove = true)
                if (sending) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Penpot.colors.iconGray, strokeWidth = 2.dp)
                    }
                } else {
                    PenpotIconButton(
                        AppIcon.Send, stringResource(R.string.reply),
                        enabled = reply.isNotBlank() && serialized.length <= CommentMention.MAX_CONTENT_LENGTH,
                        onClick = {
                            // No connection: the reply waits in the outbox and shows under the thread.
                            fun queue() {
                                val app = ViewerApp.instance
                                val accountID = app.appState.accountID ?: return
                                app.commentOutbox.add(accountID, fileID, serialized, threadID = thread.id)
                                reply = ""
                                replyMentions = emptyList()
                            }
                            if (!ViewerApp.instance.network.isOnline) {
                                queue()
                            } else {
                                sending = true
                                scope.launch {
                                    try {
                                        client?.createComment(thread.id, serialized)
                                        reply = ""
                                        replyMentions = emptyList()
                                        load()
                                        onChange()
                                    } catch (failure: Exception) {
                                        if (OfflineStore.isConnectivityError(failure)) queue() else error = context.errorMessage(failure)
                                    }
                                    sending = false
                                }
                            }
                        },
                    )
                }
            }
        },
    ) { padding ->
        val failure = loadError
        when {
            loading && comments.isEmpty() -> LoadingView(Modifier.padding(padding), stringResource(R.string.loading_comments))
            failure != null && comments.isEmpty() -> ErrorStateView(context.errorMessage(failure), Modifier.padding(padding)) {
                scope.launch { load() }
            }
            else -> LazyColumn(
                Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(comments, key = { it.id }) { comment ->
                    CommentBubble(comment, authorName(comment), comment.ownerId != null && comment.ownerId == myID,
                        onEdit = { editing = comment }, onDelete = { deleting = comment })
                }
                // Replies written without a connection, waiting.
                items(PendingComments.replies(ViewerApp.instance.commentOutbox.items, appState.accountID, thread.id),
                    key = { "pending-" + it.id }) { item ->
                    PendingCommentRow(item)
                }
            }
        }
    }

    editing?.let { comment ->
        EditCommentSheet(comment.content.orEmpty(), teamID, onDismiss = { editing = null }) { content ->
            try {
                client?.updateComment(comment.id, content)
                load()
                onChange()
                true
            } catch (failure: Exception) {
                error = context.errorMessage(failure)
                false
            }
        }
    }
    deleting?.let { comment ->
        ConfirmDialog(stringResource(R.string.delete_this_comment), null, stringResource(R.string.delete), onConfirm = {
            scope.launch {
                try {
                    client?.deleteComment(comment.id)
                } catch (failure: Exception) {
                    error = context.errorMessage(failure)
                    return@launch
                }
                onChange()
                // Deleting a thread's first comment removes the whole thread; a passing
                // failure must not be taken for that.
                try {
                    val remaining = client?.comments(thread.id).orEmpty()
                    comments = remaining
                    if (remaining.isEmpty()) onDismiss()
                } catch (failure: PenpotError.Server) {
                    if (failure.status == 404) onDismiss() else comments = comments.filterNot { it.id == comment.id }
                } catch (failure: Exception) {
                    comments = comments.filterNot { it.id == comment.id }
                    if (comments.isEmpty()) onDismiss()
                }
            }
        }, onDismiss = { deleting = null })
    }
    if (deletingThread) {
        ConfirmDialog(stringResource(R.string.delete_this_thread_and_all_of_its_comments), null, stringResource(R.string.delete), onConfirm = {
            scope.launch {
                try {
                    client?.deleteCommentThread(thread.id)
                    onChange()
                    onDismiss()
                } catch (failure: Exception) {
                    error = context.errorMessage(failure)
                }
            }
        }, onDismiss = { deletingThread = false })
    }
    ErrorDialog(error) { error = null }
}

@Composable
private fun CommentBubble(comment: Comment, author: String, canModify: Boolean, onEdit: () -> Unit, onDelete: () -> Unit) {
    val colors = Penpot.colors
    Column(
        Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(8.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(author, Modifier.weight(1f), style = workSans(TextRole.Subheadline, FontWeight.Bold), maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(relativeDate(comment.createdAt), style = workSans(TextRole.Caption), color = colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (canModify) {
                IconMenuButton(AppIcon.More, stringResource(R.string.comment_actions), iconSize = 16.dp) { dismiss ->
                    MenuItem(stringResource(R.string.edit), AppIcon.Edit, { dismiss(); onEdit() })
                    MenuItem(stringResource(R.string.delete), AppIcon.Delete, { dismiss(); onDelete() }, destructive = true)
                }
            }
        }
        Text(mentionText(comment.content.orEmpty()), style = workSans(TextRole.Body))
    }
}

/** Edits a comment; its mentions are unpacked to text and serialized again on save. */
@Composable
private fun EditCommentSheet(initial: String, teamID: String?, onDismiss: () -> Unit, onSave: suspend (String) -> Boolean) {
    val display = remember { CommentMention.displayRepresentation(initial) }
    var text by remember { mutableStateOf(display.first) }
    var mentions by remember { mutableStateOf(display.second) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val serialized = CommentMention.serialize(text.trim(), mentions)
    PenpotSheet(
        stringResource(R.string.edit_comment), onDismiss, dismissible = !saving,
        actions = {
            androidx.compose.material3.TextButton(
                onClick = {
                    saving = true
                    scope.launch {
                        if (onSave(serialized)) onDismiss()
                        saving = false
                    }
                },
                enabled = text.isNotBlank() && !saving && serialized.length <= CommentMention.MAX_CONTENT_LENGTH,
            ) { BarActionText(stringResource(R.string.save), enabled = text.isNotBlank() && !saving) }
        },
    ) { padding ->
        Column(Modifier.padding(padding).padding(horizontal = 16.dp, vertical = 12.dp)) {
            MentionComposer(text, { text = it }, mentions, { mentions = it }, teamID, stringResource(R.string.edit_comment_2), minLines = 3)
        }
    }
}
