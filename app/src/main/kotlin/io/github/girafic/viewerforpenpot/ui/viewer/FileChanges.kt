package io.github.girafic.viewerforpenpot.ui.viewer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.LiveChange
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.ButtonSize
import io.github.girafic.viewerforpenpot.ui.components.PenpotAvatar
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotSheet
import io.github.girafic.viewerforpenpot.ui.relativeDate
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.delay
import java.time.Instant

/** Now, moving on every 30 seconds: the times of the changes move on while they show. */
@Composable
private fun rememberNow(): Instant {
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = Instant.now()
        }
    }
    return now
}

/** Who saved a change: their names, or "Unknown" before the team's profiles are in. */
@Composable
private fun who(change: LiveChange, live: LiveFile): String {
    if (change.kind == LiveChange.Kind.Restored) return stringResource(R.string.a_version_was_restored)
    val unknown = stringResource(R.string.unknown)
    return change.profileIDs.map { live.profiles[it]?.displayName ?: unknown }.ifEmpty { listOf(unknown) }.joinToString(", ")
}

/** The file screen's row for [LiveFile.changes] (the iOS app's `FileChangesRow`): the latest one, a tap lists them all. */
@Composable
fun FileChangesRow(live: LiveFile, onClick: () -> Unit) {
    val latest = live.changes.firstOrNull() ?: return
    val locale = LocalConfiguration.current.locales[0]
    val now = rememberNow()
    val parts = buildList {
        add(who(latest, live))
        when (latest.kind) {
            LiveChange.Kind.Boards ->
                if (latest.boards.isNotEmpty()) add(latest.boards.joinToString(", ") { it.name }) else latest.pageName?.let(::add)
            LiveChange.Kind.Pages -> add(stringResource(R.string.pages_added_renamed_or_deleted))
            LiveChange.Kind.Restored -> Unit
        }
        add(relativeDate(Instant.ofEpochMilli(latest.at), now, locale))
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        PenpotIcon(AppIcon.Edit, null, Modifier.size(26.dp).padding(5.dp), tint = Penpot.colors.iconGray)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(stringResource(R.string.changes), style = workSans(TextRole.Caption, FontWeight.SemiBold), color = Penpot.colors.iconGray)
            Text(parts.joinToString(" · "), style = workSans(TextRole.Footnote), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PenpotIcon(AppIcon.ChevronRight, null, Modifier.size(13.dp), tint = Penpot.colors.secondaryText)
    }
}

/**
 * What others saved while the file is open (the iOS app's `FileChangesSheet`): who, on which
 * page, which boards, how long ago. A board opens from here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FileChangesSheet(live: LiveFile, onOpen: (Board) -> Unit, onDismiss: () -> Unit) {
    val server = ViewerApp.instance.appState.client?.baseURL?.toString()?.trimEnd('/')
    val locale = LocalConfiguration.current.locales[0]
    val now = rememberNow()
    PenpotSheet(stringResource(R.string.changes), onDismiss) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp).penpotReadableWidth(ReadableWidth.List),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.saved_by_others_since_you_opened_the_file), style = workSans(TextRole.Footnote),
                color = Penpot.colors.secondaryText)
            PenpotCard {
                live.changes.forEachIndexed { index, change ->
                    if (index > 0) PenpotCardDivider()
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (change.kind == LiveChange.Kind.Restored) {
                            PenpotIcon(AppIcon.History, null, Modifier.size(28.dp).padding(6.dp), tint = Penpot.colors.iconGray)
                        } else {
                            val profile = change.profileIDs.firstOrNull()?.let { live.profiles[it] }
                            PenpotAvatar(profile?.photoId, server, size = 28.dp, initials = profile?.displayName)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(who(change, live), Modifier.weight(1f), style = workSans(TextRole.Subheadline, FontWeight.SemiBold),
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.size(8.dp))
                                Text(relativeDate(Instant.ofEpochMilli(change.at), now, locale), style = workSans(TextRole.Caption),
                                    color = Penpot.colors.secondaryText, maxLines = 1)
                            }
                            when (change.kind) {
                                LiveChange.Kind.Restored -> Unit
                                LiveChange.Kind.Pages -> Text(stringResource(R.string.pages_added_renamed_or_deleted),
                                    style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText)
                                LiveChange.Kind.Boards -> {
                                    change.pageName?.let {
                                        Text(it, style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText)
                                    }
                                    if (change.boards.isNotEmpty()) {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            for (board in change.boards) {
                                                PenpotButton(board.name, { onOpen(board) }, role = ButtonRole.Secondary,
                                                    size = ButtonSize.Compact, icon = AppIcon.Board)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
