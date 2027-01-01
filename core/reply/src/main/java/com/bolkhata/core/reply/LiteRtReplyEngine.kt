package com.bolkhata.core.reply

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ApplicationExitInfo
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
import java.io.IOException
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

    /** By model file: the backend to use if it is not the GPU, or [NONE]. And [TRYING], what is being started now. */
    private val backends = context.getSharedPreferences("reply_backends", Context.MODE_PRIVATE)

    init {
        // A bad GPU driver, or too little memory, can kill the process instead of throwing.
        backends.getString(TRYING, null)?.let { trying ->
            val (backend, model) = trying.split(' ', limit = 2)
            if (diedBadly()) remember(model, if (backend == GPU) CPU else NONE)
            remember(TRYING, null)
        }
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
        // With the time, so that a model that was deleted and downloaded again gets another chance.
        val model = File(modelPath).run { "$name ${lastModified()}" }
        val known = backends.getString(model, GPU)
        if (known == NONE) throw IOException("this model has killed the app before")
        if (known == GPU) {
            try {
                return start(modelPath, Backend.GPU(), "$GPU $model")
            } catch (_: Exception) {
                remember(model, CPU) // no usable GPU
            }
        }
        return start(modelPath, Backend.CPU(), "$CPU $model")
    }

    private fun diedBadly(): Boolean = context.getSystemService(ActivityManager::class.java)
        .getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()?.reason in setOf(
            ApplicationExitInfo.REASON_LOW_MEMORY,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_SIGNALED,
        )

    private fun start(modelPath: String, backend: Backend, trying: String): Engine {
        val cache = File(context.cacheDir, "reply").apply { mkdirs() }
        val started = Engine(EngineConfig(modelPath = modelPath, backend = backend, cacheDir = cache.path))
        remember(TRYING, trying)
        try {
            started.initialize()
        } catch (e: Exception) {
            runCatching { started.close() }
            throw e
        } finally {
            remember(TRYING, null)
        }
        engine = started
        return started
    }

    @SuppressLint("ApplySharedPref") // must be on disk before a possible crash
    private fun remember(key: String, value: String?) {
        backends.edit().putString(key, value).commit()
    }

    private companion object {
        /** So that a confused model stops. */
        const val MAX_OUTPUT_TOKENS = 200

        const val GPU = "gpu"
        const val CPU = "cpu"
        const val NONE = "none"
        const val TRYING = "trying"
    }
}
