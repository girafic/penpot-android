package io.github.girafic.viewerforpenpot.net

import io.github.girafic.viewerforpenpot.model.InvitationResult
import io.github.girafic.viewerforpenpot.model.TeamInvitation
import io.github.girafic.viewerforpenpot.model.TeamRole
import kotlinx.serialization.builtins.ListSerializer

// Team members and invitations. Roles go as Penpot's role names; `member-id` takes the
// member's profile id.

/** A team's pending invitations (`get-team-invitations`); any member may list them. */
suspend fun PenpotClient.teamInvitations(teamID: String): List<TeamInvitation> =
    query("get-team-invitations", mapOf("team-id" to teamID), ListSerializer(TeamInvitation.serializer()))

/**
 * Invites addresses with one role (`create-team-invitations`, admins only, at most 25 at a
 * time). Addresses that are members already are skipped: `total` counts the invitations made.
 * There is no resend: inviting an address again (expired or not) sends it again.
 */
suspend fun PenpotClient.createTeamInvitations(teamID: String, emails: List<String>, role: TeamRole): InvitationResult =
    mutation("create-team-invitations", mapOf("team-id" to teamID, "emails" to emails, "role" to role.raw), InvitationResult.serializer())

/** Another role for a pending invitation (`update-team-invitation-role`, admins only). */
suspend fun PenpotClient.updateTeamInvitationRole(teamID: String, email: String, role: TeamRole) =
    mutate("update-team-invitation-role", mapOf("team-id" to teamID, "email" to email, "role" to role.raw))

/** Revokes a pending invitation (`delete-team-invitation`, admins only). */
suspend fun PenpotClient.deleteTeamInvitation(teamID: String, email: String) =
    mutate("delete-team-invitation", mapOf("team-id" to teamID, "email" to email))

/**
 * Another role for a member (`update-team-member-role`). Making someone owner hands the
 * ownership over (the old owner becomes an admin) and is the owner's alone; admins can
 * neither change the owner nor make an owner.
 */
suspend fun PenpotClient.updateTeamMemberRole(teamID: String, memberID: String, role: TeamRole) =
    mutate("update-team-member-role", mapOf("team-id" to teamID, "member-id" to memberID, "role" to role.raw))

/** Removes a member (`delete-team-member`, admins only); oneself leaves instead ([leaveTeam]). */
suspend fun PenpotClient.deleteTeamMember(teamID: String, memberID: String) =
    mutate("delete-team-member", mapOf("team-id" to teamID, "member-id" to memberID))

/**
 * Leaves a team (`leave-team`). An owner leaving others behind names the new owner
 * ([reassignTo], a profile id): the server wants one.
 */
suspend fun PenpotClient.leaveTeam(id: String, reassignTo: String? = null) =
    mutate("leave-team", buildMap {
        put("id", id)
        reassignTo?.let { put("reassign-to", it) }
    })
