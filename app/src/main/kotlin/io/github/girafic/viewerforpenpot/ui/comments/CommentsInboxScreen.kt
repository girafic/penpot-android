package io.github.girafic.viewerforpenpot.ui.comments

import io.github.girafic.viewerforpenpot.ui.viewer.ReadableWidth
import io.github.girafic.viewerforpenpot.ui.viewer.readableListPadding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.PenpotDate
import io.github.girafic.viewerforpenpot.ui.LoaderContent
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotLabel
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.rememberLoader
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.launch

/**
 * The unread threads of every team, by file (the iOS app's `CommentsInboxView`). Penpot
 * lists only unread threads team-wide; read ones are in their file.
 */
@Composable
fun CommentsInboxScreen(onBack: (() -> Unit)?, onChange: () -> Unit = {}) {
    val appState = ViewerApp.instance.appState
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader("inbox") {
        val client = appState.client ?: error("signed out")
        client.unreadCommentThreads(client.teams())
    }
    var selected by remember { mutableStateOf<CommentThread?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var marking by remember { mutableStateOf(false) }
    PenpotScaffold(
        title = stringResource(R.string.comments),
        subtitle = appState.accountSubtitle,
        onBack = onBack,
        actions = {
            if (!loader.value.isNullOrEmpty()) {
                TextButton(enabled = !marking, onClick = {
                    marking = true
                    scope.launch {
                        try {
                            appState.client?.markThreadsRead(loader.value.orEmpty().map { it.id })
                            loader.value = emptyList()
                            onChange()
                        } catch (failure: Exception) {
                            error = context.errorMessage(failure)
                        }
                        marking = false
                    }
                }) { Text(stringResource(R.string.mark_all_read), color = Penpot.colors.accent, style = workSans(TextRole.Subheadline, FontWeight.Medium)) }
            }
        },
    ) { padding ->
        LoaderContent(
            loader, padding, stringResource(R.string.loading_comments), isEmpty = { it.isEmpty() },
            empty = {
                EmptyStateView(stringResource(R.string.no_unread_comments), AppIcon.Comments,
                    description = stringResource(R.string.new_comments_on_your_team_s_files_show_up_here))
            },
        ) { threads ->
            // By file, the file with the newest thread first (threads come newest first).
            val groups = threads.groupBy { it.fileId.orEmpty() }.values
                .sortedByDescending { PenpotDate.sortKey(it.first().modifiedAt ?: it.first().createdAt) }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = readableListPadding(maxWidth, ReadableWidth.List), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(groups, key = { it.first().fileId.orEmpty() }) { group ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            PenpotLabel(group.first().fileName.orEmpty())
                            PenpotCard {
                                group.forEachIndexed { index, thread ->
                                    if (index > 0) PenpotCardDivider()
                                    CommentThreadRow(thread, Modifier.clickable { selected = thread }.padding(horizontal = 14.dp, vertical = 8.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    selected?.let { thread ->
        val fileID = thread.fileId
        if (fileID != null) {
            // Reading marks the thread read: the inbox catches up once the sheet is gone.
            CommentThreadSheet(fileID, thread, onDismiss = {
                selected = null
                loader.reload()
                onChange()
            })
        }
    }
    ErrorDialog(error) { error = null }
}
