package io.github.girafic.viewerforpenpot.web

import kotlinx.serialization.json.JsonPrimitive

/**
 * What the app puts into Penpot's own web app (the iOS app's `PenpotWebView`,
 * `PenpotCanvasView` and `PenpotViewModeView`): the addresses of the view mode and the
 * workspace, the CSS that hides their chrome and the scripts that make the workspace
 * view-only.
 *
 * The scripts report to the app through [BRIDGE] (`route(name)`, `log(text)`), a JavaScript
 * interface the web view adds.
 */
object PenpotWeb {
    /** The JavaScript interface the web view adds for the scripts' reports. */
    const val BRIDGE = "PenpotAndroid"

    /**
     * The view mode (`#/view`), starting on [frameID]. Penpot looks the frame up in its own
     * frame list and ignores [index] then (since 1.19.2); [index], the frame's position in that
     * list, is for older servers, which clamp an index out of range themselves.
     *
     * `wasm=false` keeps the viewer on Penpot's classic SVG renderer: newer servers play
     * prototypes with the WebGL renderer, which outgrows a phone web view's memory. [shareID]
     * makes it a share link's view mode, for anyone.
     */
    fun viewModeURL(server: String, fileID: String, pageID: String, frameID: String?, index: Int, shareID: String? = null): String {
        val frame = frameID?.let { "&frame-id=$it" }.orEmpty()
        val share = shareID?.let { "&share-id=$it" }.orEmpty()
        return "${server.trimEnd('/')}/#/view?file-id=$fileID&page-id=$pageID$frame&section=interactions&index=$index$share&wasm=false"
    }

    /**
     * The workspace of a page. [webGL] is the route's `wasm` override (it trumps profile and
     * team flags): off forces the classic SVG renderer, whose memory a phone affords.
     */
    fun workspaceURL(server: String, fileID: String, teamID: String?, pageID: String, webGL: Boolean): String {
        val team = teamID?.let { "team-id=$it&" }.orEmpty()
        return "${server.trimEnd('/')}/#/workspace?${team}file-id=$fileID&page-id=$pageID&wasm=$webGL"
    }

    /**
     * The script that installs [css] as a `<style>` element. The CSS goes in as a JSON string
     * literal: in a JavaScript template literal, a single backtick (even in a CSS comment)
     * ended the string and dropped all of the CSS.
     */
    fun styleInjectionScript(css: String): String = """
        (function () {
          var s = document.createElement('style');
          s.textContent = ${JsonPrimitive(css)};
          (document.head || document.documentElement).appendChild(s);
        })();
    """.trimIndent()

    /**
     * Defines `window.__penpotRoute()`, Penpot's current route name, and reports every route
     * change (a `penpot:route` window event, and to the app).
     *
     * Penpot routed by hash (`#/workspace?…`, `#/auth/login`) until 2.19 and routes by query
     * string since (`/?screen=workspace&…`, `/?screen=auth-login`), redirecting old links.
     * Both map to the new route names; the history API is hooked because the new router
     * navigates with `pushState`/`replaceState`, which fire no `hashchange`.
     */
    val ROUTE_JS = """
        (function(){
          if (window.__penpotRoute) return;
          window.__penpotRoute = function () {
            var screen = /[?&]screen=([^&#]*)/.exec(location.search || '');
            if (screen) return decodeURIComponent(screen[1]);
            var path = (location.hash || '').replace(/^#\/?/, '').split('?')[0];
            return path === 'view' ? 'viewer' : path.replace(/\//g, '-');
          };
          var last = null;
          function changed() {
            var route = window.__penpotRoute();
            if (route === last) return;
            last = route;
            window.dispatchEvent(new CustomEvent('penpot:route', { detail: route }));
            try { window.$BRIDGE.route(route); } catch (e) {}
          }
          ['pushState', 'replaceState'].forEach(function (name) {
            var original = history[name];
            history[name] = function () {
              var result = original.apply(this, arguments);
              changed();
              return result;
            };
          });
          window.addEventListener('popstate', changed);
          window.addEventListener('hashchange', changed);
          document.addEventListener('DOMContentLoaded', changed);
        })();
    """.trimIndent()

