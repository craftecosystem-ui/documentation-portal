package com.fieldrepository.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OidcSignInTest {
    private val https = "https://portal.example.org/login/callback"

    @Test
    fun `no redirect URI means no provider, because the code could never come back`() {
        assertTrue(configuredOidcProviders("ms", "common", "y", "").isEmpty())
        assertTrue(configuredOidcProviders("ms", "common", "y", "http://portal.example.org/cb").isEmpty())
        assertTrue(configuredOidcProviders("ms", "common", "y", "http://localhost:3000/login/callback").isEmpty())
        assertEquals(2, configuredOidcProviders("ms", "common", "y", "http://localhost:3000/login/callback", allowLoopback = true).size)
        assertTrue(configuredOidcProviders("ms", "common", "y", "http://portal.example.org/cb", allowLoopback = true).isEmpty())
    }

    @Test
    fun `each configured provider is offered, Microsoft first, at its own endpoints`() {
        val providers = configuredOidcProviders("ms-id", "organizations", "y-id", https)
        assertEquals(listOf(OidcProviderId.MICROSOFT, OidcProviderId.YAHOO), providers.map { it.id })
        assertEquals(
            "https://login.microsoftonline.com/organizations/oauth2/v2.0/authorize",
            providers[0].authorizationEndpoint,
        )
        assertEquals("https://api.login.yahoo.com/oauth2/request_auth", providers[1].authorizationEndpoint)
        assertTrue(providers.all { it.redirectUri == https && it.scope == "openid email profile" })
    }

    @Test
    fun `the nonce digest is the backend's base64url sha-256 without padding`() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            nonceDigest("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test
    fun `app states carry the prefix the web callback hands back to the app, and do not repeat`() {
        val first = newAppState()
        assertTrue(first.startsWith(APP_STATE_PREFIX))
        assertFalse(first == newAppState())
        assertTrue(randomUrlSafe().matches(Regex("^[A-Za-z0-9_-]{43}$")))
    }

    @Test
    fun `the login body uses the backend's field names`() {
        val body = Json.encodeToString(
            OidcLoginRequest.serializer(),
            OidcLoginRequest("YAHOO", "code", "v".repeat(64), https, "raw-nonce-value-0123"),
        )
        val fields = Json.parseToJsonElement(body).jsonObject
        assertEquals(setOf("oidcProvider", "oidcCode", "oidcCodeVerifier", "oidcRedirectUri", "oidcNonce"), fields.keys)
        assertEquals("raw-nonce-value-0123", fields["oidcNonce"]!!.jsonPrimitive.content)
    }
}
