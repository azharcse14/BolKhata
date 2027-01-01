package com.bolkhata.core.speech

/** The native library; see tinyasr_jni.c. Not thread-safe. */
internal object TinyAsr {
    init {
        System.loadLibrary("tinyasr_jni")
    }

    external fun load(model: String, vad: String): Long
    external fun free(models: Long)
    external fun start(models: Long, language: String): Long

    /** A JSON array of events, in UTF-8. */
    external fun push(session: Long, pcm: FloatArray, count: Int): ByteArray?
    external fun finish(session: Long): ByteArray?
    external fun end(session: Long)
}
