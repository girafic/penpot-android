package io.github.girafic.viewerforpenpot.net

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.ceil
import kotlin.math.max

/**
 * Errors surfaced by [PenpotClient]. The texts live in the app (Android resources, in the
 * language the app is set to): this only says what happened, [ServerMessage] what Penpot's
 * body means.
 */
sealed class PenpotError(message: String? = null, cause: Throwable? = null) : Exception(message, cause) {
    data object InvalidUrl : PenpotError("Invalid server URL")
    data object InvalidResponse : PenpotError("Unexpected response")
    /** The session ended (401). */
    data object Unauthorized : PenpotError("Unauthorized")
    /**
     * A 403 without a JSON `code`: Cloudflare's bot challenge, never "logged out". A 403
     * *with* a code is a real server error ([Server]).
     */
    data object Forbidden : PenpotError("Forbidden")
    class Server(val status: Int, val body: String?) : PenpotError("Request failed ($status)")
    class Decoding(cause: Throwable) : PenpotError("Could not read the server response", cause)
    /** The exporter is missing (self-hosted without its container) or too old. */
    data object ExporterUnavailable : PenpotError("No export service")
    /** Neither the binfile-v3 (zip) nor the binfile-v1 magic bytes. */
    data object InvalidPenpotFile : PenpotError("Not a .penpot file")
    /** Larger than the server's upload limit (30 MB by default), checked before uploading. */
    data object FontTooLarge : PenpotError("Font file too large")

    /**
     * True for the 404 an older server returns for an RPC command it doesn't know: the body
     * has a `type` but **no** `code`. A 404 *with* `object-not-found` means the command
     * exists but the id or access check failed; Penpot reports missing edit rights this way
     * too, never as 403.
     */
    val isUnknownCommand: Boolean
        get() {
            if (this !is Server || status != 404) return false
            val json = jsonBody(body) ?: return false
            return json["type"] != null && json["code"] == null
        }

    /** The short machine-readable `code` (`file-modified`, `max-quote-reached`, …). */
    val serverErrorCode: String?
        get() = (this as? Server)?.let { errorCode(it.body) }

    /** The `reason` of an error body (`token-expired` on `invalid-token`). */
    val serverErrorReason: String?
        get() = (this as? Server)?.let { jsonBody(it.body)?.string("reason") }

    /** What a server error's body says, for the app to put in words. */
    val serverMessage: ServerMessage?
        get() = (this as? Server)?.let { ServerMessage.of(it.status, it.body) }

    companion object {
        /**
         * The `code` of a raw error body: tells a real :restriction 403 (JSON with a code)
         * from a Cloudflare challenge (HTML).
         */
        fun errorCode(body: String?): String? = jsonBody(body)?.string("code")

        internal fun jsonBody(body: String?): JsonObject? {
            if (body.isNullOrEmpty()) return null
            return runCatching { PenpotJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
        }
    }
}

/** Penpot's error bodies, read for what the app says about them. */
sealed interface ServerMessage {
    /** Penpot ≥ 2.18 rejects weak passwords: `code: weak-password`, the rules in `details`. */
    data class WeakPassword(val tooCommon: Boolean) : ServerMessage

    /** Penpot ≥ 2.18 answers every request with a 503 while its Admin Console is down. */
    data object AdminConsoleUnavailable : ServerMessage

    /** … or not set up yet on a self-hosted server. */
    data object AdminConsoleNotConfigured : ServerMessage

    /** Penpot ≥ 2.19 locks an account after repeated failed logins: a 429 with `ttl` seconds. */
    data class AccountLocked(val minutes: Int) : ServerMessage

    /**
     * The codes Penpot's login form words itself (`ui/auth/login.cljs`): a wrong password is
     * wrong credentials.
     */
    data object WrongCredentials : ServerMessage

    /**
     * An account that has no password: it signs in with Google, GitHub, …. Wrong credentials
     * in Penpot's form too, beside the buttons of those services. The app has no such
     * buttons, so it says what helps instead.
     */
    data object AccountWithoutPassword : ServerMessage

    /** … and a blocked profile, or an admin-only one, is blocked. */
    data object ProfileBlocked : ServerMessage

    /**
     * Anything else: the short `hint`/`code`/`type` (never the giant `explain` dump), or the
     * body trimmed to 200 characters when it isn't JSON. Null summary for an empty body.
     */
    data class Generic(val status: Int, val summary: String?) : ServerMessage

    companion object {
        fun of(status: Int, body: String?): ServerMessage {
            val json = PenpotError.jsonBody(body)
            if (json != null) {
                if (json.string("code") == "weak-password") {
                    val details = (json["details"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    return WeakPassword(tooCommon = details?.contains("errors.weak-password.in-dictionary") == true)
                }
                when (json.string("type")) {
                    "nitrate-unavailable" -> return AdminConsoleUnavailable
                    "nitrate-not-configured" -> return AdminConsoleNotConfigured
                }
                if (status == 429 && json.string("code") == "account-locked") {
                    val seconds = (json["ttl"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
                    return AccountLocked(max(1, ceil(seconds / 60).toInt()))
                }
                when (json.string("code")) {
                    "wrong-credentials" -> return WrongCredentials
                    "account-without-password" -> return AccountWithoutPassword
                    "profile-blocked", "admin-only-profile" -> return ProfileBlocked
                }
            }
            return Generic(status, summary(body, json))
        }

        private fun summary(body: String?, json: JsonObject?): String? {
            if (body.isNullOrEmpty()) return null
            if (json != null) {
                for (key in listOf("hint", "code", "type")) {
                    json.string(key)?.takeIf { it.isNotEmpty() }?.let { return it }
                    // Exporter error bodies are transit: keys like "~:hint", keyword values "~:validation".
                    json.string("~:$key")?.takeIf { it.isNotEmpty() }?.let { return it.removePrefix("~:") }
                }
            }
            val trimmed = body.trim()
            return if (trimmed.length > 200) trimmed.take(200) + "…" else trimmed
        }
    }
}
