package com.fieldrepository.app.data

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PreviewCacheTest {
    private val root: File = Files.createTempDirectory("previews-test").toFile()

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun `a stored preview is found again by its media id and only for its account`() {
        PreviewFiles.store(root, "user-a", "media-1", byteArrayOf(1, 2, 3), 1_000)
        val found = PreviewFiles.find(root, "user-a", "media-1")
        assertNotNull(found)
        assertArrayEquals(byteArrayOf(1, 2, 3), found!!.readBytes())
        assertNull(PreviewFiles.find(root, "user-b", "media-1"))
        assertNull(PreviewFiles.find(root, "user-a", "media-2"))
    }

    @Test
    fun `sign-out clears every account's previews`() {
        PreviewFiles.store(root, "a", "m1", byteArrayOf(1), 1_000)
        PreviewFiles.store(root, "b", "m2", byteArrayOf(2), 1_000)
        PreviewFiles.clear(root)
        assertNull(PreviewFiles.find(root, "a", "m1"))
        assertNull(PreviewFiles.find(root, "b", "m2"))
        assertEquals(0, root.listFiles().orEmpty().size)
    }

    @Test
    fun `a write started before a sign-out is dropped, not filed after it`() {
        val before = PreviewFiles.generation()
        PreviewFiles.invalidate()
        PreviewFiles.store(root, "a", "late", byteArrayOf(1), 1_000, before)
        assertNull(PreviewFiles.find(root, "a", "late"))
        assertFalse(PreviewFiles.accountDir(root, "a").exists())
        PreviewFiles.store(root, "a", "fresh", byteArrayOf(1), 1_000, PreviewFiles.generation())
        assertNotNull(PreviewFiles.find(root, "a", "fresh"))
    }
}
