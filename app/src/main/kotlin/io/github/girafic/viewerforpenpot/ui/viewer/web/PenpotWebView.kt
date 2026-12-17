package io.github.girafic.viewerforpenpot.ui.viewer.web

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.web.PenpotWeb
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Penpot's own web app in a web view (the iOS app's `PenpotWebView`), for the live canvas and
 * the view mode: signed in with the session's cookie, its chrome hidden by [css]. The two
 * differ in input:
 *
 * - The **workspace** ([PenpotCanvasScreen]) passes [bridgeTouchToWheel] (the desktop canvas
 *   pans and zooms on wheel events) and [swallowInput] (the workspace is Penpot's editor, so
 *   every trusted input event is blocked: [PenpotWeb.READ_ONLY_GUARD_JS]).
 * - The **view mode** ([PenpotViewModeScreen]) passes neither: it is read-only by nature, and
 *   the prototype's hotspots need real taps.
 *
 * The scripts run at document start ([WebViewCompat.addDocumentStartJavaScript]). Links to
 * other sites open in the browser. When Android ends the renderer (a page beyond the memory a
 * web view may use), [onProcessGone] says so instead of the web view reloading in a loop; the
 * host then removes this web view and builds a new one to retry.
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun PenpotWebView(
    url: String,
    server: String,
    /** The session for the `auth-token` cookie; none for a share link. */
    token: String?,
    css: String,
    modifier: Modifier = Modifier,
    bridgeTouchToWheel: Boolean = false,
    swallowInput: Boolean = false,
    extraScripts: List<String> = emptyList(),
    onLoading: (Boolean) -> Unit = {},
    onFailed: () -> Unit = {},
    /** Penpot's route name (`workspace`, `viewer`, `auth-login`, …) whenever it routes. */
    onRouteChange: (String) -> Unit = {},
    onProcessGone: () -> Unit = {},
) {
    val loading by rememberUpdatedState(onLoading)
    val failed by rememberUpdatedState(onFailed)
    val route by rememberUpdatedState(onRouteChange)
    val gone by rememberUpdatedState(onProcessGone)
    val background = Penpot.colors.page.toArgb()
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                // A web view whose height wraps its content resolves `vh` (and Penpot's
                // `--page-height: 100dvh`) to 0: the workspace came out zero pixels tall.
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setBackgroundColor(background)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.setSupportZoom(false)
                // Penpot draws the design at its own sizes: no system font scale on its text.
                settings.textZoom = 100
                settings.builtInZoomControls = false
                settings.displayZoomControls = false
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                overScrollMode = WebView.OVER_SCROLL_NEVER

                val main = Handler(Looper.getMainLooper())
                addJavascriptInterface(object {
                    @JavascriptInterface
                    fun route(name: String) {
                        Log.i(TAG, "route: $name")
                        main.post { route(name) }
                    }

                    @JavascriptInterface
                    fun log(text: String) {
                        Log.w(TAG, "JS — $text")
                    }
                }, PenpotWeb.BRIDGE)

                // Before everything else: the input guard and the hosts' route guards build on
                // the route script. The touch stoppers of the guard rely on the pan handlers
                // having registered first.
                val scripts = buildList {
                    add(PenpotWeb.styleInjectionScript(css))
                    add(PenpotWeb.ROUTE_JS)
                    if (bridgeTouchToWheel) add(PenpotWeb.TOUCH_PAN_JS)
                    if (swallowInput) add(PenpotWeb.READ_ONLY_GUARD_JS)
                    add(PenpotWeb.ERROR_BRIDGE_JS)
                    addAll(extraScripts)
                }
                val atDocumentStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                val serverURL = server.toHttpUrlOrNull()
                if (atDocumentStart) {
                    val origin = serverURL?.let(::origin) ?: "*"
                    for (script in scripts) WebViewCompat.addDocumentStartJavaScript(this, script, setOf(origin))
                }

                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                        Log.i(TAG, "navigation started: $url")
                        loading(true)
                        // Without document-start scripts (an old WebView), as early as it gets.
                        if (!atDocumentStart) for (script in scripts) view.evaluateJavascript(script, null)
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        Log.i(TAG, "navigation finished: $url")
                        loading(false)
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (!request.isForMainFrame) return
                        Log.w(TAG, "navigation failed: ${error.description}")
                        loading(false)
                        failed()
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val target = request.url
                        val sameServer = serverURL != null && target.host.equals(serverURL.host, ignoreCase = true) &&
                            target.scheme == serverURL.scheme
                        if (sameServer) return false
                        // A prototype's link to another site: the browser, not the presentation.
                        if (target.scheme in setOf("http", "https", "mailto")) {
                            runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, target)) }
                        }
                        return true
                    }

                    /**
                     * Android ended the renderer, usually for its memory: Penpot's editor on a
                     * heavy page, or its WebGL renderer. Handled here, the web view doesn't
                     * reload a page that would only die again; the host explains and retries.
                     */
                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        Log.w(TAG, "renderer gone (crashed: ${detail.didCrash()}): ${view.url}")
                        loading(false)
                        gone()
                        return true
                    }
                }

                if (token != null) {
                    CookieManager.getInstance().setCookie(server, "${PenpotClient.COOKIE_NAME}=$token; Path=/") { loadUrl(url) }
                } else {
                    loadUrl(url)
                }
            }
        },
        // Until a page has painted, a web view fills the whole window, the host's bar included.
        modifier = modifier.clipToBounds(),
        onRelease = { webView ->
            webView.stopLoading()
            webView.destroy()
        },
    )
}

/** `scheme://host[:port]`, an origin rule for the document-start scripts. */
private fun origin(url: HttpUrl): String {
    val port = if (url.port != HttpUrl.defaultPort(url.scheme)) ":${url.port}" else ""
    return "${url.scheme}://${url.host}$port"
}

private const val TAG = "PenpotWebView"
