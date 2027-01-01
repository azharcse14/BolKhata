package com.bolkhata.core.models

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

internal class ModelException(val error: ModelError) : IOException(error.name)

/** The model files on disk: downloads into a .part file, checks it, and only then moves it into place. */
internal class ModelStore(
    private val dir: File,
    private val client: OkHttpClient = defaultClient,
    private val freeBytes: () -> Long = { dir.usableSpace },
) {
    /** Exists only once verified. The hash in the name makes a manifest update a different file. */
    fun file(spec: ModelSpec): File {
        val name = spec.url.substringAfterLast('/')
        return File(dir, spec.sha256.take(8) + "-" + if (spec.gzip) name.removeSuffix(".gz") else name)
    }

    fun part(spec: ModelSpec) = File(dir, file(spec).name + ".part")

    suspend fun download(spec: ModelSpec, onProgress: suspend (Long) -> Unit, onVerify: suspend () -> Unit) =
        exclusive(spec) {
            if (file(spec).exists()) return@exclusive
            val part = part(spec)
            checkSpace(spec, part.length())
            fetchFromAny(spec, part, onProgress)
            onVerify()
            install(spec, part)
        }

    suspend fun import(spec: ModelSpec, open: () -> InputStream) = exclusive(spec) {
        if (file(spec).exists()) return@exclusive
        val copy = File(dir, file(spec).name + ".import")
        try {
            checkSpace(spec, 0)
            open().use { input -> FileOutputStream(copy).use { copy(input, it, limit = spec.sizeBytes) } }
            install(spec, copy)
        } finally {
            copy.delete()
        }
    }

    suspend fun delete(spec: ModelSpec) = exclusive(spec) {
        file(spec).delete()
        part(spec).delete()
    }

    /** A replaced download may still be stopping while the next one starts; they must not share the .part file. */
    private suspend fun exclusive(spec: ModelSpec, block: suspend () -> Unit) = withContext(Dispatchers.IO) {
        locks.getOrPut(file(spec).path) { Mutex() }.withLock {
            dir.mkdirs()
            block()
        }
    }

    private fun checkSpace(spec: ModelSpec, have: Long) {
        val needed = spec.sizeBytes * 12 / 10 - have + if (spec.gzip) spec.unpackedBytes else 0
        if (freeBytes() < needed) throw ModelException(ModelError.STORAGE)
    }

    private suspend fun fetchFromAny(spec: ModelSpec, part: File, onProgress: suspend (Long) -> Unit) {
        var failure: IOException? = null
        for (url in listOfNotNull(spec.url, spec.mirrorUrl)) {
            try {
                return fetch(url, spec.sizeBytes, part, onProgress)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                failure = e
            }
        }
        if (freeBytes() < BUFFER) throw ModelException(ModelError.STORAGE)
        throw failure as? ModelException ?: ModelException(ModelError.NETWORK)
    }

    private suspend fun fetch(url: String, size: Long, part: File, onProgress: suspend (Long) -> Unit) {
        if (part.length() > size) part.delete()
        val have = part.length()
        if (have == size) return
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
        if (have > 0) request.header("Range", "bytes=$have-")
        client.newCall(request.build()).execute().use { response ->
            val resumed = response.code == 206 && response.header("Content-Range").orEmpty().startsWith("bytes $have-")
            if (!resumed && response.code != 200) {
                // 429 and 5xx pass with time; anything else will not.
                val temporary = response.code == 429 || response.code >= 500
                throw ModelException(if (temporary) ModelError.NETWORK else ModelError.SERVER)
            }
            val start = if (resumed) have else 0
            FileOutputStream(part, resumed).use { out ->
                copy(response.body.byteStream(), out, limit = size - start) { onProgress(start + it) }
            }
        }
        if (part.length() < size) throw ModelException(ModelError.NETWORK) // the connection closed early
    }

    /** Checks the hash, unpacks if needed, and moves the result into place. A bad file is deleted. */
    private suspend fun install(spec: ModelSpec, source: File) {
        val digest = MessageDigest.getInstance("SHA-256")
        source.inputStream().use { input -> chunks(input) { buffer, n -> digest.update(buffer, 0, n) } }
        if (digest.digest().joinToString("") { "%02x".format(it) } != spec.sha256) {
            source.delete()
            throw ModelException(ModelError.CORRUPT)
        }
        if (!spec.gzip) {
            if (!source.renameTo(file(spec))) throw ModelException(ModelError.STORAGE)
            return
        }
        val unpacked = File(dir, file(spec).name + ".tmp")
        try {
            GZIPInputStream(source.inputStream(), BUFFER).use { input ->
                FileOutputStream(unpacked).use { copy(input, it, limit = spec.unpackedBytes) }
            }
            if (!unpacked.renameTo(file(spec))) throw ModelException(ModelError.STORAGE)
            source.delete()
        } finally {
            unpacked.delete()
        }
    }

    /** Copies and flushes to disk. More than [limit] bytes means a wrong file. */
    private suspend fun copy(
        input: InputStream,
        out: FileOutputStream,
        limit: Long,
        onProgress: suspend (Long) -> Unit = {},
    ) {
        var copied = 0L
        chunks(input) { buffer, n ->
            copied += n
            if (copied > limit) throw ModelException(ModelError.CORRUPT)
            out.write(buffer, 0, n)
            onProgress(copied)
        }
        out.fd.sync()
    }

    private suspend inline fun chunks(input: InputStream, use: (ByteArray, Int) -> Unit) {
        val buffer = ByteArray(BUFFER)
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) return
            use(buffer, n)
        }
    }

    private companion object {
        const val BUFFER = 1 shl 16
        val locks = ConcurrentHashMap<String, Mutex>()
        val defaultClient by lazy { OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build() }
    }
}
