package com.bolkhata.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bolkhata.core.models.ModelState
import com.bolkhata.core.speech.SpeechEngine
import com.bolkhata.core.speech.SpeechEvent
import com.bolkhata.core.speech.TinyAsrEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface VoiceState {
    data object Idle : VoiceState
    data object Loading : VoiceState
    data class Listening(val text: String) : VoiceState

    /** [text] is empty if nobody spoke. */
    data class Heard(val text: String) : VoiceState
    data object NoModel : VoiceState
    data object Failed : VoiceState
}

class VoiceViewModel(app: Application) : AndroidViewModel(app) {
    private val models = (app as BolKhataApp).models
    private val engine: SpeechEngine = TinyAsrEngine()
    private var job: Job? = null

    private val _state = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    /** Needs the microphone permission. */
    fun listen() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            val asr = models.state("asr-bn").first()
            val vad = models.state("vad").first()
            if (asr !is ModelState.Installed || vad !is ModelState.Installed) {
                _state.value = VoiceState.NoModel
                return@launch
            }
            _state.value = VoiceState.Loading
            try {
                engine.load(asr.path, vad.path, "bn")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.value = VoiceState.Failed
                return@launch
            }
            _state.value = VoiceState.Listening("")
            engine.listen().collect {
                _state.value = when (it) {
                    is SpeechEvent.Partial -> VoiceState.Listening(it.text)
                    is SpeechEvent.Final -> VoiceState.Heard(it.text)
                    is SpeechEvent.Error -> VoiceState.Failed
                }
            }
        }
    }

    /** Ends the sentence and keeps it. */
    fun stop() {
        viewModelScope.launch { engine.stop() }
    }

    /** Stops listening and forgets what was heard. Does nothing if it is not listening. */
    fun cancel() {
        if (job?.isActive != true) return
        job?.cancel()
        _state.value = VoiceState.Idle
    }

    override fun onCleared() = engine.close()
}
