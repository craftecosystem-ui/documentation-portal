package com.fieldrepository.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProductionJourney {
    @Test
    fun readsEveryScreenWithoutCrashOrDeadEnd() {
        val probe = Probe(PORTAL)
        probe.run()
        assertTrue(probe.failures.joinToString("\n"), probe.failures.isEmpty())
    }
}

internal val PORTAL = Portal(
    app = "com.fieldrepository.app",
    home = "What would you like to do?",
    loginButton = "Login",
    recordsGroup = null,
    recordTiles = listOf("Artisan", "Product", "Process", "Tool", "Craft", "Workshop", "Questionnaire"),
    listAnchors = setOf("Or tap a recent record to read it"),
    cameraScreens = setOf("Scan a code"),
    emptyList = Regex("^No .+ (records found|in these workshops) yet"),
    workshopTile = "Workshop",
    neverTap = setOf("Logout", "Push update to all", "Admin view"),
    drawerFeatures = mapOf("Ask the archive" to "ask", "Themes" to "themes"),
    writesOnOpen = emptyMap(),
    features = listOf(
        Feature("ask the archive") {
            openFromDrawer("Ask the archive", "ask")?.let {
                openFirst("Ask the archive answer", "ask", anchorBottom("Ask"), Regex("^No questions yet"))
            }
            home()
        },
        Feature("themes") {
            openFromDrawer("Themes", "themes")?.let {
                openFirst("Themes codebook", "themes", anchorBottom("Search codebooks"), Regex("^No codebooks yet"))?.let {
                    openNamed("Theme matrix", "themes", "Matrix", levels = 0)
                }
            }
            home()
        },
        Feature("field-visit setup") {
            openFromDrawer("Record workshop", null)?.let {
                openNamed("Set up a field visit", "setup", "Set up a field visit", levels = 0, marker = "Step 1 of")
            }
            backHome("Set up a field visit")
        },
        Feature("usage") {
            openFromDrawer("Settings", null)?.let { openNamed("Usage recording", "usage", "Open usage recording", levels = 0, marker = "What is held about you") }
            home()
            openFromDrawer("Settings hub", null)?.let { openNamed("Usage across accounts", "usage", "Usage", levels = 0, marker = "Window") }
            home()
        },
    ),
)
