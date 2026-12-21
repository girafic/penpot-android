package io.github.girafic.viewerforpenpot.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Team
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.MenuDivider
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotAvatar
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.PencilLoader
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/** What the wide dashboard shows beside its sidebar (the iOS app's `DashboardSection`). */
enum class DashboardSection {
    Search, Recent, Projects, Drafts, Members, Fonts, Libraries, Templates, Deleted,
    /** A pinned project's files. */
    Project,
    Comments, Offline, Favorites, Settings;

    /** Sections of the team picked in the sidebar; the others are the account's. */
    val isTeamSection: Boolean get() = this != Comments && this != Offline && this != Favorites && this != Settings
}

/**
 * The dashboard's sidebar on wide screens, as Penpot's dashboard has it
 * (`dashboard/sidebar.cljs`; the iOS app's `DashboardSidebar`): the app's inbox and files kept
 * offline, the team selector with the team's actions, then the team's search, recent files,
 * projects, drafts, members, sources, recently deleted and pinned projects. A pick shows its
 * screen beside the sidebar, which stays while that screen goes deeper.
 */
@Composable
fun DashboardSidebar(
    teams: List<Team>,
    team: Team?,
    overview: TeamOverview?,
    section: DashboardSection,
    projectID: String?,
    unreadCount: Int,
    offlineCount: Int,
    actions: TeamActions,
    onSelectTeam: (Team) -> Unit,
    onSelect: (DashboardSection, String?) -> Unit,
    onOpenLink: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val appState = ViewerApp.instance.appState
    val baseURL = appState.client?.baseURL?.toString()?.trimEnd('/')
    Column(modifier.background(Penpot.colors.page).statusBarsPadding().navigationBarsPadding()) {
        // The dashboard's bar: the title, a link to open. The account is at the foot, as in Penpot.
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.dashboard), Modifier.weight(1f).padding(start = 8.dp),
                style = workSans(TextRole.Headline), maxLines = 1, overflow = TextOverflow.Ellipsis)
            PenpotIconButton(AppIcon.ExternalLink, stringResource(R.string.open_link), onOpenLink)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val row: @Composable (String, AppIcon, Int?, DashboardSection, String?) -> Unit = { label, icon, count, item, project ->
                SidebarRow(label, icon, count, selected = item == section && project == projectID) { onSelect(item, project) }
            }
            row(stringResource(R.string.comments), AppIcon.Comments, unreadCount.takeIf { it > 0 }, DashboardSection.Comments, null)
            row(stringResource(R.string.offline), AppIcon.Offline, offlineCount.takeIf { it > 0 }, DashboardSection.Offline, null)
            val favorites = ViewerApp.instance.favorites.list(appState.accountID).size
            row(stringResource(R.string.favorites), AppIcon.Star, favorites.takeIf { it > 0 }, DashboardSection.Favorites, null)
            HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), color = Penpot.colors.foreground.copy(alpha = 0.1f))
            TeamPicker(teams, team, actions, onSelectTeam)
            Spacer(Modifier.height(8.dp))
            if (team == null || overview == null) {
                Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) { PencilLoader(Modifier.width(36.dp)) }
            } else {
                row(stringResource(R.string.search_files), AppIcon.Search, null, DashboardSection.Search, null)
                if (overview.recentFiles.isNotEmpty()) {
                    row(stringResource(R.string.recent_files), AppIcon.Recent, null, DashboardSection.Recent, null)
                }
                row(stringResource(R.string.projects), AppIcon.Folder, overview.regular.size, DashboardSection.Projects, null)
                overview.drafts?.let { row(stringResource(R.string.drafts), AppIcon.Document, it.fileCount, DashboardSection.Drafts, null) }
                // The default "Personal Projects" team is personal: no members page, as on the web.
                if (team.isDefault != true) {
                    row(stringResource(R.string.members), AppIcon.User, overview.memberCount, DashboardSection.Members, null)
                }
                SectionTitle(stringResource(R.string.sources))
                row(stringResource(R.string.fonts), AppIcon.Text, overview.fontCount, DashboardSection.Fonts, null)
                row(stringResource(R.string.libraries), AppIcon.Library, overview.libraryCount, DashboardSection.Libraries, null)
                row(stringResource(R.string.templates), AppIcon.Template, overview.templateCount, DashboardSection.Templates, null)
                row(stringResource(R.string.recently_deleted), AppIcon.Delete, overview.deletedCount, DashboardSection.Deleted, null)
                SectionTitle(stringResource(R.string.pinned_projects))
                if (overview.pinned.isEmpty()) {
                    Text(stringResource(R.string.pinned_projects_will_appear_here), Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText)
                } else {
                    overview.pinned.forEach { project ->
                        row(project.name, AppIcon.Pin, project.fileCount, DashboardSection.Project, project.id)
                    }
                }
            }
        }
        SidebarProfile(selected = section == DashboardSection.Settings) { onSelect(DashboardSection.Settings, null) }
    }
}

