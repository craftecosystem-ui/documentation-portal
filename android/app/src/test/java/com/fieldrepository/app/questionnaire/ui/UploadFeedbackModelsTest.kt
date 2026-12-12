package com.fieldrepository.app.questionnaire.ui

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.data.QRecording
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadFeedbackModelsTest {
    @QFeature("Q4")
    @Test fun `the server's mayChangeTakes decides for researchers, the uploader and admins always may`() {
        val take = QRecording(id = "r1", recordedBy = com.fieldrepository.app.questionnaire.data.QUserRef("u-up", "Nandini"))
        assertFalse(SectionCover.mayChange(take, "u-res", isAdmin = false, researcherIds = listOf("u-res"), mayChangeTakes = false))
        assertTrue(SectionCover.mayChange(take, "u-other", isAdmin = false, researcherIds = emptyList(), mayChangeTakes = true))
        assertTrue(SectionCover.mayChange(take, "u-up", isAdmin = false, researcherIds = emptyList(), mayChangeTakes = false))
        assertTrue(SectionCover.mayChange(take, "u-x", isAdmin = true, researcherIds = emptyList(), mayChangeTakes = false))
    }
}
