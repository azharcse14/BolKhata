package com.bolkhata.core.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptTest {
    private val transcript = Transcript()

    private fun apply(json: String) = transcript.apply(json.encodeToByteArray())

    @Test fun partialsReplaceEachOtherAndACommitEndsTheSentence() {
        apply("""[{"type":"partial","open":[{"text":"করি","start":0.1,"end":0.2}],"tail":[{"text":"না।"}]}]""")
        assertEquals("করি না", transcript.text)
        apply("""[{"type":"partial","open":[{"text":"করিম"}],"tail":[]},{"type":"eou","at":1.0,"p":0.2}]""")
        assertEquals("করিম", transcript.text)
        assertFalse(transcript.complete)
        apply("""[{"type":"commit","words":[{"text":"করিম"},{"text":"ভাই"},{"text":"।.","join":true}]}]""")
        assertEquals("করিম ভাই", transcript.text)
        assertTrue(transcript.complete)
    }

    @Test fun nothingHeard() {
        transcript.apply(null)
        apply("[]")
        apply("""[{"type":"partial","open":[],"tail":[]}]""")
        assertEquals("", transcript.text)
        assertFalse(transcript.complete)
    }
}
