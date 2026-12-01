package io.github.girafic.viewerforpenpot.data

import android.content.Context
import io.github.girafic.viewerforpenpot.model.Profile
import io.github.girafic.viewerforpenpot.model.ServerAddress
import io.github.girafic.viewerforpenpot.model.StoredAccount
import io.github.girafic.viewerforpenpot.net.PenpotJson
import kotlinx.serialization.builtins.ListSerializer
import java.util.UUID

/**
 * The accounts across launches (the iOS app's `SessionStore`): server, email and the last
 * seen profile in preferences, each account's `auth-token` in the [SecretStore]. The
 * members without an account in their name act on the active account.
 */
class AccountStore(context: Context, private val secrets: SecretStore) {
    private val prefs = context.getSharedPreferences("accounts", Context.MODE_PRIVATE)
    private val serializer = ListSerializer(StoredAccount.serializer())

    var accounts: List<StoredAccount>
        get() = prefs.getString(KEY_ACCOUNTS, null)
            ?.let { runCatching { PenpotJson.decodeFromString(serializer, it) }.getOrNull() }
            .orEmpty()
        set(value) {
            prefs.edit().putString(KEY_ACCOUNTS, PenpotJson.encodeToString(serializer, value)).apply()
        }

    var activeAccountID: String?
        get() = prefs.getString(KEY_ACTIVE, null)
        set(value) {
            prefs.edit().putString(KEY_ACTIVE, value).apply()
        }

    val activeAccount: StoredAccount? get() = activeAccountID?.let { id -> accounts.firstOrNull { it.id == id } }

    fun token(accountID: String): String? = secrets.read(tokenName(accountID))

    fun setToken(token: String?, accountID: String) = secrets.write(tokenName(accountID), token)

    /** Whether the account still has a session (the server may have ended it since). */
    fun isSignedIn(account: StoredAccount): Boolean = token(account.id) != null

    /** The active account's session; without one, the slot of a login in progress. */
    var authToken: String?
        get() = activeAccountID?.let(::token)
        set(value) {
            activeAccountID?.let { setToken(value, it) }
        }

    /**
     * Adds the login, or updates the account it already is, with its session token, and
     * makes it the active one.
     */
    fun activate(server: String, email: String?, profile: Profile?, token: String?): StoredAccount {
        val all = accounts.toMutableList()
        val index = all.indexOfFirst { it.isSameLogin(server, email, profile?.id) }
        var account = if (index >= 0) {
            all[index].copy(server = server, email = email ?: all[index].email)
        } else {
            StoredAccount(UUID.randomUUID().toString(), server, email)
        }
        if (profile != null) account = account.applying(profile)
        if (index >= 0) all[index] = account else all += account
        accounts = all
        if (token != null) setToken(token, account.id)
        activeAccountID = account.id
        lastServer = server
        lastEmail = email
        return account
    }

    /** Forgets the account and its session. */
    fun remove(accountID: String) {
        setToken(null, accountID)
        accounts = accounts.filterNot { it.id == accountID }
        if (activeAccountID == accountID) activeAccountID = null
    }

    /** The active account's profile as last seen: `get-profile` is Cloudflare-blocked for apps. */
    fun cacheProfile(profile: Profile) {
        val id = activeAccountID ?: return
        accounts = accounts.map { if (it.id == id) it.applying(profile) else it }
    }

    // The last login, to fill in the login form.

    var lastServer: String?
        get() = prefs.getString(KEY_SERVER, null)
        set(value) {
            prefs.edit().putString(KEY_SERVER, value).apply()
        }

    var lastEmail: String?
        get() = prefs.getString(KEY_EMAIL, null)
        set(value) {
            prefs.edit().putString(KEY_EMAIL, value).apply()
        }

    /** The active account's server, else the last one signed in to. */
    val server: String get() = activeAccount?.server ?: lastServer ?: ServerAddress.DEFAULT

    /** The active account's email, else the last one (a prefill, not a secret). */
    val email: String? get() = activeAccount?.email ?: lastEmail

    private fun tokenName(accountID: String) = "authToken.$accountID"

    private companion object {
        const val KEY_ACCOUNTS = "accounts"
        const val KEY_ACTIVE = "activeAccount"
        const val KEY_SERVER = "serverURL"
        const val KEY_EMAIL = "email"
    }
}
