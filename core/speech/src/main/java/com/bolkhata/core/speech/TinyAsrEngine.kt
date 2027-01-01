package com.bolkhata.core.speech

import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

class TinyAsrEngine internal constructor(private val openAudio: () -> AudioInput) : SpeechEngine {
    constructor() : this({ Microphone() })

    // TinyASR is not thread-safe, and its own threads stay on the cores of the thread that first called it.
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "speech") }
    private val dispatcher = executor.asCoroutineDispatcher()

    private var models = 0L
    private var loaded: Any? = null
    private lateinit var language: String

    @Volatile private var stopping = false

    override suspend fun load(modelPath: String, vadPath: String, language: String) = withContext(dispatcher) {
        this@TinyAsrEngine.language = language
        val files = modelPath to vadPath
        if (loaded == files) return@withContext
        TinyAsr.free(models)
        models = 0
        loaded = null
        models = TinyAsr.load(modelPath, vadPath)
        loaded = files
    }

    override fun listen(): Flow<SpeechEvent> = flow {
        check(models != 0L) { "no model is loaded" }
        stopping = false
        val session = TinyAsr.start(models, language)
        try {
            openAudio().use { audio -> emit(SpeechEvent.Final(hear(session, audio) { emit(SpeechEvent.Partial(it)) })) }
        } finally {
            TinyAsr.end(session)
        }
    }.catch { emit(SpeechEvent.Error(it)) }.flowOn(dispatcher)

    private suspend fun hear(session: Long, audio: AudioInput, onPartial: suspend (String) -> Unit): String {
        val transcript = Transcript()
        val samples = FloatArray(SAMPLE_RATE / 10)
        var heard = 0L
        var shown = ""
        while (!stopping) {
            currentCoroutineContext().ensureActive()
            val n = audio.read(samples)
            if (n < 0) break
            heard += n
            transcript.apply(TinyAsr.push(session, samples, n))
            // Stop at the first finished sentence: in the silence after it the Bangla model invents the word তাই.
            if (transcript.complete) return transcript.text
            if (transcript.text != shown) {
                shown = transcript.text
                onPartial(shown)
            }
            if (shown.isEmpty() && heard > SAMPLE_RATE * SILENCE_SECONDS) return ""
        }
        transcript.apply(TinyAsr.finish(session))
        return transcript.text.takeIf { it != INVENTED }.orEmpty()
    }

    override suspend fun stop() {
        stopping = true
    }

    override fun close() {
        stopping = true
        executor.execute {
            TinyAsr.free(models)
            models = 0
            loaded = null
        }
        executor.shutdown()
    }

    private companion object {
        const val SILENCE_SECONDS = 8

        /** What the Bangla model makes of silence. */
        const val INVENTED = "তাই"
    }
}
