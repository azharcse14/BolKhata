package com.bolkhata.core.speech

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Runs the real model on recorded speech. Skipped unless /data/local/tmp/asr holds bn.tzf, vad.onnx and, for each
 * sentence, NAME.f32 (16 kHz mono floats) with the expected text in NAME.txt.
 */
class TinyAsrEngineTest {
    private val dir = File("/data/local/tmp/asr")

    private class Recording(file: File) : AudioInput {
        private val audio = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        override fun read(samples: FloatArray): Int {
            val n = minOf(samples.size, audio.remaining())
            audio.get(samples, 0, n)
            return if (n == 0) -1 else n
        }
        override fun close() = Unit
    }

    @Test fun recognizesRecordings() = runBlocking {
        val files = dir.listFiles { file -> file.extension == "f32" }.orEmpty().sorted()
        assumeTrue("no recordings in $dir", files.isNotEmpty())
        InstrumentationRegistry.getInstrumentation() // the library must load in a real app process
        val current = files.iterator()
        val engine = TinyAsrEngine { Recording(current.next()) }
        engine.load("$dir/bn.tzf", "$dir/vad.onnx", "bn")
        for (file in files) {
            val start = System.nanoTime()
            val events = engine.listen().toList()
            val seconds = file.length() / 4.0 / SAMPLE_RATE
            Log.i("asr", "%s: %s, %.2f of real time".format(file.name, events.last(), (System.nanoTime() - start) / 1e9 / seconds))
            assertEquals(SpeechEvent.Final(File(dir, file.nameWithoutExtension + ".txt").readText().trim()), events.last())
        }
        assertTrue(!current.hasNext())
        engine.close()
    }
}
