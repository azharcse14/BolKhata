package com.bolkhata.core.session

import com.bolkhata.core.speech.SpeechEngine
import com.bolkhata.core.speech.SpeechEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** [D] is what was understood, for the user to confirm; [R] is what saving it gave. */
sealed interface SessionState<out D, out R> {
    data object Idle : SessionState<Nothing, Nothing>

    /** [ready] is false while the speech model loads. */
    data class Listening(val text: String, val ready: Boolean) : SessionState<Nothing, Nothing>
    data class Thinking(val text: String) : SessionState<Nothing, Nothing>
    data class Confirming<D>(val text: String, val draft: D) : SessionState<D, Nothing>
    data class Saved<R>(val result: R) : SessionState<Nothing, R>
    data class Error(val cause: Throwable) : SessionState<Nothing, Nothing>
}

/** Nobody spoke. */
class NothingHeardException : Exception()

/**
 * One spoken sentence: Idle -> Listening -> Thinking -> Confirming -> Saved -> Idle, or Error. Use it from one thread,
 * the one of [scope].
 */
class VoiceSession<D, R>(
    private val scope: CoroutineScope,
    private val speech: SpeechEngine,
    /** Loads the speech model. */
    private val prepare: suspend () -> Unit,
    private val understand: suspend (String) -> D,
    private val save: suspend (D, text: String) -> R,
) {
    private val _state = MutableStateFlow<SessionState<D, R>>(SessionState.Idle)
    val state: StateFlow<SessionState<D, R>> = _state.asStateFlow()
    private var job: Job? = null

    /** Starts listening, unless a sentence is being worked on. */
    fun start() {
        when (_state.value) {
            is SessionState.Idle, is SessionState.Saved, is SessionState.Error -> run {
                _state.value = SessionState.Listening("", ready = false)
                prepare()
                _state.value = SessionState.Listening("", ready = true)
                speech.listen().collect { event ->
                    when (event) {
                        is SpeechEvent.Partial -> _state.value = SessionState.Listening(event.text, ready = true)
                        is SpeechEvent.Error -> throw event.cause
                        is SpeechEvent.Final -> {
                            if (event.text.isBlank()) throw NothingHeardException()
                            _state.value = SessionState.Thinking(event.text)
                            _state.value = SessionState.Confirming(event.text, understand(event.text))
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    /** The user has finished speaking. */
    fun finishSpeaking() {
        if (_state.value is SessionState.Listening) scope.launch { speech.stop() }
    }

    /** Saves what the user confirmed, which may be a corrected draft. */
    fun confirm(draft: D) {
        val confirming = _state.value as? SessionState.Confirming ?: return
        if (job?.isActive == true) return // tapped twice
        run { _state.value = SessionState.Saved(save(draft, confirming.text)) }
    }

    /** Back to Idle from any state. */
    fun cancel() {
        job?.cancel()
        _state.value = SessionState.Idle
    }

    private fun run(block: suspend () -> Unit) {
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = SessionState.Error(e)
            }
        }
    }
}
