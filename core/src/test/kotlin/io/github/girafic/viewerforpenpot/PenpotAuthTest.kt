package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.ServerAddress
import io.github.girafic.viewerforpenpot.model.StoredAccount
import io.github.girafic.viewerforpenpot.net.AuthToken
import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.net.RegisterResult
import io.github.girafic.viewerforpenpot.net.ServerAuthConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the iOS app's `PenpotAuthTests`, plus the accounts. */
class PenpotAuthTest {
    private fun register(json: String) = PenpotJson.decodeFromString(RegisterResult.serializer(), json)

    // SMTP-less servers answer the whole profile (so the session cookie was set).
    @Test
    fun registerResultFullProfile() {
        val result = register("""{"id": "p1", "email": "a@b.co", "fullname": "Ann", "photoId": null}""")
        assertEquals("p1", result.profile?.id)
        assertEquals("Ann", result.profile?.fullname)
    }

    // Servers that verify email answer only {id, email}: no profile, no cookie.
    @Test
    fun registerResultVerificationPending() {
        val result = register("""{"id": "p1", "email": "a@b.co"}""")
        assertNull(result.profile)
        assertEquals("a@b.co", result.email)
        assertEquals("tok", register("""{"id": "p1", "fullname": "Ann", "invitationToken": "tok"}""").invitationToken)
    }

    @Test
    fun authTokenFromEmailedLinks() {
        // The token rides in the URL fragment's query, the shape the emails use.
        assertEquals("abc.def.ghi", AuthToken.fromPastedText("https://design.penpot.app/#/auth/verify-token?token=abc.def.ghi"))
        assertEquals("aaa.bbb.ccc.ddd.eee",
            AuthToken.fromPastedText("https://design.penpot.app/#/auth/recovery?token=aaa.bbb.ccc.ddd.eee&foo=1"))
        assertEquals("t.o.k", AuthToken.fromPastedText("https://x.example/verify?token=t.o.k"))
        // Bare JWE compact forms (3 and 5 segments).
        assertEquals("abc.def.ghi", AuthToken.fromPastedText("abc.def.ghi"))
        assertEquals("a1-B2.c_3.d4.e5.f6", AuthToken.fromPastedText(" a1-B2.c_3.d4.e5.f6 "))
        assertNull(AuthToken.fromPastedText("please verify my account"))
        assertNull(AuthToken.fromPastedText(""))
        assertNull(AuthToken.fromPastedText("https://x.example/no-token-here"))
    }

    @Test
    fun authConfigParsesFlagsAndURLs() {
        val config = ServerAuthConfig.parse(
            """
            var penpotFlags = "enable-terms-and-privacy-checkbox enable-newsletter-subscription";
            var penpotTermsOfServiceURI = "https://penpot.app/terms";
            var penpotPrivacyPolicyURI = "https://penpot.app/privacy";
            """,
        )
        assertTrue(config.registrationEnabled)
        assertTrue(config.requiresTermsCheckbox)
        assertTrue(config.offersNewsletter)
        assertEquals("https://penpot.app/terms", config.termsURL)
        assertEquals("https://penpot.app/privacy", config.privacyURL)
    }

    @Test
    fun authConfigDisableRegistration() {
        assertFalse(ServerAuthConfig.parse("""var penpotFlags = "disable-registration";""").registrationEnabled)
        assertFalse(ServerAuthConfig.parse("""var penpotFlags = "disable-login-with-password";""").registrationEnabled)
    }

    /** The verbatim flags design.penpot.app served on 2026-08-12: no demo shortcut there. */
    @Test
    fun authConfigHidesDemoUsersOnPenpotCloud() {
        val cloud = ServerAuthConfig.parse(
            "var penpotFlags = \"enable-email-blacklist enable-audit-log enable-audit-log-archive " +
                "enable-audit-log-gc enable-user-feedback enable-smtp disable-log-emails " +
                "disable-backend-asserts disable-demo-users disable-telemetry enable-auto-file-snapshot " +
                "enable-terms-and-privacy-checkbox enable-login-with-google enable-login-with-github " +
                "enable-login-with-gitlab enable-login-with-custom-sso enable-newsletter-subscription " +
                "enable-quotes enable-soft-quotes enable-webhooks enable-urepl-server enable-prepl-server " +
                "enable-access-tokens enable-rpc-climit enable-file-validation " +
                "enable-soft-file-schema-validation enable-subscriptions enable-redis-cache " +
                "enable-sec-fetch-metadata-middleware enable-render-wasm-info enable-mcp\";",
        )
        assertFalse(cloud.demoUsersEnabled)
        assertTrue(cloud.registrationEnabled)
        assertTrue(cloud.requiresTermsCheckbox)
        assertTrue(ServerAuthConfig.parse("""var penpotFlags = "enable-demo-users";""").demoUsersEnabled)
        // Silence is not consent.
        assertFalse(ServerAuthConfig.parse("""var penpotFlags = "enable-registration";""").demoUsersEnabled)
    }

    @Test
    fun authConfigNamesTheSignInServices() {
        fun services(flags: String, rest: String = "") =
            ServerAuthConfig.parse("var penpotFlags = \"$flags\";\n$rest").signInServices
        // design.penpot.app: three services; `login-with-custom-sso` has no button.
        assertEquals(listOf("Google", "GitHub", "GitLab"),
            services("enable-login-with-gitlab enable-login-with-google enable-login-with-github enable-login-with-custom-sso"))
        assertEquals(listOf("OpenID"), services("enable-login-with-oidc"))
        assertEquals(listOf("Acme"), services("enable-login-with-oidc", "var penpotOIDCName = \"Acme\";"))
        assertEquals(emptyList(), services("enable-login-with-google disable-login-with-google"))
        assertEquals(emptyList(), services("enable-smtp"))
        // Without password logins a password is no way in.
        assertEquals(emptyList(), services("disable-login-with-password enable-login-with-google"))
    }

    @Test
    fun authConfigFallsBackOnGarbage() {
        assertEquals(ServerAuthConfig.fallback, ServerAuthConfig.parse("<html>nope</html>"))
    }

    @Test
    fun serverAddressesAreNormalized() {
        assertEquals("https://design.penpot.app", ServerAddress.normalize(" design.penpot.app/ "))
        assertEquals("http://10.0.2.2:9001", ServerAddress.normalize("http://10.0.2.2:9001//"))
        assertNull(ServerAddress.normalize("   "))
        assertNull(ServerAddress.normalize("http://"))
    }

    // Two accounts on one server are told apart by email, otherwise by server.
    @Test
    fun accountsAreToldApart() {
        val cloudA = StoredAccount("a", "https://design.penpot.app", email = "a@x.test")
        val cloudB = StoredAccount("b", "https://design.penpot.app", email = "b@x.test")
        val local = StoredAccount("c", "http://10.0.2.2:9001", email = "a@x.test")
        val all = listOf(cloudA, cloudB, local)
        assertEquals("a@x.test", cloudA.distinction(all))
        assertEquals("10.0.2.2:9001", local.distinction(all))
        assertEquals("design.penpot.app", cloudA.distinction(listOf(cloudA, local)))
        assertTrue(cloudA.isSameLogin("https://DESIGN.penpot.app", "A@x.test", null))
        assertFalse(cloudA.isSameLogin("http://design.penpot.app", "a@x.test", null))
    }
}
