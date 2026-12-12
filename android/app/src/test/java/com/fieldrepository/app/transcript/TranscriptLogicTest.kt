package com.fieldrepository.app.transcript

import com.fieldrepository.app.transcript.data.TranscriptMarkdown
import com.fieldrepository.app.transcript.data.contentDispositionName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptMarkdownTest {
    @Test fun `html is never interpreted, only shown as typed`() {
        val inline = TranscriptMarkdown.inline("<script>alert(1)</script> <b>x</b>")
        assertEquals("<script>alert(1)</script> <b>x</b>", inline.text)
        assertTrue(inline.spans.isEmpty())
        assertEquals("<img src=x onerror=y>", TranscriptMarkdown.plain("<img src=x onerror=y>"))
    }
}

class TranscriptSmallPartsTest {
    @Test fun `the server's file name is taken only when it is plain ascii`() {
        assertEquals(
            "DesignWorkshop_Interview_2026-06-24_Giriraj-Prasad-Chhipa_Transcript.md",
            contentDispositionName("attachment; filename=\"DesignWorkshop_Interview_2026-06-24_Giriraj-Prasad-Chhipa_Transcript.md\"; filename*=UTF-8''x")
        )
        assertNull(contentDispositionName("attachment; filename=\"../../etc/passwd\""))
        assertNull(contentDispositionName(null))
    }
}
