package com.bolkhata.core.reply

import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** LiteRT-LM. Create one per process: a loaded model takes from 0.8 to several GB of memory. */
class LiteRtReplyEngine(private val context: Context) : ReplyEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex() // the engine is never closed while it is answering
    private var engine: Engine? = null
    private var path: String? = null
    private var idle: Job? = null

    /** Which backend works for a model, by file name. */
    private val backends = context.getSharedPreferences("reply_backends", Context.MODE_PRIVATE)

    init {
        context.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                // Leaving the app is not pressure; the idle timer handles that.
                if (level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) close()
            }
            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = close()
        })
    }

    override suspend fun load(modelPath: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            open(modelPath)
            closeWhenIdle()
        }
    }

    override fun generate(prompt: String, config: ReplyConfig): Flow<String> = flow {
        mutex.withLock {
            val engine = open(checkNotNull(path) { "no model is loaded" })
            try {
                val sampler = SamplerConfig(topK = config.topK, topP = config.topP, temperature = config.temperature)
                engine.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(config.system),
                        samplerConfig = sampler,
                        maxOutputToken = MAX_OUTPUT_TOKENS,
                    ),
                ).use { conversation ->
                    try {
                        conversation.sendMessageStream(prompt).collect { emit(it.toString()) }
                    } finally {
                        conversation.cancelProcess() // for a collector that has read enough
                    }
                }
            } finally {
                closeWhenIdle()
            }
        }
    }.flowOn(Dispatchers.IO)

    override fun close() {
        scope.launch { mutex.withLock { free() } }
    }

    private fun closeWhenIdle() {
        idle?.cancel()
        idle = scope.launch {
            delay(2.minutes)
            mutex.withLock { free() }
        }
    }

    private fun free() {
        engine?.close()
        engine = null
    }

    private fun open(modelPath: String): Engine {
        engine?.let { if (path == modelPath) return it }
        free()
        path = modelPath
        val model = File(modelPath).name
        if (backends.getString(model, GPU) == GPU) {
            // A bad GPU driver can crash the process instead of failing. CPU is stored first, so that after a crash
            // the next start does not try the GPU again.
            remember(model, CPU)
            try {
                return start(modelPath, Backend.GPU()).also { remember(model, GPU) }
            } catch (_: Exception) {
                // no usable GPU
            }
        }
        return start(modelPath, Backend.CPU())
    }

    private fun start(modelPath: String, backend: Backend): Engine {
        val cache = File(context.cacheDir, "reply").apply { mkdirs() }
        val started = Engine(EngineConfig(modelPath = modelPath, backend = backend, cacheDir = cache.path))
        try {
            started.initialize()
        } catch (e: Exception) {
            runCatching { started.close() }
            throw e
        }
        engine = started
        return started
    }

    @SuppressLint("ApplySharedPref") // must be on disk before a possible crash
    private fun remember(model: String, backend: String) {
        backends.edit().putString(model, backend).commit()
    }

    private companion object {
        /** So that a confused model stops. */
        const val MAX_OUTPUT_TOKENS = 200

        const val GPU = "gpu"
        const val CPU = "cpu"
    }
}
