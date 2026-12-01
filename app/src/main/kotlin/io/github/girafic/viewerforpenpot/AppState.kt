package io.github.girafic.viewerforpenpot

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.girafic.viewerforpenpot.data.AccountStore
import io.github.girafic.viewerforpenpot.data.SessionCookieJar
import io.github.girafic.viewerforpenpot.model.Profile
import io.github.girafic.viewerforpenpot.model.StoredAccount
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.PenpotError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Authentication and session state (the iOS app's `AppState`), observable by Compose and
 * changed on the main thread only.
 *
 * Several accounts can be signed in ([AccountStore]); one is active, and its session
 * cookie is the one in the [SessionCookieJar]. Switching swaps the cookie and rebuilds the
 * screens (the root keys them on [accountID]).
 */
class AppState(
    private val store: AccountStore,
    private val cookies: SessionCookieJar,
    private val http: OkHttpClient,
    private val clientHeader: String,
    private val scope: CoroutineScope,
    /** Everything kept about the accounts besides their sessions (caches, web data). */
    private val deleteLocalData: () -> Unit,
) {
    enum class Phase { Loading, Login, Authenticated }

    var phase by mutableStateOf(Phase.Loading)
        private set
    var profile by mutableStateOf<Profile?>(null)
        private set
    var client by mutableStateOf<PenpotClient?>(null)
        private set

    /** The active account, also when it is signed out (the login form is filled in for it). */
    var accountID by mutableStateOf<String?>(null)
        private set

    /** Every account the app knows, signed in or not, in the order they were added. */
    var accounts by mutableStateOf<List<StoredAccount>>(emptyList())
        private set

    private var profileResolveAttempted = false

    fun clientFor(server: String): PenpotClient = PenpotClient.of(server, http, clientHeader)

    fun isSignedIn(account: StoredAccount) = store.isSignedIn(account)

    /** Restores the active account's session on launch, or after a switch. */
    suspend fun bootstrap() {
        accounts = store.accounts
        accountID = store.activeAccountID
        val account = store.activeAccount
        val token = store.authToken
        if (account == null || token == null) {
            phase = Phase.Login
            return
        }
        cookies.restore(account.server, token)
        val client = runCatching { clientFor(account.server) }.getOrNull() ?: run {
            phase = Phase.Login
            return
        }
        this.client = client
        profile = account.profile
        try {
            // `get-teams` validates the token: `get-profile` sits behind a Cloudflare
            // challenge that 403s apps even with a good token, which would wipe the session.
            client.teams()
            if (accountID != account.id) return
            runCatching { client.profile() }.getOrNull()?.let { fresh ->
                profile = fresh
                store.cacheProfile(fresh)
                accounts = store.accounts
            }
            phase = Phase.Authenticated
        } catch (error: PenpotError.Unauthorized) {
            if (accountID != account.id) return
            // Only a real 401 means the token is gone.
            store.authToken = null
            this.client = null
            profile = null
            phase = Phase.Login
        } catch (error: Exception) {
            if (accountID != account.id) return
            // Offline, Cloudflare, a server hiccup: keep the session.
            phase = Phase.Authenticated
        }
    }

    /** Logs in with email and password on [server]. */
    suspend fun login(server: String, email: String, password: String) {
        // From a clean cookie slate for this host.
        cookies.clear(server)
        val client = clientFor(server)
        try {
            val profile = client.login(email, password)
            adoptSession(server, email, profile, client)
        } catch (error: Exception) {
            restoreActiveCookie()
            throw error
        }
    }

    /**
     * Takes an established session cookie (login, registration, email verification) as the
     * app's state: its account, new or known, becomes the active one.
     */
    fun adoptSession(server: String, email: String?, profile: Profile?, client: PenpotClient) {
        val previous = accountID
        val account = store.activate(server, email, profile, cookies.sessionToken(server))
        if (account.id != previous) {
            profileResolveAttempted = false
            val old = accounts.firstOrNull { it.id == previous }
            if (old != null && !StoredAccount.sameServer(old.server, server)) cookies.clear(old.server)
        }
        this.client = client
        this.profile = profile ?: account.profile
        accounts = store.accounts
        accountID = account.id
        phase = Phase.Authenticated
    }

    /**
     * Registration: the server set the cookie on `register-profile` / `verify-token`. Checked
     * with `get-teams` (never `get-profile`), then adopted.
     */
    suspend fun completeRegistration(server: String, email: String, profile: Profile?, client: PenpotClient) {
        client.teams()
        adoptSession(server, email, profile, client)
        if (profile == null) refreshProfile()
    }

    /** A throwaway demo account on [server] (its `demo-users` flag), then a normal login. */
    suspend fun loginWithDemoAccount(server: String) {
        val demo = clientFor(server).createDemoProfile()
        login(server, demo.email, demo.password)
    }

    /**
     * Puts the active account's cookie back after a login for another account that didn't
     * happen (failed, or the form was closed): on the same server it replaced it.
     */
    fun restoreActiveCookie() {
        val account = store.activeAccount ?: return
        val token = store.authToken ?: return
        cookies.restore(account.server, token)
    }

    /** What tells the active account apart from the others; none with a single account. */
    val accountSubtitle: String?
        get() {
            if (accounts.size < 2) return null
            return accounts.firstOrNull { it.id == accountID }?.distinction(accounts)
        }

    /**
     * Makes another account the active one, without a new login while it is signed in; one
     * the server signed out opens the login form, filled in for it.
     */
    suspend fun switchAccount(id: String) {
        val target = store.accounts.firstOrNull { it.id == id }
        if (id == accountID || target == null) return
        leaveActiveSession()
        store.activeAccountID = target.id
        store.lastServer = target.server
        store.lastEmail = target.email
        accountID = target.id
        phase = Phase.Loading
        bootstrap()
    }

    /** Signs an account out and forgets it; the active one gives way to the next signed in. */
    fun removeAccount(id: String) {
        if (id == accountID) {
            logout(deletingLocalData = true)
            return
        }
        val account = store.accounts.firstOrNull { it.id == id } ?: return
        store.token(id)?.let { token -> scope.launch { runCatching { clientFor(account.server).logout(token) } } }
        store.remove(id)
        deleteLocalData()
        accounts = store.accounts
    }

    /** Keeps the active session's cookie (Penpot may have renewed it) and takes it out of the jar. */
    private fun leaveActiveSession() {
        store.activeAccount?.let { account ->
            if (store.authToken != null) cookies.sessionToken(account.server)?.let { store.authToken = it }
            cookies.clear(account.server)
        }
        client = null
        profile = null
        profileResolveAttempted = false
    }

    /**
     * Recovers the profile (name and avatar) from team membership when it's missing: a
     * session restored without `get-profile`. Once per launch, while the avatar is unknown.
     */
    suspend fun resolveProfileIfNeeded(teamID: String) {
        val client = client ?: return
        if (profileResolveAttempted || profile?.photoId != null) return
        profileResolveAttempted = true
        val target = store.email?.lowercase()
        val me = runCatching { client.teamMembers(teamID) }.getOrNull()
            ?.firstOrNull { it.email?.lowercase() == target } ?: return
        val resolved = Profile(me.profileId ?: profile?.id ?: me.id, me.fullname, me.email ?: store.email, me.photoId)
        cacheProfile(resolved)
    }

    /** The avatar after it changed: team membership is the only source of its `photoId`. */
    suspend fun refreshProfile() {
        val client = client ?: return
        val target = store.email?.lowercase()
        val team = runCatching { client.teams() }.getOrNull()?.firstOrNull() ?: return
        val me = runCatching { client.teamMembers(team.id) }.getOrNull()
            ?.firstOrNull { it.email?.lowercase() == target } ?: return
        cacheProfile(
            Profile(
                id = me.profileId ?: profile?.id ?: me.id, fullname = me.fullname ?: profile?.fullname,
                email = me.email ?: store.email, photoId = me.photoId,
                theme = profile?.theme, lang = profile?.lang, props = profile?.props,
            ),
        )
    }

    fun cacheProfile(profile: Profile) {
        this.profile = profile
        store.cacheProfile(profile)
        accounts = store.accounts
    }

    /**
     * Ends the active account's session. [deletingLocalData] is the user's own Log Out (and
     * a deleted account): the account is forgotten and nothing of it stays, as the privacy
     * policy says; another account still signed in takes over. A session the server ended (a
     * 401 anywhere) keeps the account, signed out, and the caches.
     */
    fun logout(deletingLocalData: Boolean = false) {
        val leaving = store.activeAccount
        val token = store.authToken
        if (leaving != null && token != null) {
            scope.launch { runCatching { clientFor(leaving.server).logout(token) } }
        }
        if (leaving != null) cookies.clear(leaving.server)
        if (deletingLocalData) {
            if (leaving != null) {
                store.remove(leaving.id)
                onForgetAccount(leaving.id)
            }
            deleteLocalData()
        } else {
            store.authToken = null
        }
        client = null
        profile = null
        profileResolveAttempted = false
        accounts = store.accounts
        val next = if (deletingLocalData) accounts.firstOrNull(store::isSignedIn) else null
        if (next != null) {
            store.activeAccountID = next.id
            accountID = next.id
            phase = Phase.Loading
            scope.launch { bootstrap() }
        } else {
            accountID = store.activeAccountID
            phase = Phase.Login
        }
    }

    /** Called with an account the user forgets (its offline copies go with it). */
    var onForgetAccount: (String) -> Unit = {}

    // Prefills of the login form.
    val lastServer: String get() = store.server
    val lastEmail: String? get() = store.email
}
