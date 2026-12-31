package com.fieldrepository.app.forms

import com.fieldrepository.app.questionnaire.ui.QuestionnaireTab
import com.fieldrepository.app.questionnaire.ui.homeButton
import com.fieldrepository.app.ui.repoSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormsForWhomTest {
    private val screens = repoSource(
        "android/app/src/main/java/com/fieldrepository/app/questionnaire/portal/QuestionnaireScreens.kt",
        "src/main/java/com/fieldrepository/app/questionnaire/portal/QuestionnaireScreens.kt",
    )
    private val manifest = repoSource("android/app/src/main/AndroidManifest.xml", "src/main/AndroidManifest.xml")

    @Test
    fun `the button offers a new form only to somebody who may make one`() {
        var pressed = ""
        val newForm = { pressed = "form" }
        val newSession = { pressed = "session" }
        assertNull(homeButton(QuestionnaireTab.FORMS, null, newSession))
        assertNotNull(homeButton(QuestionnaireTab.SESSIONS, null, newSession))
        homeButton(QuestionnaireTab.FORMS, newForm, newSession)!!()
        assertEquals("form", pressed)
        homeButton(QuestionnaireTab.SESSIONS, newForm, newSession)!!()
        assertEquals("session", pressed)
        assertTrue("takeIf { FormRights.mayCreate(user) }" in screens)
    }

    @Test
    fun `the line for the second person counts waiting forms too`() {
        assertTrue("outbox.othersWaiting(user?.id)" in screens)
    }

    @Test
    fun `a form file tapped in Files is offered to the app`() {
        for (ending in FormBundles.READS) assertTrue(ending, ".*\\\\.$ending" in manifest)
        assertTrue("application/octet-stream" in manifest)
    }
}
