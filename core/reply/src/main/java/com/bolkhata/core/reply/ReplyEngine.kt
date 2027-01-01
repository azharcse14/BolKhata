package com.bolkhata.core.reply

import kotlinx.coroutines.flow.Flow

data class ReplyConfig(val system: String, val temperature: Double, val topK: Int, val topP: Double)

interface ReplyEngine {
    /** Can take 10 seconds or more. Does nothing if this model is already loaded. */
    suspend fun load(modelPath: String)

    /** The answer, in pieces. Every call is a new conversation. Loads the model again if it was unloaded meanwhile. */
    fun generate(prompt: String, config: ReplyConfig): Flow<String>

    /** Frees the model. The next [load] or [generate] loads it again. */
    fun close()
}
