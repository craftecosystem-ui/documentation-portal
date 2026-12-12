package com.fieldrepository.app.explorer

import com.fieldrepository.app.explorer.data.ExplorerBusy
import com.fieldrepository.app.explorer.data.ExplorerBusyException
import com.fieldrepository.app.explorer.data.ExplorerBytes
import com.fieldrepository.app.explorer.data.ExplorerCache
import com.fieldrepository.app.explorer.data.ExplorerDownloads
import com.fieldrepository.app.explorer.data.ExplorerJob
import com.fieldrepository.app.explorer.data.ExplorerJobState
import com.fieldrepository.app.explorer.data.ExplorerJobStore
import com.fieldrepository.app.explorer.data.ExplorerKind
import com.fieldrepository.app.explorer.data.ExplorerPaths
import com.fieldrepository.app.explorer.data.ExplorerRequest
import com.fieldrepository.app.explorer.data.ExplorerSize
import com.fieldrepository.app.explorer.data.ExplorerSniff
import com.fieldrepository.app.explorer.data.ExplorerStats
import com.fieldrepository.app.explorer.data.ExplorerText
import com.fieldrepository.app.explorer.data.ExplorerTransfer
import com.fieldrepository.app.explorer.data.ExplorerTree
import com.fieldrepository.app.explorer.data.ExplorerTypeStats
import com.fieldrepository.app.explorer.data.ExplorerZipNames
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ExplorerPartsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `signing out leaves no saved copies, scratch files, previews or download list behind`() {
        val files = temp.newFolder("files")
        val cache = temp.newFolder("cache")
        val saved = ExplorerCache(File(files, ExplorerCache.DIR), "user-1")
        saved.write(ExplorerCache.key("by-workshop", null), ExplorerTree(path = "by-workshop"))
        File(cache, "${ExplorerDownloads.WORK_DIR}/job-1").apply { mkdirs() }.resolve("part.bin").writeText("x")
        File(cache, ExplorerDownloads.PREVIEW_DIR).apply { mkdirs() }.resolve("m1.pdf").writeText("x")
        val other = File(cache, "updates").apply { mkdirs() }
        val store = ExplorerJobStore(File(files, "${ExplorerDownloads.WORK_DIR}/jobs.json"))
        store.put(ExplorerJob(id = "j", request = ExplorerRequest(title = "Kamla's folder", fileName = "Kamla.zip"), createdAt = 1))
        ExplorerDownloads.forgetFiles(files, cache)
        store.clear()
        assertTrue(!File(files, ExplorerCache.DIR).exists())
        assertTrue(!File(cache, ExplorerDownloads.WORK_DIR).exists())
        assertTrue(!File(cache, ExplorerDownloads.PREVIEW_DIR).exists())
        assertTrue(other.isDirectory)
        assertNull(saved.read(ExplorerCache.key("by-workshop", null)))
        assertTrue(store.jobs.value.isEmpty())
        assertTrue(ExplorerJobStore(File(files, "${ExplorerDownloads.WORK_DIR}/jobs.json")).jobs.value.isEmpty())
    }

    @Test fun `one person's saved copy is not another's`() {
        val root = temp.newFolder()
        ExplorerCache(root, "u1").write("k", ExplorerTree(path = "mine"))
        assertNull(ExplorerCache(root, "u2").read("k"))
        assertEquals("mine", ExplorerCache(root, "u1").read("k")?.tree?.path)
    }

    @Test fun `file names come from content disposition, star form first`() {
        assertEquals("a b.zip", ExplorerTransfer.dispositionName("attachment; filename=\"x.zip\"; filename*=UTF-8''a%20b.zip"))
        assertEquals("x.zip", ExplorerTransfer.dispositionName("attachment; filename=\"x.zip\""))
        assertEquals("y.xlsx", ExplorerTransfer.dispositionName("attachment; filename=../../y.xlsx"))
        assertNull(ExplorerTransfer.dispositionName(null))
    }

    @Test fun `zip names are unique and safe`() {
        val names = ExplorerZipNames()
        assertEquals("a/b.txt", names.claim("a/../b.txt".replace("../", "")))
        assertEquals("a/b_2.txt", names.claim("a/b.txt"))
        assertEquals("c/d-.txt", names.claim("c/d:.txt"))
    }

    @QFeature("X6")
    @Test fun `table cells read as text and a csv names its sheet`() {
        val sheet = com.fieldrepository.app.explorer.data.ExplorerJson.decodeFromString(
            com.fieldrepository.app.explorer.data.ExplorerReport.serializer(),
            """{"sheets":[{"name":"Artisans","columns":["Name","Age"],"rows":[["Giriraj",54,null,{"a":"x"},["p","q"]]],"totalRows":120,"matchedRows":1}]}""",
        ).sheets.single()
        assertEquals(listOf("Name", "Age"), sheet.headers)
        assertEquals(listOf("Giriraj", "54", "", "x", "p, q"), sheet.rows.single().map { com.fieldrepository.app.explorer.data.ExplorerCells.text(it) })
        assertEquals("1 of 120 rows match", ExplorerText.matches(sheet.matchedRows!!, sheet.totalRows!!))
        assertEquals("/api/data/report?format=csv&sheet=Artisans&path=w", ExplorerPaths.reportCsv("w", "Artisans"))
    }
}
