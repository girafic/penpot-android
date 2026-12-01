package io.github.girafic.viewerforpenpot.net

import io.github.girafic.viewerforpenpot.model.Profile
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

// Account and profile settings. Two hard API constraints, as on iOS:
// - `get-profile` is Cloudflare-blocked for apps (GET and POST): notification preferences
//   are read through a no-op `update-profile-props`, a POST that isn't blocked.
// - `update-profile` rewrites fullname, lang and theme as a set, and lang and theme are
//   never returned: an omitted one is nulled, so name and language are saved together.

/** Comment notifications: all, only mine, none. */
enum class CommentNotification(val raw: String) {
    All("all"), Partial("partial"), None("none");

    companion object {
        fun of(raw: String?) = entries.firstOrNull { it.raw == raw } ?: All
    }
}

/** Invite notifications; Penpot offers no "partial" here. */
enum class InviteNotification(val raw: String) {
    All("all"), None("none");

    companion object {
        fun of(raw: String?) = entries.firstOrNull { it.raw == raw } ?: All
    }
}

/** The three notification preferences; missing keys are Penpot's default, all. */
data class NotificationSettings(
    val dashboardComments: CommentNotification = CommentNotification.All,
    val emailComments: CommentNotification = CommentNotification.All,
    val emailInvites: InviteNotification = InviteNotification.All,
)

/** An organization the profile owns (`get-owned-organizations-summary`, ≥ 2.18). */
@Serializable
data class OwnedOrganization(val id: String, val name: String, val teamCount: Int? = null, val memberCount: Int? = null)

/** A personal access token; the secret `token` comes only with `create-access-token`. */
@Serializable
data class AccessToken(
    val id: String,
    val name: String,
    val createdAt: String? = null,
    val expiresAt: String? = null,
    val token: String? = null,
)

/** The expirations Penpot's web UI offers for a new token. */
enum class TokenExpiration(val raw: String?) { Never(null), Days30("720h"), Days60("1440h"), Days90("2160h"), Days180("4320h") }

@Serializable
private data class EmailChangeResult(val changed: Boolean? = null)

/** Updates the profile. Omitting [lang] or [theme] nulls it server-side. */
suspend fun PenpotClient.updateProfile(fullname: String, lang: String? = null, theme: String? = null): Profile =
    mutation("update-profile", buildMap {
        put("fullname", fullname)
        if (lang != null) put("lang", lang)
        if (theme != null) put("theme", theme)
    }, Profile.serializer())

/**
 * A new avatar (multipart `file`, image/jpeg, png or webp). Penpot answers with an empty
 * body: the new `photoId` comes from team membership ([io.github.girafic.viewerforpenpot]
 * `AppState.refreshProfile`).
 */
suspend fun PenpotClient.updateProfilePhoto(data: ByteArray, mimeType: String, filename: String) {
    val body = MultipartBody.Builder().setType(MultipartBody.FORM)
        .addFormDataPart("file", filename, data.toRequestBody(mimeType.toMediaType()))
        .build()
    PenpotClient.checked(send(Request.Builder().url(commandURL("update-profile-photo")).post(body).header("Accept", "application/json").build()))
}

/** Back to Penpot's default avatar. */
suspend fun PenpotClient.deleteProfilePhoto() = mutate("delete-profile-photo")

/**
 * Requests an email change: with SMTP (the SaaS) a confirmation link goes out and this is
 * false; without, the email changes at once and this is true.
 */
suspend fun PenpotClient.requestEmailChange(email: String): Boolean =
    mutation("request-email-change", mapOf("email" to email), EmailChangeResult.serializer().nullable)?.changed == true

/** Organizations account deletion removes at once; `[]` without the `admin-console` flag. */
suspend fun PenpotClient.ownedOrganizations(): List<OwnedOrganization> =
    query("get-owned-organizations-summary", serializer = ListSerializer(OwnedOrganization.serializer()))

/** Deletes the account for good; refused while the profile owns teams with other members. */
suspend fun PenpotClient.deleteProfile() = mutate("delete-profile")

/** Changes the password; [old] is required where the account has one. */
suspend fun PenpotClient.updatePassword(new: String, old: String?) = mutate(
    "update-profile-password",
    buildMap { put("password", new); if (old != null) put("old-password", old) },
)

/** Writes all three notification preferences (Penpot wants the full set), kebab-case. */
suspend fun PenpotClient.updateNotifications(settings: NotificationSettings) = mutate(
    "update-profile-notifications",
    mapOf(
        "dashboard-comments" to settings.dashboardComments.raw,
        "email-comments" to settings.emailComments.raw,
        "email-invites" to settings.emailInvites.raw,
    ),
)

/** Reads the notification preferences through a no-op props merge (not Cloudflare-blocked). */
suspend fun PenpotClient.fetchNotifications(): NotificationSettings {
    val props = mutationJson("update-profile-props", mapOf("props" to emptyMap<String, Any>())) as? JsonObject
    val notifications = props?.obj("notifications") ?: return NotificationSettings()
    return NotificationSettings(
        CommentNotification.of(notifications.string("dashboardComments")),
        CommentNotification.of(notifications.string("emailComments")),
        InviteNotification.of(notifications.string("emailInvites")),
    )
}

suspend fun PenpotClient.accessTokens(): List<AccessToken> =
    query("get-access-tokens", serializer = ListSerializer(AccessToken.serializer()))

/** A new token; its secret is only in this answer. */
suspend fun PenpotClient.createAccessToken(name: String, expiration: TokenExpiration): AccessToken =
    mutation("create-access-token", buildMap {
        put("name", name)
        expiration.raw?.let { put("expiration", it) }
    }, AccessToken.serializer())

suspend fun PenpotClient.deleteAccessToken(id: String) = mutate("delete-access-token", mapOf("id" to id))
