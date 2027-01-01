package com.fieldrepository.app.recordings

import com.fieldrepository.app.data.ApiClient
import com.fieldrepository.app.recordings.data.AlreadyHere
import com.fieldrepository.app.recordings.data.ArchiveProblem
import com.fieldrepository.app.recordings.data.ArchiveRules
import com.fieldrepository.app.recordings.data.Archives
import com.fieldrepository.app.recordings.data.Recording
import com.fieldrepository.app.recordings.data.RecordingChange
import com.fieldrepository.app.recordings.data.RecordingDownloads
import com.fieldrepository.app.recordings.data.RecordingFile
import com.fieldrepository.app.recordings.data.RecordingLink
import com.fieldrepository.app.recordings.data.RecordingPage
import com.fieldrepository.app.recordings.data.RecordingPerson
import com.fieldrepository.app.recordings.data.RecordingShare
import com.fieldrepository.app.recordings.data.RecordingsText
import com.fieldrepository.app.recordings.data.TrayRow
import com.fieldrepository.app.recordings.data.TrayRules
import com.fieldrepository.app.recordings.ui.startLabel
import com.fieldrepository.app.recordings.ui.trayLine
import com.fieldrepository.app.transcript.data.PipelineStatus
import com.fieldrepository.app.transcript.data.SpokenLanguages
import com.fieldrepository.app.transcript.data.TranscriptSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingsTest {
    private val gigabyte = 1024L * 1024 * 1024

    private fun line(name: String, size: Long? = 2_000, type: String? = null, archived: Boolean = false) =
        TrayRules.row(name, size, type, archived, SpokenLanguages.AUTO)

    private fun kept(name: String, sha: String) = line(name).copy(path = "/kept/$name", sha256 = sha)

    private fun recording(
        id: String = "r1",
        link: RecordingLink? = null,
        hidden: Boolean = false,
        shares: List<RecordingShare> = emptyList(),
        uploader: RecordingPerson? = RecordingPerson("u1", "Asha"),
    ) = Recording(
        id = id, title = "Recording_Bank-Loan", originalFilename = "AUD-1.m4a", mediaType = "AUDIO", sizeBytes = 900,
        createdAt = "2026-12-31T10:00:00Z", isPrivate = hidden, link = link, shares = shares, uploader = uploader,
    )

    @Test fun `archives are known by their ending or their type`() {
        listOf("a.zip", "B.ZIP", "c.tar.gz", "d.tgz", "e.7z", "f.rar", "g.tar").forEach { assertTrue(it, ArchiveRules.isArchive(it)) }
        assertTrue(ArchiveRules.isArchive("without ending", "application/vnd.rar"))
        assertFalse(ArchiveRules.isArchive("talk.m4a", "audio/mp4"))
        assertFalse(ArchiveRules.isArchive("zip"))
    }

    @Test fun `what a computer adds to an archive is not shown`() {
        listOf("__MACOSX/a/._talk.m4a", "a/__MACOSX/talk.m4a", "a/.DS_Store", "Thumbs.db", "a/..", "").forEach { assertTrue(it, ArchiveRules.hidden(it)) }
        assertFalse(ArchiveRules.hidden("village/talk.m4a"))
    }

    @Test fun `an archive may hold two thousand files and no more`() {
        val limits = ArchiveRules.Limits(1_000)
        repeat(ArchiveRules.MAX_ENTRIES) { limits.entry() }
        assertEquals(ArchiveRules.TOO_MANY, assertThrows(ArchiveProblem::class.java) { limits.entry() }.message)
    }

    @Test fun `an archive that swells beyond its room is refused`() {
        val limits = ArchiveRules.Limits(1_000)
        limits.unpacked(ArchiveRules.room(1_000))
        assertEquals(ArchiveRules.TOO_LARGE, assertThrows(ArchiveProblem::class.java) { limits.unpacked(1) }.message)
        assertEquals(ArchiveRules.TOO_LARGE, assertThrows(ArchiveProblem::class.java) { ArchiveRules.Limits(1_000).unpacked(Long.MAX_VALUE) }.message)
        assertEquals(ArchiveRules.DAMAGED, assertThrows(ArchiveProblem::class.java) { ArchiveRules.Limits(1_000).unpacked(-1) }.message)
        assertEquals(ArchiveRules.MAX_BYTES, ArchiveRules.room(Long.MAX_VALUE))
    }

    @Test fun `names in an old archive stay readable`() {
        assertEquals("गाँव.m4a", Archives.decoded("गाँव.m4a".toByteArray()))
        assertTrue(Archives.decoded(byteArrayOf(0x8F.toByte(), 0x2E, 0x6D)).endsWith(".m"))
    }

    @Test fun `a file says why it cannot be taken`() {
        assertEquals(TrayRules.NO_SOUND, line("list.pdf", type = "application/pdf").refused)
        assertEquals(TrayRules.NESTED, line("more.zip", archived = true).refused)
        assertEquals(TrayRules.EMPTY, line("talk.m4a", size = 0).refused)
        assertEquals(TrayRules.TOO_LARGE, line("talk.wav", size = gigabyte + 1).refused)
        assertFalse(line("list.pdf").ticked)
    }

    @Test fun `a long video gives its sound`() {
        val video = line("visit.mp4", size = gigabyte + 1)
        assertNull(video.refused)
        assertTrue(video.soundOnly)
        assertEquals("Larger than 1 GB: only its sound is taken. Keep the video.", trayLine(video))
        assertFalse(line("visit.mp4", size = gigabyte).soundOnly)
    }

    @Test fun `a long video still says so once its sound is out`() {
        val sound = kept("visit.m4a", "a").copy(soundTaken = true)
        val row = TrayRules.checked(listOf(sound), sound.key, null, emptyMap()).single()
        assertFalse(row.soundOnly)
        assertTrue(row.ready)
        assertEquals("Larger than 1 GB: only its sound is taken. Keep the video.", trayLine(row))
        assertEquals("visit: only its sound is sent. Keep the video.", TrayRules.soundSent(row.name))
    }

    @Test fun `the type comes from the phone, else from the ending`() {
        assertEquals("audio/mpeg", TrayRules.typeOf("talk.bin", "Audio/MPEG"))
        assertEquals("audio/mp4", TrayRules.typeOf("talk.M4A", "application/octet-stream"))
        assertEquals("application/pdf", TrayRules.typeOf("talk.pdf", "application/pdf"))
    }

    @Test fun `a file already here is shown and not ticked`() {
        val rows = listOf(kept("one.m4a", "a"))
        val checked = TrayRules.checked(rows, rows[0].key, AlreadyHere("r9", "Bank loan", RecordingPerson("u2", "Ravi")), emptyMap()).single()
        assertFalse(checked.chosen)
        assertFalse(checked.tickable)
        assertEquals("Already here as “Bank loan”, from Ravi", trayLine(checked))
    }

    @Test fun `the same file twice is ticked once`() {
        var rows = listOf(kept("one.m4a", "a"), kept("copy.m4a", "a"))
        rows = TrayRules.checked(rows, rows[1].key, null, emptyMap())
        assertFalse(rows[1].ticked)
        assertTrue(rows[1].tickable)
        assertEquals("The same file as one.m4a", trayLine(rows[1]))
        val again = listOf(kept("one.m4a", "b"))
        val waiting = TrayRules.checked(again, again[0].key, null, mapOf("b" to "sent.m4a")).single()
        assertEquals("sent.m4a", waiting.twin)
    }

    @Test fun `a file cut off while it was kept is named on return`() {
        val rows = TrayRules.returned(listOf(line("half.m4a"), kept("whole.m4a", "a"), line("list.pdf")), kept = { true })
        assertEquals(listOf(TrayRules.CUT_OFF, null), rows.map { it.refused })
        assertTrue(rows[1].ready)
        assertEquals(TrayRules.CUT_OFF, TrayRules.returned(listOf(kept("gone.m4a", "a")), kept = { false }).single().refused)
        val film = line("film.mp4", size = gigabyte + 1).copy(path = "/tray/film.mp4", sha256 = "f")
        assertEquals(TrayRules.CUT_OFF, TrayRules.returned(listOf(film), kept = { true }).single().refused)
        val locked = line("one.m4a").copy(refused = ArchiveRules.LOCKED)
        val unopened = line("two.m4a").copy(refused = TrayRules.NOT_OPENED)
        assertEquals(listOf(unopened), TrayRules.returned(listOf(locked, unopened), kept = { true }))
    }

    @Test fun `fifty are the most that go at once`() {
        assertEquals("49 selected", RecordingsText.selected(49))
        assertEquals("50 recordings are selected, the most at one time.", RecordingsText.selected(50))
    }

    @Test fun `the list and its filter use the same words`() {
        assertEquals("Failed", RecordingsText.state("NEEDS_ATTENTION"))
        assertEquals("Waiting", RecordingsText.state("QUEUED"))
        assertEquals("Ready", RecordingsText.state("READY"))
    }

    @Test fun `a transcript is offered only once it is ready`() {
        fun row(status: String) = recording().copy(transcript = TranscriptSummary(mediaId = "r1", status = status))
        assertEquals(listOf(RecordingFile.AUDIO), RecordingsText.filesFor(listOf(recording())))
        assertEquals(listOf(RecordingFile.AUDIO), RecordingsText.filesFor(listOf(row("QUEUED"))))
        assertEquals(RecordingFile.entries, RecordingsText.filesFor(listOf(row("READY"))))
        assertEquals(listOf(RecordingFile.AUDIO), RecordingsText.filesFor(listOf(recording(), recording("r2"))))
        assertEquals(listOf(RecordingFile.AUDIO), RecordingsText.filesFor(listOf(recording(), row("QUEUED"))))
        assertEquals(RecordingFile.entries, RecordingsText.filesFor(listOf(recording("r2"), row("READY"))))
        assertEquals(RecordingFile.entries, RecordingsText.filesFor(listOf(recording("r2"), row("TRANSLATING"))))
        assertEquals(listOf(RecordingFile.AUDIO), RecordingsText.filesFor(listOf(row("TRANSLATING"))))
    }

    @Test fun `a recording already linked is not linked again`() {
        val mine = recording().copy(mayChange = true)
        assertTrue(RecordingsText.linkable(listOf(mine)))
        assertFalse(RecordingsText.linkable(listOf(mine, mine.copy(link = RecordingLink("craft", "c1", "Dokra")))))
        assertFalse(RecordingsText.linkable(listOf(recording())))
    }

    @Test fun `start counts what is ready`() {
        val rows: List<TrayRow> = listOf(kept("one.m4a", "a").copy(checked = true), line("two.m4a"), line("list.pdf"))
        assertEquals("Preparing 1 of 2", startLabel(rows))
        assertEquals("Transcribe 1", startLabel(rows.take(1)))
    }

    @Test fun `a notification opens the list or the recording`() {
        assertTrue(RecordingsText.opensList("/transcribe-recordings"))
        assertTrue(RecordingsText.opensList("/transcribe-recordings?state=failed"))
        assertFalse(RecordingsText.opensList("/transcribe-recordings/r1"))
        assertEquals("r1", RecordingsText.openedId("/transcribe-recordings/r1?from=mail"))
        assertNull(RecordingsText.openedId("/transcribe-recordings"))
        assertNull(RecordingsText.openedId("/transcribe-recordings/r1/file"))
        assertNull(RecordingsText.openedId(null))
    }

    @Test fun `linking says who will see it, and a private one waits`() {
        assertEquals("Everyone who can see the record will then see this recording and its transcript.", RecordingsText.linkNote(listOf(recording())))
        assertEquals("This recording is private. Turn off Private first, then link.", RecordingsText.linkNote(listOf(recording(hidden = true))))
        assertEquals("1 recording is private. Turn off Private first, then link.", RecordingsText.linkNote(listOf(recording(), recording("r2", hidden = true))))
    }

    @Test fun `private names the uploader to everyone else`() {
        assertTrue(RecordingsText.whoSeesPrivate(recording(), "u1").startsWith("Only you,"))
        assertTrue(RecordingsText.whoSeesPrivate(recording(), "admin").startsWith("Only Asha,"))
        val shares = listOf(RecordingShare("s1", "Ravi", RecordingPerson("u1")), RecordingShare("s2", "Mina", RecordingPerson("u7")))
        val question = RecordingsText.privateQuestion(recording(shares = shares))
        assertTrue(question, question.startsWith("Only Asha, the administrators and Ravi will see it. Mina will no longer"))
    }

    @Test fun `deleting a linked recording says where it is linked`() {
        assertEquals("It goes to the bin for 30 days, with its transcript.", RecordingsText.deleteQuestion(recording(), null))
        assertTrue(RecordingsText.deleteQuestion(recording(link = RecordingLink("artisan", "a1", "Asha")), "Artisan").contains("linked to artisan “Asha”"))
        assertEquals("1 day left", RecordingsText.daysLeft(1))
        assertEquals("29 days left", RecordingsText.daysLeft(29))
    }

    @Test fun `a row says why it waits, and nothing once it is ready`() {
        fun row(status: String, said: String?) = recording().copy(transcript = TranscriptSummary(mediaId = "r1", status = status, statusMessage = said))
        assertEquals("Transcription is paused.", RecordingsText.waitingReason(row(PipelineStatus.QUEUED, "Transcription is paused.")))
        assertEquals("The English waits.", RecordingsText.waitingReason(row(PipelineStatus.TRANSLATING, " The English waits. ")))
        assertNull(RecordingsText.waitingReason(row(PipelineStatus.QUEUED, " ")))
        assertNull(RecordingsText.waitingReason(row(PipelineStatus.READY, "Transcription is paused.")))
        assertEquals("“Recording_Bank-Loan” and its transcript are deleted now and can't be brought back.", RecordingsText.deleteForGoodQuestion(recording()))
    }

    @Test fun `one file comes as itself and several as one archive`() {
        val word = RecordingDownloads.of(listOf(recording()), listOf(RecordingFile.DOCX))
        assertEquals("Recording_Bank-Loan.docx", word.fileName)
        assertEquals("/api/transcripts/r1/download?format=docx&track=both", word.items.single().url)
        val sound = RecordingDownloads.of(listOf(recording()), listOf(RecordingFile.AUDIO))
        assertEquals("AUD-1.m4a", sound.fileName)
        assertEquals(900L, sound.expectedBytes)
        val many = RecordingDownloads.of(listOf(recording(), recording("r2")), listOf(RecordingFile.DOCX))
        assertEquals("Recordings.zip", many.fileName)
        assertEquals("/api/transcribe-recordings/zip?ids=r1,r2&files=docx", many.items.single().url)
    }

    @Test fun `the original name is asked for with an empty title`() {
        assertEquals("""{"title":null}""", RecordingChange.title(null).toString())
        assertEquals("""{"private":true}""", RecordingChange.isPrivate(true).toString())
    }

    @Test fun `the list reads what the server sends`() {
        val page = ApiClient.json.decodeFromString<RecordingPage>(
            """{"items":[{"id":"r1","title":"T","named":true,"originalFilename":"a.m4a","mediaType":"AUDIO","sizeBytes":5,
            "createdAt":"2026-12-31T10:00:00Z","private":true,"mayChange":true,"daysLeft":29,
            "foundIn":{"text":"बैंक","english":"bank","startMs":61000},"uploader":{"id":"u1","name":"Asha","email":"a@example.org"},
            "language":{"code":"hi","label":"Hindi","detected":true},"somethingNew":1}],"total":1,"page":1,"pages":1}""",
        )
        val one = page.items.single()
        assertTrue(one.isPrivate)
        assertEquals("Hindi, detected", one.language?.shown)
        assertEquals(61_000L, one.foundIn?.startMs)
        assertEquals(29, one.daysLeft)
    }

    @Test
    fun `every archive that is refused is named`() {
        val first = TrayRules.lines(null, "one.7z: locked")
        val both = TrayRules.lines(first, "two.7z: locked")
        assertEquals("one.7z: locked\ntwo.7z: locked", both)
        assertEquals(both, TrayRules.lines(both, "one.7z: locked"))
    }
}
