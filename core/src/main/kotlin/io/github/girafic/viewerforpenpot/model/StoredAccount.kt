package io.github.girafic.viewerforpenpot.model

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * An account the app is signed in to: a Penpot server and a profile on it. Several can be
 * signed in at once (a SaaS account and a self-hosted one, or two on one server); one is
 * active, and switching needs no new login.
 */
@Serializable
data class StoredAccount(
    /** The app's own id for it, which also names its token in the secret store. */
    val id: String,
    val server: String,
    val email: String? = null,
    val profileID: String? = null,
    val fullname: String? = null,
    val photoID: String? = null,
) {
    val serverUrl: HttpUrl? get() = server.toHttpUrlOrNull()

    val profile: Profile? get() = profileID?.let { Profile(it, fullname, email, photoID) }

    /** The server as people write it: the host, and the port when there is a non-default one. */
    val serverLabel: String
        get() {
            val url = serverUrl ?: return server
            val defaultPort = HttpUrl.defaultPort(url.scheme)
            return if (url.port != defaultPort) "${url.host}:${url.port}" else url.host
        }

    /**
     * What tells this account apart from the others: its server, or its email where another
     * account is on the same server. The screens' subtitle and the switch menu show it.
     */
    fun distinction(among: List<StoredAccount>): String {
        val sharesServer = among.any { it.id != id && sameServer(it.server, server) }
        return if (sharesServer) email ?: serverLabel else serverLabel
    }

    /** The same login: one server, one email (or one profile). */
    fun isSameLogin(server: String, email: String?, profileID: String?): Boolean {
        if (!sameServer(this.server, server)) return false
        if (profileID != null && this.profileID != null) return profileID == this.profileID
        return this.email?.lowercase() == email?.lowercase()
    }

    fun applying(profile: Profile): StoredAccount = copy(
        profileID = profile.id,
        fullname = profile.fullname ?: fullname,
        photoID = profile.photoId,
        email = profile.email ?: email,
    )

    companion object {
        fun sameServer(lhs: String, rhs: String): Boolean {
            val a = lhs.toHttpUrlOrNull() ?: return lhs == rhs
            val b = rhs.toHttpUrlOrNull() ?: return false
            return a.scheme == b.scheme && a.host.equals(b.host, ignoreCase = true) && a.port == b.port
        }
    }
}

/** A server address as typed or picked: `https://` added when no scheme is given, no trailing slash. */
object ServerAddress {
    const val DEFAULT = "https://design.penpot.app"

    fun normalize(string: String): String? {
        var trimmed = string.trim()
        if (trimmed.isEmpty()) return null
        if (!trimmed.lowercase().startsWith("http")) trimmed = "https://$trimmed"
        trimmed = trimmed.trimEnd('/')
        val url = trimmed.toHttpUrlOrNull() ?: return null
        if (url.host.isEmpty()) return null
        return trimmed
    }
}
