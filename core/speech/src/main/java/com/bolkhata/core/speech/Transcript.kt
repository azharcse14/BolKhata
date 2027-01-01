package com.bolkhata.core.speech

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal class Word(val text: String, val join: Boolean = false)

@Serializable
internal class AsrEvent(
    val type: String,
    val words: List<Word> = emptyList(),
    val open: List<Word> = emptyList(),
    val tail: List<Word> = emptyList(),
)

private val json = Json { ignoreUnknownKeys = true }

/** Follows the events of one TinyASR session. */
internal class Transcript {
    private var committed = emptyList<Word>()
    private var open = emptyList<Word>()

    /** TinyASR has settled a sentence: there was a pause after it. */
    val complete get() = committed.isNotEmpty()

    val text: String
        get() = buildString {
            for (word in committed + open) {
                if (isNotEmpty() && !word.join) append(' ')
                append(word.text)
            }
        }.trim(' ', '।', '.', ',', '?')

    fun apply(events: ByteArray?) {
        for (event in json.decodeFromString<List<AsrEvent>>(events?.decodeToString() ?: return)) {
            when (event.type) {
                "commit" -> { committed = committed + event.words; open = emptyList() }
                "replace" -> { committed = event.words; open = emptyList() }
                "partial" -> open = event.open + event.tail
            }
        }
    }
}
