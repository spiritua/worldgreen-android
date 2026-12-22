package com.worldgreen.app.domain.community

import com.worldgreen.app.domain.community.Login.Return
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginTest {
    private val app = "com.worldgreen.app"
    private val now = 1_000_000_000L
    private fun back(uri: String, started: Long? = now - 5_000) = Login.parseReturn(uri, app, started, now)

    /** Exemple de la RFC 7636, annexe B. */
    @Test fun pkceMatchesTheRfc() = assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", Login.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))

    @Test fun verifierIsLongAndNew() {
        val v = Login.newVerifier()
        assertTrue(Regex("[A-Za-z0-9_-]{43,128}").matches(v)); assertNotEquals(v, Login.newVerifier())
    }

    @Test fun addressHidesTheVerifier() {
        val u = Login.googleUrl("https://x.supabase.co", app, "secret-secret-secret-secret-secret-secret-secret")
        assertTrue(u.startsWith("https://x.supabase.co/auth/v1/authorize?provider=google&redirect_to=com.worldgreen.app%3A%2F%2Flogin-callback&"))
        assertTrue("code_challenge_method=s256" in u); assertTrue("secret" !in u)
    }

    @Test fun acceptsOnlyOurReturnAndOnlyWhenAsked() {
        val code = "009e5066-fc11-4eca-8c8c-6fd82aa263f2"
        assertEquals(Return.Code(code), back("$app://login-callback?code=$code"))
        assertEquals(Return.Code(code), back("$app://login-callback/?code=$code"))
        assertEquals(Return.Ignored, back("$app://login-callback?code=$code", null))
        assertEquals(Return.Ignored, back("$app://login-callback?code=$code", now - Login.MAX_AGE_MS - 1))
        assertEquals(Return.Ignored, back("$app://login-callback?code=$code", now + 5))
        listOf("https://login-callback?code=$code", "$app://autre?code=$code", "$app://login-callback.evil.com?code=$code", "$app://login-callback/x?code=$code", "n'importe quoi", "")
            .forEach { assertEquals(it, Return.Ignored, back(it)) }
    }

    @Test fun readsErrors() {
        assertEquals(Return.Error("access_denied"), back("$app://login-callback?error=access_denied&error_description=The+user+denied"))
        assertEquals(Return.Error("signup_disabled"), back("$app://login-callback?error=access_denied&error_code=signup_disabled"))
        assertEquals(Return.Error("server_error"), back("$app://login-callback#error=server_error"))
        assertEquals(Return.Error("bad_oauth_callback"), back("$app://login-callback"))
        assertEquals(Return.Error("bad_oauth_callback"), back("$app://login-callback?code=a%20b"))
    }
}
