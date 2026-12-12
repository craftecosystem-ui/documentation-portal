package com.fieldrepository.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkAccessTest {

    @Test
    fun `only a debug build on Android 17 or later, aimed at a local address, asks`() {
        val emulator = "http://10.0.2.2:8000/api/"
        assertTrue(needsLocalNetworkPermission(debug = true, sdkInt = 37, apiBaseUrl = emulator))
        assertTrue(needsLocalNetworkPermission(debug = true, sdkInt = 38, apiBaseUrl = emulator))
        assertFalse(
            "release does not declare the permission, so it must never ask for it",
            needsLocalNetworkPermission(debug = false, sdkInt = 37, apiBaseUrl = emulator),
        )
        assertFalse(
            "Android 16 grants it implicitly to any app holding INTERNET",
            needsLocalNetworkPermission(debug = true, sdkInt = 36, apiBaseUrl = emulator),
        )
        assertFalse(
            "the compiled-in production base must never prompt",
            needsLocalNetworkPermission(true, 37, "https://d2b34i3e92al6i.cloudfront.net/api/"),
        )
        assertFalse(needsLocalNetworkPermission(true, 37, "http://127.0.0.1:8000/api/"))
        assertTrue(needsLocalNetworkPermission(true, 37, "http://[fe80::1]:8000/api/"))
        assertFalse("an unparseable base is not a reason to prompt", needsLocalNetworkPermission(true, 37, "::not a url::"))
    }
}
