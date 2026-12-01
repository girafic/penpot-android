package io.github.girafic.viewerforpenpot.ui.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.CommentMention
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.Profile
import io.github.girafic.viewerforpenpot.model.TeamMember
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotAvatar
import io.github.girafic.viewerforpenpot.ui.components.PenpotField
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.dashboard.activeServer
import io.github.girafic.viewerforpenpot.ui.relativeDate
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/** A comment's text with its mentions as accent-colored, semibold `@Name` runs. */
@Composable
fun mentionText(content: String): AnnotatedString {
    val accent = Penpot.colors.accent
    return buildAnnotatedString {
        var cursor = 0
        for (match in CommentMention.matches(content)) {
            append(content.substring(cursor, match.range.first))
            pushStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold))
            append("@${match.name}")
            pop()
            cursor = match.range.last + 1
        }
        append(content.substring(cursor))
    }
}

/**
 * A thread as the inbox and a file's list show it: the author, the start of the text with
 * its mentions, the thread's number, the comment count and the unread badge.
 */
@Composable
fun CommentThreadRow(thread: CommentThread, modifier: Modifier = Modifier, fallbackProfile: Profile? = null) {
    val colors = Penpot.colors
    val author = thread.ownerFullname ?: fallbackProfile?.displayName ?: stringResource(R.string.unknown)
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PenpotAvatar(thread.ownerPhotoId ?: fallbackProfile?.photoId, activeServer, size = 32.dp, initials = author)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(author, Modifier.weight(1f, fill = false), style = workSans(TextRole.Subheadline, FontWeight.Bold),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (thread.isResolved == true) {
                    PenpotIcon(AppIcon.Tick, stringResource(R.string.resolved), size = 12.dp, tint = colors.secondaryText)
                }
                Spacer(Modifier.weight(1f))
                Text(relativeDate(thread.modifiedAt ?: thread.createdAt), style = workSans(TextRole.Caption), color = colors.secondaryText)
            }
            Text(mentionText(thread.content.orEmpty()), style = workSans(TextRole.Subheadline), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val caption = workSans(TextRole.Caption)
                thread.seqn?.let { Text("#$it", style = caption, color = colors.secondaryText) }
                val count = thread.countComments ?: 0
                Text(pluralStringResource(R.plurals.x_comments, count, count), style = caption, color = colors.secondaryText)
                Spacer(Modifier.weight(1f))
                if (thread.unreadCount > 0) UnreadBadge(thread.unreadCount)
            }
        }
    }
}

@Composable
private fun UnreadBadge(count: Int) {
    Text(
        stringResource(R.string.x_new_2, count),
        Modifier.background(Penpot.colors.accent, CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
        style = workSans(TextRole.Caption2, FontWeight.Bold), color = Penpot.colors.onAccent,
    )
}

/**
 * A comment field with Penpot's @mention suggestions: `@` at the end of a word lists the
 * team's members; a pick inserts `@Fullname ` and is remembered, so the text serializes to
 * wire markup on send. Without a team (or its members) it is a plain field.
 */
@Composable
fun MentionComposer(
    text: String,
    onTextChange: (String) -> Unit,
    mentions: List<CommentMention.Pick>,
    onMentionsChange: (List<CommentMention.Pick>) -> Unit,
    teamID: String?,
    placeholder: String,
    modifier: Modifier = Modifier,
    suggestionsAbove: Boolean = false,
    minLines: Int = 1,
) {
    var members by remember { mutableStateOf<List<TeamMember>>(emptyList()) }
    LaunchedEffect(teamID) {
        val client = ViewerApp.instance.appState.client ?: return@LaunchedEffect
        if (teamID != null) members = runCatching { client.teamMembers(teamID) }.getOrDefault(emptyList())
    }
    val suggestions = suggestions(text, members)
    val list: @Composable () -> Unit = {
        if (suggestions.isNotEmpty()) {
            Column(Modifier.heightIn(max = 168.dp).verticalScroll(rememberScrollState())) {
                for (member in suggestions) {
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val at = text.lastIndexOf('@')
                            val name = member.fullname ?: member.email ?: ""
                            if (at >= 0 && name.isNotEmpty()) {
                                onTextChange(text.substring(0, at) + "@$name ")
                                val pick = CommentMention.Pick(name, member.profileId ?: member.id)
                                if (pick !in mentions) onMentionsChange(mentions + pick)
                            }
                        }.padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PenpotAvatar(member.photoId, activeServer, size = 24.dp, initials = member.displayName)
                        Column {
                            Text(member.displayName.orEmpty(), style = workSans(TextRole.Subheadline))
                            member.email?.let { Text(it, style = workSans(TextRole.Caption2), color = Penpot.colors.secondaryText) }
                        }
                    }
                }
            }
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (suggestionsAbove) list()
        PenpotField(
            text, onTextChange, placeholder = placeholder, singleLine = false, minLines = minLines,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        if (!suggestionsAbove) list()
        // The markup is longer than what shows: the server's 750 characters come into view at 600.
        val length = CommentMention.serialize(text, mentions).length
        if (length > 600) {
            Text("$length/${CommentMention.MAX_CONTENT_LENGTH}", Modifier.fillMaxWidth(), style = workSans(TextRole.Caption2),
                color = if (length > CommentMention.MAX_CONTENT_LENGTH) Penpot.colors.dangerText else Penpot.colors.secondaryText,
                textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
}

/** The members matching the `@…` the text ends with (the `@` starting a word), eight at most. */
private fun suggestions(text: String, members: List<TeamMember>): List<TeamMember> {
    if (members.isEmpty()) return emptyList()
    val at = text.lastIndexOf('@')
    if (at < 0) return emptyList()
    if (at > 0 && !text[at - 1].isWhitespace()) return emptyList()
    val query = text.substring(at + 1)
    if (query.length > 40 || '\n' in query || '[' in query) return emptyList()
    // Right after a pick the text ends with "@Fullname ": not again.
    val trimmed = query.trim()
    if (query.endsWith(" ") && members.any { it.fullname == trimmed }) return emptyList()
    val needle = trimmed.lowercase()
    val pool = if (needle.isEmpty()) members else members.filter {
        it.fullname?.lowercase()?.contains(needle) == true || it.email?.lowercase()?.contains(needle) == true
    }
    return pool.take(8)
}

/** Keeps the bottom composer apart from what is above it. */
@Composable
fun ComposerBar(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxWidth().background(Penpot.colors.page).padding(horizontal = 16.dp, vertical = 10.dp),
    ) { content() }
}