/**
 * Penpot's profile at the foot of its dashboard sidebar (`profile-section*`; the iOS app's
 * `sidebarProfile`): the avatar and the name, the account's server (or email) below where there
 * are several. A tap opens Settings.
 */
@Composable
private fun SidebarProfile(selected: Boolean, onClick: () -> Unit) {
    val appState = ViewerApp.instance.appState
    val baseURL = appState.client?.baseURL?.toString()?.trimEnd('/')
    val name = appState.profile?.displayName ?: appState.lastEmail ?: stringResource(R.string.account)
    val active = appState.accounts.firstOrNull { it.id == appState.accountID }
    Column {
        HorizontalDivider(color = Penpot.colors.foreground.copy(alpha = 0.1f))
        Row(
            Modifier.padding(8.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(if (selected) Penpot.colors.surfacePressed else Penpot.colors.page)
                .clickable(onClick = onClick).semantics { this.selected = selected }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PenpotAvatar(appState.profile?.photoId, baseURL, size = 32.dp, initials = name)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(name, style = workSans(TextRole.Subheadline, if (selected) FontWeight.SemiBold else FontWeight.Medium),
                    color = if (selected) Penpot.colors.accent else Penpot.colors.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (appState.accounts.size > 1 && active != null) {
                    Text(active.distinction(appState.accounts), style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Penpot's team selector: the team on screen, the others and the team's actions a tap away. */
@Composable
private fun TeamPicker(teams: List<Team>, team: Team?, actions: TeamActions, onSelectTeam: (Team) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val baseURL = ViewerApp.instance.appState.client?.baseURL?.toString()?.trimEnd('/')
    Box {
        Row(
            Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(8.dp)).background(Penpot.colors.surface)
                .clickable { open = true }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (team != null) {
                val isDefault = team.isDefault == true
                PenpotAvatar(
                    team.photoId, baseURL, size = 28.dp, fallbackIcon = AppIcon.Teams,
                    fallbackAsset = if (isDefault) R.drawable.penpot_logo else null,
                    initials = if (isDefault) null else team.name,
                )
                Text(teamName(team.name, isDefault), Modifier.weight(1f), style = workSans(TextRole.Subheadline, FontWeight.SemiBold),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Spacer(Modifier.weight(1f))
            }
            PenpotIcon(AppIcon.ChevronDown, null, size = 12.dp, tint = Penpot.colors.iconGray)
        }
        DropdownMenu(open, { open = false }, containerColor = Penpot.colors.surface) {
            teams.forEach { item ->
                MenuItem(teamName(item.name, item.isDefault == true), null, { open = false; onSelectTeam(item) }, checked = item.id == team?.id)
            }
            if (team != null && team.isDefault != true) {
                MenuDivider()
                TeamMenuItems(team, actions) { open = false }
            }
            MenuDivider()
            MenuItem(stringResource(R.string.new_team), AppIcon.Add, { open = false; actions.creating = true })
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title.uppercase(), Modifier.padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 4.dp),
        style = workSans(TextRole.Caption, FontWeight.SemiBold), color = Penpot.colors.iconGray)
}

@Composable
private fun SidebarRow(label: String, icon: AppIcon, count: Int?, selected: Boolean, onClick: () -> Unit) {
    val color = if (selected) Penpot.colors.accent else Penpot.colors.foreground
    Row(
        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(8.dp))
            .background(if (selected) Penpot.colors.surfacePressed else Penpot.colors.page)
            .clickable(onClick = onClick).semantics { this.selected = selected }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PenpotIcon(icon, null, size = 16.dp, tint = color)
        Text(label, Modifier.weight(1f), style = workSans(TextRole.Subheadline, if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null) Text("$count", style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText)
    }
}
