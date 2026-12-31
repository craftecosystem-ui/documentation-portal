package com.fieldrepository.app.speech

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlin.random.Random

class SpeechPackStoreTest {
    private val model = Random(7).nextBytes(200_000)
    private val detector = ByteArray(30_000) { (it % 251).toByte() }
    private val files = listOf("hi.tzf" to model, "silero_vad.onnx" to detector)
    private val pack = files.map { (name, body) ->
        SpeechPackFile(name, sha(body), body.size.toLong(), sha(packed(body)), packed(body).size.toLong())
    }.let { SpeechPack("test-pack", it[0], it[1]) }

    private lateinit var root: File
    private lateinit var store: SpeechPackStore
    private lateinit var server: HttpServer
    private val asked = mutableListOf<String?>()
    private var status = 200
    private var cutAfter: Int? = null

    private fun sha(body: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }

    private fun packed(body: ByteArray): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(body) } }.toByteArray()

    @Before
    fun setUp() {
        root = File(Files.createTempDirectory("speech").toFile(), "speech-packs")
        store = SpeechPackStore(root)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                val body = packed(files.first { exchange.requestURI.path.endsWith("/${it.first}.gz") }.second)
                val range = exchange.requestHeaders.getFirst("Range")
                asked += range
                val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                if (from > 0) {
                    exchange.responseHeaders.add("Content-Range", "bytes $from-${body.size - 1}/${body.size}")
                }
                val sent = body.copyOfRange(from, body.size)
                exchange.sendResponseHeaders(if (status == 200 && from > 0) 206 else status, sent.size.toLong())
                val cut = cutAfter
                if (cut == null) {
                    exchange.responseBody.use { it.write(sent) }
                } else {
                    exchange.responseBody.write(sent, 0, minOf(cut, sent.size))
                    exchange.responseBody.flush()
                    exchange.close()
                }
            }
            start()
        }
    }

    @After
    fun tearDown() {
        server.stop(0)
        assertTrue(root.parentFile!!.deleteRecursively())
    }

    private inner class Line(@Volatile var online: Boolean) : SpeechLine {
        val pauses = mutableListOf<Long>()
        val waits = CompletableDeferred<Unit>()
        val back = CompletableDeferred<Unit>()

        override fun online() = online

        override fun lost() = Unit

        override suspend fun pause(millis: Long) {
            pauses += millis
        }

        override suspend fun untilOnline() {
            val _ = waits.complete(Unit)
            back.await()
        }
    }

    private suspend fun fetchAll(line: SpeechLine) = fetchThroughLosses(line, { store.keptBytes(pack) }) {
        pack.files.forEach { file ->
            val url = speechFileUrl("http://127.0.0.1:${server.address.port}/api/", pack, file)
            fetchSpeechFile(OkHttpClient(), url, file, store.part(pack, file)) {}
        }
    }

    private fun fetch(file: SpeechPackFile) = runBlocking {
        val url = speechFileUrl("http://127.0.0.1:${server.address.port}/api/", pack, file)
        fetchSpeechFile(OkHttpClient(), url, file, store.part(pack, file)) {}
    }

    @Test
    fun aPackIsFetchedResumedUnpackedAndCheckedAndLeavesNothingBehind() {
        store.prepare(pack)
        store.part(pack, pack.model).writeBytes(packed(model).copyOf(1_000))
        pack.files.forEach { fetch(it) }
        assertEquals(listOf("bytes=1000-", null), asked)
        assertFalse(store.installed(pack))

        store.unpack(pack)
        assertTrue(store.installed(pack))
        assertArrayEquals(model, File(store.folder(pack), "hi.tzf").readBytes())
        assertEquals(0L, store.keptBytes(pack))

        File(store.folder(pack), "hi.tzf").appendBytes(byteArrayOf(1))
        assertFalse("A changed file still counted as installed.", store.installed(pack))
        store.removeAllBut(emptyList())
        assertFalse(store.folder(pack).exists())
    }

    @Test
    fun aLostLineIsWaitedForAndTheDownloadGoesOnFromWhatWasKept() = runBlocking {
        store.prepare(pack)
        store.want(pack, true)
        cutAfter = 5_000
        val line = Line(online = false)
        val fetching = launch(Dispatchers.IO) { fetchAll(line) }
        withTimeout(20_000) { line.waits.await() }
        val kept = store.keptBytes(pack)
        assertTrue("Nothing was kept of what had arrived.", kept in 1L..5_000L)
        assertEquals(1, asked.size)
        val afterRestart = SpeechPackStore(root).also { it.removeAllBut(listOf(pack)) }
        assertTrue("A new start forgot the download.", afterRestart.wanted(pack))
        assertEquals(kept, afterRestart.keptBytes(pack))

        cutAfter = null
        val _ = line.back.complete(Unit)
        withTimeout(20_000) { fetching.join() }
        assertEquals(listOf(null, "bytes=$kept-", null), asked)
        assertEquals(emptyList<Long>(), line.pauses)
        store.unpack(pack)
        assertTrue(store.installed(pack))
        store.want(pack, false)
        assertFalse(store.wanted(pack))
    }

    @Test
    fun fiveFailuresOnAWorkingLineStopAndARefusalOrAFullPhoneStopsAtOnce() = runBlocking {
        store.prepare(pack)
        cutAfter = 0
        val line = Line(online = true)
        assertTrue(runCatching { fetchAll(line) }.exceptionOrNull() is IOException)
        assertEquals(5, asked.size)
        assertEquals(SPEECH_FETCH_PAUSES_MILLIS, line.pauses)
        assertEquals(line.pauses.sorted(), line.pauses)

        asked.clear()
        cutAfter = null
        status = 401
        assertEquals(speechRefusal(401), runCatching { fetchAll(line) }.exceptionOrNull()?.message)
        assertEquals(1, asked.size)
        var tries = 0
        val full = runCatching {
            fetchThroughLosses(line, { 0L }) {
                tries += 1
                throw IOException("write failed: ENOSPC")
            }
        }
        assertTrue(full.isFailure)
        assertEquals(1, tries)
        assertEquals(SPEECH_FETCH_PAUSES_MILLIS, line.pauses)
    }

    @Test
    fun aDownloadCancelledWhileItWaitsAsksNoMore() = runBlocking {
        store.prepare(pack)
        cutAfter = 5_000
        val line = Line(online = false)
        val fetching = launch(Dispatchers.IO) { fetchAll(line) }
        withTimeout(20_000) { line.waits.await() }
        fetching.cancelAndJoin()
        val _ = line.back.complete(Unit)
        assertTrue(fetching.isCancelled)
        assertEquals(1, asked.size)
    }

    @Test
    fun aRefusalAndAWrongFileAreSaidPlainlyAndInstallNothing() {
        store.prepare(pack)
        store.part(pack, pack.model).writeBytes(packed(model).copyOf(1_000))
        status = 401
        val refused = runCatching { fetch(pack.model) }.exceptionOrNull()
        assertEquals(speechRefusal(401), refused?.message)
        assertFalse(speechRefusedForGood(refused as SpeechPackProblem))
        status = 403
        val forGood = runCatching { fetch(pack.model) }.exceptionOrNull() as SpeechPackProblem
        assertEquals(speechRefusal(403), forGood.message)
        assertTrue("A refused account was still offered to try again.", speechRefusedForGood(forGood))
        assertEquals("What had arrived was thrown away.", 1_000L, store.keptBytes(pack))

        store.part(pack, pack.model).writeBytes(ByteArray(pack.model.packedBytes.toInt()))
        assertEquals(SPEECH_PACK_WRONG_FILE, runCatching { store.unpack(pack) }.exceptionOrNull()?.message)
        assertFalse(store.installed(pack))
    }

    @Test
    fun aFileNeverUnpacksPastItsPinnedSize() {
        store.prepare(pack)
        val source = store.part(pack, pack.model).apply { writeBytes(packed(model)) }
        val target = File(root, "out")
        listOf(model.size - 1L, model.size + 1L).forEach { wrong ->
            assertTrue(runCatching { speechUnpack(source, target, wrong) }.isFailure)
            assertTrue(target.length() <= wrong)
        }
    }

    @Test
    fun aPhoneWithoutRoomIsToldBeforeTheDownload() {
        val needed = pack.packedBytes + pack.bytes + SPEECH_STORAGE_MARGIN_BYTES
        assertNull(store.spaceProblem(pack, needed))
        assertNotNull(store.spaceProblem(pack, needed - 1))
    }
}
