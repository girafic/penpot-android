package io.github.girafic.viewerforpenpot.net

import io.github.girafic.viewerforpenpot.model.Profile
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

// Registration and password recovery: unauthenticated POSTs on a throwaway client for the
// login screen's server (like `create-demo-profile`). They are Cloudflare-challenged on the
// SaaS: the app links out to the website there and never tries to get around the challenge.
//
// Registration is two steps: `prepare-register-profile` validates and returns a token
// (every gate error fires here), `register-profile` redeems it. Where email is verified
// (SaaS) the redeem answers `{id, email}` WITHOUT a session cookie and mails a link;
// SMTP-less servers answer the whole profile AND set the cookie.

@Serializable
private data class PreparedRegistration(val token: String)

/**
 * Step 1. Gate errors (`email-already-exists`, `registration-disabled`,
 * `email-domain-is-not-allowed`, `email-as-password`, bounce blocks) surface here as
 * [PenpotError.serverErrorCode].
 */
suspend fun PenpotClient.prepareRegister(fullname: String, email: String, password: String): String =
    mutation(
        "prepare-register-profile",
        mapOf("fullname" to fullname, "email" to email, "password" to password),
        PreparedRegistration.serializer(),
    ).token

/** Step 2's answer, read leniently: a `fullname` means the whole profile came, and the cookie with it. */
@Serializable
data class RegisterResult(
    val id: String? = null,
    val email: String? = null,
    val fullname: String? = null,
    val photoId: String? = null,
    val invitationToken: String? = null,
) {
    val profile: Profile? get() = if (id != null && fullname != null) Profile(id, fullname, email, photoId) else null
}

suspend fun PenpotClient.registerProfile(token: String, acceptNewsletter: Boolean = false): RegisterResult {
    val params = buildMap<String, Any?> {
        put("token", token)
        if (acceptNewsletter) put("accept-newsletter-updates", true)
    }
    return mutation("register-profile", params, RegisterResult.serializer())
}

/**
 * Activates a profile from the emailed link AND sets the session cookie. The body varies by
 * token issuer: callers validate the session with `get-teams` afterwards.
 */
suspend fun PenpotClient.verifyToken(token: String) = mutate("verify-token", mapOf("token" to token))

/** Sends the recovery email. 2.17 always answers 200 (no enumeration). */
suspend fun PenpotClient.requestProfileRecovery(email: String) =
    mutate("request-profile-recovery", mapOf("email" to email))

/** A new password with the emailed token (15 minutes). Sets no cookie: log in afterwards. */
suspend fun PenpotClient.recoverProfile(token: String, password: String) =
    mutate("recover-profile", mapOf("token" to token, "password" to password))

object AuthToken {
    private val jwe = Regex("^[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]*){2,4}$")

    /**
     * A Penpot token from pasted text: the emailed URL (`{server}/#/auth/verify-token?token=…`,
     * the token in the fragment's query), a URL with a plain query, or the bare JWE.
     */
    fun fromPastedText(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val hash = trimmed.indexOf('#')
        if (hash >= 0) queryValue("token", trimmed.substring(hash + 1))?.let { return it }
        queryValue("token", trimmed)?.let { return it }
        return if (jwe.matches(trimmed)) trimmed else null
    }

    private fun queryValue(name: String, string: String): String? {
        val question = string.indexOf('?')
        if (question < 0) return null
        return string.substring(question + 1).split('&').firstNotNullOfOrNull { pair ->
            val parts = pair.split('=', limit = 2)
            if (parts.size == 2 && parts[0] == name && parts[1].isNotEmpty()) {
                java.net.URLDecoder.decode(parts[1], Charsets.UTF_8)
            } else {
                null
            }
        }
    }
}

/**
 * Registration capabilities from `{server}/js/config.js`: Penpot has no RPC for its flags.
 * Defaults include registration; `enable-*` / `disable-*` in `penpotFlags` patch them.
 */
data class ServerAuthConfig(
    val registrationEnabled: Boolean = true,
    /**
     * `create-demo-profile`. Opt-in: it hard-fails where the flag is off, so a server must
     * advertise `enable-demo-users`. design.penpot.app ships `disable-demo-users`.
     */
    val demoUsersEnabled: Boolean = false,
    val requiresTermsCheckbox: Boolean = false,
    val offersNewsletter: Boolean = false,
    /** `export-link-later`: offer "Link matching libraries on import" when downloading. */
    val exportLinkLaterEnabled: Boolean = false,
    /**
     * The services Penpot's login page offers besides a password, by the names on its buttons
     * and in their order. Empty where the server takes no passwords: then setting one is no
     * way in.
     */
    val signInServices: List<String> = emptyList(),
    val termsURL: String? = null,
    val privacyURL: String? = null,
) {
    companion object {
        val fallback = ServerAuthConfig()

        private val flagsPattern = Regex("""penpotFlags\s*=\s*"([^"]*)"""")

        fun parse(source: String): ServerAuthConfig {
            var config = ServerAuthConfig()
            fun value(name: String) = Regex("""$name\s*=\s*"([^"]+)"""").find(source)?.groupValues?.get(1)
            flagsPattern.find(source)?.let { match ->
                val flags = mutableSetOf("registration", "login-with-password")
                for (token in match.groupValues[1].split(' ').filter { it.isNotEmpty() }) {
                    when {
                        token.startsWith("enable-") -> flags += token.removePrefix("enable-")
                        token.startsWith("disable-") -> flags -= token.removePrefix("disable-")
                    }
                }
                config = config.copy(
                    registrationEnabled = "registration" in flags && "login-with-password" in flags,
                    demoUsersEnabled = "demo-users" in flags,
                    requiresTermsCheckbox = "terms-and-privacy-checkbox" in flags,
                    offersNewsletter = "newsletter-subscription" in flags,
                    exportLinkLaterEnabled = "export-link-later" in flags,
                    signInServices = if ("login-with-password" in flags || "login" in flags) {
                        listOf("google" to "Google", "github" to "GitHub", "gitlab" to "GitLab",
                            "oidc" to (value("penpotOIDCName") ?: "OpenID"))
                            .filter { (flag, _) -> "login-with-$flag" in flags }.map { it.second }
                    } else emptyList(),
                )
            }
            fun url(name: String) = value(name)?.takeIf { it.toHttpUrlOrNull() != null }
            return config.copy(termsURL = url("penpotTermsOfServiceURI"), privacyURL = url("penpotPrivacyPolicyURI"))
        }
    }
}

/** Best effort: callers treat a failure as [ServerAuthConfig.fallback] (the server still refuses at prepare time). */
suspend fun PenpotClient.fetchAuthConfig(): ServerAuthConfig {
    // Throws on a transport failure; the caller falls back to [ServerAuthConfig.fallback].
    val url = baseURL.newBuilder().addPathSegments("js/config.js").build()
    val response = send(Request.Builder().url(url).get().build())
    return if (response.status == 200) ServerAuthConfig.parse(response.text) else ServerAuthConfig.fallback
}
