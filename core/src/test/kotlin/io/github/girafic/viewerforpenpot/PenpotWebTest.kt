package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.web.PenpotWeb
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Penpot's own web app in the app's web views: its addresses and what goes into it. The
 * iOS app evaluates the scripts in JavaScriptCore; the JVM has no JavaScript engine, so the
 * scripts are checked as text here and in the web view on the emulator.
 */
class PenpotWebTest {
    /** Penpot's own view mode, for a share link's viewers too, never on the WebGL renderer. */
    @Test
    fun viewModeURL() {
        assertEquals(
            "https://design.penpot.app/#/view?file-id=f&page-id=p&section=interactions&index=0&share-id=s&wasm=false",
            PenpotWeb.viewModeURL("https://design.penpot.app", "f", "p", null, 0, "s"),
        )
        assertEquals(
            "http://localhost:3450/#/view?file-id=f&page-id=p&frame-id=b&section=interactions&index=3&wasm=false",
            PenpotWeb.viewModeURL("http://localhost:3450/", "f", "p", "b", 3),
        )
    }

    @Test
    fun workspaceURL() {
        assertEquals(
            "https://design.penpot.app/#/workspace?team-id=t&file-id=f&page-id=p&wasm=false",
            PenpotWeb.workspaceURL("https://design.penpot.app", "f", "t", "p", webGL = false),
        )
        assertEquals(
            "https://design.penpot.app/#/workspace?file-id=f&page-id=p&wasm=true",
            PenpotWeb.workspaceURL("https://design.penpot.app", "f", null, "p", webGL = true),
        )
    }

    /**
     * The CSS goes in as a JSON string literal: in a template literal a single backtick (even in
     * a CSS comment) ended the string and dropped all of the CSS.
     */
    @Test
    fun styleInjectionKeepsTheCSSWhole() {
        for (css in listOf(PenpotWeb.WORKSPACE_CSS, PenpotWeb.VIEW_MODE_CSS, "/* `tick` */ a { content: \"\\\"\" }\n</style>")) {
            val script = PenpotWeb.styleInjectionScript(css)
            val literal = script.substringAfter("s.textContent = ").substringBefore(";\n")
            assertEquals(css, PenpotJson.parseToJsonElement(literal).jsonPrimitive.content)
            assertTrue(literal.startsWith("\"") && literal.endsWith("\""))
        }
        assertEquals(JsonPrimitive("a`b").toString(), "\"a`b\"")
    }

    /** The scripts report to the app's JavaScript interface, and nothing of Kotlin's leaks into them. */
    @Test
    fun scriptsUseTheBridge() {
        assertTrue("window.${PenpotWeb.BRIDGE}.route(route)" in PenpotWeb.ROUTE_JS)
        assertTrue("window.${PenpotWeb.BRIDGE}.log(" in PenpotWeb.ERROR_BRIDGE_JS)
        for (script in listOf(PenpotWeb.ROUTE_JS, PenpotWeb.TOUCH_PAN_JS, PenpotWeb.READ_ONLY_GUARD_JS,
            PenpotWeb.ERROR_BRIDGE_JS, PenpotWeb.VIEW_ROUTE_GUARD_JS)) {
            assertFalse("webkit.messageHandlers" in script)
            assertFalse("\${" in script)
            assertEquals(script.count { it == '(' }, script.count { it == ')' })
            assertEquals(script.count { it == '{' }, script.count { it == '}' })
        }
        // The guard fails closed: only the auth screens are usable.
        assertTrue("indexOf('auth') === 0" in PenpotWeb.READ_ONLY_GUARD_JS)
        // Both routing styles: the query's `screen` and the hash.
        assertTrue("screen=" in PenpotWeb.ROUTE_JS && "location.hash" in PenpotWeb.ROUTE_JS)
        // The cookie banner selector is case-insensitive.
        assertTrue("[class*='cookie' i]" in PenpotWeb.WORKSPACE_CSS && "[class*='cookie' i]" in PenpotWeb.VIEW_MODE_CSS)
    }
}
