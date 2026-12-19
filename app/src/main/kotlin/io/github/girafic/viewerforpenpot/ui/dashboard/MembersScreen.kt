package io.github.girafic.viewerforpenpot.ui.dashboard

import io.github.girafic.viewerforpenpot.ui.viewer.ReadableWidth
import io.github.girafic.viewerforpenpot.ui.viewer.readableListPadding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.TeamInvitation
import io.github.girafic.viewerforpenpot.model.TeamMember
import io.github.girafic.viewerforpenpot.model.TeamRole
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.createTeamInvitations
import io.github.girafic.viewerforpenpot.net.deleteTeamInvitation
import io.github.girafic.viewerforpenpot.net.deleteTeamMember
import io.github.girafic.viewerforpenpot.net.leaveTeam
import io.github.girafic.viewerforpenpot.net.teamInvitations
import io.github.girafic.viewerforpenpot.net.updateTeamInvitationRole
import io.github.girafic.viewerforpenpot.net.updateTeamMemberRole
import io.github.girafic.viewerforpenpot.ui.comments.BarActionText
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ConfirmDialog
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.components.MenuDivider
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.MessageDialog
import io.github.girafic.viewerforpenpot.ui.components.PenpotAvatar
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotField
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotLabel
import io.github.girafic.viewerforpenpot.ui.components.PenpotMenuPicker
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.components.PenpotSheet
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** A role's name, as Penpot's dashboard writes it. */
@Composable
fun TeamRole.label(): String = stringResource(
    when (this) {
        TeamRole.OWNER -> R.string.owner
        TeamRole.ADMIN -> R.string.admin
        TeamRole.EDITOR -> R.string.editor
        TeamRole.VIEWER -> R.string.viewer
    },
)

