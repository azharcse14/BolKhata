package com.bolkhata.core.models

import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val data = Random(1).nextBytes(300_000)
    private var free = Long.MAX_VALUE
    private lateinit var store: ModelStore

    @Before fun start() {
        server.start()
        store = ModelStore(folder.root, freeBytes = { free })
    }

    @After fun stop() = server.close()

    private fun spec(body: ByteArray = data, gzip: Boolean = false, mirror: Boolean = false) = ModelSpec(
        id = "m", type = "llm", title = "M", url = server.url(if (gzip) "/a/m.bin.gz" else "/a/m.bin").toString(),
        mirrorUrl = if (mirror) server.url("/mirror/m.bin").toString() else null,
        compressed = if (gzip) "gzip" else null, sizeBytes = body.size.toLong(), unpackedBytes = data.size.toLong(),
        sha256 = MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) },
        minRamGB = 1, license = "x",
    )

    private fun reply(code: Int, body: ByteArray = ByteArray(0), range: String? = null) = server.enqueue(
        MockResponse.Builder().code(code).body(Buffer().write(body))
            .apply { if (range != null) addHeader("Content-Range", range) }.build(),
    )

    private fun download(spec: ModelSpec): ModelError? = runBlocking {
        try {
            store.download(spec, {}, {})
            null
        } catch (e: ModelException) {
            e.error
        }
    }

    private fun assertInstalled(spec: ModelSpec) {
        assertArrayEquals(data, store.file(spec).readBytes())
        assertEquals(listOf(store.file(spec)), folder.root.listFiles()!!.toList())
    }

    @Test fun downloads() {
        reply(200, data)
        assertNull(download(spec()))
        assertInstalled(spec())
    }

    @Test fun resumesFromThePartFile() {
        store.part(spec()).writeBytes(data.copyOf(100_000))
        reply(206, data.copyOfRange(100_000, data.size), "bytes 100000-299999/300000")
        assertNull(download(spec()))
        assertEquals("bytes=100000-", server.takeRequest().headers["Range"])
        assertInstalled(spec())
    }

    @Test fun startsOverWhenTheServerIgnoresTheRange() {
        store.part(spec()).writeBytes(data.copyOf(100_000))
        reply(200, data)
        assertNull(download(spec()))
        assertInstalled(spec())
    }

    @Test fun keepsThePartWhenTheConnectionBreaks() {
        reply(200, data.copyOf(100_000))
        assertEquals(ModelError.NETWORK, download(spec()))
        assertEquals(100_000, store.part(spec()).length())
        reply(206, data.copyOfRange(100_000, data.size), "bytes 100000-299999/300000")
        assertNull(download(spec()))
        assertInstalled(spec())
    }

    @Test fun rejectsAndDeletesAWrongHash() {
        reply(200, data.clone().also { it[5]++ })
        assertEquals(ModelError.CORRUPT, download(spec()))
        assertEquals(0, folder.root.listFiles()!!.size)
        reply(200, data)
        assertNull(download(spec()))
        assertInstalled(spec())
    }

    @Test fun unpacksGzip() {
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(data) } }.toByteArray()
        reply(200, packed)
        assertNull(download(spec(packed, gzip = true)))
        assertInstalled(spec(packed, gzip = true))
    }

    @Test fun usesTheMirrorAndResumesThere() {
        store.part(spec()).writeBytes(data.copyOf(100_000))
        reply(404)
        reply(206, data.copyOfRange(100_000, data.size), "bytes 100000-299999/300000")
        assertNull(download(spec(mirror = true)))
        server.takeRequest()
        assertEquals("/mirror/m.bin", server.takeRequest().target)
        assertInstalled(spec())
    }

    @Test fun tellsPermanentFromTemporaryServerErrors() {
        reply(404)
        assertEquals(ModelError.SERVER, download(spec()))
        reply(503)
        assertEquals(ModelError.NETWORK, download(spec()))
    }

    @Test fun needsATwentyPercentMargin() {
        free = 359_999
        assertEquals(ModelError.STORAGE, download(spec()))
        assertEquals(0, server.requestCount)
        free = 360_000
        reply(200, data)
        assertNull(download(spec()))
    }

    @Test fun importChecksTheHash() = runBlocking {
        val bad = runCatching { store.import(spec()) { ByteArray(300_000).inputStream() } }.exceptionOrNull()
        assertEquals(ModelError.CORRUPT, (bad as ModelException).error)
        assertFalse(store.file(spec()).exists())
        store.import(spec()) { data.inputStream() }
        assertInstalled(spec())
        store.delete(spec())
        assertEquals(emptyList<File>(), folder.root.listFiles()!!.toList())
    }
}