    /**
     * Translates touches into the wheel events Penpot's desktop canvas pans and zooms on: one
     * finger drags the canvas, two pinch it (Penpot zooms on ctrl+wheel).
     */
    val TOUCH_PAN_JS = """
        (function(){
          if (window.__penpotTouch) return; window.__penpotTouch = true;
          var lastX=0,lastY=0,panning=false,lastDist=0;
          function dist(t){return Math.hypot(t[0].clientX-t[1].clientX, t[0].clientY-t[1].clientY);}
          function fire(x,y,dx,dy,zoom){
            var el=document.elementFromPoint(x,y)||document.body;
            el.dispatchEvent(new WheelEvent('wheel',{deltaX:dx,deltaY:dy,clientX:x,clientY:y,ctrlKey:!!zoom,bubbles:true,cancelable:true}));
          }
          document.addEventListener('touchstart',function(e){
            if(e.touches.length===1){panning=true;lastX=e.touches[0].clientX;lastY=e.touches[0].clientY;}
            else if(e.touches.length===2){panning=false;lastDist=dist(e.touches);}
          },{passive:false,capture:true});
          document.addEventListener('touchmove',function(e){
            var t=e.touches;
            if(t.length===1&&panning){var x=t[0].clientX,y=t[0].clientY;fire(x,y,lastX-x,lastY-y,false);lastX=x;lastY=y;e.preventDefault();}
            else if(t.length===2){var nd=dist(t),cx=(t[0].clientX+t[1].clientX)/2,cy=(t[0].clientY+t[1].clientY)/2;fire(cx,cy,0,lastDist-nd,true);lastDist=nd;e.preventDefault();}
          },{passive:false,capture:true});
          document.addEventListener('touchend',function(e){if(e.touches.length===0)panning=false;},{passive:false,capture:true});
        })();
    """.trimIndent()

    /**
     * Makes the workspace view-only: the workspace is Penpot's real editor, and its read-only
     * state can't be reached by URL, so every trusted input event that could select, move or
     * edit shapes is swallowed before Penpot sees it. The synthetic wheel events of
     * [TOUCH_PAN_JS] aren't trusted, so panning and zooming keep working.
     *
     * Only Penpot's auth screens stay usable (an expired session's login page). Everything
     * else is blocked: the check fails closed. Keyed on the hash, it went inert when 2.19
     * moved to query routes, and the canvas became editable.
     */
    val READ_ONLY_GUARD_JS = """
        (function(){
          if (window.__penpotReadOnly) return; window.__penpotReadOnly = true;
          function usable(){ return (window.__penpotRoute ? window.__penpotRoute() : '').indexOf('auth') === 0; }
          function guard(e){
            if (!e.isTrusted || usable()) return;
            e.preventDefault(); e.stopImmediatePropagation();
          }
          // pointermove/mousemove stay: they only feed Penpot's position streams (hover, zoom
          // targets) and can't select or move anything without pointerdown or click.
          ['pointerdown','pointerup','pointercancel',
           'mousedown','mouseup','click','dblclick','auxclick','contextmenu',
           'keydown','keypress','keyup','dragstart','drop','cut','paste','beforeinput'
          ].forEach(function(t){ window.addEventListener(t, guard, {capture:true, passive:false}); });
          // Touches stay live for the pan and zoom translation (registered on the document
          // before this script), but don't travel on to Penpot's own canvas handlers.
          ['touchstart','touchmove','touchend','touchcancel'].forEach(function(t){
            document.addEventListener(t, function(e){
              if (e.isTrusted && !usable()) e.stopImmediatePropagation();
            }, {capture:true, passive:false});
          });
        })();
    """.trimIndent()

    /**
     * Penpot catches workspace exceptions itself and shows a generic toast, but logs the real
     * error with `console.error`: those, uncaught errors and rejected promises go to the
     * app's log.
     */
    val ERROR_BRIDGE_JS = """
        (function(){
          if (window.__penpotErrLog) return; window.__penpotErrLog = true;
          function send(kind, msg){ try { window.$BRIDGE.log(kind + ': ' + msg); } catch(e){} }
          window.addEventListener('error', function(e){
            send('js-error', (e.message||'') + ' @' + (e.filename||'') + ':' + (e.lineno||0)
                 + (e.error && e.error.stack ? '\n' + e.error.stack : ''));
          }, true);
          window.addEventListener('unhandledrejection', function(e){
            var r = e.reason;
            send('promise', (r && (r.stack || r.message)) || String(r));
          });
          var ce = console.error;
          console.error = function(){
            var parts = [];
            for (var i = 0; i < arguments.length; i++) {
              var a = arguments[i];
              try { parts.push(a instanceof Error ? (a.stack || a.message) : (typeof a === 'object' ? JSON.stringify(a) : String(a))); }
              catch(err) { parts.push(String(a)); }
            }
            send('console.error', parts.join(' '));
            ce.apply(console, arguments);
          };
        })();
    """.trimIndent()

