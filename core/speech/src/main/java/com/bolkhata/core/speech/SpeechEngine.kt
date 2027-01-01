package com.bolkhata.core.speech

import kotlinx.coroutines.flow.Flow

sealed interface SpeechEvent {
    /** Everything heard so far; replaces the previous one. */
    data class Partial(val text: String) : SpeechEvent

    /** The sentence, or an empty text if nobody spoke. The last event. */
    data class Final(val text: String) : SpeechEvent
    data class Error(val cause: Throwable) : SpeechEvent
}

/** A call or another app has the microphone, or the user has switched it off for all apps. */
class MicrophoneBusyException : Exception()

interface SpeechEngine {
    /** Does nothing if these files are already loaded. */
    suspend fun load(modelPath: String, vadPath: String, language: String)

    /**
     * Listens for one sentence, from the microphone. Ends by itself at a pause after it, or if nobody speaks.
     * Cancelling the collection discards it. Needs the RECORD_AUDIO permission.
     */
    fun listen(): Flow<SpeechEvent>

    /** Ends the sentence now; [listen] then gives its [SpeechEvent.Final]. */
    suspend fun stop()

    /** Frees the model. The engine cannot be used afterwards. */
    fun close()
}
