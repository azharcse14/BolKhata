package com.bolkhata.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bolkhata.core.models.ModelState
import com.bolkhata.core.session.SessionState
import com.bolkhata.core.session.VoiceSession
import com.bolkhata.core.speech.SpeechEngine
import com.bolkhata.core.speech.TinyAsrEngine
import com.bolkhata.feature.ledger.Extraction
import com.bolkhata.feature.ledger.PersonBalance
import com.bolkhata.feature.ledger.closeMatches
import com.bolkhata.feature.ledger.extract
import com.bolkhata.feature.ledger.normalizeName
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What was understood from a sentence. */
sealed interface Understood {
    /** To confirm. */
    data class NewEntry(val draft: Extraction.Add) : Understood

    /** The answer to a question about [name]; more than one person if the name is only similar. */
    data class Balance(val name: String, val people: List<PersonBalance>) : Understood
    data object Nothing : Understood
}

class NoVoiceModelException : Exception()

/** [person] is null for an entry without a person. */
class SavedEntry(val person: PersonBalance?)

class VoiceViewModel(app: Application) : AndroidViewModel(app) {
    private val models = (app as BolKhataApp).models
    private val ledger = (app as BolKhataApp).ledger
    private val assistant = (app as BolKhataApp).assistant
    private val engine: SpeechEngine = TinyAsrEngine()

    private val session = VoiceSession(viewModelScope, engine, ::prepare, ::understand, ::store)
    val state = session.state
    val modelFailed = assistant.failed.asStateFlow()

    /** Needs the microphone permission. */
    fun listen() {
        if (state.value is SessionState.Confirming) session.cancel() // the last answer is still on the screen
        session.start()
    }

    /** Ends the sentence and keeps it. */
    fun stop() = session.finishSpeaking()
    fun confirm(entry: Extraction.Add) = session.confirm(Understood.NewEntry(entry))
    fun cancel() = session.cancel()

    /** Never listen behind the user's back. What was already said is kept. */
    fun stopListening() {
        if (state.value is SessionState.Listening) session.cancel()
    }

    private suspend fun prepare() {
        val asr = models.state("asr-bn").first()
        val vad = models.state("vad").first()
        if (asr !is ModelState.Installed || vad !is ModelState.Installed) throw NoVoiceModelException()
        engine.load(asr.path, vad.path, "bn")
        viewModelScope.launch { assistant.load() } // while the user speaks
    }

    private suspend fun understand(text: String): Understood = when (val found = extract(text, assistant::ask)) {
        is Extraction.Add -> Understood.NewEntry(found)
        is Extraction.QueryBalance -> found.person?.let { name ->
            val known = ledger.findPerson(normalizeName(name))
            val ids = (known?.let(::listOf) ?: closeMatches(name, ledger.people())).map { it.id }
            Understood.Balance(name, ledger.balances().first().filter { it.id in ids })
        } ?: Understood.Nothing
        Extraction.Unknown -> Understood.Nothing
    }

    private suspend fun store(what: Understood, text: String): SavedEntry {
        val entry = (what as Understood.NewEntry).draft
        ledger.add(
            entry.type!!, entry.person, entry.amountPaisa!!, entry.note.orEmpty(), System.currentTimeMillis(), text,
        )
        val name = entry.person?.let(::normalizeName)
        return SavedEntry(ledger.balances().first().find { it.name == name })
    }

    override fun onCleared() = engine.close()
}
