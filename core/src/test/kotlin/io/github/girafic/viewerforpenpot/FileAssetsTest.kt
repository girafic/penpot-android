package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.FileAssets
import io.github.girafic.viewerforpenpot.model.FileOutline
import io.github.girafic.viewerforpenpot.model.NaturalOrder
import io.github.girafic.viewerforpenpot.model.ParsedColor
import io.github.girafic.viewerforpenpot.model.PenpotFile
import io.github.girafic.viewerforpenpot.model.Selrect
import io.github.girafic.viewerforpenpot.model.StoredAccount
import io.github.girafic.viewerforpenpot.model.TokenLibrary
import io.github.girafic.viewerforpenpot.model.TokenResolver
import io.github.girafic.viewerforpenpot.model.assets
import io.github.girafic.viewerforpenpot.model.grouped
import io.github.girafic.viewerforpenpot.model.matching
import io.github.girafic.viewerforpenpot.net.PenpotJson
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ported from the iOS app's `FileAssetsTests`: a file's library as `get-file` sends it (the
 * Assets view), its design tokens in Penpot's DTCG format with references and formulas
 * resolved, and the accounts' small pieces of logic.
 */
class FileAssetsTest {

    // Assets from get-file

    private val fileJSON = """
        {"id":"f1","name":"Lib","revn":3,"data":{
          "pages":["p1"],
          "pagesIndex":{"p1":{"id":"p1","name":"Main","objects":{
            "00000000-0000-0000-0000-000000000000":{"id":"00000000-0000-0000-0000-000000000000","type":"frame","shapes":["b1"]},
            "b1":{"id":"b1","type":"frame","parentId":"00000000-0000-0000-0000-000000000000","selrect":{"x":0,"y":0,"width":400,"height":300},"shapes":["c1"]},
            "c1":{"id":"c1","type":"frame","parentId":"b1","selrect":{"x":10,"y":20,"width":120,"height":40},"mainInstance":true,"componentId":"k1"}}}},
          "components":{
            "k1":{"id":"k1","name":"Button","path":"Buttons / Primary","mainInstanceId":"c1","mainInstancePage":"p1",
                  "variantProperties":[{"name":"Size","value":"Large"}]},
            "k2":{"id":"k2","name":"Gone","path":"","mainInstanceId":"x","mainInstancePage":"p1","deleted":true},
            "k3":{"id":"k3","name":"Legacy","path":"Old"}},
          "colors":{
            "c2":{"id":"c2","name":"Primary","path":"Brand","color":"#00c38b","opacity":0.5},
            "c3":{"id":"c3","name":"Fade","gradient":{"type":"linear","startX":0,"startY":0,"endX":1,"endY":1,
                  "stops":[{"color":"#000000","opacity":1,"offset":0},{"color":"#ffffff","opacity":1,"offset":1}]}},
            "bad":{"id":"bad"}},
          "typographies":{
            "t1":{"id":"t1","name":"Body","path":"","fontId":"gfont-work-sans","fontFamily":"Work Sans","fontVariantId":"regular",
                  "fontSize":"16","fontWeight":"400","fontStyle":"normal","lineHeight":"1.5","letterSpacing":"0","textTransform":"none"},
            "t2":{"id":"t2","name":"Old","fontId":"sourcesanspro","fontFamily":"sourcesanspro","fontVariantId":"bold",
                  "fontSize":24,"fontWeight":700,"fontStyle":"italic","lineHeight":1.2,"letterSpacing":0.5}},
          "media":{"m1":{"id":"m1","name":"logo.svg","path":"icons","width":40,"height":40,"mtype":"image/svg+xml"}}
        }}
    """

    private fun file() = PenpotFile.decode(PenpotJson.parseToJsonElement(fileJSON) as JsonObject)

