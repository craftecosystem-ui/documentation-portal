package com.fieldrepository.app.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class CraftCatalogueTest {
    private lateinit var dir: File
    private lateinit var target: File
    private val body: String = javaClass.getResourceAsStream("/craft-catalogue.json")!!.bufferedReader().readText()
    private val catalogue: CraftCatalogue = CraftCatalogueCache.parse(body)!!

    @Before
    fun setUp() {
        CraftCatalogueCache.forget()
        dir = Files.createTempDirectory("craft-catalogue").toFile()
        target = File(dir, CraftCatalogueCache.FILE_NAME)
    }

    @After
    fun tearDown() {
        CraftCatalogueCache.forget()
        dir.deleteRecursively()
    }

    @Test
    fun `the fold and the ranking are the web's`() {
        assertEquals("kutch ajrakh and co", CraftCatalogueCache.fold("  Kútch–AJRAKH & Co "))
        assertEquals("Tharu Embroidery", CraftCatalogueCache.search(catalogue, "Tharu Embroidery").first().name)
        assertTrue(CraftCatalogueCache.search(catalogue, "ajrakh gujarat").any { it.name == "Kutch Ajrakh" })
        assertTrue(CraftCatalogueCache.search(catalogue, "zzzz-not-a-craft").isEmpty())
        assertEquals("No craft matches “zzzz”.", CraftCatalogueCache.noMatch("zzzz"))
        val all = CraftCatalogueCache.search(catalogue, "")
        assertEquals(455, all.size)
        assertEquals(36, CraftCatalogueCache.group(catalogue, all).size)
    }

    @Test
    fun `free text resolves only to exactly one craft`() {
        assertEquals("Kutch-Ajrakh", CraftCatalogueCache.findByText(catalogue, "kutch ajrakh")?.slug)
        assertNull(CraftCatalogueCache.findByText(catalogue, ""))
        assertNull(CraftCatalogueCache.findByText(catalogue, "Portrait, Jammu, Jammu & Kashmir"))
    }

    @Test
    fun `in airplane mode the cached catalogue still finds Ajrakh`() = runBlocking {
        val fresh = CraftCatalogueCache.refresh(target) { CraftCatalogueCache.Fetch.Fresh(body, "\"v1\"") }
        assertEquals(455, fresh?.crafts?.size)
        assertTrue(target.exists())
        CraftCatalogueCache.forget()
        var sentTag: String? = null
        val offline = CraftCatalogueCache.refresh(target) { etag ->
            sentTag = etag
            throw IOException("airplane mode")
        }
        assertEquals("\"v1\"", sentTag)
        assertFalse(CraftCatalogueCache.lastRefreshReachedServer)
        assertTrue(CraftCatalogueCache.search(offline!!, "Ajrakh").any { it.name == "Kutch Ajrakh" })
    }

    @Test
    fun `a 304 keeps the stored list and a first run offline has none`() = runBlocking {
        CraftCatalogueCache.refresh(target) { CraftCatalogueCache.Fetch.Fresh(body, "\"v1\"") }
        val same = CraftCatalogueCache.refresh(target) { CraftCatalogueCache.Fetch.NotModified }
        assertEquals(455, same?.crafts?.size)
        assertTrue(CraftCatalogueCache.lastRefreshReachedServer)

        CraftCatalogueCache.forget()
        target.delete()
        val refused = runCatching { CraftCatalogueCache.refresh(target) { throw IOException("offline") } }
        assertTrue(refused.isFailure)
        assertEquals("Connect once to load the craft list.", CraftCatalogueCache.OFFLINE_FIRST_RUN)
    }

    @Test
    fun `the fixture is the web's, byte for byte`() {
        val web = File("../../frontend/e2e/fixtures/craft-catalogue.json")
        if (!web.exists()) return
        assertEquals(web.readText().replace("\r\n", "\n"), body.replace("\r\n", "\n"))
    }
}
