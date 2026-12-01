package io.github.girafic.viewerforpenpot.data

import io.github.girafic.viewerforpenpot.net.PenpotClient
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The cookies of the app's requests, in memory: iOS's shared cookie storage. Only the
 * *active* account's `auth-token` is in here, so two accounts on one server work; a switch
 * captures the cookie (Penpot may renew it), takes it out and puts the next one in.
 */
class SessionCookieJar : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (cookie in cookies) {
            this.cookies.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
            if (cookie.expiresAt > System.currentTimeMillis()) this.cookies += cookie
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt <= now }
        return cookies.filter { it.matches(url) }
    }

    /** The session cookie [server] set, if any. */
    @Synchronized
    fun sessionToken(server: String): String? {
        val url = server.toHttpUrlOrNull() ?: return null
        return cookies.firstOrNull { it.name == PenpotClient.COOKIE_NAME && it.matches(url) }?.value
    }

    /**
     * Puts a stored session back for [server]. Secure only over https: a secure cookie is
     * withheld from plain-http requests, which would sign out an http dev server.
     */
    @Synchronized
    fun restore(server: String, token: String) {
        val url = server.toHttpUrlOrNull() ?: return
        cookies.removeAll { it.name == PenpotClient.COOKIE_NAME && it.matches(url) }
        cookies += Cookie.Builder()
            .name(PenpotClient.COOKIE_NAME)
            .value(token)
            .hostOnlyDomain(url.host)
            .path("/")
            .apply { if (url.isHttps) secure() }
            .httpOnly()
            .build()
    }

    /** Removes every cookie of [server]'s host. */
    @Synchronized
    fun clear(server: String) {
        val url = server.toHttpUrlOrNull() ?: return
        cookies.removeAll { it.matches(url) || it.domain.equals(url.host, ignoreCase = true) }
    }

    @Synchronized
    fun clearAll() = cookies.clear()
}