/**
 * A team's members and pending invitations, as Penpot's web members page (the iOS app's
 * `TeamMembersView`). Everyone sees the list; inviting, roles, removing and the invitations
 * are for admins and the owner. Anyone may leave; an owner with others in the team names the
 * new owner first. [onTeamLeft] takes the screen and the team away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MembersScreen(teamID: String, teamName: String, onTeamLeft: () -> Unit, onBack: (() -> Unit)?) {
    val appState = ViewerApp.instance.appState
    val client = appState.client
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var members by remember { mutableStateOf<List<TeamMember>>(emptyList()) }
    /** Null while loading or where the server has no invitations: the section hides then. */
    var invitations by remember { mutableStateOf<List<TeamInvitation>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<Throwable?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var inviting by remember { mutableStateOf(false) }
    var pickingOwner by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<TeamMember?>(null) }
    var deletingInvitation by remember { mutableStateOf<TeamInvitation?>(null) }
    var transferring by remember { mutableStateOf<TeamMember?>(null) }
    var leaving by remember { mutableStateOf(false) }

    LaunchedEffect(attempt) {
        client ?: return@LaunchedEffect
        loading = true
        loadError = null
        try {
            // Invitations failing (an older server) mustn't blank the members.
            val pending = async { runCatching { client.teamInvitations(teamID) }.getOrNull() }
            members = client.teamMembers(teamID)
            invitations = pending.await()
        } catch (failure: PenpotError.Unauthorized) {
            appState.logout()
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            loadError = failure
        }
        loading = false
    }
    fun act(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
                attempt += 1
            } catch (failure: PenpotError.Unauthorized) {
                appState.logout()
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                actionError = context.errorMessage(failure)
            }
        }
    }

    fun isSelf(member: TeamMember): Boolean {
        val myID = appState.profile?.id
        if (myID != null && (member.id == myID || member.profileId == myID)) return true
        val email = appState.lastEmail ?: return false
        return member.email.equals(email, ignoreCase = true)
    }
    val me = members.firstOrNull(::isSelf)
    val isAdmin = me?.role == TeamRole.OWNER || me?.role == TeamRole.ADMIN
    val isOwner = me?.role == TeamRole.OWNER
    val sorted = members.sortedWith(compareBy<TeamMember> { it.role.rank }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.displayName.orEmpty() })
    /** Admins and the owner change everyone's role but the owner's and their own. */
    fun canEditRole(member: TeamMember) = isAdmin && member.role != TeamRole.OWNER && !isSelf(member)
    fun startLeave() {
        // The owner hands the team over before leaving.
        if (isOwner && members.size > 1) pickingOwner = true else leaving = true
    }
    val memberID: (TeamMember) -> String = { it.profileId ?: it.id }

    PenpotScaffold(
        title = stringResource(R.string.members),
        subtitle = appState.accountSubtitle,
        onBack = onBack,
        actions = {
            if (isAdmin) PenpotIconButton(AppIcon.Add, stringResource(R.string.invite_members), { inviting = true })
        },
    ) { padding ->
        when {
            loading && members.isEmpty() -> LoadingView(Modifier.padding(padding), stringResource(R.string.loading_members))
            loadError != null && members.isEmpty() -> ErrorStateView(context.errorMessage(loadError!!), Modifier.padding(padding)) { attempt += 1 }
            else -> PullToRefreshBox(loading, { attempt += 1 }, Modifier.padding(padding)) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = readableListPadding(maxWidth, ReadableWidth.Table), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        item {
                            PenpotCard {
                                sorted.forEachIndexed { index, member ->
                                    if (index > 0) PenpotCardDivider()
                                    val mine = isSelf(member)
                                    ContextMenuBox(onClick = {}, menu = when {
                                        // A sole owner can't leave (the server refuses): the team is deleted instead.
                                        mine && !(isOwner && members.size <= 1) -> { dismiss ->
                                            MenuItem(stringResource(R.string.leave_team), AppIcon.Leave, { dismiss(); startLeave() }, destructive = true)
                                        }
                                        !mine && isAdmin && member.role != TeamRole.OWNER -> { dismiss ->
                                            MenuItem(stringResource(R.string.remove_member), AppIcon.Delete, { dismiss(); removing = member }, destructive = true)
                                        }
                                        else -> null
                                    }) {
                                        PenpotCardRow(trailing = {
                                            RoleControl(member, canEditRole(member), isOwner,
                                                onRole = { role -> if (role != member.role) act { client?.updateTeamMemberRole(teamID, memberID(member), role) } },
                                                onTransfer = { transferring = member })
                                        }) {
                                            PenpotAvatar(member.photoId, client?.baseURL?.toString(), size = 36.dp, initials = member.displayName)
                                            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    Text(member.displayName.orEmpty(), style = workSans(TextRole.Subheadline), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    if (mine) Text(stringResource(R.string.you), style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
                                                }
                                                member.email?.let { Text(it, style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        invitations?.let { pending ->
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PenpotLabel(stringResource(R.string.pending_invitations))
                                    PenpotCard {
                                        if (pending.isEmpty()) {
                                            PenpotCardRow { Text(stringResource(R.string.no_pending_invitations), color = Penpot.colors.secondaryText) }
                                        }
                                        pending.forEachIndexed { index, invitation ->
                                            if (index > 0) PenpotCardDivider()
                                            ContextMenuBox(onClick = {}, menu = if (!isAdmin) null else { dismiss ->
                                                // Penpot has no resend: inviting again sends it again, and revives an expired one.
                                                MenuItem(stringResource(R.string.resend_invitation), AppIcon.Send, {
                                                    dismiss()
                                                    act { client?.createTeamInvitations(teamID, listOf(invitation.email), invitation.teamRole) }
                                                })
                                                MenuDivider()
                                                for (role in TeamRole.assignable) {
                                                    MenuItem(role.label(), null, {
                                                        dismiss()
                                                        if (role != invitation.teamRole) act { client?.updateTeamInvitationRole(teamID, invitation.email, role) }
                                                    }, checked = role == invitation.teamRole)
                                                }
                                                MenuDivider()
                                                MenuItem(stringResource(R.string.delete_invitation), AppIcon.Delete, { dismiss(); deletingInvitation = invitation },
                                                    destructive = true)
                                            }) {
                                                PenpotCardRow(trailing = {
                                                    if (invitation.expired == true) {
                                                        Text(stringResource(R.string.expired),
                                                            Modifier.background(Penpot.colors.surfacePressed, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp),
                                                            style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
                                                    }
                                                }) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(invitation.email, style = workSans(TextRole.Subheadline), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text(invitation.teamRole.label(), style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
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
    }

    if (inviting) InviteMembersSheet(teamID, onInvited = { attempt += 1 }) { inviting = false }
    if (pickingOwner) {
        MoveSheet(
            stringResource(R.string.select_new_owner),
            load = { sorted.filterNot(::isSelf).map { MoveTarget(memberID(it), it.displayName.orEmpty()) } },
            onSelect = { target ->
                client?.leaveTeam(teamID, reassignTo = target.id)
                onTeamLeft()
            },
            onDismiss = { pickingOwner = false },
        )
    }
    removing?.let { member ->
        ConfirmDialog(stringResource(R.string.remove_member), stringResource(R.string.x_will_be_removed_from_the_team, member.displayName.orEmpty()),
            stringResource(R.string.remove), onConfirm = {
                removing = null
                act { client?.deleteTeamMember(teamID, memberID(member)) }
            }, onDismiss = { removing = null })
    }
    deletingInvitation?.let { invitation ->
        ConfirmDialog(stringResource(R.string.delete_invitation), stringResource(R.string.the_invitation_to_x_will_be_deleted, invitation.email),
            stringResource(R.string.delete), onConfirm = {
                deletingInvitation = null
                act { client?.deleteTeamInvitation(teamID, invitation.email) }
            }, onDismiss = { deletingInvitation = null })
    }
    transferring?.let { member ->
        ConfirmDialog(stringResource(R.string.transfer_ownership),
            stringResource(R.string.x_will_become_the_owner_of_this_team_you_will_become_an, member.displayName.orEmpty()),
            stringResource(R.string.transfer), onConfirm = {
                transferring = null
                act { client?.updateTeamMemberRole(teamID, memberID(member), TeamRole.OWNER) }
            }, onDismiss = { transferring = null })
    }
    if (leaving) {
        ConfirmDialog(stringResource(R.string.leave_team), stringResource(R.string.you_will_lose_access_to_x, teamName),
            stringResource(R.string.leave), onConfirm = {
                leaving = false
                scope.launch {
                    try {
                        client?.leaveTeam(teamID)
                        onTeamLeft()
                    } catch (failure: PenpotError.Unauthorized) {
                        appState.logout()
                    } catch (failure: Exception) {
                        if (failure is kotlinx.coroutines.CancellationException) throw failure
                        actionError = context.errorMessage(failure)
                    }
                }
            }, onDismiss = { leaving = false })
    }
    ErrorDialog(actionError) { actionError = null }
}

/** A member's role: a menu where it may be changed (and, for the owner, handed over), else its name. */
@Composable
private fun RoleControl(member: TeamMember, editable: Boolean, isOwner: Boolean, onRole: (TeamRole) -> Unit, onTransfer: () -> Unit) {
    if (!editable) {
        Text(member.role.label(), style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText)
        return
    }
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }) {
            Text(member.role.label(), style = workSans(TextRole.Subheadline), color = Penpot.colors.accent)
            PenpotIcon(AppIcon.ChevronDown, null, Modifier.padding(start = 4.dp), size = 10.dp, tint = Penpot.colors.accent)
        }
        DropdownMenu(open, { open = false }, containerColor = Penpot.colors.page) {
            for (role in TeamRole.assignable) {
                MenuItem(role.label(), null, { open = false; onRole(role) }, checked = role == member.role)
            }
            if (isOwner) {
                MenuDivider()
                MenuItem(stringResource(R.string.transfer_ownership), null, { open = false; onTransfer() })
            }
        }
    }
}

/**
 * Invites people by email (`create-team-invitations`): several addresses, separated by commas
 * or spaces, with one role. The server takes 25 at a time.
 */
@Composable
private fun InviteMembersSheet(teamID: String, onInvited: () -> Unit, onDismiss: () -> Unit) {
    val appState = ViewerApp.instance.appState
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(TeamRole.EDITOR) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var allMembers by remember { mutableStateOf(false) }
    // Split on commas, semicolons and spaces, lowercased, each once; the server checks each.
    val emails = text.split(Regex("[,;\\s]+")).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
    val invalidTemplate = stringResource(R.string.invalid_email_address_x, "%s")
    val tooMany = stringResource(R.string.you_can_invite_up_to_25_people_at_once)
    PenpotSheet(
        stringResource(R.string.invite_members), onDismiss, dismissible = !sending,
        actions = {
            TextButton(
                onClick = {
                    val invalid = emails.firstOrNull { !Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(it) }
                    when {
                        invalid != null -> error = invalidTemplate.replace("%s", invalid)
                        emails.size > 25 -> error = tooMany
                        else -> {
                            sending = true
                            scope.launch {
                                try {
                                    val result = appState.client?.createTeamInvitations(teamID, emails, role)
                                    onInvited()
                                    // Everyone is a member already: the server made nothing.
                                    if (result?.total == 0) allMembers = true else onDismiss()
                                } catch (failure: PenpotError.Unauthorized) {
                                    appState.logout()
                                } catch (failure: Exception) {
                                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                                    error = context.errorMessage(failure)
                                }
                                sending = false
                            }
                        }
                    }
                },
                enabled = emails.isNotEmpty() && !sending,
            ) { BarActionText(stringResource(R.string.send), emails.isNotEmpty() && !sending) }
        },
    ) { padding ->
        Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PenpotField(text, { text = it }, placeholder = stringResource(R.string.email_addresses), singleLine = false, minLines = 2,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                Text(stringResource(R.string.separate_multiple_addresses_with_commas), style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
            }
            PenpotCard {
                PenpotCardRow(trailing = { PenpotMenuPicker(role, TeamRole.assignable.map { it to it.label() }, { role = it }) }) {
                    Text(stringResource(R.string.role))
                }
            }
        }
    }
    ErrorDialog(error) { error = null }
    if (allMembers) {
        MessageDialog(stringResource(R.string.already_members), stringResource(R.string.everyone_on_this_list_is_already_a_member), onDismiss = {
            allMembers = false
            onDismiss()
        })
    }
}