    @Test
    fun assetsComeWithTheOutline() {
        val assets = assertNotNull(file().assets)
        assertEquals(listOf("Button", "Legacy"), assets.components.map { it.name }, "By group, then name.")
        assertEquals(setOf("k1", "k3"), assets.components.map { it.id }.toSet(), "A deleted component isn't listed.")
        val button = assertNotNull(assets.components.firstOrNull { it.id == "k1" })
        assertEquals("Buttons / Primary", button.groupPath)
        assertEquals("Size: Large", button.variantSummary)
        val board = assertNotNull(button.mainInstance, "The main copy is drawn from its page.")
        assertEquals("c1", board.id)
        assertEquals("p1", board.pageID)
        assertEquals(Selrect(10.0, 20.0, 120.0, 40.0), board.selrect)
        assertNull(assets.components.firstOrNull { it.id == "k3" }?.mainInstance, "A v1 component has no main copy.")

        assertEquals(2, assets.colors.size, "A color that doesn't decode is left out, not the others.")
        assertEquals("#00C38B 50 %", assets.colors.firstOrNull { it.id == "c2" }?.valueText)
        assertEquals(2, assets.colors.firstOrNull { it.id == "c3" }?.gradient?.stops?.size)

        val old = assertNotNull(assets.typographies.firstOrNull { it.id == "t2" })
        assertEquals("24", old.fontSize, "Numbers read as Penpot's strings.")
        assertEquals("0.5", old.letterSpacing)
        assertTrue(old.css.contains("font-style: italic;"))
        val body = assertNotNull(assets.typographies.firstOrNull { it.id == "t1" })
        assertEquals(
            """
            font-family: "Work Sans";
            font-size: 16px;
            font-weight: 400;
            line-height: 1.5;
            letter-spacing: 0px;
            """.trimIndent(),
            body.css,
        )

        assertEquals(true, assets.media.firstOrNull()?.isSVG)
        assertEquals(
            "https://penpot.test/assets/by-file-media-id/m1",
            assets.media.firstOrNull()?.url("https://penpot.test".toHttpUrl()).toString(),
        )
        assertFalse(assets.isEmpty)
    }

    @Test
    fun groupsKeepTheirOrder() {
        val components = assertNotNull(file().assets).components
        assertEquals(listOf("Buttons / Primary", "Old"), components.grouped.map { it.path })
        assertEquals(listOf("k1"), components.matching("butt").map { it.id })
    }

    /** An outline cached before the library was kept still decodes, without one. */
    @Test
    fun oldCachedOutlineDecodes() {
        val outline = PenpotJson.decodeFromString(FileOutline.serializer(), """{"revision":2,"pages":[]}""")
        assertEquals(2, outline.revision)
        assertTrue(outline.pages.isEmpty())
    }

    /** The library is cached with the outline: it comes back as it went in. */
    @Test
    fun assetsRoundTripThroughTheCache() {
        val assets = assertNotNull(file().assets).copy(tokens = library())
        val encoded = PenpotJson.encodeToString(FileAssets.serializer(), assets)
        assertEquals(assets, PenpotJson.decodeFromString(FileAssets.serializer(), encoded))
    }

    // Tokens

    private val tokensJSON = """
        {
          "Core": {
            "base": {"${'$'}value": "4", "${'$'}type": "dimension"},
            "space": {"${'$'}type": "spacing", "sm": {"${'$'}value": "{base} * 2"}, "md": {"${'$'}value": "{base}*3px"}},
            "blue": {"500": {"${'$'}value": "#0055ff", "${'$'}type": "color"}}
          },
          "Light": {"accent": {"${'$'}value": "{blue.500}", "${'$'}type": "color", "${'$'}description": "Main"}},
          "Dark": {"accent": {"${'$'}value": "#112233", "${'$'}type": "color"}},
          "Broken": {"loop": {"${'$'}value": "{loop}", "${'$'}type": "number"}},
          "${'$'}themes": [
            {"name": "Light", "group": "Mode", "selectedTokenSets": {"Core": "enabled", "Light": "enabled"}},
            {"name": "Dark", "group": "Mode", "selectedTokenSets": {"Core": "enabled", "Dark": "enabled"}}
          ],
          "${'$'}metadata": {"tokenSetOrder": ["Core", "Light", "Dark", "Broken"], "activeThemes": ["Mode/Light"]}
        }
    """

    private fun library(): TokenLibrary = assertNotNull(TokenLibrary.of(dtcg = PenpotJson.parseToJsonElement(tokensJSON)))

    @Test
    fun setsThemesAndActiveSets() {
        val tokens = library()
        assertEquals(listOf("Core", "Light", "Dark", "Broken"), tokens.sets.map { it.name })
        assertEquals(setOf("Core", "Light"), tokens.activeSets.toSet(), "Without activeSets, the active themes' sets.")
        assertEquals("Mode/Light", tokens.themes.firstOrNull()?.id)
        val core = tokens.sets[0]
        assertEquals(listOf("base", "blue.500", "space.md", "space.sm"), core.tokens.map { it.name })
        assertEquals("spacing", core.tokens.firstOrNull { it.name == "space.sm" }?.type, "A group's \$type is inherited.")
    }

