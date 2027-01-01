package com.bolkhata.core.session

import com.bolkhata.core.session.SessionState.Confirming
import com.bolkhata.core.session.SessionState.Error
import com.bolkhata.core.session.SessionState.Idle
import com.bolkhata.core.session.SessionState.Listening
import com.bolkhata.core.session.SessionState.Saved
import com.bolkhata.core.session.SessionState.Thinking
import com.bolkhata.core.speech.SpeechEngine
import com.bolkhata.core.speech.SpeechEvent
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceSessionTest {
    private class FakeSpeech : SpeechEngine {
        val events = Channel<SpeechEvent>(Channel.UNLIMITED)
        var listening = false
        var stopped = false
        override suspend fun load(modelPath: String, vadPath: String, language: String) = Unit
        override fun listen(): Flow<SpeechEvent> = flow {
            listening = true
            try {
                for (event in events) {
                    emit(event)
                    if (event !is SpeechEvent.Partial) break
                }
            } finally {
                listening = false
            }
        }
        override suspend fun stop() { stopped = true }
        override fun close() = Unit
    }

    private val speech = FakeSpeech()
    private val understood = CompletableDeferred<Int>()
    private val saved = mutableListOf<Pair<Int, String>>()

    private fun TestScope.session(prepare: suspend () -> Unit = {}, save: suspend (Int, String) -> String = { d, t ->
        saved += d to t
        "ok"
    }) = VoiceSession(backgroundScope, speech, prepare, { understood.await() }, save)

    private fun TestScope.say(event: SpeechEvent) {
        speech.events.trySend(event)
        runCurrent()
    }

    @Test fun wholeSentence() = runTest {
        val loaded = CompletableDeferred<Unit>()
        val session = session(prepare = { loaded.await() })
        assertEquals(Idle, session.state.value)
        session.start(); runCurrent()
        assertEquals(Listening("", ready = false), session.state.value)
        loaded.complete(Unit); runCurrent()
        assertEquals(Listening("", ready = true), session.state.value)
        say(SpeechEvent.Partial("a"))
        assertEquals(Listening("a", ready = true), session.state.value)
        session.finishSpeaking(); runCurrent()
        assertTrue(speech.stopped)
        say(SpeechEvent.Final("a b"))
        assertEquals(Thinking("a b"), session.state.value)
        understood.complete(5); runCurrent()
        assertEquals(Confirming("a b", 5), session.state.value)
        assertEquals(emptyList<Any>(), saved) // nothing is saved before the user confirms
        session.confirm(6); session.confirm(6); runCurrent()
        assertEquals(Saved("ok"), session.state.value)
        assertEquals(listOf(6 to "a b"), saved)
        session.start(); runCurrent()
        assertEquals(Listening("", ready = true), session.state.value)
    }

    @Test fun cancelsFromEveryState() = runTest {
        val session = session()
        session.start(); runCurrent(); session.cancel(); runCurrent()
        assertEquals(Idle, session.state.value)
        assertEquals(false, speech.listening)
        session.start(); runCurrent(); say(SpeechEvent.Final("a")); session.cancel()
        understood.complete(1); runCurrent()
        assertEquals(Idle, session.state.value) // a late answer does not come back
        session.start(); runCurrent(); say(SpeechEvent.Final("a")); session.cancel(); runCurrent()
        assertEquals(Idle, session.state.value)
        session.confirm(1); runCurrent()
        assertEquals(emptyList<Any>(), saved)
    }

    @Test fun errors() = runTest {
        val session = session(save = { _, _ -> throw IOException() })
        session.start(); runCurrent(); say(SpeechEvent.Final(" "))
        assertTrue((session.state.value as Error).cause is NothingHeardException)
        session.start(); runCurrent(); say(SpeechEvent.Error(IOException()))
        assertTrue((session.state.value as Error).cause is IOException)
        understood.complete(1)
        session.start(); runCurrent(); say(SpeechEvent.Final("a")); session.confirm(1); runCurrent()
        assertTrue(session.state.value is Error)
        session.cancel()
        assertEquals(Idle, session.state.value)
    }

    @Test fun startDoesNothingWhileBusy() = runTest {
        val session = session()
        session.start(); runCurrent(); say(SpeechEvent.Partial("a")); session.start(); runCurrent()
        assertEquals(Listening("a", ready = true), session.state.value)
    }
}
