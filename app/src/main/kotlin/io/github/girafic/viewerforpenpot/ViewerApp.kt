package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.ui.errorMessage
import android.app.Application
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import io.github.girafic.viewerforpenpot.data.AccountStore
import io.github.girafic.viewerforpenpot.data.AppSettings
import io.github.girafic.viewerforpenpot.data.SecretStore
import io.github.girafic.viewerforpenpot.data.SessionCookieJar
import kotlinx.coroutines.MainScope
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** The app's long-lived objects, made once per process. */
class ViewerApp : Application(), SingletonImageLoader.Factory {
    lateinit var cookies: SessionCookieJar
        private set
    lateinit var http: OkHttpClient
        private set
    lateinit var settings: AppSettings
        private set
    lateinit var accounts: AccountStore
        private set
    lateinit var appState: AppState
        private set
    lateinit var boardCache: io.github.girafic.viewerforpenpot.render.BoardImageCache
        private set
    lateinit var boardRenderer: io.github.girafic.viewerforpenpot.render.BoardRenderer
        private set
    lateinit var outlines: io.github.girafic.viewerforpenpot.data.FileOutlineCache
        private set

    val scope = MainScope()

    lateinit var network: io.github.girafic.viewerforpenpot.data.NetworkStatus
        private set

    /** Files kept offline, in the app's files (not its caches, which Android may empty). */
    /** Files and boards kept at hand, on the device for each account. */
    lateinit var favorites: io.github.girafic.viewerforpenpot.ui.dashboard.Favorites

    lateinit var offlineStore: io.github.girafic.viewerforpenpot.offline.OfflineStore
        private set
    lateinit var offlineFiles: io.github.girafic.viewerforpenpot.ui.offline.OfflineFiles
        private set

    /** Comments written without a connection, waiting to be sent. */
    lateinit var commentOutbox: io.github.girafic.viewerforpenpot.data.CommentOutbox
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Board renders draw whole web documents into bitmaps, beyond what is on screen.
        android.webkit.WebView.enableSlowWholeDocumentDraw()
        // Debug builds' web views can be inspected (chrome://inspect), as the iOS app's are in Safari.
        if (BuildConfig.DEBUG) android.webkit.WebView.setWebContentsDebuggingEnabled(true)
        cookies = SessionCookieJar()
        http = OkHttpClient.Builder()
            .cookieJar(cookies)
            .cache(Cache(File(cacheDir, "http"), 50L * 1024 * 1024))
            .connectTimeout(20, TimeUnit.SECONDS)
            // `get-file` of a design system takes up to a minute.
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
        settings = AppSettings(this)
        network = io.github.girafic.viewerforpenpot.data.NetworkStatus(this)
        offlineStore = io.github.girafic.viewerforpenpot.offline.OfflineStore(File(filesDir, "OfflineFiles"))
        favorites = io.github.girafic.viewerforpenpot.ui.dashboard.Favorites(
            io.github.girafic.viewerforpenpot.model.FavoritesStore(File(filesDir, "Favorites")))
        commentOutbox = io.github.girafic.viewerforpenpot.data.CommentOutbox(File(filesDir, "CommentOutbox.json")) {
            this@ViewerApp.errorMessage(it)
        }
        boardCache = io.github.girafic.viewerforpenpot.render.BoardImageCache(this, offlineStore) { network.isOnline }
        boardRenderer = io.github.girafic.viewerforpenpot.render.BoardRenderer(boardCache, { server -> cookies.sessionToken(server) }) { network.isOnline }
        outlines = io.github.girafic.viewerforpenpot.data.FileOutlineCache(this)
        accounts = AccountStore(this, SecretStore(this))
        appState = AppState(
            store = accounts,
            cookies = cookies,
            http = http,
            clientHeader = "penpot-android/${BuildConfig.VERSION_NAME}",
            scope = scope,
            deleteLocalData = ::deleteLocalData,
            offline = offlineStore,
            isOnline = { network.isOnline },
        )
        offlineFiles = io.github.girafic.viewerforpenpot.ui.offline.OfflineFiles(offlineStore, network, boardRenderer, boardCache, outlines, scope)
        // The user's own Log Out: nothing of the account stays, its offline copies included.
        appState.onForgetAccount = offlineFiles::forget
        // Forgetting or removing an account takes its recent files off the app icon, and its
        // comments still waiting to be sent.
        appState.onForgetKnownFiles = {
            RecentFileShortcuts.forget(this, it)
            commentOutbox.forget(it)
            favorites.forget(it)
        }
    }

    /** Images (avatars, thumbnails, media) go through the app's client, with its session. */
    override fun newImageLoader(context: android.content.Context): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
            .build()

    /**
     * Everything kept about the accounts besides their sessions: the caches are shared by
     * every account, so they all go. The server address and last email stay for the form.
     */
    private fun deleteLocalData() {
        runCatching { http.cache?.evictAll() }
        boardCache.clear()
        outlines.clear()
        io.github.girafic.viewerforpenpot.ui.dashboard.SearchHistory.clearAll(this)
        SingletonImageLoader.get(this).let { loader ->
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }
        android.webkit.CookieManager.getInstance().removeAllCookies(null)
        android.webkit.WebStorage.getInstance().deleteAllData()
    }

    companion object {
        lateinit var instance: ViewerApp
            private set
    }
}
