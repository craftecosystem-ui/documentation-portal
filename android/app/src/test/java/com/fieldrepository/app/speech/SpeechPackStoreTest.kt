package com.fieldrepository.app.speech

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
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
                exchange.responseBody.use { it.write(sent) }
            }
            start()
        }
    }

    @After
    fun tearDown() {
        server.stop(0)
        assertTrue(root.parentFile!!.deleteRecursively())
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
    fun aRefusalAndAWrongFileAreSaidPlainlyAndInstallNothing() {
        store.prepare(pack)
        store.part(pack, pack.model).writeBytes(packed(model).copyOf(1_000))
        status = 401
        val refused = runCatching { fetch(pack.model) }.exceptionOrNull()
        assertEquals(speechRefusal(401), refused?.message)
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
