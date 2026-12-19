package io.github.girafic.viewerforpenpot.ui.dashboard

import io.github.girafic.viewerforpenpot.ui.viewer.ReadableWidth
import io.github.girafic.viewerforpenpot.ui.viewer.penpotReadableWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.model.Project
import io.github.girafic.viewerforpenpot.net.builtinTemplates
import io.github.girafic.viewerforpenpot.net.deletedFiles
import io.github.girafic.viewerforpenpot.net.fontVariants
import io.github.girafic.viewerforpenpot.net.recentFiles
import io.github.girafic.viewerforpenpot.net.sharedLibraries
import io.github.girafic.viewerforpenpot.ui.LoaderContent
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotLabel
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.rememberLoader
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** What a team's dashboard shows. The counts are garnish: a failing one shows none. */
data class TeamOverview(
    val projects: List<Project>,
    val recentFiles: List<FileListItem>,
    val memberCount: Int?,
    val deletedCount: Int?,
    /** Families, as the Fonts screen groups them, not variants. */
    val fontCount: Int?,
    val libraryCount: Int?,
    val templateCount: Int?,
) {
    /** Active projects in the server's order. */
    val active: List<Project> get() = projects.filter { it.deletedAt == null }
    val drafts: Project? get() = active.firstOrNull { it.isDefaultProject }
    val regular: List<Project> get() = active.filterNot { it.isDefaultProject }
    val pinned: List<Project> get() = regular.filter { it.isPinnedFlag }
}

/** Where the dashboard goes. */
interface TeamNavigation {
    fun openFile(file: FileListItem)
    fun openProjects()
    fun openProject(project: Project)
    fun openMembers()
    fun openFonts()
    fun openLibraries()
    fun openTemplates()
    fun openDeleted()
    fun openRecentFiles()
    fun openSearch()
}

/** A team's overview: its projects, recent files and counts (the team screen's, the wide dashboard's sidebar's). */
suspend fun loadTeamOverview(teamID: String, isDefault: Boolean): TeamOverview {
    val client = ViewerApp.instance.appState.client ?: error("signed out")
    return coroutineScope {
        val deleted = async { runCatching { client.deletedFiles(teamID).size }.getOrNull() }
        val fonts = async { runCatching { client.fontVariants(teamID).map { it.fontId ?: it.fontFamily }.toSet().size }.getOrNull() }
        val libraries = async { runCatching { client.sharedLibraries(teamID).size }.getOrNull() }
        val templates = async { runCatching { client.builtinTemplates().size }.getOrNull() }
        val recent = async { runCatching { client.recentFiles(teamID) }.getOrDefault(emptyList()) }
        // The personal team has no members page (the server refuses invitations there).
        val members = async { if (isDefault) null else runCatching { client.teamMembers(teamID).size }.getOrNull() }
        TeamOverview(
            projects = client.projects(teamID), recentFiles = recent.await(), memberCount = members.await(),
            deletedCount = deleted.await(), fontCount = fonts.await(), libraryCount = libraries.await(),
            templateCount = templates.await(),
        )
    }
}

/**
 * A team's dashboard as a menu of its parts, like Penpot's web sidebar: recent files,
 * projects, drafts, members, sources (fonts, libraries, templates), recently deleted and
 * the pinned projects (the iOS app's `TeamDashboardView`).
 */
@Composable
fun TeamScreen(teamID: String, name: String, isDefault: Boolean, navigation: TeamNavigation, onBack: () -> Unit) {
    val loader = rememberLoader("team-$teamID") { loadTeamOverview(teamID, isDefault) }
    PenpotScaffold(
        title = teamName(name, isDefault),
        subtitle = ViewerApp.instance.appState.accountSubtitle,
        onBack = onBack,
        actions = { PenpotIconButton(AppIcon.Search, stringResource(R.string.search_files), navigation::openSearch) },
    ) { padding ->
        LoaderContent(loader, padding, stringResource(R.string.loading_projects)) { team ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
                    .penpotReadableWidth(ReadableWidth.List),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (team.recentFiles.isNotEmpty()) RecentFilesStrip(team.recentFiles, navigation)

                PenpotCard {
                    CountRow(AppIcon.Folder, stringResource(R.string.projects), team.regular.size, navigation::openProjects)
                    team.drafts?.let { drafts ->
                        PenpotCardDivider()
                        CountRow(AppIcon.Document, stringResource(R.string.drafts), drafts.fileCount) { navigation.openProject(drafts) }
                    }
                    if (!isDefault) {
                        PenpotCardDivider()
                        CountRow(AppIcon.User, stringResource(R.string.members), team.memberCount, navigation::openMembers)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PenpotLabel(stringResource(R.string.sources))
                    PenpotCard {
                        CountRow(AppIcon.Text, stringResource(R.string.fonts), team.fontCount, navigation::openFonts)
                        PenpotCardDivider()
                        CountRow(AppIcon.Library, stringResource(R.string.libraries), team.libraryCount, navigation::openLibraries)
                        PenpotCardDivider()
                        CountRow(AppIcon.Template, stringResource(R.string.templates), team.templateCount, navigation::openTemplates)
                    }
                }

                PenpotCard {
                    CountRow(AppIcon.Delete, stringResource(R.string.recently_deleted), team.deletedCount, navigation::openDeleted)
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PenpotLabel(stringResource(R.string.pinned_projects))
                    PenpotCard {
                        if (team.pinned.isEmpty()) {
                            PenpotCardRow {
                                Text(stringResource(R.string.pinned_projects_will_appear_here), color = Penpot.colors.secondaryText)
                            }
                        } else {
                            team.pinned.forEachIndexed { index, project ->
                                if (index > 0) PenpotCardDivider()
                                CountRow(AppIcon.Pin, project.name, project.fileCount) { navigation.openProject(project) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The newest files as cards in a row, without a card behind them (each card has its own
 * surface), and "Show All" past eight.
 */
@Composable
private fun RecentFilesStrip(files: List<FileListItem>, navigation: TeamNavigation) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PenpotLabel(stringResource(R.string.recent_files))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(files.take(8), key = { it.id }) { file ->
                ContextMenuBox(onClick = { navigation.openFile(file) }, Modifier.width(150.dp)) { FileCard(file) }
            }
        }
        if (files.size > 8) {
            PenpotCard {
                PenpotCardRow(onClick = navigation::openRecentFiles, trailing = { Text("${files.size}") }) {
                    Text(stringResource(R.string.show_all))
                }
            }
        }
    }
}

/** A card row with an icon, a label and a count before the chevron; no count while unknown. */
@Composable
fun CountRow(icon: AppIcon, label: String, count: Int?, onClick: () -> Unit) {
    PenpotCardRow(onClick = onClick, trailing = count?.let { { Text("$it") } }) {
        PenpotIcon(icon, null, tint = Penpot.colors.iconGray)
        Text(label)
    }
}
