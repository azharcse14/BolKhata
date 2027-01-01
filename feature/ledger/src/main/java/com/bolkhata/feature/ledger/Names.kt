package com.bolkhata.feature.ledger

import java.text.Normalizer

internal val honorifics = setOf("ভাই", "আপা", "চাচা", "সাহেব")

/** The stored, unique form of a name: NFC, trimmed, single spaces. */
fun normalizeName(name: String): String =
    Normalizer.normalize(name, Normalizer.Form.NFC).trim().replace(Regex("\\s+"), " ")

/** Without trailing honorifics. Only for finding similar names: করিম ভাই and করিম চাচা can be different people. */
private fun matchKey(name: String): String {
    val words = normalizeName(name).split(' ')
    return words.dropLastWhile { it in honorifics }.ifEmpty { words }.joinToString(" ")
}

/** The people [name] might mean. The user must choose: these are never merged silently. */
fun closeMatches(name: String, people: List<Person>): List<Person> {
    val key = matchKey(name)
    return people.filter {
        val other = matchKey(it.name)
        key == other || (minOf(key.length, other.length) >= 3 && editDistance(key, other) == 1)
    }
}

private fun editDistance(a: String, b: String): Int {
    var row = IntArray(b.length + 1) { it }
    for (i in a.indices) {
        val next = IntArray(b.length + 1)
        next[0] = i + 1
        for (j in b.indices) {
            next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
        }
        row = next
    }
    return row[b.length]
}