    /**
     * The view mode's header is hidden, but shortcuts or links could still route away, and a
     * route change inside the page never reaches the web view's client. Anything that leaves
     * the viewer goes back, except the auth screens (an expired session, which the app shows
     * itself). Builds on [ROUTE_JS]'s `penpot:route` event.
     */
    val VIEW_ROUTE_GUARD_JS = """
        (function(){
          if (window.__penpotViewGuard) return; window.__penpotViewGuard = true;
          window.addEventListener('penpot:route', function (e) {
            var route = e.detail || '';
            if (route && route !== 'viewer' && route.indexOf('auth') !== 0) { history.back(); }
          });
        })();
    """.trimIndent()

    /**
     * The SaaS cookie banner is chrome, not content: Penpot's own `div.CookieConsent_wrapper`
     * (`penpot.app/scripts/cookie-consent.js`; the `i` flag matters, attribute selectors are
     * case-sensitive) and the hosts of common consent tools. Not accepting means no tracking.
     * No text selection or callout on a long press either.
     */
    private const val COMMON_CSS = """
    [class*='cookie' i], [id*='cookie' i],
    #onetrust-consent-sdk, #CybotCookiebotDialog, [class*='cky-'],
    [class*='osano-'], #didomi-host, #usercentrics-root {
        display: none !important;
    }
    * {
        -webkit-user-select: none !important;
        user-select: none !important;
        -webkit-touch-callout: none !important;
        -webkit-tap-highlight-color: transparent !important;
    }
    """

    /**
     * The workspace with only its canvas: the bars, sidebars, toolbars, palettes and rulers
     * hidden. Penpot's CSS-module class names carry their file's path
     * (`main_ui_workspace_top_toolbar__…`) and change between releases: match on parts.
     */
    val WORKSPACE_CSS = """
    [class*='settings-bar'], [class*='left-settings-bar'], [class*='right-settings-bar'],
    [class*='left-sidebar'], [class*='right-sidebar'],
    [class*='workspace-header'], [class*='main-toolbar'], [class*='top-toolbar'],
    [class*='workspace_top_toolbar__'],
    [class*='color-palette'], [class*='palette'],
    [class*='rulers'], [class*='ruler'] {
        display: none !important;
    }
    .viewport, [class*='viewport'], .workspace-content, [class*='workspace-content'] {
        inset: 0 !important;
        left: 0 !important; right: 0 !important; top: 0 !important; bottom: 0 !important;
        width: 100vw !important;
    }
    /* Penpot ≥ 2.18 keeps comment bubbles on the canvas outside comments mode; with input
       swallowed they're inert, and the app shows comments itself. */
    [class*='workspace-comments-container'] {
        display: none !important;
    }
    /* Input is blocked, so a modal (release notes, onboarding) couldn't be closed. */
    [class*='modal'], [class*='onboarding'], [class*='release-notes'] {
        display: none !important;
    }
    """ + COMMON_CSS

    /**
     * The view mode with only the presented board: the header and the thumbnails hidden. Not
     * the workspace CSS: its broad `palette`-style selectors could hit the viewer's classes,
     * and the viewer's overlays (`viewer-overlay`) are prototype content.
     */
    val VIEW_MODE_CSS = """
    [class*='viewer-header'], [class*='thumbnails-panel'], [class*='thumbnails-close'],
    [class*='viewer_thumbnails__'] {
        display: none !important;
    }
    [class*='viewer-section'] {
        inset: 0 !important;
        height: 100vh !important;
    }
    /* Input stays live here, but Penpot's modals don't belong in a presentation. */
    [class*='modal'], [class*='onboarding'], [class*='release-notes'] {
        display: none !important;
    }
    """ + COMMON_CSS
}