    @Test
    fun referencesAndFormulasResolve() {
        val tokens = library()
        val light = tokens.sets[1]
        val resolver = tokens.resolver(selecting = light)
        val core = tokens.sets[0].tokens
        assertEquals("8", resolver.resolve(core.first { it.name == "space.sm" }))
        assertEquals("12px", resolver.resolve(core.first { it.name == "space.md" }))
        assertEquals("#0055ff", resolver.resolve(light.tokens[0]))
        assertEquals("Main", light.tokens[0].description)

        // The selected set wins over the active ones, as in Penpot's panel.
        val dark = tokens.sets[2]
        assertEquals("#112233", tokens.resolver(selecting = dark).resolve(dark.tokens[0]))
        assertFalse(tokens.isActive(dark))

        val broken = tokens.sets[3]
        assertNull(tokens.resolver(selecting = broken).resolve(broken.tokens[0]), "A circular reference doesn't resolve.")
    }

    @Test
    fun arithmetic() {
        assertEquals("12", TokenResolver.evaluate("4 * 3"))
        assertEquals("6", TokenResolver.evaluate("(2 + 2) * 1.5"))
        assertEquals("5.333px", TokenResolver.evaluate("16px / 3"))
        assertNull(TokenResolver.evaluate("4px * 2rem"), "Two units don't mix.")
        assertNull(TokenResolver.evaluate("#ff0000"))
        assertNull(TokenResolver.evaluate("rgba(0, 0, 0, 0.5)"))
        assertNull(TokenResolver.evaluate("Work Sans"))
    }

    @Test
    fun typeGroupsFollowPenpotsOrder() {
        val tokens = library()
        val groups = TokenLibrary.groups(tokens.sets[0].tokens)
        assertEquals(listOf("Color", "Dimensions", "Spacing"), groups.map { it.type.title })
    }

    @Test
    fun compositeValuesListTheirParts() {
        val json = """{"S":{"h1":{"${'$'}type":"typography","${'$'}value":{"fontSize":"32","fontWeight":"700"}}}}"""
        val tokens = assertNotNull(TokenLibrary.of(dtcg = PenpotJson.parseToJsonElement(json)))
        assertEquals("Font Size: 32\nFont Weight: 700", tokens.sets[0].tokens[0].value)
    }

    @Test
    fun colors() {
        assertEquals(ParsedColor(red = 1.0, green = 1.0, blue = 1.0, alpha = 1.0), ParsedColor.of("#fff"))
        assertEquals(128.0 / 255, ParsedColor.of("#00000080")?.alpha ?: 0.0, 0.001)
        assertEquals(ParsedColor(red = 1.0, green = 0.0, blue = 0.0, alpha = 0.5), ParsedColor.of("rgba(255, 0, 0, 0.5)"))
        assertEquals(0.0, ParsedColor.of("transparent")?.alpha)
        assertNull(ParsedColor.of("{accent}"))
    }

    /** Swift's `localizedStandardCompare`: numbers by value, letters without case. */
    @Test
    fun namesSortAsPeopleReadNumbers() {
        val names = listOf("Item 10", "item 2", "Item 1", "Icon", "Item 02b", "item")
        assertEquals(listOf("Icon", "item", "Item 1", "item 2", "Item 02b", "Item 10"), names.sortedWith(NaturalOrder))
    }

    // Accounts

    @Test
    fun sameLogin() {
        val account = StoredAccount(id = "a", server = "https://design.penpot.app", email = "Me@Example.com", profileID = null)
        assertTrue(account.isSameLogin(server = "https://design.penpot.app", email = "me@example.com", profileID = null))
        assertFalse(account.isSameLogin(server = "http://localhost:3450", email = "me@example.com", profileID = null))
        val withProfile = account.copy(profileID = "p1")
        assertFalse(
            withProfile.isSameLogin(server = account.server, email = "me@example.com", profileID = "p2"),
            "The profile decides where both have one.",
        )
        assertEquals("localhost:3450", StoredAccount(id = "b", server = "http://localhost:3450").serverLabel)
        assertEquals("design.penpot.app", account.serverLabel)
    }

    /**
     * The subtitle under the screens' titles: the server, or the email where it is the
     * server that two accounts share.
     */
    @Test
    fun distinction() {
        val saas = "https://design.penpot.app"
        val work = StoredAccount(id = "a", server = saas, email = "work@example.com")
        val own = StoredAccount(id = "b", server = "http://localhost:3450", email = "work@example.com")
        assertEquals("design.penpot.app", work.distinction(among = listOf(work, own)), "The same email on two servers.")
        assertEquals("localhost:3450", own.distinction(among = listOf(work, own)))

        val home = StoredAccount(id = "c", server = "https://DESIGN.penpot.app", email = "home@example.com")
        assertEquals("work@example.com", work.distinction(among = listOf(work, own, home)), "Two accounts on one server.")
        assertEquals("localhost:3450", own.distinction(among = listOf(work, own, home)))
        assertEquals(
            "design.penpot.app",
            StoredAccount(id = "d", server = saas).distinction(among = listOf(work)),
            "Without an email the server still says something.",
        )
    }
}
